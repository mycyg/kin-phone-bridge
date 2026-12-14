from __future__ import annotations

import asyncio
from pathlib import Path
from httpx import ASGITransport, AsyncClient

from app.config import Settings
from app.main import create_app


PHONE_TOKEN = "test-phone-secret-token"
KIN_TOKEN = "test-kin-secret-token"


class FakeClock:
    def __init__(self, start: float = 1_700_000_000.0) -> None:
        self.now = start

    def __call__(self) -> float:
        return self.now

    def advance(self, seconds: float) -> None:
        self.now += seconds


def _make_app(tmp_path: Path, clock: FakeClock):
    return create_app(
        settings=Settings(
            phone_token=PHONE_TOKEN,
            kin_token=KIN_TOKEN,
            db_path=tmp_path / "bridge.db",
            toy_online_ttl_sec=25.0,
            toy_cmd_ttl_sec=10.0,
            toy_poll_max_wait_sec=20.0,
            live_hr_ttl_sec=30.0,
        ),
        clock=clock,
    )


async def _kin_tool(client: AsyncClient, name: str, arguments: dict | None = None):
    resp = await client.post(
        "/mcp/control",
        headers={"Authorization": f"Bearer {KIN_TOKEN}"},
        json={
            "jsonrpc": "2.0",
            "id": 1,
            "method": "tools/call",
            "params": {"name": name, "arguments": arguments or {}},
        },
    )
    assert resp.status_code == 200
    return resp.json()["result"]


async def test_offline_rejects_and_never_queues_stale_commands(tmp_path: Path):
    clock = FakeClock()
    app = _make_app(tmp_path, clock)
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
            # Completely offline -> toy_set MUST fail and keep intensities at 0
            res = await _kin_tool(client, "toy_set", {"vibe": 60})
            assert res["isError"] is True
            assert "未开启陪伴连接" in res["content"][0]["text"]
            snap = await app.state.hub.status()
            assert snap["state"]["vibe"] == 0

            # Start session without BLE connected -> still rejected
            await client.post(
                "/api/v1/toy/session/start",
                headers={"Authorization": f"Bearer {PHONE_TOKEN}"},
                json={"ble_connected": False, "caps": {"suck": 100, "vibe": 100, "ems": 40}},
            )
            res2 = await _kin_tool(client, "toy_set", {"vibe": 60})
            assert res2["isError"] is True
            assert "蓝牙尚未连上" in res2["content"][0]["text"]

            # Connect BLE -> succeeds, caps clamp ems=80 to 40, sets 10s TTL
            await client.post(
                "/api/v1/toy/state",
                headers={"Authorization": f"Bearer {PHONE_TOKEN}"},
                json={"ble_connected": True, "ble_name": "SOSEXY Pro"},
            )
            res3 = await _kin_tool(client, "toy_set", {"vibe": 55, "ems": 80})
            assert res3["isError"] is False
            assert "钳位到 40" in res3["content"][0]["text"]
            snap3 = await app.state.hub.status()
            assert snap3["state"]["vibe"] == 55
            assert snap3["state"]["ems"] == 40
            assert snap3["state"]["expires_at"] == round(clock.now + 10.0, 3)

            # Heartbeat timeout (>25s) -> rejected again
            clock.advance(26.0)
            res4 = await _kin_tool(client, "toy_set", {"vibe": 20})
            assert res4["isError"] is True
            assert "离线" in res4["content"][0]["text"]


async def test_long_poll_wakes_immediately_and_live_hr_and_human_wins(tmp_path: Path):
    clock = FakeClock()
    app = _make_app(tmp_path, clock)
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
            start = await client.post(
                "/api/v1/toy/session/start",
                headers={"Authorization": f"Bearer {PHONE_TOKEN}"},
                json={"ble_connected": True, "ble_name": "SOSEXY", "caps": {"suck": 90, "vibe": 100, "ems": 35}},
            )
            rev0 = start.json()["rev"]

            # Launch a long-poll waiting up to 10s with Watch S5 live HR=94
            poll_task = asyncio.create_task(
                client.get(
                    f"/api/v1/toy/poll?wait=10&since={rev0}&ble=1&live_hr=94",
                    headers={"Authorization": f"Bearer {PHONE_TOKEN}"},
                )
            )
            await asyncio.sleep(0.05)

            # Kin triggers a waveform -> long-poll wakes immediately
            pat_res = await _kin_tool(
                client,
                "toy_pattern",
                {"channel": "vibe", "type": "wave", "high": 70, "low": 20, "period_ms": 3000, "duration_sec": 45},
            )
            assert pat_res["isError"] is False
            assert "94 bpm" in pat_res["content"][0]["text"]

            poll_resp = await asyncio.wait_for(poll_task, timeout=1.5)
            body = poll_resp.json()
            assert body["rev"] == rev0 + 1
            assert body["state"]["patterns"]["vibe"]["type"] == "wave"
            assert body["state"]["patterns"]["vibe"]["duration_sec"] == 45

            # Human manually adjusts suck only -> vibe pattern stays untouched!
            delta = await client.post(
                "/api/v1/toy/state",
                headers={"Authorization": f"Bearer {PHONE_TOKEN}"},
                json={"suck": 30, "reason": "manual_slider"},
            )
            st = delta.json()["state"]
            assert st["suck"] == 30
            assert st["patterns"]["vibe"]["type"] == "wave"
            assert st["updated_by"] == "phone"

            # Emergency stop zeros everything cleanly
            stop_res = await _kin_tool(client, "toy_stop")
            assert stop_res["isError"] is False
            final = await app.state.hub.status()
            assert final["state"]["suck"] == 0
            assert final["state"]["vibe"] == 0
            assert final["state"]["patterns"] == {"suck": None, "vibe": None, "ems": None}


