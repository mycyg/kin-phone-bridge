from __future__ import annotations

import hmac
import os
from dataclasses import dataclass
from pathlib import Path

from .security import NetworkType, parse_cidrs

MIN_TOKEN_LEN = 24


@dataclass(frozen=True)
class Settings:
    phone_token: str
    kin_token: str
    db_path: Path
    host: str = "127.0.0.1"
    port: int = 8780
    toy_online_ttl_sec: float = 25.0
    toy_cmd_ttl_sec: float = 10.0
    toy_poll_max_wait_sec: float = 25.0
    live_hr_ttl_sec: float = 30.0
    telemetry_retention_days: int = 7
    diag_max_events: int = 200
    max_body_bytes: int = 131072
    auth_max_failures: int = 10
    auth_window_sec: float = 300.0
    auth_lockout_sec: float = 600.0
    trust_proxy_headers: bool = False
    kin_allow_cidrs: tuple[NetworkType, ...] = ()
    phone_allow_cidrs: tuple[NetworkType, ...] = ()
    debug_docs: bool = False
    location_max_age_hours: float = 24.0
    location_stale_sec: float = 10800.0
    relay_max_streams: int = 12
    relay_max_queue_chunks: int = 16
    relay_first_byte_timeout_sec: float = 30.0
    relay_max_stream_sec: float = 120.0
    relay_ping_interval_sec: float = 20.0
    relay_pong_timeout_sec: float = 10.0
    hot_screen_max_bytes: int = 131072
    hot_screen_ttl_sec: float = 21600.0
    alert_ring_max_items: int = 50
    alert_ring_ttl_sec: float = 86400.0
    upload_max_bytes: int = 4 * 1024 * 1024
    app_rate_limit_per_min: int = 60
    app_rate_limit_burst: int = 20

    @classmethod
    def from_env(cls) -> "Settings":
        phone_token = os.environ.get("BRIDGE_PHONE_TOKEN", "").strip()
        kin_token = os.environ.get("BRIDGE_KIN_TOKEN", "").strip()
        if not phone_token or not kin_token:
            raise RuntimeError(
                "BRIDGE_PHONE_TOKEN and BRIDGE_KIN_TOKEN must both be set in environment."
            )
        if len(phone_token) < MIN_TOKEN_LEN or len(kin_token) < MIN_TOKEN_LEN:
            raise RuntimeError(
                f"BRIDGE_PHONE_TOKEN and BRIDGE_KIN_TOKEN must each be at least {MIN_TOKEN_LEN} characters."
            )
        if phone_token == kin_token:
            raise RuntimeError(
                "BRIDGE_PHONE_TOKEN and BRIDGE_KIN_TOKEN must be distinct tokens."
            )
        db_raw = os.environ.get("BRIDGE_DB_PATH", "./data/bridge.db")
        return cls(
            phone_token=phone_token,
            kin_token=kin_token,
            db_path=Path(db_raw),
            host=os.environ.get("BRIDGE_HOST", "127.0.0.1"),
            port=int(os.environ.get("BRIDGE_PORT", "8780")),
            toy_online_ttl_sec=float(os.environ.get("TOY_ONLINE_TTL_SEC", "25")),
            toy_cmd_ttl_sec=float(os.environ.get("TOY_CMD_TTL_SEC", "10")),
            toy_poll_max_wait_sec=float(os.environ.get("TOY_POLL_MAX_WAIT_SEC", "25")),
            live_hr_ttl_sec=float(os.environ.get("LIVE_HR_TTL_SEC", "30")),
            telemetry_retention_days=int(os.environ.get("TELEMETRY_RETENTION_DAYS", "7")),
            diag_max_events=int(os.environ.get("DIAG_MAX_EVENTS", "200")),
            max_body_bytes=int(os.environ.get("BRIDGE_MAX_BODY_BYTES", "131072")),
            auth_max_failures=int(os.environ.get("BRIDGE_AUTH_MAX_FAILURES", "10")),
            auth_window_sec=float(os.environ.get("BRIDGE_AUTH_WINDOW_SEC", "300")),
            auth_lockout_sec=float(os.environ.get("BRIDGE_AUTH_LOCKOUT_SEC", "600")),
            trust_proxy_headers=os.environ.get("BRIDGE_TRUST_PROXY_HEADERS", "0") in ("1", "true", "yes"),
            kin_allow_cidrs=parse_cidrs(os.environ.get("BRIDGE_KIN_ALLOW_CIDRS")),
            phone_allow_cidrs=parse_cidrs(os.environ.get("BRIDGE_PHONE_ALLOW_CIDRS")),
            debug_docs=os.environ.get("BRIDGE_DEBUG_DOCS", "0") in ("1", "true", "yes"),
            location_max_age_hours=float(os.environ.get("LOCATION_MAX_AGE_HOURS", "24.0")),
            location_stale_sec=float(os.environ.get("LOCATION_STALE_SEC", "10800.0")),
            relay_max_streams=int(os.environ.get("BRIDGE_RELAY_MAX_STREAMS", "12")),
            relay_max_queue_chunks=int(os.environ.get("BRIDGE_RELAY_MAX_QUEUE_CHUNKS", "16")),
            relay_first_byte_timeout_sec=float(os.environ.get("BRIDGE_RELAY_FIRST_BYTE_TIMEOUT_SEC", "30.0")),
            relay_max_stream_sec=float(os.environ.get("BRIDGE_RELAY_MAX_STREAM_SEC", "120.0")),
            relay_ping_interval_sec=float(os.environ.get("BRIDGE_RELAY_PING_INTERVAL_SEC", "20.0")),
            relay_pong_timeout_sec=float(os.environ.get("BRIDGE_RELAY_PONG_TIMEOUT_SEC", "10.0")),
            hot_screen_max_bytes=int(os.environ.get("BRIDGE_HOT_SCREEN_MAX_BYTES", "131072")),
            hot_screen_ttl_sec=float(os.environ.get("BRIDGE_HOT_SCREEN_TTL_SEC", "21600.0")),
            alert_ring_max_items=int(os.environ.get("BRIDGE_ALERT_RING_MAX_ITEMS", "50")),
            alert_ring_ttl_sec=float(os.environ.get("BRIDGE_ALERT_RING_TTL_SEC", "86400.0")),
            upload_max_bytes=int(os.environ.get("BRIDGE_UPLOAD_MAX_BYTES", "4194304")),
            app_rate_limit_per_min=int(os.environ.get("BRIDGE_APP_RATE_LIMIT_PER_MIN", "60")),
            app_rate_limit_burst=int(os.environ.get("BRIDGE_APP_RATE_LIMIT_BURST", "20")),
        )


def verify_bearer(authorization: str | None, expected_token: str) -> bool:
    if not authorization or not expected_token:
        return False
    prefix = "Bearer "
    if not authorization.startswith(prefix):
        return False
    supplied = authorization[len(prefix) :].strip()
    if not supplied:
        return False
    return hmac.compare_digest(supplied.encode("utf-8"), expected_token.encode("utf-8"))
