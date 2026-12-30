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
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.openKinIntent

object AlertNotifications {
    @Volatile private var viewing: String? = null
    internal val unread = kotlinx.coroutines.flow.MutableStateFlow(emptySet<String>())

    @Synchronized
    fun viewing(prefs: AppPrefs, target: String?) {
        viewing = target
        if (target != null) prefs.unreadTargets = prefs.unreadTargets - target
        unread.value = prefs.unreadTargets
    }

    private const val STUDIO = "kin_studio_approval"
    private const val PROACTIVE = "kin_proactive"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(STUDIO, "工作室", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(PROACTIVE, "Kin 的消息", NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    /** What may stand on a locked screen: that something happened, not what. */
    internal fun says(alert: AlertItemDto): String {
        val matter = if (alert.tainted) "有件私密的事" else "有件事"
        return when (alert.kind) {
            "approval" -> if (alert.tainted) "工作室有件私密的事等你点头" else matter + "等你点头"
            "question" -> matter + "想问你"
            "task_completed", "task_done" -> matter + "做完了"
            "weather_warn" -> "天气有变，看一眼"
            else -> "Kin 有话跟你说"
        }
    }
    /** What it is about, where that may be said at all. A period is never named. */
    internal fun hint(alert: AlertItemDto): String? =
        alert.titleHint?.takeUnless { alert.purpose == "period" || alert.cycleId != null || alert.cycleIdSnake != null || alert.tainted || it.isBlank() || "@kin-ref:" in it }?.let(Words::discreet)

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
            val studio = alert.kind in setOf("approval", "question", "task_completed", "task_done")
            val target = if (studio) alert.targetId ?: "studio" else "dialogue"
            if (target != viewing) {
                prefs.unreadTargets = prefs.unreadTargets + target
                unread.value = prefs.unreadTargets
            }
            if (allowed && target != viewing && manager.areNotificationsEnabled()) {
                val channel = if (studio) STUDIO else PROACTIVE
                val title = if (studio) "Kin 工作室" else "Kin"
                val generic = says(alert)
                val hint = hint(alert)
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
                if (studio) builder.setGroup("work:$target").setGroupSummary(true).setOnlyAlertOnce(true)
                if (manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) {
                    prefs.lastAlertId = alert.alertId
                    continue
                }
                if (alert.tainted || prefs.lockscreenRedactProactive) {
                    builder.setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(notification(generic).build())
                } else {
                    builder.setVisibility(Notification.VISIBILITY_PUBLIC)
                }
                manager.notify(if (studio) alert.targetId ?: alert.alertId else alert.alertId, 1, builder.build())
            }
            prefs.lastAlertId = alert.alertId
        }
    }
}
