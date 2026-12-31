from __future__ import annotations

from datetime import datetime, timezone
import json
import uuid
from typing import Any

from fastapi import APIRouter, Depends, Request, Response
from fastapi.responses import JSONResponse

from .config import Settings
from .models import CHANNELS, HealthMetrics
from .routes_phone import require_kin_auth
from .storage import TelemetryStore, ToyOfflineError, ToySessionHub, iso_age_sec

MCP_PROTOCOL_VERSION = "2025-03-26"

CH_CN = {"suck": "吮吸", "vibe": "震动", "ems": "微电流"}
PAT_CN = {"wave": "波浪", "pulse": "脉冲", "climb": "攀升"}
RINGER_CN = {"normal": "响铃", "vibrate": "震动", "silent": "静音"}
NET_CN = {"wifi": "Wi-Fi", "cellular": "移动网络", "offline": "无网络", "unknown": "未知"}
CHARGE_CN = {"ac": "充电器", "usb": "USB", "wireless": "无线充", "ac_or_usb": "有线充"}


def _format_age(ts: float, now: float) -> str:
    sec = max(0, int(now - ts))
    if sec < 60:
        return "刚刚"
    if sec < 3600:
        return f"{sec // 60} 分钟前"
    hours = sec // 3600
    mins = (sec % 3600) // 60
    return f"{hours} 小时 {mins} 分钟前" if mins else f"{hours} 小时前"


def _format_duration_min(minutes: int) -> str:
    if minutes < 60:
        return f"{minutes} 分钟"
    h, m = divmod(minutes, 60)
    return f"{h} 小时 {m} 分钟" if m else f"{h} 小时"


def _format_toy_state(snap: dict[str, Any]) -> str:
    st = snap["state"]
    caps = snap["caps"]
    toy_type = snap.get("toy_type", "sosexy")
    lines = []
    if toy_type == "viotec_v217":
        if snap["toy_ready"]:
            name = snap.get("ble_name") or "VIOTEC V217 (广播)"
            lines.append(f"在线状态：已就绪（{name}，手机心跳 {snap['last_poll_age_sec']} 秒前）")
        elif snap["phone_online"]:
            lines.append("在线状态：手机已开启陪伴模式，但 VIOTEC V217 蓝牙广播尚未就绪。")
        else:
            lines.append("在线状态：未开启陪伴连接（手机当前离线/未开启）。")

        v = st.get("viotec") or {}
        kind = v.get("kind", "stop")
        if kind == "mode" and (v.get("mode", 0) > 0 or v.get("mode1", 0) > 0):
            m1_part = f" · 马达2 模式 {v['mode1']}" if v.get("mode1", 0) > 0 else ""
            lines.append(f"VIOTEC 状态：模式 {v.get('mode', 0)}{m1_part} · 档位 {v.get('gear', 1)}/5（安全上限 {caps['vibe']}%）")
        elif kind == "strength" and v.get("strength", 0) > 0:
            lines.append(f"VIOTEC 状态：滑屏强度 {v.get('strength', 0)}/255（安全上限 {caps['vibe']}%）")
        else:
            lines.append(f"VIOTEC 状态：已停止待机（安全上限 {caps['vibe']}%）")
    else:
        if snap["toy_ready"]:
            name = snap.get("ble_name") or "啵啵贝 Pro"
            lines.append(f"在线状态：已连接（{name}，手机心跳 {snap['last_poll_age_sec']} 秒前）")
        elif snap["phone_online"]:
            lines.append("在线状态：手机已开启陪伴模式，但啵啵贝 Pro 蓝牙尚未连上。")
        else:
            lines.append("在线状态：未开启陪伴连接（手机当前离线/未开启）。")

        lines.append(
            f"当前强度：吮吸 {st['suck']}/{caps['suck']} · 震动 {st['vibe']}/{caps['vibe']} · 微电流 {st['ems']}/{caps['ems']}"
        )

    pats = st.get("patterns") or {}
    active = []
    for ch in CHANNELS:
        p = pats.get(ch)
        if p:
            dur = f"限时{p['duration_sec']}s" if p.get("duration_sec") else "持续"
            active.append(
                f"{CH_CN[ch]}·{PAT_CN.get(p['type'], p['type'])}({p['low']}-{p['high']}, 周期{p['period_ms']}ms, {dur})"
            )
    lines.append("运行波形：" + (" / ".join(active) if active else "无"))

    hr = snap.get("live_hr")
    if hr:
        lines.append(f"手表实时心率：{hr['bpm']} bpm（{hr['age_sec']} 秒前）")
    return "\n".join(lines)