async def test_viotec_v217_broadcast_control_caps_and_stop(tmp_path: Path):
    clock = FakeClock()
    app = _make_app(tmp_path, clock)
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
            # When phone is on sosexy, viotec_set must be rejected cleanly
            await client.post(
                "/api/v1/toy/session/start",
                headers={"Authorization": f"Bearer {PHONE_TOKEN}"},
                json={"toy_type": "sosexy", "ble_connected": True, "ble_name": "SOSEXY"},
            )
            wrong = await _kin_tool(client, "viotec_set", {"mode": 1, "gear": 1})
            assert wrong["isError"] is True
            assert "切换到 VIOTEC V217" in wrong["content"][0]["text"]

            # Switch to VIOTEC V217 with 60% safety ceiling (max gear = 3, max strength = 153)
            start = await client.post(
                "/api/v1/toy/session/start",
                headers={"Authorization": f"Bearer {PHONE_TOKEN}"},
                json={
                    "toy_type": "viotec_v217",
                    "ble_connected": True,
                    "ble_name": "VIOTEC V217 (广播)",
                    "caps": {"suck": 100, "vibe": 60, "ems": 40},
                },
            )
            rev0 = start.json()["rev"]
            assert start.json()["toy_type"] == "viotec_v217"

            status_res = await _kin_tool(client, "toy_status")
            assert status_res["isError"] is False
            assert "VIOTEC V217" in status_res["content"][0]["text"]

            # Long-poll wakes immediately on viotec_set(mode=1, gear=5) -> clamped to gear=3
            poll_task = asyncio.create_task(
                client.get(
                    f"/api/v1/toy/poll?wait=10&since={rev0}&toy_type=viotec_v217&ble=1",
                    headers={"Authorization": f"Bearer {PHONE_TOKEN}"},
                )
            )
            await asyncio.sleep(0.05)

            res_mode = await _kin_tool(client, "viotec_set", {"mode": 1, "gear": 5})
            assert res_mode["isError"] is False
            assert "钳位到 3 档" in res_mode["content"][0]["text"]
            assert "模式 1 · 档位 3/5" in res_mode["content"][0]["text"]

            poll_body = (await asyncio.wait_for(poll_task, timeout=1.5)).json()
            assert poll_body["rev"] == rev0 + 1
            assert poll_body["state"]["viotec"]["kind"] == "mode"
            assert poll_body["state"]["viotec"]["mode"] == 1
            assert poll_body["state"]["viotec"]["gear"] == 3

            # Strength mode clamps 200 -> 153 (60% of 255)
            res_str = await _kin_tool(client, "viotec_set", {"strength": 200})
            assert res_str["isError"] is False
            assert "钳位到 153/255" in res_str["content"][0]["text"]
            snap = await app.state.hub.status()
            assert snap["state"]["viotec"]["kind"] == "strength"
            assert snap["state"]["viotec"]["strength"] == 153

            # Mixing mode and strength is rejected
            bad = await _kin_tool(client, "viotec_set", {"mode": 2, "strength": 80})
            assert bad["isError"] is True

            # Generic toy_set(vibe=40) also works seamlessly on VIOTEC V217
            res_generic = await _kin_tool(client, "toy_set", {"vibe": 40})
            assert res_generic["isError"] is False
            snap_g = await app.state.hub.status()
            assert snap_g["state"]["viotec"]["kind"] == "mode"
            assert snap_g["state"]["viotec"]["gear"] == 2

            # toy_stop resets viotec cleanly to stop
            res_stop = await _kin_tool(client, "toy_stop")
            assert res_stop["isError"] is False
            snap_stop = await app.state.hub.status()
            assert snap_stop["state"]["viotec"]["kind"] == "stop"
            assert snap_stop["state"]["vibe"] == 0
