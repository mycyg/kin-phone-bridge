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