STATUS_TOOLS: list[dict[str, Any]] = [
    {
        "name": "phone_health",
        "description": "只读最近一次同步的健康数据，缺失项目不作推断。",
        "annotations": {"readOnlyHint": True},
        "inputSchema": {"type": "object", "additionalProperties": False, "properties": {
            "format": {"type": "string", "enum": ["text", "json"], "default": "text"}
        }},
    },
    {
        "name": "phone_location",
        "description": "只读查询手机最近同步的位置、定位精度和时效。",
        "inputSchema": {
            "type": "object",
            "properties": {
                "max_age_hours": {"type": "number", "minimum": 1, "maximum": 168},
            },
            "additionalProperties": False,
        },
    },
    {
        "name": "phone_status",
        "description": "查看用户手机最近一次同步的实时设备状态（电量、充电状态、亮屏/锁屏、勿扰/静音、网络、蓝牙耳机连接情况，以及游玩时的手表实时心率与数据同步时间）。只读，随时可查。",
        "inputSchema": {
            "type": "object",
            "properties": {
                "coarse": {"type": "boolean", "default": False, "description": "隐藏街道、地点和实时心率"},
                "format": {
                    "type": "string",
                    "enum": ["text", "json"],
                    "description": "返回格式：text（默认，中文说明）或 json（结构化状态，供主人状态推断）",
                }
            },
            "additionalProperties": False,
        },
    },
    {
        "name": "phone_usage",
        "description": "查看用户手机今天和最近 2 小时的应用使用情况（今日总亮屏时长、解锁次数、当前前台应用、常用 App 时长排行、最近 2 小时活动和凌晨熬夜时长）。只读，随时可查。",
        "inputSchema": {
            "type": "object",
            "properties": {
                "top_n": {
                    "type": "integer",
                    "minimum": 1,
                    "maximum": 20,
                    "description": "返回今日常用应用前几名，默认 8",
                },
                "format": {
                    "type": "string",
                    "enum": ["text", "json"],
                    "description": "返回格式：text（默认，中文说明）或 json（结构化统计，供主人状态推断）",
                },
            },
            "additionalProperties": False,
        },
    },
]

