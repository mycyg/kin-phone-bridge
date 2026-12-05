from __future__ import annotations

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
