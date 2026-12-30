from __future__ import annotations

import asyncio
from pathlib import Path
from secrets import token_hex
import pytest
from httpx import ASGITransport, AsyncClient

from app.config import Settings
from app.main import create_app
from app.storage import _clamp_viotec_strength


PHONE_TOKEN = token_hex(16)
KIN_TOKEN = token_hex(16)


PHONE = {"Authorization": f"Bearer {PHONE_TOKEN}"}
TOY = "/api/v1/toy"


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


def _assert_command(snap, clock):
    assert snap["server_now"] == round(clock.now, 3)
    assert snap["state"]["updated_by"] == "kin"
    assert snap["state"]["expires_at"] == round(clock.now + 10, 3)


def _assert_zero(state):
    assert state["suck"] == state["vibe"] == state["ems"] == 0
    assert state["patterns"] == {"suck": None, "vibe": None, "ems": None}
    assert state["viotec"]["kind"] == "stop"


async def _rejected(client, hub, name, args):
    before = await hub.status()
    result = await _kin_tool(client, name, args)
    assert result["isError"] is True, (name, args)
    after = await hub.status()
    assert after["rev"] == before["rev"]
    assert after["state"]["expires_at"] == before["state"]["expires_at"]
    assert after["state"] == before["state"]
    return result["content"][0]["text"]


async def _reject_offline_commands(client, hub, reason, vibe):
    for name, args in (
        ("toy_set", {"vibe": vibe}),
        ("toy_pattern", {"channel": "vibe", "type": "wave"}),
        ("viotec_set", {"mode": 1, "gear": 2}),
    ):
        assert reason in await _rejected(client, hub, name, args)


async def _waiting_poll(client, hub, rev, **params):
    task = asyncio.create_task(client.get(
        TOY + "/poll", headers=PHONE, params={"wait": 10, "since": rev, "ble": 1, **params},
    ))
    async with asyncio.timeout(1.5):
        while not (await hub.status())["active_polls"]:
            assert not task.done()
            await asyncio.sleep(0.005)
    await asyncio.sleep(0.05)
    assert not task.done()
    return task


