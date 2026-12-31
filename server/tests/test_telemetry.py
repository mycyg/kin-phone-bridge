from __future__ import annotations

import json
import sqlite3
from contextlib import closing
from pathlib import Path
from secrets import token_hex
import pytest
from httpx import ASGITransport, AsyncClient

from app.config import Settings
from app.main import create_app


PHONE_TOKEN = token_hex(16)
KIN_TOKEN = token_hex(16)


@pytest.fixture
def make_app(tmp_path: Path):
    def _factory(clock=None):
        settings = Settings(
            phone_token=PHONE_TOKEN,
            kin_token=KIN_TOKEN,
            db_path=tmp_path / "bridge.db",
            toy_online_ttl_sec=25.0,
            toy_cmd_ttl_sec=10.0,
            toy_poll_max_wait_sec=25.0,
            live_hr_ttl_sec=30.0,
        )
        return create_app(settings=settings, **({"clock": clock} if clock else {}))

    return _factory


async def _mcp_call(client: AsyncClient, path: str, method: str, params: dict | None = None, req_id: int = 1):
    resp = await client.post(
        path,
        headers={"Authorization": f"Bearer {KIN_TOKEN}"},
        json={"jsonrpc": "2.0", "id": req_id, "method": method, "params": params or {}},
    )
    return resp


@pytest.mark.parametrize("method,path,wrong_role", [
    ("POST", "/api/v1/telemetry/phone", "kin"),
    ("POST", "/api/v1/toy/session/start", "kin"),
    ("POST", "/api/v1/toy/session/stop", "kin"),
    ("POST", "/api/v1/toy/state", "kin"),
    ("GET", "/api/v1/toy/poll", "kin"),
    ("POST", "/api/v1/telemetry/health", "kin"),
    ("POST", "/api/v1/diag", "kin"),
    ("GET", "/api/v1/kin/diag", "phone"),
    ("POST", "/mcp/status", "phone"),
    ("POST", "/mcp/control", "phone"),
])
async def test_sensitive_routes_require_correct_role(phone, method, path, wrong_role):
    client, _ = phone
    wrong_token = KIN_TOKEN if wrong_role == "kin" else PHONE_TOKEN
    for headers in ({}, {"Authorization": f"Bearer {wrong_token}"}):
        response = await client.request(method, path, headers=headers, json={} if method == "POST" else None)
        assert response.status_code == 401


async def test_phone_can_upload_health_snapshot(make_app):
    app = make_app()
    data = {"captured_at": SNAPSHOT["captured_at"], "source": "sample", "payload": {"steps": 123}}
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
            response = await client.post("/api/v1/telemetry/health", headers=PHONE, json=data)
            assert response.status_code == 200 and response.json()["ok"] is True
            saved = await app.state.store.get_latest_health_snapshot()
            assert round(saved.pop("received_at"), 3) == response.json()["received_at"]
            assert saved == data


