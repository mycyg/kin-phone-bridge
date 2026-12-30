from __future__ import annotations

from collections import deque
import ipaddress
import time
from typing import Callable

from fastapi.responses import JSONResponse
from starlette.datastructures import Headers, MutableHeaders
from starlette.requests import HTTPConnection
from starlette.types import ASGIApp, Message, Receive, Scope, Send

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


def client_ip_of(request: HTTPConnection, trust_proxy_headers: bool = False) -> str:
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


class TokenBucketRateLimiter:
    def __init__(self, rate_per_min: int = 60, burst: int = 20, clock: Callable[[], float] = time.time):
        self._rate = rate_per_min / 60.0
        self._burst = burst
        self._clock = clock
        self._buckets: dict[str, tuple[float, float]] = {}

    def allow(self, ip: str) -> bool:
        now = self._clock()
        tokens, last = self._buckets.get(ip, (self._burst, now))
        tokens = min(self._burst, tokens + max(0, now - last) * self._rate)
        if tokens < 1:
            return False
        self._buckets[ip] = (tokens - 1, now)
        return True


CHAT_UPLOAD = "/api/v1/app/kin/app/chat/upload"
UPLOAD_PATHS = {
    "/api/v1/app/kin/hear",
    "/api/v1/app/kin/memes",
    "/api/v1/app/kin/appearance/wallpaper",
    "/api/v1/app/kin/media",
    CHAT_UPLOAD,
    "/api/v1/app/kin/app/chat/media",
}


class SecurityHeadersAndSizeLimitMiddleware:
    def __init__(self, app: ASGIApp, max_body_bytes: int = 131072, upload_max_bytes: int = 4 * 1024 * 1024):
        self.app = app
        self.max_body_bytes = max_body_bytes
        self.upload_max_bytes = upload_max_bytes

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return

        if scope["path"].rstrip("/") == "/api/v1/app/kin/chat/ephemeral":
            MutableHeaders(scope=scope)["X-Kin-Ephemeral"] = "1"
        incoming = Headers(scope=scope)
        ephemeral = scope["path"].startswith("/api/v1/app/kin/") and incoming.get("x-kin-ephemeral") == "1"

        async def secure_send(message: Message) -> None:
            if message["type"] == "http.response.start":
                headers = MutableHeaders(scope=message)
                headers["X-Content-Type-Options"] = "nosniff"
                headers["X-Frame-Options"] = "DENY"
                headers["Referrer-Policy"] = "no-referrer"
                if ephemeral:
                    headers["X-Kin-Ephemeral"] = "1"
                    headers["Cache-Control"] = "no-store"
                else:
                    headers.setdefault("Cache-Control", "no-store")
            await send(message)

        upload = scope["method"] == "POST" and scope["path"] in UPLOAD_PATHS
        limit = self.upload_max_bytes if upload else self.max_body_bytes
        if scope["path"] == CHAT_UPLOAD:
            limit = min(limit, 4 * 1024 * 1024)
        try:
            length = int(incoming.get("content-length", "0"))
        except ValueError:
            await JSONResponse({"detail": "Invalid Content-Length"}, 400)(scope, receive, secure_send)
            return

        # Check all chunks before forwarding any part of an oversized request.
        pending: deque[Message] = deque()
        size = 0
        while length <= limit:
            message = await receive()
            if message["type"] == "http.disconnect":
                return
            size += len(message.get("body", b""))
            if size > limit:
                break
            pending.append(message)
            if not message.get("more_body"):
                break
        if length > limit or size > limit:
            await JSONResponse({"detail": "Payload too large"}, 413)(scope, receive, secure_send)
            return

        async def replay() -> Message:
            return pending.popleft() if pending else await receive()

        await self.app(scope, replay, secure_send)