CONTROL_TOOLS: list[dict[str, Any]] = [
    {
        "name": "toy_status",
        "description": "查看当前陪伴模式选中的玩具（啵啵贝 Pro 或 VIOTEC V217）是否在线、蓝牙连接/广播状态、当前强度/模式档位与运行波形、本地安全上限，以及手表实时心率（如已开广播）。准备控制前先查一次。",
        "inputSchema": {
            "type": "object",
            "properties": {},
            "additionalProperties": False,
        },
    },
    {
        "name": "toy_set",
        "description": "直接设置啵啵贝 Pro 一个或多个通道的固定强度（0-100，设为 0 即停该通道；设置后会取消该通道正在跑的波形）。当手机选中 VIOTEC V217 时，设置 vibe(0-100) 也会自动映射到档位或停止；要精控 VIOTEC 的 9 种模式/档位/滑屏强度请优先用 viotec_set。仅在陪伴模式且蓝牙在线时生效，离线直接拒绝不缓存。",
        "inputSchema": {
            "type": "object",
            "properties": {
                "suck": {"type": "integer", "minimum": 0, "maximum": 100, "description": "吮吸强度 0-100"},
                "vibe": {"type": "integer", "minimum": 0, "maximum": 100, "description": "震动强度 0-100"},
                "ems": {"type": "integer", "minimum": 0, "maximum": 100, "description": "微电流强度 0-100（受手机安全上限保护）"},
            },
            "additionalProperties": False,
        },
    },
    {
        "name": "viotec_set",
        "description": "直接控制 VIOTEC V217 / 洛蒂（非连接 128-bit UUID BLE 广播）：支持『模式+档位』（mode 0-9，0=停，gear 1-5，可选第二马达 mode1 0-9；已实机验证）或『滑屏强度』（strength 0-255，0=停）。注意 V217 会锁存状态，用完务必设 0 或调 toy_stop 发出双停止帧。仅在手机选择 VIOTEC V217 且蓝牙广播就绪时生效。",
        "inputSchema": {
            "type": "object",
            "properties": {
                "mode": {"type": "integer", "minimum": 0, "maximum": 9, "description": "主马达模式 0-9（0=停止，1-9=内置模式；与 strength 二选一）"},
                "gear": {"type": "integer", "minimum": 1, "maximum": 5, "description": "档位 1-5（搭配 mode 使用，受手机安全上限钳位）"},
                "mode1": {"type": "integer", "minimum": 0, "maximum": 9, "description": "第二马达模式 0-9，默认 0"},
                "strength": {"type": "integer", "minimum": 0, "maximum": 255, "description": "滑屏强度 0-255（0=停止；与 mode/gear 二选一）"},
                "duration_ms": {"type": "integer", "minimum": 100, "maximum": 180000, "description": "可选广播持续毫秒数（默认模式 2000ms、滑屏 1000ms）"},
            },
            "additionalProperties": False,
        },
    },
    {
        "name": "toy_pattern",
        "description": "为当前玩具指定通道启动或关闭自动波形（啵啵贝 Pro 三通道独立并行；VIOTEC V217 走 vibe 通道低频广播节拍：wave 波浪 / pulse 脉冲 / climb 攀升 / off 关闭波形）。强烈建议设置 duration_sec 到点自动归零。",
        "inputSchema": {
            "type": "object",
            "properties": {
                "channel": {
                    "type": "string",
                    "enum": ["suck", "vibe", "ems"],
                    "description": "目标通道；type=off 时可省略表示关闭全部波形",
                },
                "type": {
                    "type": "string",
                    "enum": ["wave", "pulse", "climb", "off"],
                    "description": "波形类型或 off 关闭",
                },
                "high": {"type": "integer", "minimum": 0, "maximum": 100, "description": "峰值强度 0-100，默认 50"},
                "low": {"type": "integer", "minimum": 0, "maximum": 100, "description": "谷值强度 0-100，默认 0"},
                "period_ms": {
                    "type": "integer",
                    "minimum": 500,
                    "maximum": 60000,
                    "description": "一个波形周期的毫秒数，默认 4000",
                },
                "duration_sec": {
                    "type": "integer",
                    "minimum": 3,
                    "maximum": 3600,
                    "description": "持续秒数，到点自动将该通道归零并关闭波形",
                },
            },
            "required": ["type"],
            "additionalProperties": False,
        },
    },
    {
        "name": "toy_stop",
        "description": "立即停止当前玩具（啵啵贝 Pro 全部通道归零；VIOTEC V217 依次广播模式0与强度0双停止帧）并清除全部波形。",
        "inputSchema": {
            "type": "object",
            "properties": {},
            "additionalProperties": False,
        },
    },
]


def _valid_status_args(arguments: dict[str, Any]) -> bool:
    fmt = arguments.get("format", "text")
    return (arguments.keys() <= {"format", "coarse"} and fmt in ("text", "json")
            and isinstance(arguments.get("coarse", False), bool))


def _valid_usage_args(arguments: dict[str, Any]) -> bool:
    top_n = arguments.get("top_n", 8)
    fmt = arguments.get("format", "text")
    return (
        arguments.keys() <= {"top_n", "format"}
        and type(top_n) is int
        and 1 <= top_n <= 20
        and fmt in ("text", "json")
    )


