from __future__ import annotations

import json
from pathlib import Path
from secrets import token_hex
import pytest
from httpx import ASGITransport, AsyncClient

from app.config import Settings
from app.main import create_app


PHONE_TOKEN = token_hex(16)
KIN_TOKEN = token_hex(16)


def _rpc(response, req_id, error=None, status=200, *, tool_error=False):
    assert response.status_code == status
    body = response.json()
    assert body["jsonrpc"] == "2.0" and body["id"] == req_id
    if error is None:
        assert "result" in body and "error" not in body
        if "content" in body["result"]:
            assert body["result"]["isError"] is tool_error
        return body["result"]
    assert "result" not in body and body["error"]["code"] == error
    return body["error"]


async def test_dual_mcp_endpoints_are_strictly_partitioned(tmp_path: Path):
    app = create_app(
        settings=Settings(
            phone_token=PHONE_TOKEN,
            kin_token=KIN_TOKEN,
            db_path=tmp_path / "bridge.db",
        )
    )
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
            headers = {"Authorization": f"Bearer {KIN_TOKEN}"}

            # Initialize /mcp/status
            init_s = await client.post(
                "/mcp/status",
                headers=headers,
                json={"jsonrpc": "2.0", "id": 11, "method": "initialize", "params": {}},
            )
            assert init_s.status_code == 200
            assert "mcp-session-id" in init_s.headers
            assert _rpc(init_s, 11)["serverInfo"]["name"] == "kin-phone-status"

            # Notification accepted with 202
            notif = await client.post(
                "/mcp/status",
                headers=headers,
                json={"jsonrpc": "2.0", "method": "notifications/initialized"},
            )
            assert notif.status_code == 202

            # List tools on /mcp/status -> ONLY read-only phone tools, NEVER toy tools
            list_s = await client.post(
                "/mcp/status",
                headers=headers,
                json={"jsonrpc": "2.0", "id": 2, "method": "tools/list"},
            )
            status_names = {t["name"] for t in _rpc(list_s, 2)["tools"]}
            assert status_names == {"phone_status", "phone_usage", "phone_location", "phone_health"}

            location = await client.post(
                "/mcp/control",
                headers=headers,
                json={"jsonrpc": "2.0", "id": 20, "method": "tools/call", "params": {"name": "phone_location"}},
            )
            _rpc(location, 20, -32601)

            # Attempting toy_set on /mcp/status must fail with -32601
            cross = await client.post(
                "/mcp/status",
                headers=headers,
                json={"jsonrpc": "2.0", "id": 3, "method": "tools/call", "params": {"name": "toy_set", "arguments": {"vibe": 20}}},
            )
            _rpc(cross, 3, -32601)

            # Attempting viotec_set on /mcp/status must also fail with -32601
            cross2 = await client.post(
                "/mcp/status",
                headers=headers,
                json={"jsonrpc": "2.0", "id": 31, "method": "tools/call", "params": {"name": "viotec_set", "arguments": {"mode": 1, "gear": 1}}},
            )
            _rpc(cross2, 31, -32601)

            # List tools on /mcp/control -> ONLY toy tools
            list_c = await client.post(
                "/mcp/control",
                headers=headers,
                json={"jsonrpc": "2.0", "id": 4, "method": "tools/list"},
            )
            control_names = {t["name"] for t in _rpc(list_c, 4)["tools"]}
            assert control_names == {"toy_status", "toy_set", "viotec_set", "toy_pattern", "toy_stop"}


@pytest.fixture
async def online(tmp_path):
    app = create_app(Settings(PHONE_TOKEN, KIN_TOKEN, tmp_path / "bridge.db"))
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
            phone = {"Authorization": f"Bearer {PHONE_TOKEN}"}
            start = await client.post("/api/v1/toy/session/start", headers=phone,
                                      json={"ble_connected": True, "toy_type": "viotec_v217"})
            assert start.json()["toy_ready"] is True
            active = await client.post("/api/v1/toy/state", headers=phone, json={"vibe": 35})
            assert active.json()["state"]["vibe"] == 35
            client.headers["Authorization"] = f"Bearer {KIN_TOKEN}"
            yield client, app.state.hub


def _call(name, arguments):
    return {"jsonrpc": "2.0", "id": 82, "method": "tools/call", "params": {"name": name, "arguments": arguments}}


