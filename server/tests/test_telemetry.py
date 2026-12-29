from __future__ import annotations

import json
from pathlib import Path
import pytest
from httpx import ASGITransport, AsyncClient

from app.config import Settings
from app.main import create_app


PHONE_TOKEN = "test-phone-secret-token"
KIN_TOKEN = "test-kin-secret-token"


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
                    "current_foreground_app": {"label": "微信", "category": "social"},
                    "top_apps_today": [
                        {"label": "微信", "minutes": 70, "category": "social"},
                        {"label": "哔哩哔哩", "minutes": 45, "category": "video"},
                    ],
                    "recent_2h": [
                        {"label": "微信", "minutes": 18, "last_used_at": "2026-12-06T00:54:00+08:00"}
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

            # Read phone_status via MCP
            r1 = await _mcp_call(client, "/mcp/status", "tools/call", {"name": "phone_status", "arguments": {}})
            text1 = r1.json()["result"]["content"][0]["text"]
            assert "68%" in text1
            assert "充电器" in text1
            assert "Xiaomi Buds" in text1

            # Read phone_usage via MCP
            r2 = await _mcp_call(client, "/mcp/status", "tools/call", {"name": "phone_usage", "arguments": {"top_n": 5}})
            text2 = r2.json()["result"]["content"][0]["text"]
            assert "3 小时 5 分钟" in text2
            assert "微信" in text2
            assert "哔哩哔哩" in text2
            assert "凌晨" in text2


class FakeClock:
    now = 1_700_000_000.0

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
        "street": None, "poi": None, "received_at": clock.now, "age_sec": 0, "stale": False,
    }
    assert (await _status(client)).endswith("大致位置：示例市示例区（粗定位，刚刚同步）")
    fine = {**LOCATION, "precision_mode": "fine", "provider": "gps"}
    await _upload(client, fine)
    assert await _status(client, "phone_location") == {
        **fine, "ok": True, "received_at": clock.now, "age_sec": 0, "stale": False,
    }
    assert (await _status(client)).endswith("位置：示例市示例区 · 示例路88号（精确定位，刚刚同步）")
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
    clock.now += 21 * 3600
    assert await _status(client, "phone_location") == missing
    assert "位置" not in await _status(client)
    assert (await _status(client, "phone_location", max_age_hours=24.5))["ok"] is True


async def test_diag_redacts_location_coordinates_and_street(phone):
    client, _ = phone
    await _upload(client, {**LOCATION, "precision_mode": "fine"})
    diag = await client.get("/api/v1/kin/diag", headers={"Authorization": f"Bearer {KIN_TOKEN}"})
    assert "loc=fine" in diag.text
    for field in ("lat", "lon", "city", "district", "street", "poi"):
        assert str(LOCATION[field]) not in diag.text
