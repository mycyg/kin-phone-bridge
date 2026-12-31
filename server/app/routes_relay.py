from __future__ import annotations

import asyncio
from contextlib import suppress
import json

from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response, WebSocket, WebSocketDisconnect
from fastapi.responses import JSONResponse, StreamingResponse

from .models import AppStatusOut
from .relay_hub import RelayBusyError, RelayHub, RelayOfflineError, RelayResponseError, RelayStream
from .routes_phone import require_kin_auth, require_phone_auth
from .security import client_ip_of

_EXACT = {
    "home", "ambient", "day-timeline", "owner-state", "desires/archive",
    "hear", "speak", "media", "elsewhere", "world/summary",
    "app/chat/history", "app/chat/send", "app/chat/abort", "app/chat/media",
    "dreams", "window-notes", "memes", "recall", "correct", "calendar", "steward/goal",
    "permission", "people", "settings", "persona", "features", "rhythm", "sensitive-ref",
    "wechat-archive/status", "wechat-archive/conversations", "wechat-archive/tier",
    "wechat-archive/events", "wechat-archive/eventize", "wechat-archive/sync",
}
_TREES = {
    "weather", "diary", "letters", "creations", "explore", "outing", "impressions", "work",
    "memory", "skills",
    "steward/checkpoints", "contact", "channels", "wechat-archive/event", "models",
    "traits", "talk", "appearance", "health",
}
_PREFIXES = ("scene/", "chat/", "memories/", "orchestrator/") + tuple(
    root + "/" for root in _TREES
)
_REQUEST_HEADERS = {
    "content-type", "accept", "range", "if-range", "if-none-match", "x-client-request-id", "x-kin-ephemeral",
}
_RESPONSE_HEADERS = {
    "content-type", "content-range", "accept-ranges", "content-disposition", "etag", "last-modified", "cache-control",
}


def is_kin_subpath_allowed(method: str, subpath: str) -> bool:
    if method.upper() not in ("GET", "POST"):
        return False
    # ASGI already decoded the path. Reject residual escapes before a second URL parser sees them.
    if not subpath or subpath.startswith("/") or ".." in subpath or "//" in subpath:
        return False
    if any(c in "\\%?#" or ord(c) < 32 or ord(c) == 127 for c in subpath) or "." in subpath.split("/"):
        return False
    if subpath == "app/chat/upload":
        return method.upper() == "POST"
    if subpath.startswith("operations/"):
        operation = subpath.removeprefix("operations/")
        return method.upper() == "GET" and bool(operation) and all(c.isalnum() or c in "_-" for c in operation)
    return subpath in _EXACT or subpath in _TREES or subpath.startswith(_PREFIXES)


async def enforce_app_rate_limit(request: Request, _: None = Depends(require_phone_auth)) -> None:
    state = request.app.state
    if not state.app_rate_limiter.allow(client_ip_of(request, state.settings.trust_proxy_headers)):
        raise HTTPException(429, "Too many app requests")


router = APIRouter()
mac = APIRouter(prefix="/api/v1/relay/kin")
phone = APIRouter(prefix="/api/v1/app", dependencies=[Depends(enforce_app_rate_limit)])


async def _heartbeat(ws: WebSocket, hub: RelayHub, conn_id: str, pong: asyncio.Event) -> None:
    try:
        while hub.is_current(conn_id):
            await asyncio.sleep(hub.settings.relay_ping_interval_sec)
            if not hub.is_current(conn_id):
                return
            pong.clear()
            await ws.send_json({"type": "ping"})
            await asyncio.wait_for(pong.wait(), hub.settings.relay_pong_timeout_sec)
    except TimeoutError:
        await hub.detach_ws(conn_id)
        await ws.close(code=1001)
    except WebSocketDisconnect:
        await hub.detach_ws(conn_id)


@mac.post("/pair", dependencies=[Depends(require_kin_auth)])
async def create_pair(request: Request) -> Response:
    state = request.app.state
    ip = client_ip_of(request, state.settings.trust_proxy_headers)
    if not state.app_rate_limiter.allow(f"pair-issue:{ip}"):
        raise HTTPException(429, "Too many pairing requests")
    return JSONResponse(state.relay_hub.create_pair(), headers={"Cache-Control": "no-store"})


