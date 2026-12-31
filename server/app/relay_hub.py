from __future__ import annotations

import asyncio
import base64
from collections import deque
from collections.abc import Callable
from contextlib import suppress
from dataclasses import dataclass, field
import hashlib
import json
import secrets
import struct
import time
from uuid import UUID, uuid4

from fastapi import WebSocket, WebSocketDisconnect
from starlette.websockets import WebSocketState

from .config import Settings
from .models import AlertPushIn, HotScreenBundleIn

BIN_REQ_CHUNK = 0x01
BIN_RES_CHUNK = 0x02
_HEADER = struct.Struct("!B16sI")


def encode_binary_frame(kind: int, req_id: str | UUID, seq: int, payload: bytes) -> bytes:
    if kind not in (BIN_REQ_CHUNK, BIN_RES_CHUNK):
        raise ValueError("Invalid binary frame type")
    return _HEADER.pack(kind, UUID(str(req_id)).bytes, seq) + payload


def decode_binary_frame(data: bytes) -> tuple[int, str, int, bytes]:
    if len(data) < _HEADER.size:
        raise ValueError("Incomplete binary frame")
    kind, raw_id, seq = _HEADER.unpack_from(data)
    if kind not in (BIN_REQ_CHUNK, BIN_RES_CHUNK):
        raise ValueError("Invalid binary frame type")
    return kind, UUID(bytes=raw_id).hex, seq, data[_HEADER.size:]


class RelayOfflineError(RuntimeError):
    pass


class RelayBusyError(RuntimeError):
    pass


class RelayResponseError(RuntimeError):
    def __init__(self, message: str = "relay_error", *, status: int = 502, code: str | None = None,
                 retryable: bool | None = None):
        super().__init__(message)
        self.status = status if 400 <= status <= 599 else 502
        self.code = code
        self.retryable = retryable if isinstance(retryable, bool) else self.status == 429 or self.status >= 500


@dataclass
class RelayStream:
    req_id: str
    head_future: asyncio.Future
    chunks: asyncio.Queue
    done: asyncio.Event
    ephemeral: bool
    pending: deque[bytes | None] = field(default_factory=deque)
    writer: asyncio.Task | None = None

    def finish(self, error: Exception | None = None) -> None:
        if self.writer and self.writer is not asyncio.current_task():
            self.writer.cancel()
        self.pending.clear()
        if not self.head_future.done():
            self.head_future.set_exception(error or RelayResponseError("Missing response head"))
        self.done.set()
        if not self.chunks.full():
            self.chunks.put_nowait(None)

    async def read(self):
        while not self.done.is_set() or not self.chunks.empty():
            chunk = await self.chunks.get()
            if chunk is None:
                break
            yield chunk


@dataclass
class HotScreenBundle:
    rev: int
    etag: str
    stored_at: float
    data: bytes
    highest_rev: int
    unsafe_through: int

    @property
    def rev_reused(self) -> bool:
        return self.rev <= self.unsafe_through


def _redact_rooms(bundle: dict) -> None:
    sections = ("studioActive", "studio_active", "studioRoomTails", "studio_room_tails")
    private_ids = set()

    def identifiers(room):
        return {key: room[key] for key in ("id", "roomId", "room_id", "taskId", "task_id")
                if type(room.get(key)) in (int, str)}

    # Collect first so an earlier copy or a tail cannot bypass a later taint flag.
    def collect(value, map_key=None):
        if isinstance(value, list):
            for item in value:
                collect(item)
        elif isinstance(value, dict):
            if value.get("tainted"):
                private_ids.update(map(str, identifiers(value).values()))
                if map_key is not None:
                    private_ids.add(str(map_key))
            for key, child in value.items():
                collect(child, key)

    task_states = ("running", "waiting", "done", "completed", "stopped", "failed", "interrupted", "cancelled", "archived")

    def redact(value, *, preserve_status: bool = False):
        if isinstance(value, list):
            return [redact(item, preserve_status=preserve_status) for item in value]
        if not isinstance(value, dict):
            return value
        ids = identifiers(value)
        if value.get("tainted") or any(str(i) in private_ids for i in ids.values()):
            base = {**ids, "tainted": True}
            if preserve_status:
                if value.get("state") in task_states:
                    base["state"] = value["state"]
                for key in ("generation", "pendingApprovalCount", "pending_approval_count"):
                    if type(value.get(key)) is int:
                        base[key] = value[key]
                for key in ("needsApproval", "needs_approval"):
                    if type(value.get(key)) is bool:
                        base[key] = value[key]
            return base
        return {k: redact(v, preserve_status=preserve_status) for k, v in value.items() if str(k) not in private_ids}

    for key in sections:
        collect(bundle.get(key))
    for key in sections:
        if key in bundle:
            bundle[key] = redact(bundle[key], preserve_status=key in ("studioActive", "studio_active"))


