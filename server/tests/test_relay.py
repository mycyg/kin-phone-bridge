from __future__ import annotations

import asyncio
import base64
from concurrent.futures import ThreadPoolExecutor
import json
import sqlite3
from threading import Event
import time
from uuid import UUID

from fastapi.testclient import TestClient
import pytest
from starlette.testclient import WebSocketDenialResponse

from app.config import Settings
from app.main import create_app
from app.relay_hub import BIN_REQ_CHUNK, BIN_RES_CHUNK, decode_binary_frame, encode_binary_frame
from app.routes_relay import is_kin_subpath_allowed
from app.security import parse_cidrs

PHONE_TOKEN = "test-phone-secret-token-0123456789"
KIN_TOKEN = "test-kin-secret-token-0123456789"
PHONE = {"Authorization": f"Bearer {PHONE_TOKEN}"}
KIN = {"Authorization": f"Bearer {KIN_TOKEN}"}
MAC = "/api/v1/relay/kin"
APP = "/api/v1/app"
PROXY = APP + "/kin/"
CREATED = "2026-01-01T12:00:00Z"


class FakeClock:
    now = 1_700_000_000.0

    def __call__(self):
        return self.now


@pytest.fixture
def clock():
    return FakeClock()


@pytest.fixture
def make_app(tmp_path, clock):
    def make(**options):
        return create_app(Settings(PHONE_TOKEN, KIN_TOKEN, tmp_path / "bridge.db", **options), clock)
    return make


@pytest.fixture
def client(make_app):
    with TestClient(make_app(), headers=PHONE) as client:
        yield client


def _request(ws):
    head = ws.receive_json()
    assert head["type"] == "req"
    chunks = []
    while True:
        frame = ws.receive()
        if frame.get("bytes") is None:
            assert json.loads(frame["text"]) == {"type": "req_end", "id": head["id"]}
            return head, b"".join(chunks)
        kind, req_id, seq, chunk = decode_binary_frame(frame["bytes"])
        assert (kind, req_id, seq) == (BIN_REQ_CHUNK, head["id"], len(chunks))
        chunks.append(chunk)


def _head(ws, req_id, status=200, **headers):
    ws.send_json({"type": "res_head", "id": req_id, "status": status, "headers": headers})


def _finish(ws, req_id, text="ok"):
    ws.send_json({"type": "res_chunk", "id": req_id, "text": text})
    ws.send_json({"type": "res_end", "id": req_id})


def _wait_for(predicate):
    deadline = time.monotonic() + 2
    while not predicate():
        assert time.monotonic() < deadline, "Timed out waiting for relay"
        time.sleep(0.005)


def test_role_isolation(client):
    assert client.get(MAC + "/poll").status_code == 401
    assert client.post(MAC + "/respond", json={}).status_code == 401
    with pytest.raises(WebSocketDenialResponse) as denied:
        with client.websocket_connect(MAC):
            pytest.fail("Phone connected as Mac")
    assert denied.value.status_code == 401
    for path in ("/status", "/hot-screen", "/alerts", "/alerts/poll", "/kin/home"):
        assert client.get(APP + path, headers=KIN).status_code == 401


def test_websocket_auth_shares_cidr_and_lockout(make_app, clock):
    app = make_app(kin_allow_cidrs=parse_cidrs("198.51.100.0/24"), auth_max_failures=1)
    with TestClient(app) as blocked, pytest.raises(WebSocketDenialResponse) as denied:
        with blocked.websocket_connect(MAC, headers=KIN):
            pytest.fail("CIDR bypass")
    assert denied.value.status_code == 403
    with TestClient(app, client=("198.51.100.10", 1000)) as allowed:
        assert allowed.get(MAC + "/poll", headers=PHONE).status_code == 401
        with pytest.raises(WebSocketDenialResponse) as locked:
            with allowed.websocket_connect(MAC, headers=KIN):
                pytest.fail("Lockout bypass")
        assert locked.value.status_code == 429
        clock.now += 601
        with allowed.websocket_connect(MAC, headers=KIN):
            assert allowed.get(APP + "/status", headers=PHONE).json()["mac_online"]


