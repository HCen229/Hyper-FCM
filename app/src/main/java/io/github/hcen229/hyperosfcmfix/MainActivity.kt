package io.github.hcen229.hyperosfcmfix

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.hcen229.hyperosfcmfix.core.AppIconCache
import io.github.hcen229.hyperosfcmfix.core.SystemNotifier
import io.github.hcen229.hyperosfcmfix.ui.HfcApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : ComponentActivity() {
    private var notificationPermission by mutableStateOf(false)
    private var isStarted = false
    private var suppressNextAutoExit = false
    private var backgroundExitJob: Job? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        suppressNextAutoExit = false
        notificationPermission = granted
        if (granted) app().controller.postTestNotification()
    }

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        suppressNextAutoExit = false
        app().controller.suppressNextAutoExit = false
        app().controller.scope.launch {
            app().controller.onShizukuPermissionResult(grantResult == PackageManager.PERMISSION_GRANTED)
        }
    }

    private val shizukuBinderAlive = Shizuku.OnBinderReceivedListener {
        app().controller.refreshPlatformPublic()
    }

    private val shizukuBinderDead = Shizuku.OnBinderDeadListener {
        app().controller.refreshPlatformPublic()
    }

    private fun app(): FcmFixApplication = application as FcmFixApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        notificationPermission = SystemNotifier.hasPostPermission(this)
        app().controller.startInteractive()
        setContent {
            HfcApp(
                controller = app().controller,
                onRequestNotificationPermission = ::requestNotificationPermissionIfNeeded,
                onOpenNotificationSettings = app().controller::openNotificationSettings,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        isStarted = true
        startedActivities.incrementAndGet()
        backgroundExitJob?.cancel()
        backgroundExitJob = null
        Shizuku.addBinderReceivedListenerSticky(shizukuBinderAlive)
        Shizuku.addBinderDeadListener(shizukuBinderDead)
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        app().controller.refreshPlatformPublic()
    }

    override fun onStop() {
        isStarted = false
        startedActivities.decrementAndGet()
        Shizuku.removeBinderReceivedListener(shizukuBinderAlive)
        Shizuku.removeBinderDeadListener(shizukuBinderDead)
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        AppIconCache.clear()
        app().controller.flushPendingChangesNow()
        val shouldExit = !isChangingConfigurations &&
            !suppressNextAutoExit &&
            !app().controller.suppressNextAutoExit &&
            app().controller.state.value.autoExitInBackground
        if (shouldExit) {
            triggerBackgroundExit()
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        suppressNextAutoExit = false
        app().controller.suppressNextAutoExit = false
        notificationPermission = SystemNotifier.hasPostPermission(this)
        app().controller.refreshStatus()
    }

    override fun onDestroy() {
        backgroundExitJob?.cancel()
        backgroundExitJob = null
        super.onDestroy()
    }

    private fun triggerBackgroundExit() {
        backgroundExitJob?.cancel()
        backgroundExitJob = app().controller.scope.launch {
            // Let onSaveInstanceState() and activityStopped() finish so the Recents
            // task remains valid and clickable (just like normal Android LMK reclaim),
            // while still beating HyperOS GreezeManager QuickFreeze.
            delay(EXIT_SETTLE_MS)
            var waited = 0L
            while (!isStarted && waited < MAX_BUSY_WAIT_MS) {
                val current = app().controller.state.value
                if (!current.busy && !current.connecting && !app().controller.hasPendingChanges) break
                delay(200L)
                waited += 200L
            }
            if (!isStarted &&
                startedActivities.get() <= 0 &&
                !isChangingConfigurations &&
                app().controller.state.value.autoExitInBackground
            ) {
                Process.killProcess(Process.myPid())
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !SystemNotifier.hasPostPermission(this)
        ) {
            suppressNextAutoExit = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private companion object {
        const val EXIT_SETTLE_MS = 600L
        const val MAX_BUSY_WAIT_MS = 15_000L
        val startedActivities = AtomicInteger(0)
    }
}
