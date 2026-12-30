from __future__ import annotations

from pathlib import Path
from secrets import token_hex
import pytest
from httpx import ASGITransport, AsyncClient

from app.config import Settings
from app.main import create_app


PHONE_TOKEN = token_hex(16)
KIN_TOKEN = token_hex(16)


def _rpc(response, req_id, error=None, status=200):
    assert response.status_code == status
    body = response.json()
    assert body["jsonrpc"] == "2.0" and body["id"] == req_id
    if error is None:
        assert "result" in body and "error" not in body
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
            assert status_names == {"phone_status", "phone_usage", "phone_location"}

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
    ("phone_status", {"top_n": 1}),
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
    result = _rpc(response, 82)
    assert result["isError"] is True and "channel" in result["content"][0]["text"]
    after = await hub.status()
    assert (after["rev"], after["state"]) == (before["rev"], before["state"])
