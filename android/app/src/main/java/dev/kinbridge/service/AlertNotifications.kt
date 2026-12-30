package dev.kinbridge.service

import dev.kinbridge.R
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.network.AlertItemDto
import dev.kinbridge.ui.openKinIntent

object AlertNotifications {
    private const val STUDIO = "kin_studio_approval"
    private const val PROACTIVE = "kin_proactive"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(STUDIO, "工作室确认", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(PROACTIVE, "Kin 的消息", NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    // A worker and a Studio long poll can race. Only advance the cursor past unseen items.
    @Synchronized
    fun deliver(context: Context, prefs: AppPrefs, since: String?, alerts: List<AlertItemDto>) {
        val current = prefs.lastAlertId
        val index = alerts.indexOfLast { it.alertId == current }
        if (current != since && index < 0) return
        val allowed = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        for (alert in alerts.drop(index + 1)) {
            if (allowed) {
                val studio = alert.kind in setOf("approval", "question", "task_completed", "task_done")
                val channel = if (studio) STUDIO else PROACTIVE
                val title = if (studio) "Kin 工作室" else "Kin"
                val generic = when {
                    alert.kind == "task_completed" || alert.kind == "task_done" -> "任务已结束"
                    alert.tainted && studio -> "工作室有一项私密任务等待确认"
                    alert.kind == "approval" -> "有一项任务等待确认"
                    alert.kind == "question" -> "有一个问题等你回答"
                    alert.kind == "weather_warn" -> "有新的天气预警"
                    else -> "有一条新消息"
                }
                val hint = alert.titleHint?.takeUnless { alert.tainted || it.isBlank() || "@kin-ref:" in it }
                val open = PendingIntent.getActivity(
                    context, alert.alertId.hashCode(),
                    openKinIntent(context, when {
                        studio -> "studio"
                        alert.kind == "weather_warn" -> "presence"
                        else -> "dialogue"
                    }, alert.targetId.takeIf { studio }).setIdentifier(alert.alertId),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                fun notification(text: String) = Notification.Builder(context, channel)
                    .setSmallIcon(R.drawable.ic_stat_kin_bead)
                    .setContentTitle(title).setContentText(text)
                    .setContentIntent(open).setAutoCancel(true)
                val builder = notification(hint ?: generic)
                if (alert.tainted || prefs.lockscreenRedactProactive) {
                    builder.setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(notification(generic).build())
                } else {
                    builder.setVisibility(Notification.VISIBILITY_PUBLIC)
                }
                manager.notify(alert.alertId, 1, builder.build())
            }
            prefs.lastAlertId = alert.alertId
        }
    }
}