def test_offline_status_and_route_allowlist(client):
    assert client.get(APP + "/status").json() == {
        "vps_ok": True, "mac_online": False, "mac_last_seen_sec": None,
        "snapshot_rev": 0, "latest_alert_id": None,
    }
    for path in ("fs/pick", "fs/reveal", "wechat-archive/config", "wechat-archive/config/key",
                 "mcp-bridges", "mcp-bridges/new", "chat/%2E%2E/home", "chat/%252e%252e/home",
                 "chat//send", "unknown", "workaround", "chat/%00"):
        response = client.post(PROXY + path)
        assert response.status_code == 403, path
        assert response.json() == {"detail": "Relay route not allowed"}
    for path in ("", "/home", "../home", "app/chat/../fs/pick", "chat/\\test", "chat/\t"):
        assert not is_kin_subpath_allowed("GET", path)
    for path in ("home", "weather", "app/chat/send", "wechat-archive/event/1", "steward/checkpoints/1"):
        response = client.get(PROXY + path)
        assert response.status_code == 503
        assert response.json() == {"error": "mac_offline", "mac_last_seen_sec": None}


def test_websocket_multiplex_ndjson_and_binary(client):
    with client.websocket_connect(MAC, headers=KIN) as ws, ThreadPoolExecutor() as pool:
        ws.send_json({"type": "hello"})
        chat = pool.submit(client.get, PROXY + "chat/stream?cursor=2", headers={"X-Client-Request-Id": "sample"})
        first, empty = _request(ws)
        assert not empty and first["query"] == "cursor=2" and first["path"] == "chat/stream"
        assert first["headers"]["x-client-request-id"] == "sample"
        assert "authorization" not in first["headers"]
        raw = bytes(range(256)) * 1024
        upload = pool.submit(client.post, PROXY + "hear", content=raw, headers={"Content-Type": "audio/wav"})
        second, body = _request(ws)
        assert body == raw and second["headers"]["content-type"] == "audio/wav"
        a, b = first["id"], second["id"]
        assert a != b
        _head(ws, a, **{"Content-Type": "application/x-ndjson"})
        ws.send_json({"type": "res_chunk", "id": a, "text": '{"n":1}\n'})
        ws.send_json({"type": "res_head", "id": b, "status": 206, "contentType": "application/octet-stream", "headers": {"Content-Range": "bytes 0-2/3"}})
        binary = encode_binary_frame(BIN_RES_CHUNK, UUID(b), 0, b"\xff\x00a")
        assert binary == b"\x02" + bytes.fromhex(b) + bytes(4) + b"\xff\x00a"
        ws.send_bytes(binary)
        ws.send_json({"type": "res_end", "id": b})
        result = upload.result(2)
        assert result.status_code == 206 and result.content == b"\xff\x00a"
        assert result.headers["content-type"] == "application/octet-stream"
        assert result.headers["content-range"] == "bytes 0-2/3"
        assert not chat.done()
        _finish(ws, a, '{"n":2}\n')
        response = chat.result(2)
        assert response.headers["content-type"] == "application/x-ndjson"
        assert response.text == '{"n":1}\n{"n":2}\n'


def test_phone_disconnect_cancels_stream(client):
    # TestClient buffers HTTP responses, so drive the phone's ASGI disconnect explicitly.
    chunk_seen = Event()

    async def phone():
        messages = asyncio.Queue()
        messages.put_nowait({"type": "http.request", "body": b""})

        async def send(event):
            if event.get("body") == b"first":
                chunk_seen.set()
                messages.put_nowait({"type": "http.disconnect"})

        await client.app({
            "type": "http", "method": "GET", "scheme": "http", "path": PROXY + "chat/stream",
            "query_string": b"", "headers": [(b"authorization", PHONE["Authorization"].encode())],
        }, messages.get, send)

    with client.websocket_connect(MAC, headers=KIN) as ws:
        future = client.portal.start_task_soon(phone)
        head, _ = _request(ws)
        _head(ws, head["id"])
        ws.send_json({"type": "res_chunk", "id": head["id"], "text": "first"})
        assert chunk_seen.wait(2)
        future.result(2)
        assert ws.receive_json() == {"type": "cancel", "id": head["id"], "reason": "client_disconnect"}