@mac.websocket("")
async def mac_socket(websocket: WebSocket) -> None:
    try:
        require_kin_auth(websocket, websocket.headers.get("authorization"))
    except HTTPException as exc:
        if "websocket.http.response" in websocket.scope.get("extensions", {}):
            await websocket.send_denial_response(JSONResponse({"detail": exc.detail}, exc.status_code, exc.headers))
        else:
            await websocket.close(code=4000 + exc.status_code)
        return

    hub: RelayHub = websocket.app.state.relay_hub
    await websocket.accept()
    conn_id = await hub.attach_ws(websocket)
    pong = asyncio.Event()
    ping_task = asyncio.create_task(_heartbeat(websocket, hub, conn_id, pong))
    try:
        while hub.is_current(conn_id):
            message = await websocket.receive()
            if message["type"] == "websocket.disconnect" or not hub.is_current(conn_id):
                break
            try:
                frame = message.get("bytes")
                if frame is None:
                    frame = json.loads(message["text"])
                if isinstance(frame, dict) and frame.get("type") == "pong":
                    pong.set()
                await hub.handle_mac_frame(frame)
            except (KeyError, TypeError, ValueError):
                await websocket.send_json({"type": "error", "error": "invalid_frame"})
    except WebSocketDisconnect:
        pass
    finally:
        ping_task.cancel()
        await hub.detach_ws(conn_id)
        with suppress(asyncio.CancelledError):
            await ping_task


async def _wait_connected(request: Request, pending: asyncio.Future, timeout: float | None = None):
    # After consuming the request body, the next ASGI receive signals a disconnect.
    disconnect = asyncio.create_task(request.receive())
    try:
        ready, _ = await asyncio.wait(
            (pending, disconnect), timeout=timeout, return_when=asyncio.FIRST_COMPLETED,
        )
        if pending in ready:
            return pending.result()
        if disconnect in ready:
            raise HTTPException(499, "Client disconnected")
        raise TimeoutError
    finally:
        disconnect.cancel()
        pending.cancel()


@mac.get("/poll", dependencies=[Depends(require_kin_auth)])
async def mac_poll(request: Request, wait: float = Query(default=0, ge=0, le=25)) -> dict:
    await request.body()
    poll = asyncio.create_task(request.app.state.relay_hub.poll_mac_frames(wait))
    return {"frames": await _wait_connected(request, poll)}


@mac.post("/respond", dependencies=[Depends(require_kin_auth)])
async def mac_respond(request: Request, payload: dict) -> dict:
    hub = request.app.state.relay_hub
    frames = payload.get("frames", [payload])
    if not isinstance(frames, list):
        raise HTTPException(422, "Expected frame list")
    try:
        for frame in frames:
            await hub.handle_mac_frame(frame)
    except (KeyError, TypeError, ValueError) as exc:
        raise HTTPException(422, "Invalid relay frame") from exc
    return {"ok": True}


@phone.get("/status")
async def app_status(request: Request) -> AppStatusOut:
    return AppStatusOut(**request.app.state.relay_hub.app_status())


@phone.get("/hot-screen")
async def hot_screen(request: Request, sinceRev: int | None = None) -> Response:
    snapshot = request.app.state.relay_hub.get_hot_screen()
    if snapshot is None:
        raise HTTPException(404, "No hot screen snapshot available")
    headers = {"ETag": snapshot.etag, "X-Kin-Source": "vps-ephemeral-cache", "Cache-Control": "no-store"}
    tags = [s.strip().removeprefix("W/") for s in request.headers.get("if-none-match", "").split(",")]
    rev_matches = sinceRev == snapshot.rev and not snapshot.rev_reused and "if-none-match" not in request.headers
    if snapshot.etag in tags or "*" in tags or rev_matches:
        return Response(status_code=304, headers=headers)
    return Response(snapshot.data, media_type="application/json", headers=headers)


