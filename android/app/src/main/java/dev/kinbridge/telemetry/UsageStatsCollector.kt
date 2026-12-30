package dev.kinbridge.telemetry

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Process
import dev.kinbridge.network.AppUsageItemDto
import dev.kinbridge.network.ForegroundAppDto
import dev.kinbridge.network.RecentUsageItemDto
import dev.kinbridge.network.UsageSummaryDto
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class RawUsageEvent(
    val packageName: String,
    val eventType: Int,
    val timestampMs: Long,
)

/**
 * Accurate app usage aggregator built on `UsageStatsManager.queryEvents()` rather than coarse
 * `queryUsageStats()` daily buckets. Strips Standard Android system shell packages and user-defined
 * privacy blacklist packages locally on device so private apps never leave the phone.
 */
object UsageStatsCollector {
    const val EV_RESUMED = UsageEvents.Event.ACTIVITY_RESUMED
    const val EV_PAUSED = UsageEvents.Event.ACTIVITY_PAUSED
    const val EV_STOPPED = UsageEvents.Event.ACTIVITY_STOPPED
    const val EV_SCREEN_NON_INTERACTIVE = UsageEvents.Event.SCREEN_NON_INTERACTIVE
    const val EV_KEYGUARD_HIDDEN = UsageEvents.Event.KEYGUARD_HIDDEN

    val SYSTEM_SHELL_PACKAGES: Set<String> = setOf(
        "android",
        "com.android.systemui",
        "com.google.android.apps.nexuslauncher",
        "com.sec.android.app.launcher",
        "com.android.settings",
        "com.android.systemui.aod",
        "com.miui.home", "com.miui.securitycenter", "com.miui.guardprovider",
        "com.miui.aod", "com.xiaomi.misettings", "dev.kinbridge.debug",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
        "com.android.launcher",
        "com.android.launcher3",
        "dev.kinbridge",
    )

    fun hasUsagePermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun collect(
        context: Context,
        blacklist: Set<String>,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis(),
    ): UsageSummaryDto {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        if (!hasUsagePermission(context)) {
            return UsageSummaryDto(
                date = today.toString(),
                totalScreenTimeMin = 0,
                unlockCountToday = 0,
                usagePermissionGranted = false,
            )
        }

        val dayStartMs = today.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val eventsCursor = usm.queryEvents(dayStartMs, nowMs)
        val rawEvents = mutableListOf<RawUsageEvent>()
        val holder = UsageEvents.Event()
        while (eventsCursor.hasNextEvent()) {
            eventsCursor.getNextEvent(holder)
            rawEvents += RawUsageEvent(
                packageName = holder.packageName.orEmpty(),
                eventType = holder.eventType,
                timestampMs = holder.timeStamp,
            )
        }

        val pm = context.packageManager
        val labelCache = mutableMapOf<String, Pair<String, String>>()
        val resolver: (String) -> Pair<String, String> = { pkg ->
            labelCache.getOrPut(pkg) {
                runCatching {
                    val info = pm.getApplicationInfo(pkg, 0)
                    val label = pm.getApplicationLabel(info)?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: pkg
                    val category = when (info.category) {
                        ApplicationInfo.CATEGORY_GAME -> "game"
                        ApplicationInfo.CATEGORY_AUDIO -> "audio"
                        ApplicationInfo.CATEGORY_VIDEO -> "video"
                        ApplicationInfo.CATEGORY_SOCIAL -> "social"
                        ApplicationInfo.CATEGORY_NEWS -> "news"
                        ApplicationInfo.CATEGORY_PRODUCTIVITY -> "productivity"
                        ApplicationInfo.CATEGORY_MAPS -> "maps"
                        else -> "other"
                    }
                    label to category
                }.getOrDefault(pkg to "other")
            }
        }

        return aggregateUsageEvents(
            events = rawEvents,
            dayStartMs = dayStartMs,
            nowMs = nowMs,
            today = today,
            zoneId = zoneId,
            blacklist = blacklist,
            labelResolver = resolver,
        )
    }