def test_ws_replacement_disconnect_and_busy(make_app, clock):
    with TestClient(make_app(relay_max_streams=1), headers=PHONE) as client, ThreadPoolExecutor() as pool:
        with client.websocket_connect(MAC, headers=KIN) as old:
            req = pool.submit(client.get, PROXY + "home")
            _request(old)
            assert client.get(PROXY + "home").json() == {"error": "relay_busy"}
            with client.websocket_connect(MAC, headers=KIN) as new:
                assert old.receive()["type"] == "websocket.close"
                assert req.result(2).json()["error"] == "mac_offline"
                old.close()
                pending = pool.submit(client.get, PROXY + "weather")
                _request(new)
            assert pending.result(2).status_code == 503
        clock.now += 9
        status = client.get(APP + "/status").json()
        assert not status["mac_online"] and status["mac_last_seen_sec"] == 9


def test_ws_timeout_and_error(make_app):
    app = make_app(relay_first_byte_timeout_sec=0.15)
    with TestClient(app, headers=PHONE) as client, client.websocket_connect(MAC, headers=KIN) as ws:
        with ThreadPoolExecutor() as pool:
            req = pool.submit(client.get, PROXY + "home")
            head, _ = _request(ws)
            assert req.result(2).status_code == 504
            assert ws.receive_json() == {"type": "cancel", "reason": "first_byte_timeout", "id": head["id"]}
            req = pool.submit(client.get, PROXY + "home")
            head, _ = _request(ws)
            ws.send_json({"type": "res_err", "id": head["id"]})
            assert req.result(2).status_code == 502


def test_long_poll_fallback(client):
    with ThreadPoolExecutor() as pool:
        poll = pool.submit(client.get, MAC + "/poll?wait=2", headers=KIN)
        _wait_for(lambda: client.get(APP + "/status").json()["mac_online"])
        req = pool.submit(client.post, PROXY + "app/chat/send", content=b"sample")
        frames = poll.result(3).json()["frames"]
        assert [f["type"] for f in frames] == ["req", "req_chunk", "req_end"]
        req_id = frames[0]["id"]
        assert base64.b64decode(frames[1]["data_b64"]) == b"sample"
        frames = [{"type": "res_head", "id": req_id, "status": 201},
                  {"type": "res_chunk", "id": req_id, "data_b64": "b2s="}]
        assert client.post(MAC + "/respond", headers=KIN, json={"frames": frames}).status_code == 200
        assert client.post(MAC + "/respond", headers=KIN, json={"type": "res_end", "id": req_id}).is_success
        result = req.result(2)
        assert result.status_code == 201 and result.text == "ok"


def _alert(index, tainted=False):
    return {"type": "alert_push", "alert": {
        "alertId": str(index), "createdAt": CREATED, "kind": "approval", "targetId": "sample",
        "tainted": tainted, "titleHint": "private-title" if tainted else "示例提醒",
    }}


