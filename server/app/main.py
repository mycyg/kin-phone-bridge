from __future__ import annotations

from contextlib import asynccontextmanager
import time
from typing import Callable

from fastapi import FastAPI

from .config import Settings
from .mcp_endpoints import router as mcp_router
from .relay_hub import RelayHub
from .routes_phone import router as phone_router
from .routes_relay import router as relay_router
from .security import AuthFailureLimiter, SecurityHeadersAndSizeLimitMiddleware, TokenBucketRateLimiter
from .storage import TelemetryStore, ToySessionHub


def create_app(
    settings: Settings | None = None,
    clock: Callable[[], float] = time.time,
) -> FastAPI:
    cfg = settings or Settings.from_env()
    relay_hub = RelayHub(cfg, clock=clock)
    store = TelemetryStore(cfg.db_path, retention_days=cfg.telemetry_retention_days)
    hub = ToySessionHub(
        online_ttl_sec=cfg.toy_online_ttl_sec,
        cmd_ttl_sec=cfg.toy_cmd_ttl_sec,
        poll_max_wait_sec=cfg.toy_poll_max_wait_sec,
        live_hr_ttl_sec=cfg.live_hr_ttl_sec,
        diag_max_events=cfg.diag_max_events,
        clock=clock,
    )
    auth_limiter = AuthFailureLimiter(
        max_failures=cfg.auth_max_failures,
        window_sec=cfg.auth_window_sec,
        lockout_sec=cfg.auth_lockout_sec,
        clock=clock,
    )

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        await store.init()
        try:
            yield
        finally:
            await relay_hub.close()
            await store.close()

    app = FastAPI(
        title="Kin Phone Bridge Server",
        version="0.1.0",
        lifespan=lifespan,
        docs_url="/docs" if cfg.debug_docs else None,
        redoc_url="/redoc" if cfg.debug_docs else None,
        openapi_url="/openapi.json" if cfg.debug_docs else None,
    )
    app.add_middleware(
        SecurityHeadersAndSizeLimitMiddleware,
        max_body_bytes=cfg.max_body_bytes,
        upload_max_bytes=cfg.upload_max_bytes,
    )
    app.state.settings = cfg
    app.state.store = store
    app.state.hub = hub
    app.state.auth_limiter = auth_limiter
    app.state.relay_hub = relay_hub
    app.state.app_rate_limiter = TokenBucketRateLimiter(cfg.app_rate_limit_per_min, cfg.app_rate_limit_burst, clock)
    app.include_router(phone_router)
    app.include_router(relay_router)
    app.include_router(mcp_router)
    return app


def get_app() -> FastAPI:
    return create_app()
