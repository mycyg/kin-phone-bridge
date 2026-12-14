from __future__ import annotations

from typing import Literal
from pydantic import BaseModel, Field, model_validator

ChannelName = Literal["suck", "vibe", "ems"]
PatternType = Literal["wave", "pulse", "climb"]
ToyType = Literal["sosexy", "viotec_v217"]
ViotecKind = Literal["mode", "strength", "stop"]
CHANNELS: tuple[ChannelName, ...] = ("suck", "vibe", "ems")


class DeviceState(BaseModel):
    battery_pct: int = Field(..., ge=0, le=100)
    charging: bool = False
    charge_type: str = "none"  # none | ac | usb | wireless
    screen_on: bool = False
    locked: bool = True
    ringer_mode: str = "normal"  # normal | vibrate | silent
    dnd_active: bool = False
    network_type: str = "unknown"  # wifi | cellular | offline | unknown
    bt_audio_connected: bool = False
    bt_audio_name: str | None = None
    device_model: str | None = None


class ForegroundApp(BaseModel):
    label: str = Field(..., min_length=1, max_length=120)
    category: str = Field(default="other", max_length=40)


class AppUsageItem(BaseModel):
    label: str = Field(..., min_length=1, max_length=120)
    minutes: int = Field(..., ge=0, le=1440)
    category: str = Field(default="other", max_length=40)


class RecentUsageItem(BaseModel):
    label: str = Field(..., min_length=1, max_length=120)
    minutes: int = Field(..., ge=0, le=180)
    last_used_at: str = Field(..., min_length=4, max_length=64)


class UsageSummary(BaseModel):
    date: str = Field(..., min_length=8, max_length=16)
    total_screen_time_min: int = Field(default=0, ge=0, le=1440)
    unlock_count_today: int = Field(default=0, ge=0, le=10000)
    current_foreground_app: ForegroundApp | None = None
    top_apps_today: list[AppUsageItem] = Field(default_factory=list, max_length=30)
    recent_2h: list[RecentUsageItem] = Field(default_factory=list, max_length=30)
    late_night_minutes: int = Field(default=0, ge=0, le=480)
    usage_permission_granted: bool = True


class PhoneTelemetryIn(BaseModel):
    captured_at: str = Field(..., min_length=10, max_length=64)
    device: DeviceState
    usage: UsageSummary | None = None


class HealthSnapshotIn(BaseModel):
    """Reserved extension slot for direct phone/watch health uploads."""

    captured_at: str = Field(..., min_length=10, max_length=64)
    source: str = Field(default="unknown", max_length=64)
    payload: dict = Field(default_factory=dict)


class PatternSpec(BaseModel):
    type: PatternType
    high: int = Field(..., ge=0, le=100)
    low: int = Field(default=0, ge=0, le=100)
    period_ms: int = Field(default=4000, ge=500, le=60000)
    duration_sec: int | None = Field(default=None, ge=3, le=3600)

    @model_validator(mode="after")
    def _validate_bounds(self) -> "PatternSpec":
        if self.low > self.high:
            raise ValueError("low must be <= high")
        return self


class ToyChannelCaps(BaseModel):
    suck: int = Field(default=100, ge=0, le=100)
    vibe: int = Field(default=100, ge=0, le=100)
    ems: int = Field(default=40, ge=0, le=100)


class ViotecState(BaseModel):
    kind: ViotecKind = "stop"
    mode: int = Field(default=0, ge=0, le=9)
    mode1: int = Field(default=0, ge=0, le=9)
    gear: int = Field(default=1, ge=1, le=5)
    strength: int = Field(default=0, ge=0, le=255)
    duration_ms: int | None = Field(default=None, ge=100, le=180000)


class ToySessionStartIn(BaseModel):
    toy_type: ToyType = "sosexy"
    ble_connected: bool = False
    ble_name: str | None = Field(default=None, max_length=64)
    caps: ToyChannelCaps = Field(default_factory=ToyChannelCaps)
    device_model: str | None = Field(default=None, max_length=64)
    app_version: str | None = Field(default=None, max_length=32)


class ToySessionStopIn(BaseModel):
    reason: str = Field(default="user_stop", max_length=80)


class ToyManualStateIn(BaseModel):
    """Dirty-set delta sent from phone (human always wins)."""

    toy_type: ToyType | None = None
    suck: int | None = Field(default=None, ge=0, le=100)
    vibe: int | None = Field(default=None, ge=0, le=100)
    ems: int | None = Field(default=None, ge=0, le=100)
    patterns: dict[ChannelName, PatternSpec | None] | None = None
    viotec: ViotecState | None = None
    caps: ToyChannelCaps | None = None
    ble_connected: bool | None = None
    ble_name: str | None = Field(default=None, max_length=64)
    live_hr_bpm: int | None = Field(default=None, ge=25, le=240)
    reason: str | None = Field(default=None, max_length=80)


class DiagEventIn(BaseModel):
    event: str = Field(..., min_length=1, max_length=64)
    detail: str = Field(default="", max_length=240)
    ts: float | None = None