@pytest.mark.parametrize("endpoint,name,args", [
    ("status", "toy_status", {}),
    ("status", "toy_set", {"vibe": 20}),
    ("status", "viotec_set", {"mode": 1, "gear": 1}),
    ("status", "toy_pattern", {"type": "wave", "channel": "vibe"}),
    ("status", "toy_stop", {}),
    ("control", "phone_health", {}),
    ("control", "phone_status", {}),
    ("control", "phone_usage", {"top_n": 1}),
    ("control", "phone_location", {}),
])
async def test_cross_endpoint_calls_leave_state_unchanged(online, endpoint, name, args):
    client, hub = online
    before = await hub.status()
    _rpc(await client.post("/mcp/" + endpoint, json=_call(name, args)), 82, -32601)
    after = await hub.status()
    assert (after["rev"], after["state"]) == (before["rev"], before["state"])


@pytest.mark.parametrize("endpoint", ["status", "control"])
@pytest.mark.parametrize("payload,status,code", [
    (None, 400, -32700),
    ({"jsonrpc": "1.0", "method": "ping"}, 400, -32600),
    ({"jsonrpc": "2.0", "method": "unknown"}, 200, -32601),
    ({"jsonrpc": "2.0", "method": "tools/call", "params": []}, 200, -32602),
    (_call(42, {}), 200, -32602),
    (_call("phone_status", []), 200, -32602),
    (_call("toy_stop", None), 200, -32602),
])
async def test_malformed_rpc(online, endpoint, payload, status, code):
    client, hub = online
    before = await hub.status()
    if payload is None:
        response = await client.post("/mcp/" + endpoint, content=b"{")
        _rpc(response, None, code, status)
    else:
        response = await client.post("/mcp/" + endpoint, json={**payload, "id": "sample-42"})
        _rpc(response, "sample-42", code, status)
    after = await hub.status()
    assert (after["rev"], after["state"]) == (before["rev"], before["state"])


@pytest.mark.parametrize("name,args", [
    *(("phone_usage", {"top_n": n}) for n in ("invalid", "1", True, None, 1.5, 0, 21, [], {})),
    ("phone_usage", {"extra_key": 1}),
    ("phone_usage", {"format": "xml"}),
    ("phone_status", {"top_n": 1}),
    ("phone_health", {"format": "xml"}),
    ("phone_status", {"format": "xml"}),
])
async def test_invalid_status_arguments(online, name, args):
    client, hub = online
    before = await hub.status()
    response = await client.post("/mcp/status", json=_call(name, args))
    assert _rpc(response, 82, -32602)["message"] == f"Invalid {name} arguments"
    after = await hub.status()
    assert (after["rev"], after["state"]) == (before["rev"], before["state"])


@pytest.mark.parametrize("name,args", [
    ("toy_stop", {"extra_key": 1}),
    ("toy_status", {"channel": "vibe"}),
    ("toy_set", {"vibe": 10, "suck": None}),
    ("toy_pattern", {"channel": "vibe"}),
    ("viotec_set", {"mode": 1, "extra_key": 1}),
])
async def test_invalid_control_arguments(online, name, args):
    client, hub = online
    before = await hub.status()
    _rpc(await client.post("/mcp/control", json=_call(name, args)), 82, -32602)
    after = await hub.status()
    assert (after["rev"], after["state"]) == (before["rev"], before["state"])


@pytest.mark.parametrize("kind", ["wave", "off"])
async def test_invalid_online_pattern_channel(online, kind):
    client, hub = online
    before = await hub.status()
    response = await client.post("/mcp/control", json=_call("toy_pattern", {"type": kind, "channel": "invalid"}))
    result = _rpc(response, 82, tool_error=True)
    assert "channel" in result["content"][0]["text"]
    after = await hub.status()
    assert (after["rev"], after["state"]) == (before["rev"], before["state"])


