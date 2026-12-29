from __future__ import annotations

from pathlib import Path
from httpx import ASGITransport, AsyncClient

from app.config import Settings
from app.main import create_app


PHONE_TOKEN = "test-phone-secret-token"
KIN_TOKEN = "test-kin-secret-token"


async def test_dual_mcp_endpoints_are_strictly_partitioned(tmp_path: Path):
    app = create_app(
        settings=Settings(
            phone_token=PHONE_TOKEN,
            kin_token=KIN_TOKEN,
            db_path=tmp_path / "bridge.db",
        )
    )
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
            headers = {"Authorization": f"Bearer {KIN_TOKEN}"}

            # Initialize /mcp/status
            init_s = await client.post(
                "/mcp/status",
                headers=headers,
                json={"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {}},
            )
            assert init_s.status_code == 200
            assert "mcp-session-id" in init_s.headers
            assert init_s.json()["result"]["serverInfo"]["name"] == "kin-phone-status"

            # Notification accepted with 202
            notif = await client.post(
                "/mcp/status",
                headers=headers,
                json={"jsonrpc": "2.0", "method": "notifications/initialized"},
            )
            assert notif.status_code == 202

            # List tools on /mcp/status -> ONLY read-only phone tools, NEVER toy tools
            list_s = await client.post(
                "/mcp/status",
                headers=headers,
                json={"jsonrpc": "2.0", "id": 2, "method": "tools/list"},
            )
            status_names = {t["name"] for t in list_s.json()["result"]["tools"]}
            assert status_names == {"phone_status", "phone_usage", "phone_location"}

            location = await client.post(
                "/mcp/control",
                headers=headers,
                json={"jsonrpc": "2.0", "id": 20, "method": "tools/call", "params": {"name": "phone_location"}},
            )
            assert location.json()["error"]["code"] == -32601

            # Attempting toy_set on /mcp/status must fail with -32601
            cross = await client.post(
                "/mcp/status",
                headers=headers,
                json={"jsonrpc": "2.0", "id": 3, "method": "tools/call", "params": {"name": "toy_set", "arguments": {"vibe": 20}}},
            )
            assert cross.json()["error"]["code"] == -32601

            # Attempting viotec_set on /mcp/status must also fail with -32601
            cross2 = await client.post(
                "/mcp/status",
                headers=headers,
                json={"jsonrpc": "2.0", "id": 31, "method": "tools/call", "params": {"name": "viotec_set", "arguments": {"mode": 1, "gear": 1}}},
            )
            assert cross2.json()["error"]["code"] == -32601

            # List tools on /mcp/control -> ONLY toy tools
            list_c = await client.post(
                "/mcp/control",
                headers=headers,
                json={"jsonrpc": "2.0", "id": 4, "method": "tools/list"},
            )
            control_names = {t["name"] for t in list_c.json()["result"]["tools"]}
            assert control_names == {"toy_status", "toy_set", "viotec_set", "toy_pattern", "toy_stop"}