async def test_token_isolation_and_telemetry_roundtrip(make_app):
    app = make_app()
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
            # Missing / wrong token rejected
            assert (await client.post("/api/v1/telemetry/phone", json={})).status_code == 401
            assert (
                await client.post(
                    "/api/v1/telemetry/phone",
                    headers={"Authorization": f"Bearer {KIN_TOKEN}"},
                    json={},
                )
            ).status_code == 401
            assert (
                await client.post(
                    "/mcp/status",
                    headers={"Authorization": f"Bearer {PHONE_TOKEN}"},
                    json={"jsonrpc": "2.0", "id": 1, "method": "tools/list"},
                )
            ).status_code == 401

            # Query before any telemetry exists
            r0 = await _mcp_call(client, "/mcp/status", "tools/call", {"name": "phone_status", "arguments": {}})
            assert r0.status_code == 200
            assert "还没有上报" in r0.json()["result"]["content"][0]["text"]

            # Push phone telemetry + usage stats
            payload = {
                "captured_at": "2026-12-06T00:55:00+08:00",
                "device": {
                    "battery_pct": 68,
                    "charging": True,
                    "charge_type": "ac",
                    "screen_on": True,
                    "locked": False,
                    "ringer_mode": "vibrate",
                    "dnd_active": False,
                    "network_type": "wifi",
                    "bt_audio_connected": True,
                    "bt_audio_name": "Xiaomi Buds",
                },
                "usage": {
                    "date": "2026-12-06",
                    "total_screen_time_min": 185,
                    "unlock_count_today": 39,
                    "current_foreground_app": {"label": "示例前台", "category": "social"},
                    "top_apps_today": [
                        {"label": "微信", "minutes": 70, "category": "social"},
                        {"label": "哔哩哔哩", "minutes": 45, "category": "video"},
                    ],
                    "recent_2h": [
                        {"label": "示例近期", "minutes": 18, "last_used_at": "2026-12-06T00:54:00+08:00"}
                    ],
                    "late_night_minutes": 25,
                    "usage_permission_granted": True,
                },
            }
            up = await client.post(
                "/api/v1/telemetry/phone",
                headers={"Authorization": f"Bearer {PHONE_TOKEN}"},
                json=payload,
            )
            assert up.status_code == 200
            assert up.json()["ok"] is True
            with closing(sqlite3.connect(app.state.settings.db_path)) as db:
                row = db.execute("SELECT captured_at, payload_json FROM phone_telemetry").fetchone()
                assert row is not None and row[0] == payload["captured_at"]
                persisted = json.loads(row[1])
                assert persisted["device"]["battery_pct"] == 68
                assert persisted["usage"] == payload["usage"]

            # Read phone_status via MCP
            r1 = await _mcp_call(client, "/mcp/status", "tools/call", {"name": "phone_status", "arguments": {}})
            text1 = r1.json()["result"]["content"][0]["text"]
            assert "68%" in text1
            assert "充电器" in text1
            assert "Xiaomi Buds" in text1

            # Read phone_usage via MCP
            r2 = await _mcp_call(client, "/mcp/status", "tools/call", {"name": "phone_usage", "arguments": {"top_n": 5}})
            assert r2.status_code == 200 and r2.json()["result"]["isError"] is False
            text2 = r2.json()["result"]["content"][0]["text"]
            assert "3 小时 5 分钟" in text2
            assert "微信" in text2
            assert "哔哩哔哩" in text2
            assert "凌晨" in text2
            assert "同步时正在用：示例前台" in text2
            assert "微信 1 小时 10 分钟" in text2 and "哔哩哔哩 45 分钟" in text2
            assert "最近 2 小时活跃：示例近期 18分钟" in text2

            limited = await _status(client, "phone_usage", top_n=1)
            assert "微信" in limited and "哔哩哔哩" not in limited
            assert "示例前台" in limited and "示例近期" in limited
            invalid = await _mcp_call(client, "/mcp/status", "tools/call",
                                      {"name": "phone_usage", "arguments": {"top_n": "invalid"}})
            assert invalid.status_code == 200 and invalid.json()["error"]["code"] == -32602
            assert "result" not in invalid.json()

            payload["usage"]["usage_permission_granted"] = False
            assert (await client.post(TELEMETRY, headers=PHONE, json=payload)).status_code == 200
            denied = await _mcp_call(client, "/mcp/status", "tools/call", {"name": "phone_usage"})
            assert denied.status_code == 200 and denied.json()["result"]["isError"] is False
            assert "尚未授予「使用情况访问权限」" in denied.json()["result"]["content"][0]["text"]
            denied_json = json.loads(await _status(client, "phone_usage", format="json"))
            assert denied_json["usage"] == {"usage_permission_granted": False}
            for value in ("示例前台", "微信", "哔哩哔哩", "示例近期", "小时", "分钟", "185", "70", "45", "18", "25"):
                assert value not in denied.text


class FakeClock:
    now = 1_767_268_800.0  # 2026-01-01T12:00:00Z

    def __call__(self):
        return self.now


PHONE = {"Authorization": f"Bearer {PHONE_TOKEN}"}
TELEMETRY = "/api/v1/telemetry/phone"
SNAPSHOT = {"captured_at": "2026-01-01T12:00:00Z", "device": {"battery_pct": 45}}
LOCATION = {
    "lat": 12.34567, "lon": -45.67891, "accuracy_m": 40,
    "city": "示例市", "district": "示例区", "street": "示例路88号", "poi": "示例园区",
    "tz": "UTC", "updated_at": SNAPSHOT["captured_at"],
}


