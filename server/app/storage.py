from __future__ import annotations

from datetime import datetime, timezone
from pathlib import Path
import asyncio
import json
import time
import uuid
from collections import deque
from typing import Any, Callable

import aiosqlite

from .models import (
    CHANNELS,
    ChannelName,
    HealthSnapshotIn,
    PatternSpec,
    PhoneTelemetryIn,
    ToyChannelCaps,
    ToyManualStateIn,
    ToySessionStartIn,
    ToyType,
    ViotecState,
)


def _viotec_stopped() -> dict[str, Any]:
    return {
        "kind": "stop",
        "mode": 0,
        "mode1": 0,
        "gear": 1,
        "strength": 0,
        "duration_ms": None,
    }


def _intensity_to_gear(intensity: int) -> int:
    clamped = max(0, min(100, int(intensity)))
    if clamped == 0:
        return 0
    return min(5, ((clamped - 1) // 20) + 1)


def _clamp_viotec_gear(gear: int, cap_percent: int) -> int:
    max_gear = _intensity_to_gear(cap_percent)
    if max_gear == 0:
        return 0
    return max(1, min(max_gear, int(gear)))


def _clamp_viotec_strength(strength: int, cap_percent: int) -> int:
    max_strength = (max(0, min(100, int(cap_percent))) * 255) // 100
    return max(0, min(max_strength, int(strength)))


def _require_integers(**values: int | None) -> None:
    for name, value in values.items():
        if value is not None and type(value) is not int:
            raise ValueError(f"{name} 必须是整数。")


class ToyOfflineError(RuntimeError):
    """Raised when Kin attempts to drive the toy while phone/BLE is not actively online."""


def iso_age_sec(iso_ts: Any, now: float, fallback_ts: float) -> float:
    transport_age = round(max(0.0, now - fallback_ts), 1)
    if isinstance(iso_ts, str) and iso_ts.strip():
        try:
            parsed = datetime.fromisoformat(iso_ts.strip().replace("Z", "+00:00"))
            if parsed.tzinfo is None:
                parsed = parsed.replace(tzinfo=timezone.utc)
            # A fix captured before upload cannot be younger than its server receipt age (guards client clock skew).
            return round(max(transport_age, now - parsed.timestamp()), 1)
        except ValueError:
            pass
    return transport_age


class TelemetryStore:
    def __init__(self, db_path: Path, retention_days: int = 7) -> None:
        self.db_path = db_path
        self.retention_days = max(1, retention_days)
        self._conn: aiosqlite.Connection | None = None

    async def init(self) -> None:
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        self._conn = await aiosqlite.connect(str(self.db_path))
        try:
            self.db_path.chmod(0o600)
        except OSError:
            pass
        await self._conn.execute("PRAGMA journal_mode=WAL;")
        await self._conn.execute("PRAGMA synchronous=NORMAL;")
        await self._conn.execute(
            """
            CREATE TABLE IF NOT EXISTS phone_telemetry (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                received_at REAL NOT NULL,
                captured_at TEXT NOT NULL,
                payload_json TEXT NOT NULL
            )
            """
        )
        await self._conn.execute(
            "CREATE INDEX IF NOT EXISTS idx_phone_telemetry_received ON phone_telemetry(received_at DESC)"
        )
        await self._conn.execute(
            """
            CREATE TABLE IF NOT EXISTS health_snapshots (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                received_at REAL NOT NULL,
                captured_at TEXT NOT NULL,
                source TEXT NOT NULL,
                payload_json TEXT NOT NULL
            )
            """
        )
        await self._conn.execute(
            "CREATE INDEX IF NOT EXISTS idx_health_snapshots_received ON health_snapshots(received_at DESC)"
        )
        await self._conn.commit()

    async def close(self) -> None:
        if self._conn is not None:
            await self._conn.close()
            self._conn = None

    def _require_conn(self) -> aiosqlite.Connection:
        if self._conn is None:
            raise RuntimeError("TelemetryStore not initialized")
        return self._conn

    async def save_phone_telemetry(
        self, data: PhoneTelemetryIn, now: float | None = None
    ) -> dict[str, Any]:
        conn = self._require_conn()
        ts = time.time() if now is None else now
        raw = data.model_dump_json()
        await conn.execute(
            "INSERT INTO phone_telemetry (received_at, captured_at, payload_json) VALUES (?, ?, ?)",
            (ts, data.captured_at, raw),
        )
        cutoff = ts - self.retention_days * 86400.0
        await conn.execute("DELETE FROM phone_telemetry WHERE received_at < ?", (cutoff,))
        await conn.commit()
        return {"ok": True, "received_at": round(ts, 3)}

    async def get_latest_phone_telemetry(self) -> dict[str, Any] | None:
        conn = self._require_conn()
        async with conn.execute(
            "SELECT received_at, captured_at, payload_json FROM phone_telemetry ORDER BY id DESC LIMIT 1"
        ) as cur:
            row = await cur.fetchone()
        if not row:
            return None
        return {
            "received_at": row[0],
            "captured_at": row[1],
            "data": json.loads(row[2]),
        }

    async def get_latest_location(
        self, *, max_age_hours: float = 24.0, now: float | None = None
    ) -> dict[str, Any] | None:
        now = time.time() if now is None else now
        # A revocation supersedes earlier fixes. A temporarily unavailable fix does not.
        async with self._require_conn().execute(
            """SELECT received_at, captured_at, payload_json FROM phone_telemetry
               WHERE received_at >= ? AND (json_extract(payload_json, '$.location') IS NOT NULL
                   OR json_extract(payload_json, '$.location_status') IN ('off', 'permission_denied'))
               ORDER BY id DESC LIMIT 1""",
            (now - max_age_hours * 3600,),
        ) as cur:
            row = await cur.fetchone()
        if not row:
            return None
        payload = json.loads(row[2])
        loc = payload.get("location")
        if payload.get("location_status") in ("off", "permission_denied") or not isinstance(loc, dict):
            return None
        fix_age = iso_age_sec(loc.get("updated_at"), now, row[0])
        if fix_age > max_age_hours * 3600:
            return None
        return {"received_at": row[0], "captured_at": row[1], "location": loc, "fix_age_sec": fix_age}

    async def revoke_sharing(self, *, location: bool, health: bool, now: float) -> None:
        conn = self._require_conn()
        if location:
            # Keep the device snapshot and its original timestamp.
            await conn.execute("""
                UPDATE phone_telemetry SET payload_json = json_set(
                    json_remove(payload_json, '$.location', '$.context_tag'), '$.location_status', 'off')
                WHERE id = (SELECT MAX(id) FROM phone_telemetry)
            """)
        if health:
            # A subsequent real sample supersedes this marker even within the same second.
            await conn.execute(
                "INSERT INTO health_snapshots (received_at, captured_at, source, payload_json) VALUES (?, ?, ?, ?)",
                (now, datetime.fromtimestamp(now, timezone.utc).isoformat(), "phone", '{"revoked":true}'),
            )
        await conn.commit()

    async def health_revoked(self) -> bool:
        async with self._require_conn().execute(
            "SELECT json_extract(payload_json, '$.revoked') FROM health_snapshots ORDER BY id DESC LIMIT 1"
        ) as cur:
            row = await cur.fetchone()
        return bool(row and row[0])

    async def save_health_snapshot(
        self, data: HealthSnapshotIn, now: float | None = None
    ) -> dict[str, Any]:
        conn = self._require_conn()
        ts = time.time() if now is None else now
        await conn.execute(
            "INSERT INTO health_snapshots (received_at, captured_at, source, payload_json) VALUES (?, ?, ?, ?)",
            (ts, data.model_dump(mode="json")["captured_at"], data.source, data.payload.model_dump_json(exclude_none=True)),
        )
        cutoff = ts - self.retention_days * 2 * 86400.0
        await conn.execute("DELETE FROM health_snapshots WHERE received_at < ?", (cutoff,))
        await conn.commit()
        return {"ok": True, "received_at": round(ts, 3)}

    async def get_latest_health_snapshot(self) -> dict[str, Any] | None:
        conn = self._require_conn()
        async with conn.execute(
            "SELECT received_at, captured_at, source, payload_json FROM health_snapshots ORDER BY id DESC LIMIT 1"
        ) as cur:
            row = await cur.fetchone()
        if not row:
            return None
        payload = json.loads(row[3])
        if payload.get("revoked"):
            return None
        return {
            "received_at": row[0],
            "captured_at": row[1],
            "source": row[2],
            "payload": payload,
        }


class ToySessionHub:
    """In-memory state machine & long-poll coordinator for on-demand BLE toy control."""

    def __init__(
        self,
        online_ttl_sec: float = 25.0,
        cmd_ttl_sec: float = 10.0,
        poll_max_wait_sec: float = 25.0,
        live_hr_ttl_sec: float = 30.0,
        diag_max_events: int = 200,
        clock: Callable[[], float] = time.time,
    ) -> None:
        self.online_ttl_sec = online_ttl_sec
        self.cmd_ttl_sec = cmd_ttl_sec
        self.poll_max_wait_sec = poll_max_wait_sec
        self.live_hr_ttl_sec = live_hr_ttl_sec
        self._clock = clock
        self._cond = asyncio.Condition()
        self._diag: deque[dict[str, Any]] = deque(maxlen=diag_max_events)

        self.session_active: bool = False
        self.session_id: str | None = None
        self.toy_type: ToyType = "sosexy"
        self.last_poll_at: float | None = None
        self.ble_connected: bool = False
        self.ble_name: str | None = None
        self.live_hr_bpm: int | None = None
        self.live_hr_at: float | None = None
        self.caps: dict[str, int] = {"suck": 100, "vibe": 100, "ems": 40}
        self.active_polls: int = 0

        self.rev: int = 0
        self.intensities: dict[str, int] = {"suck": 0, "vibe": 0, "ems": 0}
        self.patterns: dict[str, dict[str, Any] | None] = {
            "suck": None,
            "vibe": None,
            "ems": None,
        }
        self.viotec: dict[str, Any] = _viotec_stopped()
        self.updated_at: float = 0.0
        self.updated_by: str = "system"
        self.expires_at: float | None = None

    def _now(self) -> float:
        return self._clock()

    def add_diag(self, event: str, detail: str = "", ts: float | None = None) -> None:
        self._diag.append(
            {
                "t": round(self._now() if ts is None else ts, 3),
                "event": event[:64],
                "detail": detail[:240],
            }
        )

    def list_diag(self, limit: int = 60) -> list[dict[str, Any]]:
        items = list(self._diag)
        return items[-max(1, min(limit, len(items) or 1)) :] if items else []

    def _is_phone_online(self, now: float) -> bool:
        if not self.session_active or self.last_poll_at is None:
            return False
        age = now - self.last_poll_at
        if self.active_polls > 0:
            return age <= max(self.online_ttl_sec, self.poll_max_wait_sec + 5.0)
        return age <= self.online_ttl_sec

    def _live_hr_snapshot(self, now: float) -> dict[str, Any] | None:
        if self.live_hr_bpm is None or self.live_hr_at is None:
            return None
        age = now - self.live_hr_at
        if age > self.live_hr_ttl_sec:
            return None
        return {"bpm": self.live_hr_bpm, "age_sec": round(max(0.0, age), 1)}

    def _zero_state_locked(self, now: float, actor: str, bump: bool = True) -> None:
        for ch in CHANNELS:
            self.intensities[ch] = 0
            self.patterns[ch] = None
        self.viotec = _viotec_stopped()
        self.updated_at = now
        self.updated_by = actor
        self.expires_at = None
        if bump:
            self.rev += 1

    def _snapshot_locked(self, now: float) -> dict[str, Any]:
        phone_online = self._is_phone_online(now)
        toy_ready = phone_online and self.ble_connected
        poll_age = (
            round(max(0.0, now - self.last_poll_at), 1)
            if self.last_poll_at is not None
            else None
        )
        return {
            "server_now": round(now, 3),
            "session_active": self.session_active,
            "session_id": self.session_id,
            "toy_type": self.toy_type,
            "phone_online": phone_online,
            "ble_connected": self.ble_connected if phone_online else False,
            "ble_name": self.ble_name,
            "toy_ready": toy_ready,
            "last_poll_age_sec": poll_age,
            "active_polls": self.active_polls,
            "live_hr": self._live_hr_snapshot(now),
            "caps": dict(self.caps),
            "rev": self.rev,
            "state": {
                "toy_type": self.toy_type,
                "suck": self.intensities["suck"],
                "vibe": self.intensities["vibe"],
                "ems": self.intensities["ems"],
                "patterns": {k: (dict(v) if v else None) for k, v in self.patterns.items()},
                "viotec": dict(self.viotec),
                "updated_at": round(self.updated_at, 3),
                "updated_by": self.updated_by,
                "expires_at": round(self.expires_at, 3) if self.expires_at is not None else None,
            },
        }

    async def status(self) -> dict[str, Any]:
        async with self._cond:
            return self._snapshot_locked(self._now())

    async def start_session(self, req: ToySessionStartIn) -> dict[str, Any]:
        async with self._cond:
            now = self._now()
            self.session_active = True
            self.session_id = uuid.uuid4().hex[:12]
            self.toy_type = req.toy_type
            self.last_poll_at = now
            self.ble_connected = req.ble_connected
            self.ble_name = req.ble_name
            self.caps = req.caps.model_dump()
            self._zero_state_locked(now, actor="system", bump=True)
            self.add_diag(
                "session_start",
                f"toy={self.toy_type} ble={req.ble_connected} name={req.ble_name or '-'} caps={self.caps}",
                now,
            )
            self._cond.notify_all()
            return self._snapshot_locked(now)

    def clear_live_hr(self) -> None:
        self.live_hr_bpm = None
        self.live_hr_at = None

    async def stop_session(self, reason: str = "user_stop") -> dict[str, Any]:
        async with self._cond:
            now = self._now()
            self.session_active = False
            self.ble_connected = False
            self.clear_live_hr()
            self._zero_state_locked(now, actor="phone", bump=True)
            self.add_diag("session_stop", reason, now)
            self._cond.notify_all()
            return self._snapshot_locked(now)

    async def poll(
        self,
        since_rev: int | None = None,
        wait_sec: float = 0.0,
        toy_type: ToyType | None = None,
        ble_connected: bool | None = None,
        ble_name: str | None = None,
        live_hr_bpm: int | None = None,
    ) -> dict[str, Any]:
        wait = max(0.0, min(self.poll_max_wait_sec, float(wait_sec)))
        async with self._cond:
            now = self._now()
            if toy_type is not None:
                self.toy_type = toy_type
            if ble_connected is not None:
                if ble_connected != self.ble_connected:
                    self.add_diag("ble_state", f"connected={ble_connected}", now)
                self.ble_connected = ble_connected
            if ble_name is not None:
                self.ble_name = ble_name
            if live_hr_bpm is not None and 25 <= live_hr_bpm <= 240:
                self.live_hr_bpm = live_hr_bpm
                self.live_hr_at = now
            if self.session_active:
                self.last_poll_at = now

            if (
                self.session_active
                and wait > 0.0
                and since_rev is not None
                and since_rev == self.rev
            ):
                self.active_polls += 1
                deadline = now + wait
                try:
                    while self.session_active and self.rev == since_rev:
                        remain = deadline - self._now()
                        if remain <= 0:
                            break
                        try:
                            await asyncio.wait_for(self._cond.wait(), timeout=remain)
                        except asyncio.TimeoutError:
                            break
                finally:
                    self.active_polls -= 1
                    if self.session_active:
                        self.last_poll_at = self._now()
            return self._snapshot_locked(self._now())

    async def apply_phone_delta(self, delta: ToyManualStateIn) -> dict[str, Any]:
        """Apply human/phone-side delta updates without overwriting untouched channels."""
        async with self._cond:
            now = self._now()
            changed = False
            if delta.toy_type is not None:
                self.toy_type = delta.toy_type
            if delta.caps is not None:
                self.caps.update(delta.caps.model_dump(exclude_unset=True))
                for ch in CHANNELS:
                    cap = self.caps[ch]
                    self.intensities[ch] = min(self.intensities[ch], cap)
                    pattern = self.patterns[ch]
                    if cap == 0:
                        self.patterns[ch] = None
                    elif pattern is not None:
                        pattern["high"] = min(pattern["high"], cap)
                        pattern["low"] = min(pattern["low"], pattern["high"])

                cap_v = self.caps["vibe"]
                if self.viotec["kind"] == "mode":
                    gear = _clamp_viotec_gear(self.viotec["gear"], cap_v)
                    if gear == 0:
                        self.viotec = _viotec_stopped()
                        self.intensities["vibe"] = 0
                    else:
                        self.viotec["gear"] = gear
                elif self.viotec["kind"] == "strength":
                    strength = _clamp_viotec_strength(self.viotec["strength"], cap_v)
                    if strength == 0:
                        self.viotec = _viotec_stopped()
                        self.intensities["vibe"] = 0
                    else:
                        self.viotec["strength"] = strength
                changed = True
            if delta.ble_connected is not None:
                if delta.ble_connected != self.ble_connected:
                    self.add_diag("ble_state", f"connected={delta.ble_connected}", now)
                self.ble_connected = delta.ble_connected
            if delta.ble_name is not None:
                self.ble_name = delta.ble_name
            if delta.live_hr_bpm is not None:
                self.live_hr_bpm = delta.live_hr_bpm
                self.live_hr_at = now
            if self.session_active:
                self.last_poll_at = now

            for ch in CHANNELS:
                val = getattr(delta, ch)
                if val is not None:
                    clamped = max(0, min(self.caps[ch], int(val)))
                    self.intensities[ch] = clamped
                    # Manual intensity override cancels pattern on that channel unless explicitly set in same delta
                    if delta.patterns is None or ch not in delta.patterns:
                        self.patterns[ch] = None
                    changed = True

            if delta.patterns is not None:
                for ch, spec in delta.patterns.items():
                    if spec is None or self.caps[ch] == 0:
                        self.patterns[ch] = None
                    else:
                        cap = self.caps[ch]
                        high = min(spec.high, cap)
                        low = min(spec.low, high)
                        self.patterns[ch] = {
                            "type": spec.type,
                            "high": high,
                            "low": low,
                            "period_ms": spec.period_ms,
                            "duration_sec": spec.duration_sec,
                        }
                    changed = True

            if delta.viotec is not None:
                v = delta.viotec
                cap_v = self.caps["vibe"]
                if v.kind == "mode":
                    clamped_gear = _clamp_viotec_gear(v.gear, cap_v)
                    if (v.mode == 0 and v.mode1 == 0) or clamped_gear == 0:
                        self.viotec = _viotec_stopped()
                    else:
                        self.viotec = {
                            "kind": "mode",
                            "mode": v.mode,
                            "mode1": v.mode1,
                            "gear": clamped_gear,
                            "strength": 0,
                            "duration_ms": v.duration_ms,
                        }
                elif v.kind == "strength":
                    clamped_str = _clamp_viotec_strength(v.strength, cap_v)
                    if clamped_str == 0:
                        self.viotec = _viotec_stopped()
                    else:
                        self.viotec = {
                            "kind": "strength",
                            "mode": 0,
                            "mode1": 0,
                            "gear": 1,
                            "strength": clamped_str,
                            "duration_ms": v.duration_ms,
                        }
                else:
                    self.viotec = _viotec_stopped()
                changed = True

            if changed:
                self.updated_at = now
                self.updated_by = "phone"
                self.expires_at = None
                self.rev += 1
                self.add_diag("phone_delta", delta.reason or "manual", now)
                self._cond.notify_all()
            return self._snapshot_locked(now)

    def _require_ready_locked(self, now: float) -> None:
        if not self._is_phone_online(now):
            raise ToyOfflineError("手机目前未开启陪伴连接（或已离线），指令未下发。")
        if not self.ble_connected:
            label = "VIOTEC V217 蓝牙广播尚未就绪" if self.toy_type == "viotec_v217" else "啵啵贝 Pro 蓝牙尚未连上"
            raise ToyOfflineError(f"手机已开启陪伴模式，但{label}，指令未下发。")

    async def kin_set_intensities(
        self,
        *,
        suck: int | None = None,
        vibe: int | None = None,
        ems: int | None = None,
    ) -> tuple[dict[str, Any], list[str]]:
        async with self._cond:
            now = self._now()
            self._require_ready_locked(now)
            _require_integers(suck=suck, vibe=vibe, ems=ems)
            updates: dict[ChannelName, int] = {}
            for ch, val in (("suck", suck), ("vibe", vibe), ("ems", ems)):
                if val is not None:
                    if not 0 <= val <= 100:
                        raise ValueError(f"{ch} 必须在 0..100 之间。")
                    updates[ch] = val
            if not updates:
                raise ValueError("至少需要提供 suck / vibe / ems 中的一个强度值 (0-100)。")

            clamped_notes: list[str] = []
            for ch, requested in updates.items():
                cap = self.caps[ch]
                applied = min(requested, cap)
                if applied < requested:
                    clamped_notes.append(f"{ch} 按手机安全上限钳位到 {applied}（请求 {requested}）")
                self.intensities[ch] = applied
                self.patterns[ch] = None

            if self.toy_type == "viotec_v217" and "vibe" in updates:
                applied_vibe = self.intensities["vibe"]
                if applied_vibe == 0:
                    self.viotec = _viotec_stopped()
                else:
                    mode = self.viotec["mode"] if self.viotec["mode"] in range(1, 10) else 1
                    gear = _clamp_viotec_gear(_intensity_to_gear(applied_vibe), self.caps["vibe"])
                    self.viotec = (
                        _viotec_stopped()
                        if gear == 0
                        else {
                            "kind": "mode",
                            "mode": mode,
                            "mode1": 0,
                            "gear": gear,
                            "strength": 0,
                            "duration_ms": 2000,
                        }
                    )

            self.updated_at = now
            self.updated_by = "kin"
            self.expires_at = now + self.cmd_ttl_sec
            self.rev += 1
            self.add_diag("kin_set", str(updates), now)
            self._cond.notify_all()
            return self._snapshot_locked(now), clamped_notes

    async def kin_set_viotec(
        self,
        *,
        mode: int | None = None,
        mode1: int | None = None,
        gear: int | None = None,
        strength: int | None = None,
        duration_ms: int | None = None,
    ) -> tuple[dict[str, Any], list[str]]:
        async with self._cond:
            now = self._now()
            self._require_ready_locked(now)
            if self.toy_type != "viotec_v217":
                raise ValueError("当前手机陪伴模式选中的是啵啵贝 Pro，请先在手机 App 切换到 VIOTEC V217。")
            _require_integers(mode=mode, mode1=mode1, gear=gear, strength=strength, duration_ms=duration_ms)
            if mode is None and mode1 is None and gear is None and strength is None:
                raise ValueError("请提供 mode/gear（模式+档位）或 strength（0-255 滑屏强度）。")
            if strength is not None and (mode is not None or mode1 is not None or gear is not None):
                raise ValueError("mode/gear 与 strength 请分开下发，不要混在同一条指令里。")

            if duration_ms is not None and not 100 <= duration_ms <= 180000:
                raise ValueError("duration_ms 必须在 100..180000 之间。")
            cap_v = self.caps["vibe"]
            clamped_notes: list[str] = []

            if strength is not None:
                if not 0 <= strength <= 255:
                    raise ValueError("strength 必须在 0..255 之间。")
                applied_str = _clamp_viotec_strength(strength, cap_v)
                if applied_str < strength:
                    clamped_notes.append(f"VIOTEC 强度按手机安全上限钳位到 {applied_str}/255（请求 {strength}）")
                spec = ViotecState(
                    kind="stop" if applied_str == 0 else "strength",
                    strength=applied_str,
                    duration_ms=duration_ms,
                )
                self.viotec = _viotec_stopped() if applied_str == 0 else spec.model_dump()
                self.intensities["vibe"] = round(applied_str * 100 / 255)
            else:
                req_mode = self.viotec["mode"] if mode is None else mode
                req_mode1 = self.viotec["mode1"] if mode1 is None else mode1
                req_gear = self.viotec["gear"] if gear is None else gear
                if not (0 <= req_mode <= 9) or not (0 <= req_mode1 <= 9):
                    raise ValueError("mode / mode1 必须是 0..9 的整数（0 表示停止）。")
                if not (1 <= req_gear <= 5):
                    raise ValueError("gear 必须是 1..5 的整数。")
                applied_gear = _clamp_viotec_gear(req_gear, cap_v)
                if applied_gear < req_gear and (req_mode > 0 or req_mode1 > 0):
                    clamped_notes.append(f"VIOTEC 档位按手机安全上限钳位到 {applied_gear} 档（请求 {req_gear} 档）")
                if (req_mode == 0 and req_mode1 == 0) or applied_gear == 0:
                    self.viotec = _viotec_stopped()
                    self.intensities["vibe"] = 0
                else:
                    spec = ViotecState(
                        kind="mode",
                        mode=req_mode,
                        mode1=req_mode1,
                        gear=applied_gear,
                        strength=0,
                        duration_ms=duration_ms,
                    )
                    self.viotec = spec.model_dump()
                    self.intensities["vibe"] = min(applied_gear * 20, cap_v)

            self.patterns["vibe"] = None
            self.updated_at = now
            self.updated_by = "kin"
            self.expires_at = now + self.cmd_ttl_sec
            self.rev += 1
            self.add_diag("kin_viotec", str(self.viotec), now)
            self._cond.notify_all()
            return self._snapshot_locked(now), clamped_notes

    async def kin_set_pattern(
        self,
        *,
        channel: ChannelName | None,
        pattern_type: str,
        high: int | None = None,
        low: int | None = None,
        period_ms: int | None = None,
        duration_sec: int | None = None,
    ) -> tuple[dict[str, Any], list[str]]:
        async with self._cond:
            now = self._now()
            self._require_ready_locked(now)
            clamped_notes: list[str] = []

            _require_integers(high=high, low=low, period_ms=period_ms, duration_sec=duration_sec)
            if pattern_type == "off":
                if high is not None and low is not None and low > high:
                    raise ValueError("low must be <= high")
                if channel is not None and (not isinstance(channel, str) or channel not in CHANNELS):
                    raise ValueError("channel 必须是 suck / vibe / ems 之一。")
                targets = (channel,) if channel is not None else CHANNELS
                for ch in targets:
                    self.patterns[ch] = None
            else:
                if not isinstance(channel, str) or channel not in CHANNELS:
                    raise ValueError("开启波形时必须指定有效 channel（suck / vibe / ems）。")
                spec = PatternSpec(
                    type=pattern_type,  # type: ignore[arg-type]
                    high=50 if high is None else high,
                    low=0 if low is None else low,
                    period_ms=4000 if period_ms is None else period_ms,
                    duration_sec=duration_sec,
                )
                cap = self.caps[channel]
                applied_high = min(spec.high, cap)
                applied_low = min(spec.low, applied_high)
                if applied_high < spec.high:
                    clamped_notes.append(
                        f"{channel} 波形峰值按手机安全上限钳位到 {applied_high}（请求 {spec.high}）"
                    )
                self.patterns[channel] = None if cap == 0 else {
                    "type": spec.type,
                    "high": applied_high,
                    "low": applied_low,
                    "period_ms": spec.period_ms,
                    "duration_sec": spec.duration_sec,
                }

            self.updated_at = now
            self.updated_by = "kin"
            self.expires_at = now + self.cmd_ttl_sec
            self.rev += 1
            self.add_diag("kin_pattern", f"{channel or 'all'}:{pattern_type}", now)
            self._cond.notify_all()
            return self._snapshot_locked(now), clamped_notes

    async def kin_stop_all(self) -> dict[str, Any]:
        async with self._cond:
            now = self._now()
            self._zero_state_locked(now, actor="kin", bump=True)
            if self._is_phone_online(now):
                self.expires_at = now + self.cmd_ttl_sec
            self.add_diag("kin_stop", "zero_all", now)
            self._cond.notify_all()
            return self._snapshot_locked(now)