@phone.get("/alerts")
@phone.get("/alerts/poll")
async def alerts(request: Request, since: str | None = None, wait: float = Query(default=0, ge=0, le=25)) -> dict:
    hub = request.app.state.relay_hub
    items = await hub.poll_alerts(since, wait)
    return {"alerts": items, "latest_alert_id": hub.app_status()["latest_alert_id"]}


@router.post("/api/v1/telemetry/revoke", dependencies=[Depends(require_phone_auth)])
@router.post("/api/v1/health/snapshot", dependencies=[Depends(require_phone_auth)])
async def revoke_sharing(payload: dict, request: Request) -> dict:
    location = any(payload.get(key) == "off" for key in ("location_mode", "location_status", "status"))
    health = (payload.get("revoked") is True or payload.get("health_shared") is False
              or payload.get("share_heart_rate") is False)
    if not location and not health:
        raise HTTPException(422, "Expected an explicit revocation")
    state = request.app.state
    await state.store.revoke_sharing(location=location, health=health, now=state.hub._now())
    if health:
        state.hub.clear_live_hr()
    return {"ok": True}


def _relay_error(code: str, status: int, **extra) -> JSONResponse:
    return JSONResponse({"code": code, "error": code, "detail": code, "retryable": True, **extra}, status)


def _offline(hub: RelayHub) -> JSONResponse:
    return _relay_error("mac_offline", 503, mac_last_seen_sec=hub.app_status()["mac_last_seen_sec"])


class _RelayResponse(StreamingResponse):
    def __init__(self, hub: RelayHub, stream: RelayStream, deadline: float, status: int, headers: dict):
        self.hub = hub
        self.stream = stream
        self.deadline = deadline
        safe = {k.lower(): v for k, v in headers.items() if k.lower() in _RESPONSE_HEADERS}
        super().__init__(stream.read(), status_code=status, headers=safe)

    async def __call__(self, scope, receive, send):
        reason = "client_disconnect"
        try:
            async with asyncio.timeout_at(self.deadline):
                await super().__call__(scope, receive, send)
        except TimeoutError:
            reason = "stream_timeout"
            await send({"type": "http.response.body", "body": b"", "more_body": False})
        finally:
            if not self.stream.done.is_set():
                await self.hub.cancel_request(self.stream.req_id, reason)


@phone.api_route("/kin/{subpath:path}", methods=["GET", "POST"])
async def relay_request(request: Request, subpath: str) -> Response:
    if not is_kin_subpath_allowed(request.method, subpath):
        raise HTTPException(403, "Relay route not allowed")
    hub: RelayHub = request.app.state.relay_hub
    headers = {k: v for k, v in request.headers.items() if k in _REQUEST_HEADERS}
    is_ephemeral = headers.get("x-kin-ephemeral") == "1"
    try:
        stream = hub.open_request(ephemeral=is_ephemeral)
    except RelayOfflineError:
        return _offline(hub)
    except RelayBusyError:
        return _relay_error("relay_busy", 503)

    deadline = asyncio.get_running_loop().time() + hub.settings.relay_max_stream_sec
    reason = "client_disconnect"
    try:
        async with asyncio.timeout_at(deadline):
            await hub.send_request(stream, request.method, subpath, request.url.query, headers, request.stream())
            status, response_headers = await _wait_connected(
                request, stream.head_future, hub.settings.relay_first_byte_timeout_sec,
            )
            response = _RelayResponse(hub, stream, deadline, status, response_headers)
            reason = None
            return response
    except RelayOfflineError:
        return _offline(hub)
    except RelayResponseError as exc:
        return JSONResponse({"code": exc.code or "relay_error", "error": str(exc) or "relay_error",
                             "retryable": exc.retryable}, exc.status)
    except TimeoutError:
        reason = "first_byte_timeout"
        return _relay_error("relay_timeout", 504)
    finally:
        if reason:
            await hub.cancel_request(stream.req_id, reason)


router.include_router(mac)
router.include_router(phone)