async def test_offline_rejects_and_never_queues_stale_commands(tmp_path: Path):
    clock = FakeClock()
    app = _make_app(tmp_path, clock)
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
            # Completely offline -> toy_set MUST fail and keep intensities at 0
            hub = app.state.hub
            await _reject_offline_commands(client, hub, "未开启陪伴连接", 60)
            snap = await app.state.hub.status()
            assert snap["state"]["vibe"] == 0

            # Start session without BLE connected -> still rejected
            await client.post(
                "/api/v1/toy/session/start",
                headers={"Authorization": f"Bearer {PHONE_TOKEN}"},
                json={"ble_connected": False, "caps": {"suck": 100, "vibe": 100, "ems": 40}},
            )
            await _reject_offline_commands(client, hub, "蓝牙尚未连上", 60)

            # Connect BLE -> succeeds, caps clamp ems=80 to 40, sets 10s TTL
            await client.post(
                "/api/v1/toy/state",
                headers={"Authorization": f"Bearer {PHONE_TOKEN}"},
                json={"ble_connected": True, "ble_name": "SOSEXY Pro"},
            )
            connected = (await client.get(TOY + "/poll", headers=PHONE)).json()
            assert connected["toy_ready"] is True
            _assert_zero(connected["state"])
            assert connected["state"]["expires_at"] is None
            res3 = await _kin_tool(client, "toy_set", {"vibe": 55, "ems": 80})
            assert res3["isError"] is False
            assert "钳位到 40" in res3["content"][0]["text"]
            snap3 = await app.state.hub.status()
            assert snap3["state"]["vibe"] == 55
            assert snap3["state"]["ems"] == 40
            _assert_command(snap3, clock)

            # Heartbeat timeout (>25s) -> rejected again
            clock.advance(26.0)
            await _reject_offline_commands(client, hub, "离线", 20)
            resumed = (await client.get(TOY + "/poll?ble=1", headers=PHONE)).json()
            assert resumed["toy_ready"] is True and resumed["rev"] == snap3["rev"]
            assert resumed["state"] == snap3["state"]
            assert resumed["state"]["expires_at"] < resumed["server_now"]

            restarted = await client.post(TOY + "/session/start", headers=PHONE, json={"ble_connected": True})
            fresh = (await client.get(TOY + "/poll", headers=PHONE)).json()
            assert fresh["toy_ready"] is True and fresh["rev"] == restarted.json()["rev"]
            _assert_zero(fresh["state"])
            assert fresh["state"]["expires_at"] is None
            clock.advance(26)
            await _reject_offline_commands(client, hub, "离线", 20)
            clean = (await client.get(TOY + "/poll?ble=1", headers=PHONE)).json()
            assert clean["toy_ready"] is True and clean["rev"] == fresh["rev"]
            assert clean["state"] == fresh["state"]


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
            poll_task = await _waiting_poll(client, app.state.hub, rev0, live_hr=94)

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
            _assert_command(body, clock)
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

            manual = await client.post(TOY + "/state", headers=PHONE,
                                       json={"vibe": 42, "reason": "manual_override"})
            state = manual.json()["state"]
            assert state["vibe"] == 42 and state["patterns"]["vibe"] is None
            assert state["updated_by"] == "phone"

            # Emergency stop zeros everything cleanly
            stop_res = await _kin_tool(client, "toy_stop")
            assert stop_res["isError"] is False
            final = await app.state.hub.status()
            assert final["state"]["suck"] == 0
            assert final["state"]["vibe"] == 0
            assert final["state"]["patterns"] == {"suck": None, "vibe": None, "ems": None}

            clock.advance(30)
            assert (await app.state.hub.status())["live_hr"] == {"bpm": 94, "age_sec": 30}
            clock.advance(0.1)
            assert (await app.state.hub.status())["live_hr"] is None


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
            poll_task = await _waiting_poll(client, app.state.hub, rev0, toy_type="viotec_v217")

            res_mode = await _kin_tool(client, "viotec_set", {"mode": 1, "gear": 5})
            assert res_mode["isError"] is False
            assert "钳位到 3 档" in res_mode["content"][0]["text"]
            assert "模式 1 · 档位 3/5" in res_mode["content"][0]["text"]

            poll_body = (await asyncio.wait_for(poll_task, timeout=1.5)).json()
            assert poll_body["rev"] == rev0 + 1
            _assert_command(poll_body, clock)
            assert poll_body["state"]["viotec"]["kind"] == "mode"
            assert poll_body["state"]["viotec"]["mode"] == 1
            assert poll_body["state"]["viotec"]["gear"] == 3

            clock.advance(1)
            # Strength mode clamps 200 -> 153 (60% of 255)
            res_str = await _kin_tool(client, "viotec_set", {"strength": 200})
            assert res_str["isError"] is False
            assert "钳位到 153/255" in res_str["content"][0]["text"]
            snap = await app.state.hub.status()
            assert snap["state"]["viotec"]["kind"] == "strength"
            assert snap["state"]["viotec"]["strength"] == 153
            _assert_command(snap, clock)

            # Mixing mode and strength is rejected
            bad = await _kin_tool(client, "viotec_set", {"mode": 2, "strength": 80})
            assert bad["isError"] is True
            unchanged = await app.state.hub.status()
            assert unchanged["rev"] == snap["rev"] and unchanged["state"] == snap["state"]

            for tool, args in (("viotec_set", {"strength": 0}), ("viotec_set", {"mode": 0, "mode1": 0}),
                               ("toy_set", {"vibe": 0})):
                if "strength" not in args:
                    active = await _kin_tool(client, "viotec_set", {"mode": 2, "mode1": 1, "gear": 2})
                    assert active["isError"] is False
                    assert (await app.state.hub.status())["state"]["viotec"]["kind"] == "mode"
                assert (await _kin_tool(client, tool, args))["isError"] is False
                stopped = (await app.state.hub.status())["state"]
                assert stopped["viotec"]["kind"] == "stop" and stopped["vibe"] == 0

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


@pytest.fixture
async def online(tmp_path):
    clock = FakeClock()
    app = _make_app(tmp_path, clock)
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test", headers=PHONE) as client:
            start = await client.post(TOY + "/session/start", json={"ble_connected": True})
            assert start.json()["toy_ready"] is True
            yield client, app.state.hub, clock