@pytest.fixture
async def phone(make_app):
    clock = FakeClock()
    app = make_app(clock=clock)
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
            yield client, clock


async def _status(client, name="phone_status", **args):
    resp = await _mcp_call(client, "/mcp/status", "tools/call", {"name": name, "arguments": args})
    result = resp.json()["result"]
    assert result["isError"] is False
    text = result["content"][0]["text"]
    return json.loads(text) if name == "phone_location" else text


async def _upload(client, location):
    resp = await client.post(TELEMETRY, headers=PHONE, json={**SNAPSHOT, "location": location})
    assert resp.status_code == 200
    return resp.json()["received_at"]


async def test_v020_backward_compatibility_without_location(phone):
    client, _ = phone
    assert (await client.post(TELEMETRY, headers=PHONE, json=SNAPSHOT)).status_code == 200
    status = await _status(client)
    assert "45%" in status and "位置" not in status
    assert await _status(client, "phone_location") == {"ok": False, "reason": "no_location"}


async def test_coarse_and_fine_location_roundtrip(phone):
    client, clock = phone
    await _upload(client, LOCATION)
    assert await _status(client, "phone_location") == {
        **LOCATION, "ok": True, "precision_mode": "coarse", "provider": "unknown",
        "street": None, "poi": None, "captured_at": SNAPSHOT["captured_at"],
        "received_at": clock.now, "fix_age_sec": 0, "transport_age_sec": 0, "age_sec": 0, "stale": False,
    }
    coarse = await _mcp_call(client, "/mcp/status", "tools/call", {"name": "phone_status"})
    assert coarse.json()["result"]["isError"] is False
    assert coarse.json()["result"]["content"][0]["text"].endswith("大致位置：示例市示例区（粗定位，刚刚同步）")
    for key in ("lat", "lon", "street", "poi"):
        assert str(LOCATION[key]) not in coarse.text
    fine = {**LOCATION, "precision_mode": "fine", "provider": "gps"}
    await _upload(client, fine)
    assert await _status(client, "phone_location") == {
        **fine,
        "ok": True,
        "captured_at": SNAPSHOT["captured_at"],
        "received_at": clock.now,
        "fix_age_sec": 0,
        "transport_age_sec": 0,
        "age_sec": 0,
        "stale": False,
    }
    precise = await _mcp_call(client, "/mcp/status", "tools/call", {"name": "phone_status"})
    assert precise.json()["result"]["isError"] is False
    assert precise.json()["result"]["content"][0]["text"].endswith("位置：示例市示例区 · 示例路88号（精确定位，刚刚同步）")
    for key in ("lat", "lon"):
        assert str(LOCATION[key]) not in precise.text
    for mode, label in (("fine", "精确定位"), ("coarse", "粗定位")):
        await _upload(client, {**LOCATION, "precision_mode": mode, "city": None, "district": None})
        assert (await _status(client)).endswith(f"位置：已同步（{label}，刚刚同步，暂无地名解析）")


async def test_location_validation_bounds(phone):
    client, _ = phone
    for key, values in {
        "lat": [-91, 91], "lon": [-181, 181], "accuracy_m": [-1, 100001],
        "precision_mode": ["exact"], "provider": ["invalid"],
        "city": ["a" * 81], "district": ["a" * 81], "street": ["a" * 121], "poi": ["a" * 121],
        "tz": ["x", "x" * 65], "updated_at": ["short", "x" * 65],
    }.items():
        for value in values:
            payload = {**SNAPSHOT, "location": {**LOCATION, key: value}}
            resp = await client.post(TELEMETRY, headers=PHONE, json=payload)
            assert resp.status_code == 422, (key, value)
    for age in (0, 169, True, "24"):
        params = {"name": "phone_location", "arguments": {"max_age_hours": age}}
        resp = await _mcp_call(client, "/mcp/status", "tools/call", params)
        assert resp.json()["error"]["code"] == -32602