class RelayHub:
    """Single Mac transport and transient app data. All operations run on the ASGI loop."""

    def __init__(self, settings: Settings, clock: Callable[[], float] = time.time):
        self.settings = settings
        self._now = clock
        self._ws: WebSocket | None = None
        self._conn_id: str | None = None
        self.mac_last_seen_at: float | None = None
        self._streams: dict[str, RelayStream] = {}
        self._outbox: list[dict] = []
        self._outbound = asyncio.Event()
        self._pollers = 0
        self._poll_timeout = settings.relay_ping_interval_sec + settings.relay_pong_timeout_sec
        self._poll_expiry: asyncio.TimerHandle | None = None
        self._pairs: dict[str, float] = {}
        self._snapshot: HotScreenBundle | None = None
        self._alerts: deque[dict] = deque(maxlen=settings.alert_ring_max_items)
        self._alerts_changed = asyncio.Condition()

    def is_mac_online(self) -> bool:
        if self._poll_expiry and self._now() - self.mac_last_seen_at >= self._poll_timeout:
            self._disconnect()
        return self._ws is not None or self._pollers > 0 or self._poll_expiry is not None

    def _renew_poll(self) -> None:
        if self._poll_expiry:
            self._poll_expiry.cancel()
        self._poll_expiry = asyncio.get_running_loop().call_later(self._poll_timeout, self._disconnect)

    def _disconnect(self) -> None:
        if self._poll_expiry:
            self._poll_expiry.cancel()
            self._poll_expiry = None
        self._outbox.clear()
        self._outbound.set()
        for stream in self._streams.values():
            stream.finish(RelayOfflineError())
        self._streams.clear()

    async def attach_ws(self, websocket: WebSocket) -> str:
        old = self._ws
        self._disconnect()
        conn_id = uuid4().hex
        self._conn_id = conn_id
        self._ws = websocket
        self.mac_last_seen_at = self._now()
        if old and old.application_state == WebSocketState.CONNECTED:
            with suppress(WebSocketDisconnect, OSError):
                await old.close(code=1000)
        return conn_id

    def is_current(self, conn_id: str) -> bool:
        return conn_id == self._conn_id

    async def detach_ws(self, conn_id: str) -> None:
        if self.is_current(conn_id):
            self._ws = self._conn_id = None
            self.mac_last_seen_at = self._now()
            self._disconnect()

    async def close(self) -> None:
        ws = self._ws
        self._ws = self._conn_id = None
        self._disconnect()
        self._alerts.clear()
        self._snapshot = None
        if ws and ws.application_state == WebSocketState.CONNECTED:
            await ws.close(code=1001)

    async def poll_mac_frames(self, wait_sec: float) -> list[dict]:
        if self._ws:
            return []
        if self._poll_expiry:
            self._poll_expiry.cancel()
            self._poll_expiry = None
        self._pollers += 1
        self.mac_last_seen_at = self._now()
        completed = False
        try:
            if not self._outbox and wait_sec:
                self._outbound.clear()
                try:
                    await asyncio.wait_for(self._outbound.wait(), wait_sec)
                except TimeoutError:
                    pass
            if self._ws:
                return []
            frames, self._outbox = self._outbox, []
            completed = True
            return frames
        finally:
            self._pollers -= 1
            if not self._ws and not self._pollers:
                self.mac_last_seen_at = self._now()
                if completed:
                    # Allow one heartbeat between a successful poll and its HTTP reply.
                    self._renew_poll()
                else:
                    self._disconnect()

    def open_request(self, ephemeral: bool = False) -> RelayStream:
        if not self.is_mac_online():
            raise RelayOfflineError()
        if len(self._streams) >= self.settings.relay_max_streams:
            raise RelayBusyError()
        stream = RelayStream(
            uuid4().hex, asyncio.get_running_loop().create_future(),
            asyncio.Queue(self.settings.relay_max_queue_chunks), asyncio.Event(), ephemeral,
        )
        self._streams[stream.req_id] = stream
        return stream

    async def _send(self, frame: dict | bytes) -> None:
        if self._ws:
            conn_id = self._conn_id
            try:
                if isinstance(frame, bytes):
                    await self._ws.send_bytes(frame)
                else:
                    await self._ws.send_json(frame)
            except (WebSocketDisconnect, OSError, RuntimeError):
                # Fail all callers via their response futures, including the current sender.
                await self.detach_ws(conn_id)
        elif self.is_mac_online():
            if isinstance(frame, bytes):
                _, req_id, seq, data = decode_binary_frame(frame)
                frame = {"type": "req_chunk", "id": req_id, "seq": seq,
                         "data_b64": base64.b64encode(data).decode("ascii")}
            self._outbox.append(frame)
            self._outbound.set()
        else:
            raise RelayOfflineError()

    async def send_request(self, stream: RelayStream, method: str, path: str, query: str, headers: dict, body) -> None:
        req_id = stream.req_id
        await self._send({"type": "req", "id": req_id, "method": method, "path": path,
                          "query": query, "headers": headers, "ephemeral": stream.ephemeral})
        seq = 0
        async for data in body:
            for start in range(0, len(data), 65536):
                if stream.done.is_set():
                    return
                await self._send(encode_binary_frame(BIN_REQ_CHUNK, req_id, seq, data[start:start + 65536]))
                seq += 1
        if not stream.done.is_set():
            await self._send({"type": "req_end", "id": req_id})

    async def cancel_request(self, req_id: str, reason: str) -> None:
        stream = self._streams.pop(req_id, None)
        if not stream:
            return
        stream.head_future.cancel()
        while not stream.chunks.empty():
            stream.chunks.get_nowait()
        stream.finish()
        self._outbox = [f for f in self._outbox if f["id"] != req_id]
        if self.is_mac_online():
            await self._send({"type": "cancel", "id": req_id, "reason": reason})

    async def _drain_stream(self, stream: RelayStream) -> None:
        try:
            while stream.pending:
                data = stream.pending.popleft()
                if data is None:
                    self._streams.pop(stream.req_id)
                    stream.finish()
                    return
                await asyncio.wait_for(stream.chunks.put(data), timeout=15.0)
        except TimeoutError:
            await self.cancel_request(stream.req_id, "slow_consumer")
        finally:
            stream.writer = None

    async def handle_mac_frame(self, frame: dict | bytes) -> None:
        self.mac_last_seen_at = self._now()
        if self._poll_expiry:
            self._renew_poll()
        if isinstance(frame, bytes):
            kind, req_id, _, data = decode_binary_frame(frame)
            if kind != BIN_RES_CHUNK:
                raise ValueError("Expected response chunk")
            frame = {"type": "res_chunk", "id": req_id, "data": data}
        if not isinstance(frame, dict):
            raise ValueError("Expected frame object")
        kind = frame.get("type")
        if kind in ("hello", "pong"):
            return
        if kind == "hot_screen_push":
            payload = frame["bundle"] if isinstance(frame.get("bundle"), dict) else {
                k: v for k, v in frame.items() if k != "type"
            }
            self.update_hot_screen(payload)
            return
        if kind == "alert_push":
            payload = frame["alert"] if isinstance(frame.get("alert"), dict) else {
                k: v for k, v in frame.items() if k != "type"
            }
            await self.push_alert(AlertPushIn.model_validate(payload))
            return
        if kind not in ("res_head", "res_chunk", "res_end", "res_err"):
            raise ValueError("Unknown relay frame")
        stream = self._streams.get(frame["id"])
        if not stream:
            return  # Late response after cancellation.
        if kind == "res_head":
            if not stream.head_future.done():
                status = int(frame.get("status", 200))
                headers = dict(frame.get("headers") or {})
                content_type = frame.get("contentType") or frame.get("content_type")
                if content_type and not any(k.lower() == "content-type" for k in headers):
                    headers["content-type"] = str(content_type)
                if not 200 <= status <= 599:
                    raise ValueError("Invalid response head")
                stream.head_future.set_result((status, headers))
        elif kind == "res_chunk":
            if not stream.head_future.done():
                raise ValueError("Missing response head")
            if "data_b64" in frame or "b64" in frame:
                data = base64.b64decode(frame.get("data_b64", frame.get("b64")), validate=True)
            else:
                data = frame.get("text", frame.get("data"))
                if isinstance(data, str):
                    data = base64.b64decode(data, validate=True) if frame.get("encoding") == "base64" else data.encode()
            if not isinstance(data, bytes):
                raise ValueError("Invalid response chunk")
            # The socket reader must still receive pong and responses for other requests.
            if stream.writer is None and not stream.chunks.full():
                stream.chunks.put_nowait(data)
            else:
                stream.pending.append(data)
                if stream.writer is None:
                    stream.writer = asyncio.create_task(self._drain_stream(stream))
        elif stream.writer is not None:
            # Headers are already sent. Finish only after the last queued chunk.
            stream.pending.append(None)
        else:
            self._streams.pop(stream.req_id)
            if kind == "res_err":
                raw_code = frame.get("code")
                err_code = (raw_code.strip() or None) if isinstance(raw_code, str) else None
                err_status = frame.get("status")
                if type(err_status) is not int:
                    # Host upload errors carry the HTTP status in code.
                    err_status = int(err_code) if err_code and len(err_code) == 3 and err_code.isdecimal() else 502
                raw_err = frame.get("error") or frame.get("detail")
                err_msg = raw_err if isinstance(raw_err, str) and raw_err.strip() else (err_code or "relay_error")
                stream.finish(RelayResponseError(err_msg, status=err_status, code=err_code,
                                                 retryable=frame.get("retryable")))
            else:
                stream.finish(None)

    def create_pair(self) -> dict:
        now = self._now()
        self._pairs = {c: end for c, end in self._pairs.items() if end > now}
        code = secrets.token_urlsafe(24)
        self._pairs[code] = now + 300
        return {"code": code, "expiresIn": 300}

    def consume_pair(self, code: str) -> bool:
        # No await between lookup and removal on the ASGI loop.
        return self._pairs.pop(code, 0) > self._now()

    def update_hot_screen(self, bundle: dict) -> None:
        model = HotScreenBundleIn.model_validate(bundle)
        data = model.model_dump_json(by_alias=True, exclude_unset=True).encode("utf-8")
        if len(data) > self.settings.hot_screen_max_bytes:
            raise ValueError("Hot screen too large")
        if any(ord(c) < 32 or ord(c) > 126 for c in model.etag or ""):
            raise ValueError("Invalid ETag")
        cleaned = model.model_dump(by_alias=True, exclude_unset=True)
        _redact_rooms(cleaned)
        # Host tags can repeat after a restart. Validate the content the phone can actually see.
        visible = {k: v for k, v in cleaned.items() if k not in ("rev", "etag", "capturedAt")}
        canonical = json.dumps(visible, sort_keys=True, ensure_ascii=False, separators=(",", ":")).encode()
        etag = '"' + hashlib.sha256(canonical).hexdigest() + '"'
        if model.etag:
            cleaned["etag"] = etag
        data = json.dumps(cleaned, ensure_ascii=False, separators=(",", ":")).encode()
        if len(data) > self.settings.hot_screen_max_bytes and model.etag:
            del cleaned["etag"]  # The HTTP header still carries it.
            data = json.dumps(cleaned, ensure_ascii=False, separators=(",", ":")).encode()
        if len(data) > self.settings.hot_screen_max_bytes:
            raise ValueError("Hot screen too large")
        previous = self.get_hot_screen()
        # After a host rewind, a revision may refer to older, unredacted content.
        # Keep only the revision bounds. A matching ETag is still authoritative.
        highest, unsafe = model.rev, 0
        if previous is not None:
            highest = max(highest, previous.highest_rev)
            unsafe = previous.highest_rev if etag != previous.etag else previous.unsafe_through
        self._snapshot = HotScreenBundle(model.rev, etag, self._now(), data, highest, unsafe)

    def get_hot_screen(self) -> HotScreenBundle | None:
        if self._snapshot and self._now() - self._snapshot.stored_at > self.settings.hot_screen_ttl_sec:
            self._snapshot = None
        return self._snapshot

    async def push_alert(self, alert: AlertPushIn) -> None:
        async with self._alerts_changed:
            if any(item["alert_id"] == alert.alert_id for item in self.list_alerts()):
                return
            item = alert.model_dump()
            if alert.tainted:
                item["title_hint"] = "私密任务已结束" if alert.kind == "task_completed" else "工作室有件私密的事等你点头"
            elif alert.purpose == "period":
                item["title_hint"] = "有一件私密的事"
            self._alerts.append({**item, "received_at": self._now()})
            self._alerts_changed.notify_all()

    def list_alerts(self, since: str | None = None) -> list[dict]:
        cutoff = self._now() - self.settings.alert_ring_ttl_sec
        while self._alerts and self._alerts[0]["received_at"] < cutoff:
            self._alerts.popleft()
        items = list(self._alerts)
        for index, item in enumerate(items):
            if item["alert_id"] == since:
                return items[index + 1:]
        return items

    async def poll_alerts(self, since: str | None = None, wait_sec: float = 0.0) -> list[dict]:
        async with self._alerts_changed:
            if wait_sec and not self.list_alerts(since):
                try:
                    await asyncio.wait_for(self._alerts_changed.wait(), wait_sec)
                except TimeoutError:
                    pass
            return self.list_alerts(since)

    def app_status(self) -> dict:
        snapshot = self.get_hot_screen()
        alerts = self.list_alerts()
        last = self.mac_last_seen_at
        return {
            "vps_ok": True,
            "mac_online": self.is_mac_online(),
            "mac_last_seen_sec": round(max(0, self._now() - last), 1) if last is not None else None,
            "snapshot_rev": snapshot.rev if snapshot else 0,
            "latest_alert_id": alerts[-1]["alert_id"] if alerts else None,
        }