async def test_lower_caps_wakes_poll_and_clamps_active_outputs(online):
    client, hub, clock = online
    assert (await _kin_tool(client, "toy_set", {"suck": 60, "vibe": 55}))["isError"] is False
    _assert_command(await hub.status(), clock)
    for channel, high, low in (("ems", 35, 15), ("vibe", 70, 30)):
        clock.advance(1)
        args = {"channel": channel, "type": "wave", "high": high, "low": low}
        assert (await _kin_tool(client, "toy_pattern", args))["isError"] is False
        snap = await hub.status()
        _assert_command(snap, clock)
        pattern = snap["state"]["patterns"][channel]
        assert (pattern["high"], pattern["low"]) == (high, low)
    assert (snap["state"]["suck"], snap["state"]["vibe"]) == (60, 55)
    poll = await _waiting_poll(client, hub, snap["rev"])
    caps = {"suck": 25, "vibe": 20, "ems": 15}
    delta = await client.post(TOY + "/state", json={"caps": caps})
    body = (await asyncio.wait_for(poll, 1.5)).json()
    assert body["rev"] == delta.json()["rev"] == snap["rev"] + 1
    assert body["caps"] == caps
    state = body["state"]
    assert state == delta.json()["state"] and state["updated_by"] == "phone"
    assert state["suck"] == 25 and state["vibe"] == 20
    for channel in ("vibe", "ems"):
        pattern = state["patterns"][channel]
        assert pattern["high"] == pattern["low"] == caps[channel]

    partial = await client.post(TOY + "/state", json={"caps": {"vibe": 10}})
    assert partial.json()["caps"] == {**caps, "vibe": 10}
    assert partial.json()["state"]["patterns"]["vibe"]["high"] == 10
    zero = await client.post(TOY + "/state", json={"caps": {"suck": 0, "vibe": 0, "ems": 0}})
    _assert_zero(zero.json()["state"])
    combined = await client.post(TOY + "/state", json={
        "caps": {"suck": 0, "vibe": 0, "ems": 0}, "patterns": state["patterns"],
    })
    _assert_zero(combined.json()["state"])
    assert (await _kin_tool(client, "toy_pattern", {"channel": "vibe", "type": "wave"}))["isError"] is False
    _assert_zero((await hub.status())["state"])
    assert (await _kin_tool(client, "toy_set", {"suck": 80, "vibe": 80, "ems": 80}))["isError"] is False
    _assert_zero((await hub.status())["state"])


async def test_nondefault_caps_and_invalid_patterns(online):
    client, hub, _ = online
    caps = {"suck": 70, "vibe": 65, "ems": 25}
    assert (await client.post(TOY + "/state", json={"caps": caps})).status_code == 200
    assert (await _kin_tool(client, "toy_set", dict.fromkeys(caps, 90)))["isError"] is False
    state = (await hub.status())["state"]
    assert {ch: state[ch] for ch in caps} == caps

    wave = {"type": "wave", "channel": "vibe", "high": 90, "low": 75}
    assert (await _kin_tool(client, "toy_pattern", wave))["isError"] is False
    pattern = (await hub.status())["state"]["patterns"]["vibe"]
    assert pattern["high"] == pattern["low"] == 65
    for invalid in ({"low": 95}, {"duration_sec": 1}, {"period_ms": 100}, {"channel": "invalid"},
                    {"channel": "invalid", "type": "off"}, {"channel": []}, {"channel": {}, "type": "off"}):
        await _rejected(client, hub, "toy_pattern", {**wave, **invalid})


@pytest.mark.parametrize("phone_stop", [False, True])
async def test_stop_wakes_waiting_poll_and_clears_all_channels(online, phone_stop):
    client, hub, _ = online
    levels = {"suck": 30, "vibe": 45, "ems": 20}
    assert (await _kin_tool(client, "toy_set", levels))["isError"] is False
    for channel in levels:
        args = {"channel": channel, "type": "wave", "high": 30}
        assert (await _kin_tool(client, "toy_pattern", args))["isError"] is False
    active = await hub.status()
    for channel, level in levels.items():
        assert active["state"][channel] == level
        assert active["state"]["patterns"][channel]["type"] == "wave"
    poll = await _waiting_poll(client, hub, active["rev"])
    if phone_stop:
        assert (await client.post(TOY + "/session/stop")).status_code == 200
    else:
        assert (await _kin_tool(client, "toy_stop"))["isError"] is False
    body = (await asyncio.wait_for(poll, 1.5)).json()
    assert body["rev"] == active["rev"] + 1
    _assert_zero(body["state"])
    assert body["session_active"] is (not phone_stop)
    if phone_stop:
        assert body["state"]["expires_at"] is None
        await _rejected(client, hub, "toy_set", {"vibe": 20})


