package dev.kinbridge.service

import dev.kinbridge.R
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import dev.kinbridge.KinBridgeApp
import dev.kinbridge.network.KinRelayClient
import dev.kinbridge.network.networkResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class StudioWatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watch: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START) {
            finishWatch()
            return START_NOT_STICKY
        }
        val taskId = intent.getStringExtra(EXTRA_TASK_ID)
        startForeground(
            4203,
            sessionNotification("kin_studio_watch", "工作室任务提醒", "工作室任务提醒已开启", "关闭提醒", ACTION_STOP),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        watch?.cancel()
        active.value = true
        watch = scope.launch {
            val app = KinBridgeApp.from(this@StudioWatchService).container
            val prefs = app.prefs
            try {
                withTimeoutOrNull(IDLE_AUTO_STOP_MS) {
                    while (isActive && prefs.isConfigured()) {
                        if (taskId != null && taskFinished(app.relayClient, taskId)) break
                        val since = prefs.lastAlertId
                        val response = networkResult { app.bridgeClient.pollAlerts(since, waitSec = 25) }.getOrNull()
                        if (response == null) {
                            delay(3_000)
                            continue
                        }
                        AlertNotifications.deliver(this@StudioWatchService, prefs, since, response.alerts)
                        val finished = response.alerts.any {
                            it.kind in setOf("task_completed", "task_done") && (taskId == null || it.targetId == taskId)
                        }
                        if (finished) break
                    }
                }
            } finally {
                if (isActive) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                }
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun taskFinished(relay: KinRelayClient, id: String): Boolean = networkResult {
        val body = relay.getJson("work", mapOf("id" to id))
        val work = Json.parseToJsonElement(body).jsonObject["work"]?.jsonArray
        work.orEmpty().any {
            val item = it.jsonObject
            item["id"]?.jsonPrimitive?.content == id &&
                item["state"]?.jsonPrimitive?.content in setOf("done", "failed", "stopped", "interrupted")
        }
    }.getOrDefault(false)

    override fun onTimeout(startId: Int, fgsType: Int) = finishWatch()

    private fun finishWatch() {
        watch?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        active.value = false
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private val active = kotlinx.coroutines.flow.MutableStateFlow(false)
        val isWatching: kotlinx.coroutines.flow.StateFlow<Boolean> = active
        const val ACTION_START = "dev.kinbridge.studio.START"
        const val ACTION_STOP = "dev.kinbridge.studio.STOP"
        const val EXTRA_TASK_ID = "task_id"
        const val IDLE_AUTO_STOP_MS = 45 * 60_000L
    }
}

internal fun Service.sessionNotification(
    channel: String, name: String, title: String, stopLabel: String, stopAction: String,
): Notification {
    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    manager.createNotificationChannel(NotificationChannel(channel, name, NotificationManager.IMPORTANCE_LOW))
    val stop = PendingIntent.getService(
        this, 0, Intent(this, javaClass).setAction(stopAction), PendingIntent.FLAG_IMMUTABLE,
    )
    return Notification.Builder(this, channel)
        .setSmallIcon(R.drawable.ic_stat_kin_bead)
        .setContentTitle(title)
        .setOngoing(true)
        .addAction(Notification.Action.Builder(null, stopLabel, stop).build())
        .build()
}
