from __future__ import annotations

from fastapi import APIRouter, Depends, Header, HTTPException, Query, Request
from starlette.requests import HTTPConnection
from fastapi.responses import JSONResponse

from .config import verify_bearer
from .security import client_ip_of, ip_allowed
from .models import (
    PairRequest,
    DiagEventIn,
    HealthSnapshotIn,
    PhoneTelemetryIn,
    ToyManualStateIn,
    ToySessionStartIn,
    ToySessionStopIn,
    ToyType,
)


def _enforce_auth(
    request: HTTPConnection,
    authorization: str | None,
    *,
    expected_token: str,
    allow_cidrs,
    role: str,
) -> None:
    settings = request.app.state.settings
    limiter = request.app.state.auth_limiter
    ip = client_ip_of(request, trust_proxy_headers=settings.trust_proxy_headers)

    if allow_cidrs and not ip_allowed(ip, allow_cidrs):
        raise HTTPException(status_code=403, detail=f"Client IP not allowed for {role}")

    lock_key = f"{role}:{ip}"
    remaining = limiter.is_locked(lock_key)
    if remaining > 0:
        raise HTTPException(
            status_code=429,
            detail="Too many failed auth attempts; try again later",
            headers={"Retry-After": str(int(remaining) + 1)},
        )

    if not verify_bearer(authorization, expected_token):
        limiter.record_failure(lock_key)
        raise HTTPException(status_code=401, detail=f"Invalid {role} bearer token")

    limiter.record_success(lock_key)


def require_phone_auth(
    request: Request, authorization: str | None = Header(default=None)
) -> None:
    settings = request.app.state.settings
    _enforce_auth(
        request,
        authorization,
        expected_token=settings.phone_token,
        allow_cidrs=settings.phone_allow_cidrs,
        role="phone",
    )


def require_kin_auth(
    request: HTTPConnection, authorization: str | None = Header(default=None)
) -> None:
    settings = request.app.state.settings
    _enforce_auth(
        request,
        authorization,
        expected_token=settings.kin_token,
        allow_cidrs=settings.kin_allow_cidrs,
        role="kin",
    )


router = APIRouter()


@router.post("/api/v1/app/pair")
async def redeem_pair(payload: PairRequest, request: Request) -> JSONResponse:
    state = request.app.state
    cfg = state.settings
    ip = client_ip_of(request, trust_proxy_headers=cfg.trust_proxy_headers)
    if cfg.phone_allow_cidrs and not ip_allowed(ip, cfg.phone_allow_cidrs):
        raise HTTPException(403, "Client IP not allowed")
    key = f"pair:{ip}"
    if state.auth_limiter.is_locked(key) > 0:
        raise HTTPException(429, "Too many attempts")
    if cfg.phone_token == cfg.kin_token or not state.relay_hub.consume_pair(payload.code):
        state.auth_limiter.record_failure(key)
        raise HTTPException(401, "Invalid or expired code")
    state.auth_limiter.record_success(key)
    return JSONResponse({"phoneToken": cfg.phone_token}, headers={"Cache-Control": "no-store"})


@router.get("/healthz")
async def healthz() -> dict:
    return {"ok": True}


@router.post("/api/v1/telemetry/phone", dependencies=[Depends(require_phone_auth)])
async def upload_phone_telemetry(payload: PhoneTelemetryIn, request: Request) -> dict:
    store = request.app.state.store
    hub = request.app.state.hub
    res = await store.save_phone_telemetry(payload, now=hub._now())
    loc_tag = payload.location.precision_mode if payload.location else "none"
    hub.add_diag(
        "telemetry_phone",
        f"bat={payload.device.battery_pct}% net={payload.device.network_type} usage={bool(payload.usage)} loc={loc_tag}",
    )
    return res


@router.post("/api/v1/telemetry/health", dependencies=[Depends(require_phone_auth)])
async def upload_health_snapshot(payload: HealthSnapshotIn, request: Request) -> dict:
    store = request.app.state.store
    hub = request.app.state.hub
    res = await store.save_health_snapshot(payload, now=hub._now())
    hub.add_diag("telemetry_health", f"src={payload.source}")
    return res


@router.post("/api/v1/toy/session/start", dependencies=[Depends(require_phone_auth)])
async def toy_session_start(payload: ToySessionStartIn, request: Request) -> dict:
    hub = request.app.state.hub
    snap = await hub.start_session(payload)
    return {"ok": True, **snap}


@router.post("/api/v1/toy/session/stop", dependencies=[Depends(require_phone_auth)])
async def toy_session_stop(
    request: Request, payload: ToySessionStopIn | None = None
) -> dict:
    hub = request.app.state.hub
    reason = payload.reason if payload else "user_stop"
    snap = await hub.stop_session(reason=reason)
    return {"ok": True, **snap}


@router.get("/api/v1/toy/poll", dependencies=[Depends(require_phone_auth)])
async def toy_poll(
    request: Request,
    wait: float = Query(default=0.0, ge=0.0, le=25.0),
    since: int | None = Query(default=None),
    toy_type: ToyType | None = Query(default=None),
    ble: int | None = Query(default=None, ge=0, le=1),
    ble_name: str | None = Query(default=None, max_length=64),
    live_hr: int | None = Query(default=None, ge=25, le=240),
) -> dict:
    hub = request.app.state.hub
    if live_hr is not None and await request.app.state.store.health_revoked():
        live_hr = None
    return await hub.poll(
        since_rev=since,
        wait_sec=wait,
        toy_type=toy_type,
        ble_connected=(None if ble is None else bool(ble)),
        ble_name=ble_name,
        live_hr_bpm=live_hr,
    )


@router.post("/api/v1/toy/state", dependencies=[Depends(require_phone_auth)])
async def toy_phone_state_delta(payload: ToyManualStateIn, request: Request) -> dict:
    hub = request.app.state.hub
    if payload.live_hr_bpm is not None and await request.app.state.store.health_revoked():
        payload.live_hr_bpm = None
    snap = await hub.apply_phone_delta(payload)
    return {"ok": True, **snap}


@router.post("/api/v1/diag", dependencies=[Depends(require_phone_auth)])
async def upload_diag(payload: DiagEventIn, request: Request) -> dict:
    hub = request.app.state.hub
    hub.add_diag(payload.event, payload.detail, payload.ts)
    return {"ok": True}


@router.get("/api/v1/kin/diag", dependencies=[Depends(require_kin_auth)])
async def get_diag(
    request: Request, limit: int = Query(default=60, ge=1, le=200)
) -> dict:
    hub = request.app.state.hub
    return {"events": hub.list_diag(limit=limit), "toy": await hub.status()}
