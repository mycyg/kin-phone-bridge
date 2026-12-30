package dev.kinbridge.ui

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import dev.kinbridge.data.LocationMode
import dev.kinbridge.service.CompanionForegroundService
import dev.kinbridge.ui.screens.PermissionActions

class MainActivity : ComponentActivity() {
    private val kin by viewModels<KinViewModel>()
    private var startCompanionAfterGrant = false
    private val runtime = registerForActivityResult(RequestMultiplePermissions()) {
        kin.refreshPermissions()
        if (startCompanionAfterGrant && kin.state.value.settings.companionFeatureEnabled &&
            KeepAlivePermissions.check(this).bluetooth) {
            CompanionForegroundService.start(this)
        }
        startCompanionAfterGrant = false
    }
    private fun ask(permissions: Array<String>, startCompanion: Boolean = false) {
        startCompanionAfterGrant = startCompanion
        if (permissions.isNotEmpty()) runtime.launch(permissions)
    }
    private val location = registerForActivityResult(RequestMultiplePermissions()) { kin.refreshPermissions() }
    private val background = registerForActivityResult(RequestPermission()) { kin.refreshPermissions() }
    private val mic = registerForActivityResult(RequestPermission()) {
        if (it && kin.state.value.dialogue.voiceActive) kin.recordVoice(true)
        else if (!it) kin.microphoneDenied()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val screen = windowManager.defaultDisplay
        val mode = screen.mode
        screen.supportedModes.filter { it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight }
            .maxByOrNull { it.refreshRate }?.let { fast ->
                window.attributes = window.attributes.apply { preferredRefreshRate = fast.refreshRate }
            }
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        if (savedInstanceState == null) kin.handleIntent(intent)
        val permissions = PermissionActions(
            notices = { ask(KeepAlivePermissions.noticePermissions()) },
            nearby = { ask(KeepAlivePermissions.nearbyPermissions()) },
            connect = { ask(KeepAlivePermissions.requiredRuntimePermissions(), startCompanion = true) },
            location = { if (it != LocationMode.OFF) location.launch(KeepAlivePermissions.foregroundLocationPermissions(it)) },
            background = {
                if (KeepAlivePermissions.canRequestBackgroundLocation(this)) {
                    if (Build.VERSION.SDK_INT >= 30) OemIntents.openAppDetails(this)
                    else background.launch(KeepAlivePermissions.backgroundLocationPermission())
                }
            },
            microphone = { mic.launch(Manifest.permission.RECORD_AUDIO) },
        )
        setContent { KinRoot(kin, permissions) }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        kin.handleIntent(intent)
    }
    override fun onStart() { super.onStart(); kin.onForeground() }
    override fun onResume() { super.onResume(); kin.refreshPermissions() }
    override fun onStop() { kin.onBackground(); super.onStop() }
}