def test_hot_screen_cache_redaction_ttl_and_no_sqlite(client, clock):
    path = APP + "/hot-screen"
    missing = client.get(path)
    assert missing.status_code == 404 and missing.json() == {"detail": "No hot screen snapshot available"}
    bundle = {
        "rev": 7, "capturedAt": CREATED, "dialogueTail": [{"text": "sample-dialogue"}],
        "calendar7d": [], "pagesPreview": {}, "extraField": {"kept": True},
        "studioActive": [{"roomId": "a", "tainted": True, "body": "private-body"}],
        "studioRoomTails": {
            "a": [{"text": "private-by-room-id"}],
            "b": [{"tainted": True, "text": "private-tail"}, {"text": "public"}],
        },
    }
    with client.websocket_connect(MAC, headers=KIN) as ws:
        ws.send_json({"type": "hot_screen_push", "bundle": bundle})
        ws.send_json(_alert(1))
        _wait_for(lambda: client.get(APP + "/status").json()["latest_alert_id"] == "1")
        # Also verify flat spec-5.2A hot_screen_push and alert_push envelopes work seamlessly
        ws.send_json({"type": "hot_screen_push", **bundle, "rev": 9})
        ws.send_json({"type": "alert_push", "alertId": "flat-1", "createdAt": CREATED, "kind": "proactive", "titleHint": "示例平铺提醒"})
        _wait_for(lambda: client.get(APP + "/status").json()["latest_alert_id"] == "flat-1")
        ws.send_json({"type": "hot_screen_push", "bundle": bundle})
        _wait_for(lambda: client.get(APP + "/status").json()["snapshot_rev"] == 7)
        response = client.get(path)
        assert response.status_code == 200
        assert "private" not in response.text and "public" in response.text
        assert response.json()["capturedAt"] == CREATED and response.json()["extraField"]["kept"]
        assert response.headers["cache-control"] == "no-store"
        assert response.headers["x-kin-source"] == "vps-ephemeral-cache"
        assert client.get(path, params={"sinceRev": 7}).status_code == 304
        assert client.get(path, headers={"If-None-Match": response.headers["etag"]}).status_code == 304
        assert client.get(path, params={"sinceRev": 6}).status_code == 200
        ws.send_json({"type": "hot_screen_push", "bundle": {"rev": 8, "text": "例" * 45000}})
        assert ws.receive_json()["type"] == "error"
        assert client.get(APP + "/status").json()["snapshot_rev"] == 7

    with sqlite3.connect(client.app.state.settings.db_path) as db:
        tables = {r[0] for r in db.execute("SELECT name FROM sqlite_master WHERE type='table'")}
        assert tables == {"phone_telemetry", "health_snapshots", "sqlite_sequence"}
        assert db.execute("SELECT COUNT(*) FROM phone_telemetry").fetchone() == (0,)
        assert db.execute("SELECT COUNT(*) FROM health_snapshots").fetchone() == (0,)
    db.close()
    clock.now += 21600
    assert client.get(path).status_code == 200
    clock.now += 1
    assert client.get(path).status_code == 404
    assert client.get(APP + "/status").json()["snapshot_rev"] == 0


def test_alert_ring_redaction_cursor_wakeup_cap_and_ttl(client, clock):
    path = APP + "/alerts"
    respond = MAC + "/respond"
    assert client.post(respond, headers=KIN, json=_alert(1)).is_success
    with ThreadPoolExecutor() as pool:
        waiting = pool.submit(client.get, path + "/poll?since=1&wait=10")
        time.sleep(0.04)
        assert not waiting.done()
        assert client.post(respond, headers=KIN, json=_alert(2, True)).is_success
        result = waiting.result(2)
        assert result.json()["latest_alert_id"] == "2"
        assert "private-title" not in result.text
        assert [a["title_hint"] for a in result.json()["alerts"]] == ["工作室有一项私密任务等待确认"]
    assert client.post(respond, headers=KIN, json=_alert(2)).is_success
    items = client.get(path).json()["alerts"]
    assert len(items) == 2 and items[0]["title_hint"] == "示例提醒"
    assert items[1]["tainted"] and items[1]["received_at"] == clock.now
    assert client.get(path + "?since=2").json() == {"alerts": [], "latest_alert_id": "2"}
    assert client.post(respond, headers=KIN, json={"frames": [_alert(i) for i in range(3, 53)]}).is_success
    capped = client.get(path + "?since=1").json()
    assert [a["alert_id"] for a in capped["alerts"]] == [str(i) for i in range(3, 53)]
    assert capped["latest_alert_id"] == "52"
    clock.now += 86401
    assert client.get(path).json() == {"alerts": [], "latest_alert_id": None}


def test_ephemeral_shutter(client):
    offline = client.post(PROXY + "chat/ephemeral", headers={"X-Kin-Ephemeral": "1"})
    assert offline.status_code == 503 and offline.headers["x-kin-ephemeral"] == "1"
    with client.websocket_connect(MAC, headers=KIN) as ws, ThreadPoolExecutor() as pool:
        req = pool.submit(client.post, PROXY + "chat/ephemeral", content=b"private-message",
                          headers={"X-Kin-Ephemeral": "1", "X-Private": "private-header"})
        head, body = _request(ws)
        assert head["ephemeral"] and head["headers"]["x-kin-ephemeral"] == "1"
        assert body == b"private-message" and "x-private" not in head["headers"]
        _head(ws, head["id"], **{"Cache-Control": "public", "Set-Cookie": "sample=value"})
        _finish(ws, head["id"], "private-response")
        response = req.result(2)
        assert response.text == "private-response"
        assert response.headers["cache-control"] == "no-store"
        assert response.headers["x-kin-ephemeral"] == "1"
        assert "set-cookie" not in response.headers
    diag = client.get("/api/v1/kin/diag", headers=KIN)
    assert diag.json()["events"] == [] and "private" not in diag.text and "ephemeral" not in diag.text


