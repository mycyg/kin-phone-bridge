from __future__ import annotations

from typing import Literal
from datetime import date as Date
from pydantic import AwareDatetime, NonNegativeInt, StrictInt
from pydantic import BaseModel, ConfigDict, Field, model_validator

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


LocationPrecision = Literal["coarse", "fine"]
LocationProvider = Literal["fused", "gps", "network", "passive", "unknown"]


class LocationState(BaseModel):
    lat: float = Field(..., ge=-90.0, le=90.0)
    lon: float = Field(..., ge=-180.0, le=180.0)
    precision_mode: LocationPrecision = "coarse"
    provider: LocationProvider = "unknown"
    accuracy_m: int | None = Field(default=None, ge=0, le=100000)
    city: str | None = Field(default=None, max_length=80)
    district: str | None = Field(default=None, max_length=80)
    street: str | None = Field(default=None, max_length=120)
    poi: str | None = Field(default=None, max_length=120)
    tz: str = Field(..., min_length=2, max_length=64)
    updated_at: str = Field(..., min_length=10, max_length=64)

    @model_validator(mode="after")
    def _enforce_coarse_strip(self) -> "LocationState":
        if self.precision_mode == "coarse":
            self.street = None
            self.poi = None
        return self


LocationStatus = Literal["available", "unavailable", "permission_denied", "off"]


class PhoneTelemetryIn(BaseModel):
    captured_at: str = Field(..., min_length=10, max_length=64)
    device: DeviceState
    usage: UsageSummary | None = None
    location: LocationState | None = None
    location_status: LocationStatus | None = None
    context_tag: Literal["home", "office", "commute", "sleep-prep", "busy", "available"] | None = None

    @model_validator(mode="after")
    def _strip_revoked_location(self) -> "PhoneTelemetryIn":
        if self.location_status in ("off", "permission_denied"):
            self.location = None
            if self.context_tag in ("home", "office", "commute"):
                self.context_tag = None
        return self


AlertKind = Literal["proactive", "approval", "question", "weather_warn", "task_completed"]


class HotScreenBundleIn(BaseModel):
    model_config = ConfigDict(extra="allow", populate_by_name=True)

    rev: int = Field(..., ge=1)
    etag: str | None = Field(default=None, max_length=128)
    captured_at: str | None = Field(default=None, max_length=64, alias="capturedAt")
    session_id: str | None = Field(default=None, max_length=128, alias="sessionId")
    truncated_sections: list[str] | None = Field(default=None, alias="truncatedSections")
    dialogue_tail: list | dict | None = Field(default=None, alias="dialogueTail")
    calendar_7d: list | dict | None = Field(default=None, alias="calendar7d")
    pages_preview: list | dict | None = Field(default=None, alias="pagesPreview")
    studio_active: list | dict | None = Field(default=None, alias="studioActive")
    studio_room_tails: list | dict | None = Field(default=None, alias="studioRoomTails")


class AlertPushIn(BaseModel):
    model_config = ConfigDict(populate_by_name=True)

    alert_id: str = Field(..., min_length=1, max_length=64, alias="alertId")
    kind: AlertKind
    created_at: str = Field(..., min_length=10, max_length=64, alias="createdAt")
    title_hint: str | None = Field(default=None, max_length=160, alias="titleHint")
    target_id: str | None = Field(default=None, max_length=80, alias="targetId")
    tainted: bool = False
    purpose: Literal["period", "other"] | None = None
    cycle_id: str | None = Field(default=None, max_length=80, alias="cycleId")


class AppStatusOut(BaseModel):
    vps_ok: bool = True
    mac_online: bool = False
    mac_last_seen_sec: float | None = None
    snapshot_rev: int = 0
    latest_alert_id: str | None = None


class PairRequest(BaseModel):
    code: str = Field(max_length=128)


class Metric(BaseModel, extra="forbid"):
    value: float = Field(strict=True, ge=0, allow_inf_nan=False)
    sampledAt: AwareDatetime


class Oxygen(Metric):
    value: float = Field(strict=True, ge=0, le=100)


class Steps(Metric):
    value: StrictInt = Field(ge=0)
    date: Date


class Interval(BaseModel, extra="forbid"):
    start: AwareDatetime
    end: AwareDatetime

    @model_validator(mode="after")
    def ordered(self):
        if self.end < self.start:
            raise ValueError("end precedes start")
        return self


class Sleep(Interval):
    durationMinutes: NonNegativeInt
    sampledAt: AwareDatetime


class Activity(Interval):
    kind: str = Field(min_length=1, max_length=64)


class HealthMetrics(BaseModel, extra="forbid"):
    steps: Steps | StrictInt | None = None  # Earlier clients send a daily count.
    sleep: Sleep | None = None
    restingHeartRate: Metric | None = None
    heartRate: Metric | None = None
    oxygenSaturation: Oxygen | None = None
    stress: Metric | None = None
    activity: Activity | None = None

    @model_validator(mode="after")
    def check_metrics(self):
        if (isinstance(self.steps, int) and self.steps < 0) or not self.model_dump(exclude_none=True):
            raise ValueError("Expected at least one valid health metric")
        return self


class HealthSnapshotIn(BaseModel):
    captured_at: AwareDatetime
    source: str = Field(default="unknown", min_length=1, max_length=64)
    payload: HealthMetrics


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
