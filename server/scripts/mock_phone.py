#!/usr/bin/env python3
"""Simulate an Android phone + 啵啵贝 Pro + Watch BLE HR against the VPS server for local E2E testing."""

from __future__ import annotations

import argparse
from datetime import datetime, timezone, timedelta
import json
import signal
import sys
import time
import urllib.error
import urllib.request

CST = timezone(timedelta(hours=8))


def req_json(url: str, token: str, method: str = "GET", body: dict | None = None, timeout: float = 30.0) -> dict:
    data = json.dumps(body).encode("utf-8") if body is not None else None
    headers = {"Authorization": f"Bearer {token}"}
    if data is not None:
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def push_sample_telemetry(base: str, token: str) -> None:
    now = datetime.now(CST)
    payload = {
        "captured_at": now.isoformat(timespec="seconds"),
        "device": {
            "battery_pct": 76,
            "charging": False,
            "charge_type": "none",
            "screen_on": True,
            "locked": False,
            "ringer_mode": "vibrate",
            "dnd_active": False,
            "network_type": "wifi",
            "bt_audio_connected": True,
            "bt_audio_name": "Xiaomi Buds",
            "device_model": "Android Phone (Mock)",
        },
        "usage": {
            "date": now.strftime("%Y-%m-%d"),
            "total_screen_time_min": 215,
            "unlock_count_today": 42,
            "current_foreground_app": {"label": "微信", "category": "social"},
            "top_apps_today": [
                {"label": "微信", "minutes": 68, "category": "social"},
                {"label": "哔哩哔哩", "minutes": 52, "category": "video"},
                {"label": "小红书", "minutes": 29, "category": "social"},
            ],
            "recent_2h": [
                {"label": "哔哩哔哩", "minutes": 24, "last_used_at": now.isoformat(timespec="seconds")},
                {"label": "微信", "minutes": 16, "last_used_at": now.isoformat(timespec="seconds")},
            ],
            "late_night_minutes": 18,
            "usage_permission_granted": True,
        },
    }
    res = req_json(f"{base}/api/v1/telemetry/phone", token, method="POST", body=payload, timeout=10.0)
    print(f"[telemetry] pushed: {res}")


def main() -> None:
    parser = argparse.ArgumentParser(description="Mock Android phone + 啵啵贝 Pro client")
    parser.add_argument("--server", default="http://127.0.0.1:8780", help="Bridge server base URL")
    parser.add_argument("--token", required=True, help="BRIDGE_PHONE_TOKEN")
    parser.add_argument("--live-hr", type=int, default=84, help="Simulated Watch S5 live HR bpm (0 to disable)")
    parser.add_argument("--once", action="store_true", help="Push telemetry once and exit")
    args = parser.parse_args()

    base = args.server.rstrip("/")
    push_sample_telemetry(base, args.token)
    if args.once:
        return

    running = True

    def handle_sig(_sig, _frame):
        nonlocal running
        running = False

    signal.signal(signal.SIGINT, handle_sig)
    signal.signal(signal.SIGTERM, handle_sig)

    start = req_json(
        f"{base}/api/v1/toy/session/start",
        args.token,
        method="POST",
        body={
            "ble_connected": True,
            "ble_name": "SOSEXY (Mock)",
            "caps": {"suck": 100, "vibe": 100, "ems": 40},
            "device_model": "Android Phone (Mock)",
            "app_version": "0.1.0-mock",
        },
        timeout=10.0,
    )
    rev = start["rev"]
    print(f"[toy] session started rev={rev}, waiting for commands (Ctrl+C to stop)...")

    try:
        while running:
            hr_part = f"&live_hr={args.live_hr}" if args.live_hr > 0 else ""
            try:
                snap = req_json(
                    f"{base}/api/v1/toy/poll?wait=15&since={rev}&ble=1{hr_part}",
                    args.token,
                    timeout=22.0,
                )
            except urllib.error.URLError as exc:
                print(f"[poll] network error: {exc}, retry in 2s")
                time.sleep(2)
                continue
            if snap["rev"] != rev:
                rev = snap["rev"]
                st = snap["state"]
                print(
                    f"[toy] rev={rev} by={st['updated_by']} -> suck={st['suck']} vibe={st['vibe']} ems={st['ems']} patterns={st['patterns']}"
                )
    finally:
        try:
            req_json(f"{base}/api/v1/toy/session/stop", args.token, method="POST", body={"reason": "mock_exit"}, timeout=5.0)
            print("[toy] session stopped cleanly.")
        except Exception as exc:
            print(f"[toy] stop failed: {exc}", file=sys.stderr)


if __name__ == "__main__":
    main()