    /** Pure deterministic aggregator covered by JVM unit tests. */
    fun aggregateUsageEvents(
        events: List<RawUsageEvent>,
        dayStartMs: Long,
        nowMs: Long,
        today: LocalDate,
        zoneId: ZoneId,
        blacklist: Set<String>,
        labelResolver: (String) -> Pair<String, String>,
    ): UsageSummaryDto {
        val sorted = events.sortedBy { it.timestampMs }
        val recentCutoffMs = nowMs - 2 * 3600_000L
        val lateNightEndMs = today.atTime(5, 0).atZone(zoneId).toInstant().toEpochMilli() // 00:00..05:00 local time

        val totalMsByPkg = mutableMapOf<String, Long>()
        val recentMsByPkg = mutableMapOf<String, Long>()
        val lastUsedByPkg = mutableMapOf<String, Long>()

        var activePkg: String? = null
        var activeStartMs: Long = dayStartMs
        var totalScreenMs = 0L
        var lateNightMs = 0L
        var unlockCount = 0

        fun closeActive(endMs: Long) {
            val pkg = activePkg ?: return
            val clampedStart = activeStartMs.coerceAtLeast(dayStartMs)
            val clampedEnd = endMs.coerceAtLeast(clampedStart)
            val dur = clampedEnd - clampedStart
            if (dur > 0L && pkg !in SYSTEM_SHELL_PACKAGES) {
                totalScreenMs += dur
                val lateEnd = minOf(clampedEnd, lateNightEndMs)
                if (lateEnd > clampedStart) lateNightMs += (lateEnd - clampedStart)

                if (pkg !in blacklist) {
                    totalMsByPkg[pkg] = (totalMsByPkg[pkg] ?: 0L) + dur
                    lastUsedByPkg[pkg] = maxOf(lastUsedByPkg[pkg] ?: 0L, clampedEnd)
                    val recStart = maxOf(clampedStart, recentCutoffMs)
                    if (clampedEnd > recStart) {
                        recentMsByPkg[pkg] = (recentMsByPkg[pkg] ?: 0L) + (clampedEnd - recStart)
                    }
                }
            }
            activePkg = null
        }

        for (ev in sorted) {
            when (ev.eventType) {
                EV_KEYGUARD_HIDDEN -> unlockCount += 1
                EV_RESUMED -> {
                    if (activePkg != null && activePkg != ev.packageName) {
                        closeActive(ev.timestampMs)
                    }
                    if (activePkg == null) {
                        activePkg = ev.packageName
                        activeStartMs = ev.timestampMs
                    }
                }
                EV_PAUSED, EV_STOPPED -> {
                    if (activePkg == ev.packageName) {
                        closeActive(ev.timestampMs)
                    }
                }
                EV_SCREEN_NON_INTERACTIVE -> {
                    closeActive(ev.timestampMs)
                }
            }
        }

        val currentFgPkg = activePkg
        if (activePkg != null) {
            closeActive(nowMs)
        }

        val currentFg = currentFgPkg
            ?.takeIf { it !in SYSTEM_SHELL_PACKAGES && it !in blacklist }
            ?.let { pkg ->
                val (label, category) = labelResolver(pkg)
                ForegroundAppDto(label = label, category = category)
            }

        val topApps = totalMsByPkg.entries
            .mapNotNull { (pkg, ms) ->
                val mins = (ms / 60_000L).toInt()
                if (mins <= 0) return@mapNotNull null
                val (label, category) = labelResolver(pkg)
                AppUsageItemDto(label = label, minutes = mins, category = category)
            }
            .sortedByDescending { it.minutes }
            .take(15)

        val isoFormatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME
        val recentApps = recentMsByPkg.entries
            .mapNotNull { (pkg, ms) ->
                val mins = ((ms + 30_000L) / 60_000L).toInt()
                if (mins <= 0) return@mapNotNull null
                val (label, _) = labelResolver(pkg)
                val lastMs = lastUsedByPkg[pkg] ?: nowMs
                val lastStr = Instant.ofEpochMilli(lastMs).atZone(zoneId).format(isoFormatter)
                RecentUsageItemDto(label = label, minutes = mins, lastUsedAt = lastStr)
            }
            .sortedByDescending { it.minutes }
            .take(10)

        return UsageSummaryDto(
            date = today.toString(),
            totalScreenTimeMin = (totalScreenMs / 60_000L).toInt(),
            unlockCountToday = unlockCount,
            currentForegroundApp = currentFg,
            topAppsToday = topApps,
            recent2h = recentApps,
            lateNightMinutes = (lateNightMs / 60_000L).toInt(),
            usagePermissionGranted = true,
        )
    }
}