def test_scoped_upload_limits(client):
    large = bytes(256 * 1024)
    maximum = bytes(4 * 1024 * 1024)
    for path in ("/api/v1/diag", PROXY + "app/chat/send", PROXY + "hear/other"):
        response = client.post(path, content=large)
        assert response.status_code == 413
        assert response.headers["x-content-type-options"] == "nosniff"
    assert client.put(PROXY + "hear", content=large).status_code == 413
    assert client.post(PROXY + "hear", content=maximum + b"x").status_code == 413
    assert client.post(PROXY + "hear", content=maximum + b"x", headers={"Content-Length": "1"}).status_code == 413
    assert client.post(PROXY + "app/chat/send", content=iter([large[:65536], large[65536:]])).status_code == 413
    with client.websocket_connect(MAC, headers=KIN) as ws, ThreadPoolExecutor() as pool:
        for payload in (large, maximum):
            req = pool.submit(client.post, PROXY + "hear", content=payload)
            head, data = _request(ws)
            assert data == payload
            _head(ws, head["id"])
            _finish(ws, head["id"])
            assert req.result(2).status_code == 200


def test_rate_limit_is_per_ip_and_refills(make_app, clock):
    app = make_app(app_rate_limit_per_min=30, app_rate_limit_burst=2)
    with TestClient(app, headers=PHONE, client=("198.51.100.10", 1000)) as client:
        assert client.get(APP + "/status").status_code == 200
        assert client.get(APP + "/alerts").status_code == 200
        assert client.get(APP + "/status").status_code == 429
        assert client.get(MAC + "/poll", headers=KIN).status_code == 200
        other = TestClient(app, headers=PHONE, client=("198.51.100.11", 1000))
        assert other.get(APP + "/status").status_code == 200
        other.close()
        clock.now += 2
        assert client.get(APP + "/status").status_code == 200


def test_heartbeat_pong_then_timeout(make_app):
    app = make_app(relay_ping_interval_sec=0.03, relay_pong_timeout_sec=0.15)
    with TestClient(app, headers=PHONE) as client, client.websocket_connect(MAC, headers=KIN) as ws:
        assert ws.receive_json()["type"] == "ping"
        ws.send_json({"type": "pong"})
        assert ws.receive_json()["type"] == "ping"
        assert client.get(APP + "/status").json()["mac_online"]
        assert ws.receive()["type"] == "websocket.close"
        assert client.get(PROXY + "home").status_code == 503


def test_response_stream_timeout_cancels_mac(make_app):
    app = make_app(relay_max_stream_sec=0.2)
    with TestClient(app, headers=PHONE) as client, client.websocket_connect(MAC, headers=KIN) as ws:
        with ThreadPoolExecutor() as pool:
            req = pool.submit(client.get, PROXY + "chat/stream")
            head, _ = _request(ws)
            _head(ws, head["id"])
            ws.send_json({"type": "res_chunk", "id": head["id"], "text": "first"})
            assert req.result(2).text == "first"
            assert ws.receive_json() == {"type": "cancel", "id": head["id"], "reason": "stream_timeout"}


def test_poll_disconnect_and_expiry(client, clock):
    async def drop_poll():
        messages = asyncio.Queue()
        messages.put_nowait({"type": "http.request", "body": b""})

        async def send(message):
            if message["type"] == "http.response.start":
                assert message["status"] == 499

        task = asyncio.create_task(client.app({
            "type": "http", "method": "GET", "scheme": "http", "path": MAC + "/poll",
            "query_string": b"wait=10", "headers": [(b"authorization", KIN["Authorization"].encode())],
        }, messages.get, send))
        async with asyncio.timeout(2):
            while not client.app.state.relay_hub.is_mac_online():
                await asyncio.sleep(0.005)
            messages.put_nowait({"type": "http.disconnect"})
            await task

    client.portal.call(drop_poll)
    assert not client.get(APP + "/status").json()["mac_online"]
    assert client.get(MAC + "/poll", headers=KIN).json() == {"frames": []}
    clock.now += 31
    assert client.get(PROXY + "home").json() == {"error": "mac_offline", "mac_last_seen_sec": 31}