def _telemetry_times(row: dict[str, Any], now: float) -> dict[str, Any]:
    return {
        "captured_at": row["captured_at"],
        "received_at": datetime.fromtimestamp(row["received_at"], timezone.utc).isoformat(),
        "telemetry_age_sec": iso_age_sec(row["captured_at"], now, row["received_at"]),
    }


async def _run_status_tool(
    name: str,
    arguments: dict[str, Any],
    store: TelemetryStore,
    hub: ToySessionHub,
    settings: Settings,
) -> tuple[str, bool]:
    now = hub._now()
    if name == "phone_health":
        row = await store.get_latest_health_snapshot()
        result = {"ok": False, "reason": "no_health", "payload": {}}
        text = "还没同步过健康数据。"
        if row:
            age = iso_age_sec(row["captured_at"], now, row["received_at"])
            metrics = {key: value for key, value in row["payload"].items()
                       if key in HealthMetrics.model_fields and value is not None}
            result = {"ok": True, "source": row["source"], "captured_at": row["captured_at"],
                      "age_sec": age, "stale": age > 86400, "payload": metrics}
            parts = []
            for key, label, unit in [
                ("steps", "步数", "步"), ("restingHeartRate", "静息心率", "次/分"),
                ("heartRate", "心率", "次/分"), ("oxygenSaturation", "血氧", "%"), ("stress", "压力", ""),
            ]:
                item = metrics.get(key)
                value = item.get("value") if isinstance(item, dict) else item
                if isinstance(value, (int, float)):
                    parts.append(f"{label} {value:g}{unit}")
            if isinstance(metrics.get("sleep"), dict) and isinstance(metrics["sleep"].get("durationMinutes"), int):
                parts.append("睡眠 " + _format_duration_min(metrics["sleep"]["durationMinutes"]))
            if isinstance(metrics.get("activity"), dict) and metrics["activity"].get("kind"):
                parts.append("活动 " + str(metrics["activity"]["kind"]))
            text = _format_age(now - age, now) + "的记录" + ("（已过期）" if result["stale"] else "")
            text += "，" + "，".join(parts) + "。" if parts else "里没有可读的指标。"
        return (json.dumps(result, ensure_ascii=False) if arguments.get("format") == "json" else text), False
    if name == "phone_location":
        max_age = arguments.get("max_age_hours", settings.location_max_age_hours)
        rec = await store.get_latest_location(max_age_hours=max_age, now=now)
        if not rec:
            return json.dumps({"ok": False, "reason": "no_location"}, ensure_ascii=False), False
        transport_age_sec = round(max(0.0, now - rec["received_at"]), 1)
        fix_age_sec = rec["fix_age_sec"]
        result = {
            "ok": True,
            **rec["location"],
            "captured_at": rec["captured_at"],
            "received_at": rec["received_at"],
            "fix_age_sec": fix_age_sec,
            "transport_age_sec": transport_age_sec,
            "age_sec": fix_age_sec,
            "stale": fix_age_sec > settings.location_stale_sec,
        }
        return json.dumps(result, ensure_ascii=False), False

    if name == "phone_status":
        fmt = arguments.get("format", "text")
        row = await store.get_latest_phone_telemetry()
        coarse = arguments.get("coarse", False)
        hide_hr = coarse or await store.health_revoked()
        snap = {} if hide_hr else await hub.status()
        if not row:
            if fmt == "json":
                if snap.get("live_hr"):
                    return json.dumps({"ok": True, "live_hr": snap["live_hr"]}), False
                return json.dumps({"ok": False, "reason": "no_telemetry"}, ensure_ascii=False), False
            return "手机还没有上报过状态快照（App 尚未同步）。", False
        dev = row["data"]["device"]
        if fmt == "json":
            tag = row["data"].get("context_tag")
            if coarse and tag in ("home", "office", "commute"):
                tag = None
            payload = {
                "ok": True,
                **_telemetry_times(row, now),
                "status": {"device": dev},
                **({"context_tag": tag} if tag else {}),
                **({} if hide_hr else {"live_hr": snap.get("live_hr")}),
            }
            return json.dumps(payload, ensure_ascii=False), False
        age = _format_age(row["received_at"], now)
        charge_text = (
            f"充电中（{CHARGE_CN.get(dev.get('charge_type', ''), dev.get('charge_type', '充电'))}）"
            if dev.get("charging")
            else "未充电"
        )
        screen_text = (
            "亮屏使用中"
            if dev.get("screen_on") and not dev.get("locked")
            else ("亮屏但锁屏" if dev.get("screen_on") else "已息屏")
        )
        ringer = RINGER_CN.get(dev.get("ringer_mode", "normal"), dev.get("ringer_mode", "未知"))
        dnd = "开启勿扰" if dev.get("dnd_active") else "未开勿扰"
        net = NET_CN.get(dev.get("network_type", "unknown"), dev.get("network_type", "未知"))
        bt = (
            f"已连蓝牙音频（{dev.get('bt_audio_name') or '耳机/音箱'}）"
            if dev.get("bt_audio_connected")
            else "未连蓝牙音频"
        )
        lines = [
            f"数据时间：{row['captured_at']}（{age}同步）",
            f"电量：{dev['battery_pct']}% · {charge_text}",
            f"屏幕：{screen_text}",
            f"声音：{ringer} · {dnd}",
            f"网络与音频：{net} · {bt}",
        ]
        if snap.get("live_hr"):
            hr = snap["live_hr"]
            lines.append(f"手表实时心率：{hr['bpm']} bpm（{hr['age_sec']} 秒前）")
        loc_rec = await store.get_latest_location(max_age_hours=settings.location_max_age_hours, now=now)
        if loc_rec:
            loc = loc_rec["location"]
            loc_age = _format_age(loc_rec["received_at"], now)
            fix_age = loc_rec["fix_age_sec"]
            stale_note = "，位置较旧" if fix_age > settings.location_stale_sec else ""
            place = "".join(p for p in (loc.get("city"), loc.get("district")) if p)
            fine = not coarse and loc.get("precision_mode") == "fine"
            if not place:
                mode = "精确定位" if fine else "粗定位"
                lines.append(f"位置：已同步（{mode}，{loc_age}同步，暂无地名解析{stale_note}）")
            elif fine:
                detail = f"{place} · {loc['street']}" if loc.get("street") else place
                lines.append(f"位置：{detail}（精确定位，{loc_age}同步{stale_note}）")
            else:
                lines.append(f"大致位置：{place}（粗定位，{loc_age}同步{stale_note}）")
        return "\n".join(lines), False

    if name == "phone_usage":
        top_n = arguments.get("top_n", 8)
        fmt = arguments.get("format", "text")
        row = await store.get_latest_phone_telemetry()
        if not row:
            if fmt == "json":
                return json.dumps({"ok": False, "reason": "no_telemetry"}, ensure_ascii=False), False
            return "手机还没有上报过应用使用统计。", False
        usage = row["data"].get("usage")
        age = _format_age(row["received_at"], now)
        if fmt == "json":
            times = _telemetry_times(row, now)
            if not usage:
                return json.dumps(
                    {"ok": False, "reason": "no_usage", "telemetry_age_sec": times["telemetry_age_sec"]},
                    ensure_ascii=False,
                ), False
            if usage.get("usage_permission_granted") is False:
                projected_usage = {"usage_permission_granted": False}
            else:
                projected_usage = {**usage, "top_apps_today": (usage.get("top_apps_today") or [])[:top_n]}
            return json.dumps(
                {"ok": True, **times, "usage": projected_usage},
                ensure_ascii=False,
            ), False
        if not usage:
            return f"最近一次快照（{age}同步）未包含应用使用数据。", False
        if not usage.get("usage_permission_granted", True):
            return f"手机端尚未授予「使用情况访问权限」，暂时无法统计应用时长（{age}同步）。", False

        lines = [
            f"统计日期：{usage['date']}（数据同步于 {age}）",
            f"今日亮屏总时长：{_format_duration_min(int(usage.get('total_screen_time_min', 0)))} · 解锁 {usage.get('unlock_count_today', 0)} 次",
        ]
        fg = usage.get("current_foreground_app")
        if fg:
            lines.append(f"同步时正在用：{fg['label']}")
        late = int(usage.get("late_night_minutes", 0))
        if late > 0:
            lines.append(f"凌晨（00:00-05:00）用机：{_format_duration_min(late)}")

        top_apps = (usage.get("top_apps_today") or [])[:top_n]
        if top_apps:
            lines.append(
                "今日常用应用："
                + "、".join(f"{a['label']} {_format_duration_min(int(a['minutes']))}" for a in top_apps)
            )
        recent = (usage.get("recent_2h") or [])[:8]
        if recent:
            lines.append(
                "最近 2 小时活跃："
                + "、".join(f"{r['label']} {r['minutes']}分钟" for r in recent)
            )
        return "\n".join(lines), False

    return f"未知工具：{name}", True