async def test_get_latest_location_not_clobbered_by_null_upload(phone):
    client, clock = phone
    ts = await _upload(client, LOCATION)
    clock.now += 120
    await _upload(client, None)
    assert (await _status(client, "phone_location"))["received_at"] == ts
    assert "示例市示例区（粗定位，2 分钟前同步）" in await _status(client)


async def test_location_stale_and_max_age_cutoff(phone):
    client, clock = phone
    await _upload(client, LOCATION)
    clock.now += 10800
    assert (await _status(client, "phone_location"))["stale"] is False
    clock.now += 1
    data = await _status(client, "phone_location")
    assert data["stale"] and data["age_sec"] == 10801
    assert "位置较旧" in await _status(client)
    missing = {"ok": False, "reason": "no_location"}
    assert await _status(client, "phone_location", max_age_hours=3) == missing
    clock.now += 86399 - 10801
    visible = await _status(client, "phone_location")
    assert visible["ok"] is True and visible["age_sec"] == 86399
    assert "示例市示例区" in await _status(client)
    clock.now += 2
    assert await _status(client, "phone_location") == missing
    assert "位置" not in await _status(client)
    assert (await _status(client, "phone_location", max_age_hours=24.5))["ok"] is True


async def test_diag_redacts_location_coordinates_and_street(phone):
    client, clock = phone
    await _upload(client, {**LOCATION, "precision_mode": "fine"})
    diag = await client.get("/api/v1/kin/diag", headers={"Authorization": f"Bearer {KIN_TOKEN}"})
    assert diag.status_code == 200
    events = [event for event in diag.json()["events"] if event["event"] == "telemetry_phone"]
    assert events == [{"event": "telemetry_phone", "t": clock.now,
                       "detail": "bat=45% net=unknown usage=False loc=fine"}]
    assert "loc=fine" in diag.text
    for field in ("lat", "lon"):
        for places in range(1, 5):
            assert str(round(LOCATION[field], places)) not in diag.text
    for field in ("lat", "lon", "city", "district", "street", "poi"):
        assert str(LOCATION[field]) not in diag.text


@pytest.mark.parametrize("status", ["off", "permission_denied"])
async def test_revocation_overrides_fix_until_a_new_location_arrives(phone, status):
    client, _ = phone
    await _upload(client, LOCATION)
    resp = await client.post(TELEMETRY, headers=PHONE, json={
        **SNAPSHOT, "location": {**LOCATION, "precision_mode": "fine"}, "location_status": status, "context_tag": "home",
    })
    assert resp.status_code == 200
    assert await _status(client, "phone_location") == {"ok": False, "reason": "no_location"}
    assert "位置" not in await _status(client)
    assert "context_tag" not in json.loads(await _status(client, format="json"))
    await _upload(client, None)
    assert await _status(client, "phone_location") == {"ok": False, "reason": "no_location"}
    assert "位置" not in await _status(client)
    await _upload(client, {**LOCATION, "city": "新位置"})
    assert (await _status(client, "phone_location"))["city"] == "新位置"


async def test_max_age_limits_the_fix_even_on_new_upload(phone):
    client, _ = phone
    await _upload(client, {**LOCATION, "updated_at": "2026-01-01T08:00:00Z"})
    assert await _status(client, "phone_location", max_age_hours=3) == {"ok": False, "reason": "no_location"}
    assert (await _status(client, "phone_location"))["stale"]
    await _upload(client, {**LOCATION, "updated_at": "2025-12-31T11:00:00Z"})
    assert "位置" not in await _status(client)


async def test_phone_health(phone):
    client, _ = phone
    assert "还没同步" in await _status(client, "phone_health")
    data = {"captured_at": SNAPSHOT["captured_at"], "source": "watch",
            "payload": {"heartRate": {"value": 72, "sampledAt": SNAPSHOT["captured_at"]}}}
    url = "/api/v1/telemetry/health"
    assert (await client.post(url, headers=PHONE, json=data)).is_success
    result = json.loads(await _status(client, "phone_health", format="json"))
    assert result["ok"] and result["payload"] == data["payload"] and result["source"] == "watch"
    assert "心率 72" in await _status(client, "phone_health")
    del data["payload"]["heartRate"]["sampledAt"]
    assert (await client.post(url, headers=PHONE, json=data)).status_code == 422


