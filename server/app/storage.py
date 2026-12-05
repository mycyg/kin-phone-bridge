from __future__ import annotations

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
)


class ToyOfflineError(RuntimeError):
    """Raised when Kin attempts to drive the toy while phone/BLE is not actively online."""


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

    async def save_health_snapshot(
        self, data: HealthSnapshotIn, now: float | None = None
    ) -> dict[str, Any]:
        conn = self._require_conn()
        ts = time.time() if now is None else now
        await conn.execute(
            "INSERT INTO health_snapshots (received_at, captured_at, source, payload_json) VALUES (?, ?, ?, ?)",
            (ts, data.captured_at, data.source, json.dumps(data.payload, ensure_ascii=False)),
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
        return {
            "received_at": row[0],
            "captured_at": row[1],
            "source": row[2],
            "payload": json.loads(row[3]),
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
                "suck": self.intensities["suck"],
                "vibe": self.intensities["vibe"],
                "ems": self.intensities["ems"],
                "patterns": {k: (dict(v) if v else None) for k, v in self.patterns.items()},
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
            self.last_poll_at = now
            self.ble_connected = req.ble_connected
            self.ble_name = req.ble_name
            self.caps = req.caps.model_dump()
            self._zero_state_locked(now, actor="system", bump=True)
            self.add_diag(
                "session_start",
                f"ble={req.ble_connected} name={req.ble_name or '-'} caps={self.caps}",
                now,
            )
            self._cond.notify_all()
            return self._snapshot_locked(now)

    async def stop_session(self, reason: str = "user_stop") -> dict[str, Any]:
        async with self._cond:
            now = self._now()
            self.session_active = False
            self.ble_connected = False
            self.live_hr_bpm = None
            self.live_hr_at = None
            self._zero_state_locked(now, actor="phone", bump=True)
            self.add_diag("session_stop", reason, now)
            self._cond.notify_all()
            return self._snapshot_locked(now)

    async def poll(
        self,
        since_rev: int | None = None,
        wait_sec: float = 0.0,
        ble_connected: bool | None = None,
        ble_name: str | None = None,
        live_hr_bpm: int | None = None,
    ) -> dict[str, Any]:
        wait = max(0.0, min(self.poll_max_wait_sec, float(wait_sec)))
        async with self._cond:
            now = self._now()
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
            if delta.caps is not None:
                self.caps = delta.caps.model_dump()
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
                    if spec is None:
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
            raise ToyOfflineError("手机已开启陪伴模式，但啵啵贝 Pro 蓝牙尚未连上，指令未下发。")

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
            updates: dict[ChannelName, int] = {}
            for ch, val in (("suck", suck), ("vibe", vibe), ("ems", ems)):
                if val is not None:
                    updates[ch] = max(0, min(100, int(val)))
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

            self.updated_at = now
            self.updated_by = "kin"
            self.expires_at = now + self.cmd_ttl_sec
            self.rev += 1
            self.add_diag("kin_set", str(updates), now)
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

            if pattern_type == "off":
                targets = (channel,) if channel else CHANNELS
                for ch in targets:
                    self.patterns[ch] = None
            else:
                if channel is None:
                    raise ValueError("开启波形时必须指定 channel（suck / vibe / ems）。")
                spec = PatternSpec(
                    type=pattern_type,  # type: ignore[arg-type]
                    high=50 if high is None else int(high),
                    low=0 if low is None else int(low),
                    period_ms=4000 if period_ms is None else int(period_ms),
                    duration_sec=duration_sec,
                )
                cap = self.caps[channel]
                applied_high = min(spec.high, cap)
                applied_low = min(spec.low, applied_high)
                if applied_high < spec.high:
                    clamped_notes.append(
                        f"{channel} 波形峰值按手机安全上限钳位到 {applied_high}（请求 {spec.high}）"
                    )
                self.patterns[channel] = {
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