async def _run_control_tool(
    name: str,
    arguments: dict[str, Any],
    hub: ToySessionHub,
) -> tuple[str, bool]:
    if name == "toy_status":
        snap = await hub.status()
        return _format_toy_state(snap), False

    if name == "toy_set":
        try:
            snap, notes = await hub.kin_set_intensities(
                suck=arguments.get("suck"),
                vibe=arguments.get("vibe"),
                ems=arguments.get("ems"),
            )
        except (ToyOfflineError, ValueError) as exc:
            return str(exc), True
        prefix = "已下发强度。" + ("（" + "；".join(notes) + "）" if notes else "")
        return prefix + "\n" + _format_toy_state(snap), False

    if name == "viotec_set":
        try:
            snap, notes = await hub.kin_set_viotec(
                mode=arguments.get("mode"),
                mode1=arguments.get("mode1"),
                gear=arguments.get("gear"),
                strength=arguments.get("strength"),
                duration_ms=arguments.get("duration_ms"),
            )
        except (ToyOfflineError, ValueError) as exc:
            return str(exc), True
        prefix = "已下发 VIOTEC 广播指令。" + ("（" + "；".join(notes) + "）" if notes else "")
        return prefix + "\n" + _format_toy_state(snap), False

    if name == "toy_pattern":
        try:
            snap, notes = await hub.kin_set_pattern(
                channel=arguments.get("channel"),
                pattern_type=arguments.get("type", ""),
                high=arguments.get("high"),
                low=arguments.get("low"),
                period_ms=arguments.get("period_ms"),
                duration_sec=arguments.get("duration_sec"),
            )
        except (ToyOfflineError, ValueError) as exc:
            return str(exc), True
        prefix = "已更新波形。" + ("（" + "；".join(notes) + "）" if notes else "")
        return prefix + "\n" + _format_toy_state(snap), False

    if name == "toy_stop":
        snap = await hub.kin_stop_all()
        return "已下发全部停止归零。\n" + _format_toy_state(snap), False

    return f"未知工具：{name}", True