async def test_phone_status_and_usage_json_format_and_location_revocation(tmp_path: Path):
    clock_val = [1_700_003_600.0]  # 2023-11-14T23:13:20Z

    app = create_app(
        settings=Settings(
            phone_token=PHONE_TOKEN,
            kin_token=KIN_TOKEN,
            db_path=tmp_path / "bridge.db",
        ),
        clock=lambda: clock_val[0],
    )
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
            phone_h = {"Authorization": f"Bearer {PHONE_TOKEN}"}
            kin_h = {"Authorization": f"Bearer {KIN_TOKEN}"}

            r0 = await client.post("/mcp/status", headers=kin_h, json=_call("phone_status", {"format": "json"}))
            assert json.loads(_rpc(r0, 82)["content"][0]["text"]) == {"ok": False, "reason": "no_telemetry"}

            r_up = await client.post(
                "/api/v1/telemetry/phone",
                headers=phone_h,
                json={
                    "captured_at": "2023-11-14T23:11:20Z",
                    "device": {
                        "battery_pct": 82,
                        "charging": True,
                        "charge_type": "ac",
                        "screen_on": True,
                        "locked": False,
                        "dnd_active": False,
                        "ringer_mode": "normal",
                        "network_type": "wifi",
                        "bt_audio_connected": True,
                    },
                    "usage": {
                        "date": "2023-11-14",
                        "usage_permission_granted": True,
                        "total_screen_time_min": 95,
                        "unlock_count_today": 18,
                        "late_night_minutes": 10,
                        "top_apps_today": [
                            {"label": "Reader", "minutes": 40, "category": "reading"},
                            {"label": "Notes", "minutes": 25, "category": "work"},
                        ],
                        "recent_2h": [{"label": "Reader", "minutes": 15, "last_used_at": "2023-11-14T23:05:00Z"}],
                    },
                    "location": {
                        "lat": 31.23,
                        "lon": 121.47,
                        "precision_mode": "coarse",
                        "provider": "network",
                        "city": "SampleCity",
                        "tz": "UTC",
                        "updated_at": "2023-11-14T21:13:20Z",
                    },
                    "location_status": "available",
                },
            )
            assert r_up.status_code == 200

            r_st = await client.post("/mcp/status", headers=kin_h, json=_call("phone_status", {"format": "json"}))
            st_json = json.loads(_rpc(r_st, 82)["content"][0]["text"])
            assert st_json["ok"] is True
            assert st_json["telemetry_age_sec"] == 120.0
            assert st_json["received_at"] == "2023-11-14T23:13:20+00:00"
            assert "location" not in st_json and "usage" not in st_json
            assert set(st_json["status"]) == {"device"}
            assert st_json["status"]["device"]["battery_pct"] == 82
            assert st_json["status"]["device"]["charging"] is True

            r_st_txt = await client.post("/mcp/status", headers=kin_h, json=_call("phone_status", {}))
            assert "电量：82%" in _rpc(r_st_txt, 82)["content"][0]["text"]

            r_us = await client.post("/mcp/status", headers=kin_h, json=_call("phone_usage", {"format": "json", "top_n": 1}))
            us_json = json.loads(_rpc(r_us, 82)["content"][0]["text"])
            assert us_json["ok"] is True
            assert us_json["telemetry_age_sec"] == 120.0
            assert us_json["usage"]["total_screen_time_min"] == 95
            assert us_json["received_at"] == st_json["received_at"]
            assert us_json["usage"]["top_apps_today"] == [{"label": "Reader", "minutes": 40, "category": "reading"}]
            assert us_json["usage"]["recent_2h"][0]["minutes"] == 15

            r_loc = await client.post("/mcp/status", headers=kin_h, json=_call("phone_location", {}))
            loc_json = json.loads(_rpc(r_loc, 82)["content"][0]["text"])
            assert loc_json["ok"] is True
            assert loc_json["fix_age_sec"] == 7200.0
            assert loc_json["age_sec"] == 7200.0
            assert loc_json["transport_age_sec"] == 0.0

            clock_val[0] += 60.0
            r_off = await client.post(
                "/api/v1/telemetry/phone",
                headers=phone_h,
                json={
                    "captured_at": "2023-11-14T23:14:20Z",
                    "device": {"battery_pct": 81},
                    "location": None,
                    "location_status": "off",
                },
            )
            assert r_off.status_code == 200
            r_loc_off = await client.post("/mcp/status", headers=kin_h, json=_call("phone_location", {}))
            assert json.loads(_rpc(r_loc_off, 82)["content"][0]["text"]) == {"ok": False, "reason": "no_location"}


async def test_standalone_watch_does_not_fabricate_phone_freshness(online):
    client, _ = online
    watch = await client.get("/api/v1/toy/poll?live_hr=78", headers={"Authorization": f"Bearer {PHONE_TOKEN}"})
    assert watch.status_code == 200
    reply = await client.post("/mcp/status", json=_call("phone_status", {"format": "json"}))
    status = json.loads(_rpc(reply, 82)["content"][0]["text"])
    assert status["live_hr"]["bpm"] == 78 and 0 <= status["live_hr"]["age_sec"] < 30
    assert "telemetry_age_sec" not in status and "status" not in status
