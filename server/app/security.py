from __future__ import annotations

from collections import deque
import ipaddress
import time
from typing import Callable

from fastapi import Request
from fastapi.responses import JSONResponse
from starlette.middleware.base import BaseHTTPMiddleware

NetworkType = ipaddress.IPv4Network | ipaddress.IPv6Network


def parse_cidrs(raw: str | None) -> tuple[NetworkType, ...]:
    if not raw or not raw.strip():
        return ()
    nets: list[NetworkType] = []
    for item in raw.split(","):
        text = item.strip()
        if not text:
            continue
        nets.append(ipaddress.ip_network(text, strict=False))
    return tuple(nets)


def client_ip_of(request: Request, trust_proxy_headers: bool = False) -> str:
    peer = request.client.host if request.client else "unknown"
    if trust_proxy_headers and peer in ("127.0.0.1", "::1"):
        xff = request.headers.get("x-forwarded-for", "").strip()
        if xff:
            # Take the rightmost non-empty hop added by our local reverse proxy (Caddy/Nginx)
            parts = [p.strip() for p in xff.split(",") if p.strip()]
            if parts:
                return parts[-1]
        real_ip = request.headers.get("x-real-ip", "").strip()
        if real_ip:
            return real_ip
    return peer


def ip_allowed(ip_str: str, networks: tuple[NetworkType, ...]) -> bool:
    if not networks:
        return True
    try:
        addr = ipaddress.ip_address(ip_str)
    except ValueError:
        return False
    return any(addr in net for net in networks)


class AuthFailureLimiter:
    """In-memory per-IP brute-force lockout for invalid Bearer tokens."""

    def __init__(
        self,
        max_failures: int = 10,
        window_sec: float = 300.0,
        lockout_sec: float = 600.0,
        clock: Callable[[], float] = time.time,
    ) -> None:
        self.max_failures = max(1, max_failures)
        self.window_sec = window_sec
        self.lockout_sec = lockout_sec
        self._clock = clock
        self._failures: dict[str, deque[float]] = {}
        self._locked_until: dict[str, float] = {}

    def is_locked(self, key: str) -> float:
        """Returns remaining lockout seconds, or 0.0 if not locked."""
        now = self._clock()
        until = self._locked_until.get(key)
        if until is None:
            return 0.0
        if now >= until:
            self._locked_until.pop(key, None)
            return 0.0
        return until - now

    def record_failure(self, key: str) -> bool:
        """Records a failed auth attempt; returns True if the key just entered lockout."""
        now = self._clock()
        bucket = self._failures.setdefault(key, deque())
        cutoff = now - self.window_sec
        while bucket and bucket[0] < cutoff:
            bucket.popleft()
        bucket.append(now)
        if len(bucket) >= self.max_failures:
            self._locked_until[key] = now + self.lockout_sec
            bucket.clear()
            return True
        return False

    def record_success(self, key: str) -> None:
        self._failures.pop(key, None)
        self._locked_until.pop(key, None)


class SecurityHeadersAndSizeLimitMiddleware(BaseHTTPMiddleware):
    def __init__(self, app, max_body_bytes: int = 131072) -> None:
        super().__init__(app)
        self.max_body_bytes = max_body_bytes

    async def dispatch(self, request: Request, call_next):
        content_length = request.headers.get("content-length")
        if content_length:
            try:
                if int(content_length) > self.max_body_bytes:
                    return JSONResponse(
                        {"detail": "Payload too large"},
                        status_code=413,
                        headers={"Cache-Control": "no-store"},
                    )
            except ValueError:
                return JSONResponse({"detail": "Invalid Content-Length"}, status_code=400)

        # Also enforce actual streamed body size in case Transfer-Encoding: chunked omits Content-Length
        if request.method in ("POST", "PUT", "PATCH"):
            body = await request.body()
            if len(body) > self.max_body_bytes:
                return JSONResponse(
                    {"detail": "Payload too large"},
                    status_code=413,
                    headers={"Cache-Control": "no-store"},
                )

        response = await call_next(request)
        response.headers.setdefault("X-Content-Type-Options", "nosniff")
        response.headers.setdefault("X-Frame-Options", "DENY")
        response.headers.setdefault("Referrer-Policy", "no-referrer")
        response.headers.setdefault("Cache-Control", "no-store")
        return response