async def test_health_missing_metrics_and_explicit_zero(phone):
    client, clock = phone
    url = "/api/v1/telemetry/health"
    stamp = SNAPSHOT["captured_at"]
    body = {"captured_at": stamp, "source": "mobile",
            "payload": {"steps": {"value": 0, "date": "2026-01-01", "sampledAt": stamp}, "sleep": None}}
    assert (await client.post(url, headers=PHONE, json=body)).status_code == 200
    result = json.loads(await _status(client, "phone_health", format="json"))
    assert result["payload"] == {"steps": body["payload"]["steps"]}
    clock.now += 86401
    assert json.loads(await _status(client, "phone_health", format="json"))["stale"]
    body["payload"] = {"oxygenSaturation": {"value": 110, "sampledAt": stamp}}
    assert (await client.post(url, headers=PHONE, json=body)).status_code == 422


@pytest.mark.parametrize("flags", [{"revoked": True}, {"share_heart_rate": False}, {"health_shared": False}])
async def test_coarse_and_explicit_revocation(phone, flags):
    client, _ = phone
    await _upload(client, {**LOCATION, "precision_mode": "fine"})
    sample = {"captured_at": SNAPSHOT["captured_at"], "payload": {"steps": 42}}
    assert (await client.post("/api/v1/telemetry/health", headers=PHONE, json=sample)).is_success
    await client.get("/api/v1/toy/poll?live_hr=78", headers=PHONE)
    assert "78 bpm" in await _status(client)
    coarse = await _status(client, coarse=True)
    assert "示例市" in coarse and "示例路" not in coarse and "示例园区" not in coarse and "心率" not in coarse
    assert "live_hr" not in json.loads(await _status(client, format="json", coarse=True))
    assert (await client.post("/api/v1/health/snapshot", headers=PHONE, json=flags)).is_success
    assert "还没同步" in await _status(client, "phone_health")
    assert "live_hr" not in json.loads(await _status(client, format="json"))
    assert "示例路" in await _status(client)
    assert (await client.post("/api/v1/telemetry/revoke", headers=PHONE, json={"location_mode": "off"})).is_success
    assert "位置" not in await _status(client)
    assert (await _status(client, "phone_location"))["ok"] is False
    assert (await client.post("/api/v1/telemetry/health", headers=PHONE, json=sample)).is_success
    assert json.loads(await _status(client, "phone_health", format="json"))["payload"]["steps"] == 42


async def test_coarse_hides_saved_place(phone):
    client, _ = phone
    body = {**SNAPSHOT, "location": LOCATION, "context_tag": "home"}
    assert (await client.post(TELEMETRY, headers=PHONE, json=body)).is_success
    assert json.loads(await _status(client, format="json"))["context_tag"] == "home"
    assert "context_tag" not in json.loads(await _status(client, format="json", coarse=True))


async def test_revoked_live_sample_does_not_return_when_health_resumes(phone):
    client, _ = phone
    assert (await client.get("/api/v1/toy/poll?live_hr=78", headers=PHONE)).json()["live_hr"]["bpm"] == 78
    assert (await client.post("/api/v1/telemetry/revoke", headers=PHONE, json={"health_shared": False})).is_success
    assert (await client.get("/api/v1/toy/poll", headers=PHONE)).json()["live_hr"] is None
    assert (await client.get("/api/v1/toy/poll?live_hr=78", headers=PHONE)).json()["live_hr"] is None
    assert (await client.post("/api/v1/toy/state", headers=PHONE, json={"live_hr_bpm": 78})).json()["live_hr"] is None
    sample = {"captured_at": SNAPSHOT["captured_at"], "payload": {"steps": 42}}
    assert (await client.post("/api/v1/telemetry/health", headers=PHONE, json=sample)).is_success
    assert not json.loads(await _status(client, format="json")).get("live_hr")
    assert (await client.get("/api/v1/toy/poll?live_hr=80", headers=PHONE)).json()["live_hr"]["bpm"] == 80
