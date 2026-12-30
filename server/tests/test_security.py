from __future__ import annotations

from pathlib import Path
from secrets import token_hex
import pytest
from httpx import ASGITransport, AsyncClient

from app.config import Settings
from app.main import create_app
from app.security import parse_cidrs


PHONE_TOKEN = token_hex(16)
KIN_TOKEN = token_hex(16)


class FakeClock:
    def __init__(self, start: float = 1_700_000_000.0) -> None:
        self.now = start

    def __call__(self) -> float:
        return self.now

    def advance(self, seconds: float) -> None:
        self.now += seconds


async def test_docs_disabled_security_headers_and_no_cors(tmp_path: Path):
    app = create_app(
        settings=Settings(
            phone_token=PHONE_TOKEN,
            kin_token=KIN_TOKEN,
            db_path=tmp_path / "bridge.db",
            debug_docs=False,
        )
    )
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
            for path in ("/docs", "/redoc", "/openapi.json"):
                r = await client.get(path)
                assert r.status_code == 404

            hz = await client.get("/healthz")
            assert hz.status_code == 200
            assert hz.headers["x-content-type-options"] == "nosniff"
            assert hz.headers["x-frame-options"] == "DENY"
            assert hz.headers["cache-control"] == "no-store"
            assert "access-control-allow-origin" not in hz.headers
            origin = {"Origin": "https://evil.example"}
            cross = await client.get("/healthz", headers=origin)
            assert cross.status_code == 200
            responses = [hz, cross]
            for path, method in (("/healthz", "GET"), ("/mcp/status", "POST")):
                responses.append(await client.options(path, headers={
                    **origin, "Access-Control-Request-Method": method,
                    "Access-Control-Request-Headers": "Authorization",
                }))
            for response in responses:
                assert not any(key.startswith("access-control-allow-") for key in response.headers)


async def test_auth_bruteforce_lockout_and_recovery(tmp_path: Path):
    clock = FakeClock()
    app = create_app(
        settings=Settings(
            phone_token=PHONE_TOKEN,
            kin_token=KIN_TOKEN,
            db_path=tmp_path / "bridge.db",
            auth_max_failures=3,
            auth_window_sec=60.0,
            auth_lockout_sec=120.0,
        ),
        clock=clock,
    )
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
            for _ in range(3):
                r = await client.post(
                    "/mcp/control",
                    headers={"Authorization": f"Bearer {token_hex(16)}"},
                    json={"jsonrpc": "2.0", "id": 1, "method": "tools/list"},
                )
                assert r.status_code == 401

            # 4th request locked out with 429 even if using valid token
            locked = await client.post(
                "/mcp/control",
                headers={"Authorization": f"Bearer {KIN_TOKEN}"},
                json={"jsonrpc": "2.0", "id": 1, "method": "tools/list"},
            )
            assert locked.status_code == 429
            assert "retry-after" in locked.headers

            async def attempt(token):
                return await client.post(
                    "/mcp/control", headers={"Authorization": f"Bearer {token}"},
                    json={"jsonrpc": "2.0", "id": 1, "method": "tools/list"},
                )

            clock.advance(119)
            remaining = await attempt(KIN_TOKEN)
            assert remaining.status_code == 429
            assert 0 < int(remaining.headers["retry-after"]) < int(locked.headers["retry-after"])
            clock.advance(1)
            assert (await attempt(KIN_TOKEN)).status_code == 200

            # The first two failures must age out before the third.
            for _ in range(2):
                assert (await attempt(PHONE_TOKEN)).status_code == 401
                clock.advance(61)
            assert (await attempt(PHONE_TOKEN)).status_code == 401
            assert (await attempt(KIN_TOKEN)).status_code == 200

            # A successful request clears failures still inside the window.
            for _ in range(2):
                assert (await attempt(PHONE_TOKEN)).status_code == 401
                assert (await attempt(PHONE_TOKEN)).status_code == 401
                assert (await attempt(KIN_TOKEN)).status_code == 200


async def test_payload_size_limit_and_cidr_allowlist(tmp_path: Path):
    app = create_app(
        settings=Settings(
            phone_token=PHONE_TOKEN,
            kin_token=KIN_TOKEN,
            db_path=tmp_path / "bridge.db",
            max_body_bytes=1024,
            trust_proxy_headers=True,
            kin_allow_cidrs=parse_cidrs("100.64.0.0/10"),
        )
    )
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
            # Oversized payload rejected with 413
            big = "x" * 2048
            r_big = await client.post(
                "/api/v1/diag",
                headers={"Authorization": f"Bearer {PHONE_TOKEN}"},
                content=f'{{"event":"test","detail":"{big}"}}',
            )
            assert r_big.status_code == 413

            # CIDR block: non-tailscale IP blocked with 403
            r_deny = await client.post(
                "/mcp/status",
                headers={
                    "Authorization": f"Bearer {KIN_TOKEN}",
                    "X-Forwarded-For": "203.0.113.9",
                },
                json={"jsonrpc": "2.0", "id": 1, "method": "tools/list"},
            )
            assert r_deny.status_code == 403

            # Tailscale IP allowed
            r_allow = await client.post(
                "/mcp/status",
                headers={
                    "Authorization": f"Bearer {KIN_TOKEN}",
                    "X-Forwarded-For": "100.88.12.34",
                },
                json={"jsonrpc": "2.0", "id": 1, "method": "tools/list"},
            )
            assert r_allow.status_code == 200

            async def forwarded(peer, hops):
                return await peer.post(
                    "/mcp/status",
                    headers={"Authorization": f"Bearer {KIN_TOKEN}", "X-Forwarded-For": hops},
                    json={"jsonrpc": "2.0", "id": 2, "method": "tools/list"},
                )

            assert (await forwarded(client, "100.88.12.34, 203.0.113.9")).status_code == 403
            assert (await forwarded(client, "203.0.113.9, 100.88.12.34")).status_code == 200
            transport = ASGITransport(app=app, client=("203.0.113.5", 1234))
            async with AsyncClient(transport=transport, base_url="http://test") as untrusted:
                assert (await forwarded(untrusted, "100.88.12.34")).status_code == 403


def test_from_env_rejects_short_or_identical_tokens(monkeypatch):
    monkeypatch.setenv("BRIDGE_PHONE_TOKEN", "short")
    monkeypatch.setenv("BRIDGE_KIN_TOKEN", "also-short")
    with pytest.raises(RuntimeError, match="at least 24"):
        Settings.from_env()

    for phone_len, kin_len in ((23, 24), (24, 23)):
        monkeypatch.setenv("BRIDGE_PHONE_TOKEN", "p" * phone_len)
        monkeypatch.setenv("BRIDGE_KIN_TOKEN", "k" * kin_len)
        with pytest.raises(RuntimeError, match="at least 24"):
            Settings.from_env()

    monkeypatch.setenv("BRIDGE_PHONE_TOKEN", "p" * 24)
    monkeypatch.setenv("BRIDGE_KIN_TOKEN", "k" * 24)
    settings = Settings.from_env()
    assert settings.phone_token == "p" * 24 and settings.kin_token == "k" * 24

    same = "a" * 32
    monkeypatch.setenv("BRIDGE_PHONE_TOKEN", same)
    monkeypatch.setenv("BRIDGE_KIN_TOKEN", same)
    with pytest.raises(RuntimeError, match="distinct"):
        Settings.from_env()
