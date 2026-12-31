from __future__ import annotations

import asyncio
import base64
from concurrent.futures import ThreadPoolExecutor
import json
import sqlite3
from secrets import token_hex
from threading import Barrier, Event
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

PHONE_TOKEN = token_hex(16)
KIN_TOKEN = token_hex(16)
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


def _request(ws, expected_chunks=None):
    head = ws.receive_json()
    assert head["type"] == "req"
    chunks = []
    while True:
        frame = ws.receive()
        if frame.get("bytes") is None:
            assert json.loads(frame["text"]) == {"type": "req_end", "id": head["id"]}
            if expected_chunks is not None:
                assert chunks == expected_chunks
            return head, b"".join(chunks)
        if expected_chunks is not None:
            seq = len(chunks)
            assert frame["bytes"] == b"\x01" + UUID(head["id"]).bytes + seq.to_bytes(4, "big") + expected_chunks[seq]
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
    for method in ("PUT", "DELETE"):
        assert not is_kin_subpath_allowed(method, "calendar")
        assert client.request(method, PROXY + "calendar").status_code == 405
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
        assert response.json() == {"error": "mac_offline", "code": "mac_offline", "detail": "mac_offline", "retryable": True, "mac_last_seen_sec": None}


def test_websocket_multiplex_ndjson_and_binary(client):
    with client.websocket_connect(MAC, headers=KIN) as ws, ThreadPoolExecutor() as pool:
        ws.send_json({"type": "hello"})
        chat = pool.submit(client.get, PROXY + "chat/stream?cursor=2", headers={"X-Client-Request-Id": "sample"})
        first, empty = _request(ws)
        assert first["method"] == "GET"
        assert not empty and first["query"] == "cursor=2" and first["path"] == "chat/stream"
        assert first["headers"]["x-client-request-id"] == "sample"
        assert "authorization" not in first["headers"]
        chunks = [bytes([seq]) * 65536 for seq in range(4)]
        raw = b"".join(chunks)
        upload = pool.submit(client.post, PROXY + "hear", content=raw, headers={"Content-Type": "audio/wav"})
        second, body = _request(ws, chunks)
        assert second["method"] == "POST"
        assert body == raw and second["headers"]["content-type"] == "audio/wav"
        a, b = first["id"], second["id"]
        assert a != b
        _head(ws, a, **{"Content-Type": "application/x-ndjson"})
        ws.send_json({"type": "res_chunk", "id": a, "text": '{"n":1}\n'})
        ws.send_json({"type": "res_head", "id": b, "status": 206, "contentType": "application/octet-stream", "headers": {"Content-Range": "bytes 0-2/3"}})
        for seq, payload in enumerate((b"\xff\x00", b"a")):
            binary = encode_binary_frame(BIN_RES_CHUNK, UUID(b), seq, payload)
            assert binary == b"\x02" + UUID(b).bytes + seq.to_bytes(4, "big") + payload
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
            busy = client.get(PROXY + "home")
            assert busy.status_code == 503 and busy.json() == {"error": "relay_busy", "code": "relay_busy", "detail": "relay_busy", "retryable": True}
            with client.websocket_connect(MAC, headers=KIN) as new:
                assert old.receive()["type"] == "websocket.close"
                replaced = req.result(2)
                assert replaced.status_code == 503
                assert replaced.json() == {"error": "mac_offline", "code": "mac_offline", "detail": "mac_offline", "retryable": True, "mac_last_seen_sec": 0}
                old.close()
                pending = pool.submit(client.get, PROXY + "weather")
                _request(new)
            disconnected = pending.result(2)
            assert disconnected.status_code == 503
            assert disconnected.json() == {"error": "mac_offline", "code": "mac_offline", "detail": "mac_offline", "retryable": True, "mac_last_seen_sec": 0}
        clock.now += 9
        status = client.get(APP + "/status").json()
        assert not status["mac_online"] and status["mac_last_seen_sec"] == 9


