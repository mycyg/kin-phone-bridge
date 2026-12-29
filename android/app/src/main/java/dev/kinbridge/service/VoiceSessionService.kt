package dev.kinbridge.service

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import dev.kinbridge.KinBridgeApp
import dev.kinbridge.data.local.VoicePendingEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

class VoiceSessionService : Service() {
    private var recorder: MediaRecorder? = null
    private lateinit var file: File
    private var startedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            finishSession()
        } else if (recorder == null) {
            try {
                val notification = sessionNotification("kin_voice", "语音会话", "正在录音", "结束语音", ACTION_STOP)
                if (Build.VERSION.SDK_INT >= 30) {
                    startForeground(4202, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
                } else {
                    startForeground(4202, notification)
                }
                beginRecording()
            } catch (e: Exception) {
                Log.w("VoiceSession", "录音启动失败", e)
                finishSession()
            }
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun beginRecording() {
        val folder = File(cacheDir, "voice_pending").apply { mkdirs() }
        file = File(folder, "${UUID.randomUUID()}.m4a")
        val mic = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
        recorder = mic
        mic.setOnErrorListener { _, _, _ -> finishSession() }
        mic.setAudioSource(MediaRecorder.AudioSource.MIC)
        mic.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        mic.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        mic.setOutputFile(file)
        mic.prepare()
        mic.start()
        startedAt = SystemClock.elapsedRealtime()
        recording.value = true
    }

    private fun releaseMic() {
        val mic = recorder ?: return
        recorder = null
        val saved = try {
            if (recording.value) {
                mic.stop()
                true
            } else false
        } catch (_: RuntimeException) {
            // MediaRecorder rejects sessions stopped before the first audio frame.
            false
        } finally {
            recording.value = false
            mic.release()
        }
        if (!saved) {
            file.delete()
            return
        }
        val duration = SystemClock.elapsedRealtime() - startedAt
        val item = VoicePendingEntity(
            file.nameWithoutExtension, file.absolutePath, duration, "RECORDED", System.currentTimeMillis() - duration,
        )
        val app = KinBridgeApp.from(this)
        CoroutineScope(Dispatchers.IO).launch { app.container.database.voicePendingDao().upsert(item) }
    }

    private fun finishSession() {
        releaseMic()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        releaseMic()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "dev.kinbridge.voice.START"
        const val ACTION_STOP = "dev.kinbridge.voice.STOP"
        private val recording = MutableStateFlow(false)
        val isRecording: StateFlow<Boolean> = recording.asStateFlow()
    }
}