def _jsonrpc_ok(req_id: Any, result: dict[str, Any], headers: dict[str, str] | None = None) -> JSONResponse:
    return JSONResponse(
        {"jsonrpc": "2.0", "id": req_id, "result": result},
        headers=headers or {},
    )


def _jsonrpc_err(req_id: Any, code: int, message: str, status_code: int = 200) -> JSONResponse:
    return JSONResponse(
        {"jsonrpc": "2.0", "id": req_id, "error": {"code": code, "message": message}},
        status_code=status_code,
    )


async def _handle_mcp_request(
    request: Request,
    *,
    server_name: str,
    tools: list[dict[str, Any]],
    endpoint_kind: str,
) -> Response:
    try:
        body = await request.json()
    except Exception:
        return _jsonrpc_err(None, -32700, "Invalid JSON payload", status_code=400)

    if not isinstance(body, dict) or body.get("jsonrpc") != "2.0":
        return _jsonrpc_err(body.get("id") if isinstance(body, dict) else None, -32600, "Invalid JSON-RPC request", status_code=400)

    method = body.get("method")
    req_id = body.get("id")
    params = body.get("params") if isinstance(body.get("params"), dict) else {}

    # Notifications have no id -> return 202 Accepted
    if req_id is None and isinstance(method, str) and method.startswith("notifications/"):
        return Response(status_code=202)

    if method == "initialize":
        session_id = request.headers.get("mcp-session-id") or uuid.uuid4().hex
        return _jsonrpc_ok(
            req_id,
            {
                "protocolVersion": MCP_PROTOCOL_VERSION,
                "capabilities": {"tools": {}},
                "serverInfo": {"name": server_name, "version": "0.1.0"},
            },
            headers={"Mcp-Session-Id": session_id},
        )

    if method == "ping":
        return _jsonrpc_ok(req_id, {})

    if method == "tools/list":
        return _jsonrpc_ok(req_id, {"tools": tools})

    if method == "tools/call":
        tool_name = params.get("name")
        arguments = params.get("arguments", {})
        if not isinstance(tool_name, str) or not isinstance(arguments, dict):
            return _jsonrpc_err(req_id, -32602, "Invalid tool call params")

        tool = next((t for t in tools if t["name"] == tool_name), None)
        if tool is None:
            return _jsonrpc_err(req_id, -32601, f"Unknown tool: {tool_name}")

        store: TelemetryStore = request.app.state.store
        hub: ToySessionHub = request.app.state.hub
        if endpoint_kind == "status":
            if tool_name == "phone_health" and (
                arguments.keys() - {"format"} or arguments.get("format", "text") not in ("text", "json")
            ):
                return _jsonrpc_err(req_id, -32602, "Invalid phone_health arguments")
            if tool_name == "phone_status" and not _valid_status_args(arguments):
                return _jsonrpc_err(req_id, -32602, "Invalid phone_status arguments")
            if tool_name == "phone_usage" and not _valid_usage_args(arguments):
                return _jsonrpc_err(req_id, -32602, "Invalid phone_usage arguments")
            if tool_name == "phone_location":
                age = arguments.get("max_age_hours")
                if arguments.keys() - {"max_age_hours"} or (
                    "max_age_hours" in arguments and (type(age) not in (int, float) or not 1 <= age <= 168)
                ):
                    return _jsonrpc_err(req_id, -32602, "Invalid phone_location arguments")
            text, is_error = await _run_status_tool(tool_name, arguments, store, hub, request.app.state.settings)
        else:
            schema = tool["inputSchema"]
            extra = arguments.keys() - schema["properties"].keys()
            missing = set(schema.get("required", ())) - arguments.keys()
            if extra or missing or None in arguments.values():
                return _jsonrpc_err(req_id, -32602, f"Invalid {tool_name} arguments")
            for key, value in arguments.items():
                rule = schema["properties"][key]
                if rule["type"] == "integer":
                    valid = type(value) is int and rule["minimum"] <= value <= rule["maximum"]
                else:
                    valid = value in rule["enum"]
                if not valid:
                    text, is_error = f"Invalid {tool_name} argument: {key}", True
                    break
            else:
                text, is_error = await _run_control_tool(tool_name, arguments, hub)

        return _jsonrpc_ok(
            req_id,
            {
                "content": [{"type": "text", "text": text}],
                "isError": is_error,
            },
        )

    return _jsonrpc_err(req_id, -32601, f"Method not found: {method}")


router = APIRouter()


@router.post("/mcp/status", dependencies=[Depends(require_kin_auth)])
async def mcp_status_post(request: Request) -> Response:
    return await _handle_mcp_request(
        request,
        server_name="kin-phone-status",
        tools=STATUS_TOOLS,
        endpoint_kind="status",
    )


@router.delete("/mcp/status", dependencies=[Depends(require_kin_auth)])
async def mcp_status_delete() -> dict:
    return {"ok": True}


@router.post("/mcp/control", dependencies=[Depends(require_kin_auth)])
async def mcp_control_post(request: Request) -> Response:
    return await _handle_mcp_request(
        request,
        server_name="kin-phone-control",
        tools=CONTROL_TOOLS,
        endpoint_kind="control",
    )


@router.delete("/mcp/control", dependencies=[Depends(require_kin_auth)])
async def mcp_control_delete() -> dict:
    return {"ok": True}