def test_ws_timeout_and_error(make_app):
    app = make_app(relay_first_byte_timeout_sec=0.15)
    with TestClient(app, headers=PHONE) as client, client.websocket_connect(MAC, headers=KIN) as ws:
        with ThreadPoolExecutor() as pool:
            req = pool.submit(client.get, PROXY + "home")
            head, _ = _request(ws)
            timeout = req.result(2)
            assert timeout.status_code == 504 and timeout.json() == {"error": "relay_timeout", "code": "relay_timeout", "detail": "relay_timeout", "retryable": True}
            assert ws.receive_json() == {"type": "cancel", "reason": "first_byte_timeout", "id": head["id"]}
            req = pool.submit(client.get, PROXY + "home")
            head, _ = _request(ws)
            ws.send_json({"type": "res_err", "id": head["id"]})
            error = req.result(2)
            assert error.status_code == 502 and error.json() == {"error": "relay_error", "code": "relay_error", "retryable": True}


def test_long_poll_fallback(client):
    with ThreadPoolExecutor() as pool:
        poll = pool.submit(client.get, MAC + "/poll?wait=2", headers=KIN)
        _wait_for(lambda: client.get(APP + "/status").json()["mac_online"])
        req = pool.submit(client.post, PROXY + "app/chat/send?k=v", content=b"sample")
        frames = poll.result(3).json()["frames"]
        assert [f["type"] for f in frames] == ["req", "req_chunk", "req_end"]
        assert frames[0]["method"] == "POST"
        assert frames[0]["path"] == "app/chat/send"
        assert frames[0]["query"] == "k=v"
        req_id = frames[0]["id"]
        assert frames[1]["id"] == req_id and frames[1]["seq"] == 0
        assert frames[2]["id"] == req_id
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
        "studioActive": [
            {"roomId": "a", "tainted": True, "body": "private-body"},
            {"roomId": 7, "tainted": True}, {"room_id": 8, "tainted": True},
        ],
        "studioRoomTails": {
            "a": [{"text": "private-by-room-id"}],
            "7": [{"text": "private-numeric-7"}],
            "8": [{"text": "private-numeric-8"}],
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
        assert client.get(APP + "/status").json()["snapshot_rev"] == 9
        assert client.get(path).json()["rev"] == 9
        ws.send_json({"type": "hot_screen_push", "bundle": bundle})
        _wait_for(lambda: client.get(APP + "/status").json()["snapshot_rev"] == 7)
        response = client.get(path)
        assert response.status_code == 200
        for key in ("7", "8"):
            assert f"private-numeric-{key}" not in response.text
            assert key not in response.json()["studioRoomTails"]
        assert "private" not in response.text and "public" in response.text
        assert response.json()["capturedAt"] == CREATED and response.json()["extraField"]["kept"]
        assert response.headers["cache-control"] == "no-store"
        assert response.headers["x-kin-source"] == "vps-ephemeral-cache"
        assert client.get(path, params={"sinceRev": 7}).status_code == 304
        assert client.get(path, headers={"If-None-Match": response.headers["etag"]}).status_code == 304
        assert client.get(path, params={"sinceRev": 6}).status_code == 200
        ws.send_json({"type": "hot_screen_push", "bundle": {"rev": 8, "text": "例" * 45000}})
        assert ws.receive_json() == {"type": "error", "error": "invalid_frame"}
        assert client.get(APP + "/status").json()["snapshot_rev"] == 7

        updated = {"rev": 10, "dialogueTail": [{"text": "updated"}]}
        ws.send_json({"type": "hot_screen_push", "bundle": updated})
        _wait_for(lambda: client.get(APP + "/status").json()["snapshot_rev"] == 10)
        old_etag = response.headers["etag"]
        fresh = client.get(path, headers={"If-None-Match": old_etag})
        assert fresh.status_code == 200 and fresh.json() == updated
        assert fresh.headers["etag"] != old_etag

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


def test_hot_screen_dict_active_and_nested_room_ids(client):
    bundle = {
        "rev": 1,
        "studio_room_tails": {
            "7": [{"text": "private"}], "9": [{"text": "private-keyed"}], "1": [{"text": "public"}],
            "True": [{"text": "public"}], "None": [{"text": "public"}],
            "nested": [{key: i, "text": "private"} for key, i in (("id", 7), ("room_id", 7), ("roomId", "7"))],
        },
        "studio_active": {
            "rooms": [{"id": i, "tainted": True} for i in (7, True, None)],
            "9": {"tainted": True},
        },
    }
    pushed = client.post(MAC + "/respond", headers=KIN, json={"type": "hot_screen_push", "bundle": bundle})
    assert pushed.status_code == 200
    tails = client.get(APP + "/hot-screen").json()["studioRoomTails"]
    assert tails == {
        "1": [{"text": "public"}], "True": [{"text": "public"}], "None": [{"text": "public"}],
        "nested": [{"id": 7, "tainted": True}, {"room_id": 7, "tainted": True}, {"roomId": "7", "tainted": True}],
    }


@pytest.mark.parametrize("key", ["roomId", "room_id", "id"])
def test_room_redaction_is_independent_of_order_and_container(client, key):
    bundle = {
        "rev": 12,
        "studioActive": [{key: 7, "text": "private"}, {"id": 8, "text": "public"},
                         {"rooms": {"9": {"tainted": True, "id": "alias", "text": "private"}}}],
        "studioRoomTails": [
            {"roomId": "7", "text": "private"}, {"room_id": 9, "text": "private"},
            {key: 7, "tainted": True, "text": "private"}, {"id": "alias", "text": "private"},
            {"id": 8, "text": "public"},
        ],
    }
    assert client.post(MAC + "/respond", headers=KIN, json={"type": "hot_screen_push", "bundle": bundle}).is_success
    response = client.get(APP + "/hot-screen")
    assert response.status_code == 200 and "private" not in response.text
    active, tails = (response.json()[name] for name in ("studioActive", "studioRoomTails"))
    assert active[0] == {key: 7, "tainted": True}
    assert active[1] == tails[-1] == {"id": 8, "text": "public"}
    assert len(tails) == 5 and all(row["tainted"] for row in tails[:-1])


def test_alert_ring_redaction_cursor_wakeup_cap_and_ttl(client, clock, monkeypatch):
    path = APP + "/alerts"
    respond = MAC + "/respond"
    assert client.post(respond, headers=KIN, json=_alert(1)).is_success
    started = time.monotonic()
    idle = client.get(path + "/poll?since=1&wait=0.15")
    assert time.monotonic() - started >= 0.13
    assert idle.json() == {"alerts": [], "latest_alert_id": "1"}
    entered = Event()
    hub = client.app.state.relay_hub
    poll = hub.poll_alerts

    async def observe_poll(*args, **kwargs):
        entered.set()
        return await poll(*args, **kwargs)

    monkeypatch.setattr(hub, "poll_alerts", observe_poll)
    with ThreadPoolExecutor() as pool:
        waiting = pool.submit(client.get, path + "/poll?since=1&wait=10")
        assert entered.wait(1)
        assert not waiting.done()
        started = time.monotonic()
        assert client.post(respond, headers=KIN, json=_alert(2, True)).is_success
        result = waiting.result(1)
        assert time.monotonic() - started < 1
        assert result.json()["latest_alert_id"] == "2"
        assert "private-title" not in result.text
        assert [a["title_hint"] for a in result.json()["alerts"]] == ["工作室有件私密的事等你点头"]
    assert client.post(respond, headers=KIN, json=_alert(2)).is_success
    items = client.get(path).json()["alerts"]
    assert len(items) == 2 and items[0]["title_hint"] == "示例提醒"
    assert items[1]["tainted"] and items[1]["received_at"] == clock.now
    assert client.get(path + "?since=2").json() == {"alerts": [], "latest_alert_id": "2"}
    assert client.post(respond, headers=KIN, json={"frames": [_alert(i) for i in range(3, 53)]}).is_success
    capped = client.get(path + "?since=1").json()
    assert [a["alert_id"] for a in capped["alerts"]] == [str(i) for i in range(3, 53)]
    assert capped["latest_alert_id"] == "52"
    clock.now += 86400
    assert client.get(path).json() == capped
    clock.now += 1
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
    with ThreadPoolExecutor() as pool:
        poll = pool.submit(client.get, MAC + "/poll?wait=2", headers=KIN)
        _wait_for(lambda: client.get(APP + "/status").json()["mac_online"])
        req = pool.submit(client.post, PROXY + "chat/ephemeral", content=b"sample",
                          headers={"X-Kin-Ephemeral": "1"})
        head, chunk, end = poll.result(3).json()["frames"]
        assert head["type"] == "req" and head["ephemeral"] is True
        assert head["headers"]["x-kin-ephemeral"] == "1"
        assert base64.b64decode(chunk["data_b64"]) == b"sample"
        req_id = head["id"]
        assert end == {"type": "req_end", "id": req_id}
        frames = [
            {"type": "res_head", "id": req_id, "status": 200, "headers": {"Cache-Control": "public"}},
            {"type": "res_chunk", "id": req_id, "text": "sample-response"},
            {"type": "res_end", "id": req_id},
        ]
        assert client.post(MAC + "/respond", headers=KIN, json={"frames": frames}).status_code == 200
        response = req.result(2)
        assert response.status_code == 200 and response.text == "sample-response"
        assert response.headers["cache-control"] == "no-store"
        assert response.headers["x-kin-ephemeral"] == "1"
    diag = client.get("/api/v1/kin/diag", headers=KIN)
    assert diag.json()["events"] == [] and "private" not in diag.text and "ephemeral" not in diag.text


def test_scoped_upload_limits(client):
    async def streamed_upload():
        messages = asyncio.Queue()
        for more in (True, True, False):
            messages.put_nowait({"type": "http.request", "body": bytes(65536), "more_body": more})
        statuses = []

        async def send(message):
            if message["type"] == "http.response.start":
                statuses.append(message["status"])

        await client.app({
            "type": "http", "method": "POST", "scheme": "http", "path": PROXY + "app/chat/send",
            "query_string": b"", "headers": [(b"authorization", PHONE["Authorization"].encode())],
        }, messages.get, send)
        assert messages.empty()
        assert statuses == [413]

    client.portal.call(streamed_upload)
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
        clock.now += 1.9
        assert client.get(APP + "/status").status_code == 429
        clock.now += 0.1
        assert client.get(APP + "/status").status_code == 200
        assert client.get(APP + "/status").status_code == 429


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
        statuses = []
        messages = asyncio.Queue()
        messages.put_nowait({"type": "http.request", "body": b""})

        async def send(message):
            if message["type"] == "http.response.start":
                statuses.append(message["status"])

        task = asyncio.create_task(client.app({
            "type": "http", "method": "GET", "scheme": "http", "path": MAC + "/poll",
            "query_string": b"wait=10", "headers": [(b"authorization", KIN["Authorization"].encode())],
        }, messages.get, send))
        async with asyncio.timeout(2):
            while not client.app.state.relay_hub.is_mac_online():
                await asyncio.sleep(0.005)
            messages.put_nowait({"type": "http.disconnect"})
            await task
            assert statuses == [499]

    client.portal.call(drop_poll)
    assert not client.get(APP + "/status").json()["mac_online"]
    assert client.get(MAC + "/poll", headers=KIN).json() == {"frames": []}
    assert client.get(APP + "/status").json()["mac_online"] is True
    clock.now += 29
    assert client.get(APP + "/status").json()["mac_online"] is True
    clock.now += 2
    status = client.get(APP + "/status").json()
    assert status["mac_online"] is False and status["mac_last_seen_sec"] == 31
    offline = client.get(PROXY + "home")
    assert offline.status_code == 503
    assert offline.json() == {"error": "mac_offline", "code": "mac_offline", "detail": "mac_offline", "retryable": True, "mac_last_seen_sec": 31}


def test_tainted_studio_active_preserves_only_safe_status(client):
    bundle = {
        "rev": 21,
        "sessionId": "sess-1",
        "truncatedSections": ["pagesPreview"],
        "studioActive": [
            {
                "id": "w-priv",
                "tainted": True,
                "generation": 4,
                "state": "waiting",
                "needsApproval": True,
                "pendingApprovalCount": 2,
                "title": "secret-title",
                "summary": "secret-summary",
            },
            {
                "taskId": "other", "tainted": True, "state": "secret text",
                "generation": "secret-gen", "needsApproval": "secret-ask", "pendingApprovalCount": "secret-count",
            },
        ],
        "studioRoomTails": {"w-priv": [{"text": "secret-room-line"}], "other": [{"text": "secret-tail"}]},
    }
    assert client.post(MAC + "/respond", headers=KIN, json={"type": "hot_screen_push", "bundle": bundle}).is_success
    snap = client.get(APP + "/hot-screen").json()
    assert "secret" not in json.dumps(snap)
    assert snap["sessionId"] == "sess-1"
    assert snap["truncatedSections"] == ["pagesPreview"]
    assert snap["studioActive"] == [{
        "id": "w-priv",
        "tainted": True,
        "generation": 4,
        "state": "waiting",
        "needsApproval": True,
        "pendingApprovalCount": 2,
    }, {"taskId": "other", "tainted": True}]
    assert snap["studioRoomTails"] == {}


def test_res_err_preserves_status_and_host_detail(client):
    with client.websocket_connect(MAC, headers=KIN) as ws, ThreadPoolExecutor() as pool:
        req = pool.submit(client.post, PROXY + "work/answer", json={"allow": True})
        head, _ = _request(ws)
        ws.send_json({"type": "res_err", "id": head["id"], "status": 409, "code": "generation_conflict", "error": "任务已进入新一轮"})
        res = req.result(2)
        assert res.status_code == 409
        assert res.json() == {"error": "任务已进入新一轮", "code": "generation_conflict", "retryable": False}

        req = pool.submit(client.post, PROXY + "work/reply", json={})
        head, _ = _request(ws)
        ws.send_json({"type": "res_err", "id": head["id"], "ok": False, "code": "413", "detail": "上传内容过大"})
        res = req.result(2)
        assert res.status_code == 413
        assert res.json() == {"error": "上传内容过大", "code": "413", "retryable": False}


def test_ephemeral_path_alone_forces_private_response(client):
    path = PROXY + "chat/ephemeral"
    offline = client.post(path)
    assert offline.status_code == 503 and offline.headers.get("x-kin-ephemeral") == "1"
    with client.websocket_connect(MAC, headers=KIN) as ws, ThreadPoolExecutor() as pool:
        req = pool.submit(client.post, path, content=b"hi")
        head, _ = _request(ws)
        _head(ws, head["id"], **{"Cache-Control": "public"})
        _finish(ws, head["id"], "ok")
        res = req.result(2)
        assert head["ephemeral"] and head["headers"]["x-kin-ephemeral"] == "1"
        assert res.status_code == 200 and res.text == "ok"
        assert res.headers["x-kin-ephemeral"] == "1"
        assert res.headers["cache-control"] == "no-store"


def test_private_completion_alert_does_not_request_approval(client):
    frame = _alert(10, tainted=True)
    frame["alert"]["kind"] = "task_completed"
    assert client.post(MAC + "/respond", headers=KIN, json=frame).is_success
    alert, = client.get(APP + "/alerts").json()["alerts"]
    assert alert["kind"] == "task_completed" and alert["title_hint"] == "私密任务已结束"
    assert "private-title" not in json.dumps(alert)


def test_period_redaction_survives_both_alert_feeds(client):
    sensitive, ordinary = _alert("cycle"), _alert("other")
    sensitive["alert"].update(kind="proactive", purpose="period", titleHint="private-cycle", cycleId="c")
    ordinary["alert"].update(kind="proactive", purpose="other")
    assert client.post(MAC + "/respond", headers=KIN, json={"frames": [sensitive, ordinary]}).is_success
    for path in ("/alerts", "/alerts/poll?wait=0"):
        response = client.get(APP + path)
        assert "private-cycle" not in response.text
        period, other = response.json()["alerts"]
        assert (period["title_hint"], period["purpose"], period["cycle_id"]) == ("有一件私密的事", "period", "c")
        assert other["title_hint"] == "示例提醒"


def _pair(client, path, expected, **kwargs):
    response = client.post(path + "/pair", **kwargs)
    assert response.status_code == expected
    assert KIN_TOKEN not in response.text and KIN_TOKEN not in str(response.headers)
    assert response.headers["cache-control"] == "no-store"
    return response.json()


def test_pair_once(client, clock):
    client.headers.pop("Authorization")
    _pair(client, MAC, 401)
    _pair(client, MAC, 401, headers=PHONE)
    issued = _pair(client, MAC, 200, headers=KIN)
    assert issued == {"code": issued["code"], "expiresIn": 300}
    assert issued["code"] and PHONE_TOKEN not in issued["code"]
    body = {"code": issued["code"]}
    clock.now += 299
    assert _pair(client, APP, 200, json=body) == {"phoneToken": PHONE_TOKEN}
    _pair(client, APP, 401, json=body)
    expired = _pair(client, MAC, 200, headers=KIN)
    clock.now += 300
    _pair(client, APP, 401, json={"code": expired["code"]})


def test_pair_fails_closed_if_both_roles_have_the_same_secret(tmp_path):
    with TestClient(create_app(Settings(KIN_TOKEN, KIN_TOKEN, tmp_path / "bridge.db"))) as client:
        issued = _pair(client, MAC, 200, headers=KIN)
        _pair(client, APP, 401, json={"code": issued["code"]})


def test_redemption_lockout_does_not_consume_valid_code(make_app, clock):
    with TestClient(make_app(auth_max_failures=2, auth_lockout_sec=30)) as client:
        body = {"code": _pair(client, MAC, 200, headers=KIN)["code"]}
        for invalid in (KIN_TOKEN, "unknown"):
            _pair(client, APP, 401, json={"code": invalid})
        _pair(client, APP, 429, json=body)
        clock.now += 30
        assert _pair(client, APP, 200, json=body) == {"phoneToken": PHONE_TOKEN}


def test_concurrent_redemption_and_issuer_limit(make_app):
    with TestClient(make_app(app_rate_limit_burst=1)) as client:
        issued = _pair(client, MAC, 200, headers=KIN)
        _pair(client, MAC, 429, headers=KIN)
        start = Barrier(2, timeout=3)

        def redeem(_):
            start.wait()
            return client.post(APP + "/pair", json={"code": issued["code"]})

        with ThreadPoolExecutor(max_workers=2) as pool:
            responses = list(pool.map(redeem, range(2)))
        winner, loser = sorted(responses, key=lambda r: r.status_code)
        assert (winner.status_code, loser.status_code) == (200, 401)
        assert winner.json() == {"phoneToken": PHONE_TOKEN} and PHONE_TOKEN not in loser.text
        assert all(KIN_TOKEN not in r.text and r.headers["cache-control"] == "no-store" for r in responses)


def test_hot_screen_utf8_limit_before_redaction(make_app):
    # Let the entire envelope reach the snapshot validator.
    with TestClient(make_app(max_body_bytes=256 * 1024), headers=PHONE) as client:
        bundle = {"rev": 1, "text": ""}
        limit = 128 * 1024
        n, tail = divmod(limit - len(b'{"rev":1,"text":""}'), 3)
        bundle["text"] = "界" * n + "a" * tail

        def push(data):
            return client.post(MAC + "/respond", headers=KIN, json={"type": "hot_screen_push", "bundle": data})

        assert push(bundle).status_code == 200
        saved = client.get(APP + "/hot-screen")
        assert len(saved.content) == limit and saved.json() == bundle
        assert push({"rev": 2, "text": bundle["text"] + "x"}).status_code == 422
        assert push({"rev": 3, "studioActive": [{"tainted": True, "text": bundle["text"]}]}).status_code == 422
        assert client.get(APP + "/hot-screen").content == saved.content


def test_same_content_renews_snapshot(client, clock):
    hub = client.app.state.relay_hub
    hub.update_hot_screen({"rev": 1, "private": False})
    tag = hub.get_hot_screen().etag
    clock.now += 21000
    hub.update_hot_screen({"rev": 2, "capturedAt": CREATED, "etag": "new", "private": False})
    clock.now += 800
    cached = client.get(APP + "/hot-screen", headers={"If-None-Match": tag})
    assert cached.status_code == 304 and cached.headers["etag"] == tag
    assert client.get(APP + "/hot-screen").json()["capturedAt"] == CREATED
    assert hub.get_hot_screen().etag == tag
    assert hub.get_hot_screen().rev == 2
    hub.update_hot_screen({"rev": 2, "etag": tag, "private": True})
    path = APP + "/hot-screen?sinceRev=2"
    fresh = client.get(path, headers={"If-None-Match": tag})
    assert fresh.status_code == 200 and fresh.json()["private"]
    assert client.get(path).status_code == 200
    hub.update_hot_screen({"rev": 2, "etag": tag, "private": True})
    assert client.get(path).status_code == 200
    assert client.get(path, headers={"If-None-Match": fresh.headers["etag"]}).status_code == 304
    hub.update_hot_screen({"rev": 2, "etag": tag, "private": True, "dialogueTail": []})
    assert client.get(path, headers={"If-None-Match": tag}).status_code == 200


def test_reused_rev_after_an_intervening_snapshot_cannot_mask_redaction(client):
    path = APP + "/hot-screen"
    hub = client.app.state.relay_hub
    hub.update_hot_screen({"rev": 7, "studioActive": [{"id": "r", "text": "old-title"}]})
    old = client.get(path)
    assert "old-title" in old.text
    hub.update_hot_screen({"rev": 8, "studioActive": []})
    for rev in (7, 7, 8):
        hub.update_hot_screen({"rev": rev, "studioActive": [{"id": "r", "text": "old-title", "tainted": True}]})
        fresh = client.get(path, params={"sinceRev": rev})
        assert fresh.status_code == 200
        assert fresh.json()["studioActive"] == [{"id": "r", "tainted": True}]
        assert client.get(path, headers={"If-None-Match": old.headers["etag"]}).status_code == 200
        assert client.get(path, headers={"If-None-Match": fresh.headers["etag"]}).status_code == 304
    hub.update_hot_screen({"rev": 9, "studioActive": []})
    assert client.get(path, params={"sinceRev": 9}).status_code == 304


def test_chat_routes_stay_scoped_with_larger_media_limit(make_app):
    with TestClient(make_app(upload_max_bytes=8 * 1024 * 1024), headers=PHONE) as client:
        upload = PROXY + "app/chat/upload"
        assert client.post(upload, content=bytes(4 * 1024 * 1024 + 1)).status_code == 413
        assert client.get(upload).status_code == 403
        assert client.post(upload + "/other").status_code == 403
        assert client.post(PROXY + "operations/job").status_code == 403
        assert client.get(PROXY + "operations/job/other").status_code == 403


def test_attachment_ceiling_and_operation_passthrough(client):
    upload = PROXY + "app/chat/upload"
    maximum = bytes(4 * 1024 * 1024)
    assert client.post(upload, content=maximum + b"x").status_code == 413
    assert client.post(upload, content=iter([maximum, b"x"])).status_code == 413
    assert client.post(upload, content=maximum + b"x", headers={"Content-Length": "1"}).status_code == 413
    with client.websocket_connect(MAC, headers=KIN) as ws, ThreadPoolExecutor() as pool:
        request = pool.submit(client.post, upload + "?sessionId=s&filename=x.pdf", content=maximum,
                              headers={"Content-Type": "application/pdf"})
        head, data = _request(ws)
        assert head["path"] == "app/chat/upload" and head["headers"]["content-type"] == "application/pdf"
        assert head["query"] == "sessionId=s&filename=x.pdf" and data == maximum
        _head(ws, head["id"])
        _finish(ws, head["id"], '{"receiptId":"r","sessionId":"s"}')
        assert request.result(2).json()["receiptId"] == "r"

        request = pool.submit(client.post, PROXY + "impressions/refresh", json={"async": True, "requestId": "x"})
        head, body = _request(ws)
        assert json.loads(body)["async"] is True
        _head(ws, head["id"], 202)
        _finish(ws, head["id"], '{"accepted":true,"operationId":"x","state":"queued"}')
        result = request.result(2)
        assert result.status_code == 202 and result.json()["operationId"] == "x"
        for path in ("operations/x", "memory/sleep/archive", "memory/sleep/last", "work/resume"):
            call = client.post if path == "work/resume" else client.get
            request = pool.submit(call, PROXY + path)
            head, _ = _request(ws)
            assert head["path"] == path
            _head(ws, head["id"])
            _finish(ws, head["id"])
            assert request.result(2).is_success


def test_websocket_pong_and_other_stream_pass_a_full_queue(make_app):
    app = make_app(relay_max_queue_chunks=1, relay_ping_interval_sec=0.05, relay_pong_timeout_sec=0.25)
    with TestClient(app, headers=PHONE) as client, client.websocket_connect(MAC, headers=KIN) as ws:
        slow = client.portal.call(app.state.relay_hub.open_request)
        fast = client.portal.call(app.state.relay_hub.open_request)
        _head(ws, slow.req_id)
        ws.send_json({"type": "res_chunk", "id": slow.req_id, "text": "first"})
        _finish(ws, slow.req_id, "second")
        _head(ws, fast.req_id)
        _finish(ws, fast.req_id)
        for _ in range(2):
            assert ws.receive_json()["type"] == "ping"
            ws.send_json({"type": "pong"})
        assert fast.done.is_set() and not slow.done.is_set()

        async def read(stream):
            return [part async for part in stream.read()]

        assert client.portal.call(read, fast) == [b"ok"]
        assert client.portal.call(read, slow) == [b"first", b"second"]


async def test_slow_consumer_only_cancels_its_stream(make_app, monkeypatch):
    hub = make_app(relay_max_queue_chunks=1).state.relay_hub
    await hub.poll_mac_frames(0)
    slow, fast = hub.open_request(), hub.open_request()
    for stream in (slow, fast):
        await hub.handle_mac_frame({"type": "res_head", "id": stream.req_id})
    chunk = {"type": "res_chunk", "id": slow.req_id, "text": "full"}
    await hub.handle_mac_frame(chunk)
    wait_for = asyncio.wait_for

    async def short_wait(awaitable, timeout):
        assert timeout == 15.0
        return await wait_for(awaitable, timeout=0.01)

    with monkeypatch.context() as patch:
        patch.setattr(asyncio, "wait_for", short_wait)
        await hub.handle_mac_frame(chunk)
        await wait_for(slow.done.wait(), timeout=1)
    assert slow.done.is_set() and not fast.done.is_set()
    await hub.handle_mac_frame({"type": "pong"})
    await hub.handle_mac_frame({"type": "res_chunk", "id": fast.req_id, "text": "ok"})
    await hub.handle_mac_frame({"type": "res_end", "id": fast.req_id})
    assert [part async for part in fast.read()] == [b"ok"]
    await hub.close()