async def test_viotec_mid_session_caps(online):
    client, hub, clock = online

    async def set_cap(cap):
        response = await client.post(TOY + "/state", json={"caps": {"vibe": cap}})
        assert response.status_code == 200
        return response.json()["state"]

    start = await client.post(TOY + "/session/start", json={
        "toy_type": "viotec_v217", "ble_connected": True, "caps": {"vibe": 60},
    })
    assert start.json()["toy_ready"] is True
    assert (await _kin_tool(client, "viotec_set", {"mode": 1, "gear": 3}))["isError"] is False
    snap = await hub.status()
    _assert_command(snap, clock)
    assert snap["state"]["viotec"]["gear"] == 3 and snap["state"]["vibe"] == 60
    poll = await _waiting_poll(client, hub, snap["rev"], toy_type="viotec_v217")
    mode = await set_cap(20)
    woke = (await asyncio.wait_for(poll, 1.5)).json()
    assert woke["state"] == mode and woke["rev"] == snap["rev"] + 1
    assert mode["viotec"]["kind"] == "mode" and mode["viotec"]["gear"] == 1
    assert mode["vibe"] == 20
    _assert_zero(await set_cap(0))

    await set_cap(60)
    assert (await _kin_tool(client, "viotec_set", {"strength": 153}))["isError"] is False
    snap = await hub.status()
    _assert_command(snap, clock)
    assert snap["state"]["viotec"]["strength"] == 153
    poll = await _waiting_poll(client, hub, snap["rev"], toy_type="viotec_v217")
    strength = await set_cap(30)
    woke = (await asyncio.wait_for(poll, 1.5)).json()
    assert woke["state"] == strength and woke["rev"] == snap["rev"] + 1
    assert strength["viotec"]["kind"] == "strength" and strength["viotec"]["strength"] == 76
    assert strength["vibe"] == 30
    _assert_zero(await set_cap(0))
    await set_cap(25)
    assert (await _kin_tool(client, "viotec_set", {"mode": 1, "gear": 5}))["isError"] is False
    assert (await hub.status())["state"]["vibe"] == 25


def test_viotec_strength_floor_for_every_cap():
    for cap in range(101):
        strength = _clamp_viotec_strength(255, cap)
        assert strength * 100 <= cap * 255 < (strength + 1) * 100, cap


async def test_invalid_online_control_numbers_do_not_mutate_state(online):
    client, hub, _ = online
    start = await client.post(TOY + "/session/start", json={"toy_type": "viotec_v217", "ble_connected": True})
    assert start.json()["toy_ready"] is True
    assert (await _kin_tool(client, "viotec_set", {"mode": 1, "gear": 2}))["isError"] is False
    for bad in (True, 1.5, "2", [], {}):
        await _rejected(client, hub, "toy_set", {"suck": 50, "vibe": bad})
        await _rejected(client, hub, "toy_pattern", {"channel": "vibe", "type": "wave", "high": bad})
        await _rejected(client, hub, "viotec_set", {"strength": bad})
    for key in ("mode", "mode1", "gear", "duration_ms"):
        await _rejected(client, hub, "viotec_set", {"mode": 2, key: "1000" if key == "duration_ms" else True})
    for key, value in (("low", True), ("period_ms", "500"), ("duration_sec", 5.0)):
        await _rejected(client, hub, "toy_pattern", {"channel": "vibe", "type": "wave", key: value})
    for tool, args in (
        ("toy_set", {"suck": 12, "vibe": 101}),
        ("toy_set", {"ems": -1}),
        ("viotec_set", {"strength": 256}),
        ("viotec_set", {"mode": 0, "duration_ms": 99}),
        ("toy_pattern", {"type": [], "channel": "vibe"}),
        ("toy_pattern", {"type": "off", "period_ms": 499}),
        ("toy_pattern", {"type": "off", "high": 10, "low": 11}),
    ):
        await _rejected(client, hub, tool, args)
