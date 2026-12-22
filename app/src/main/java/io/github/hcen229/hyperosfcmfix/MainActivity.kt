package io.github.hcen229.hyperosfcmfix

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
    private var pendingProcessExit = false
    private var backgroundExitJob: Job? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        suppressNextAutoExit = false
        notificationPermission = granted
        if (granted) app().controller.postTestNotification()
    }

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        suppressNextAutoExit = false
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
        pendingProcessExit = false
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
        val exitNow = pendingProcessExit && !isChangingConfigurations
        super.onDestroy()
        if (exitNow) {
            mainHandler.postDelayed(
                {
                    if (startedActivities.get() <= 0) {
                        Process.killProcess(Process.myPid())
                    }
                },
                EXIT_SETTLE_MS,
            )
        }
    }

    private fun triggerBackgroundExit() {
        backgroundExitJob?.cancel()
        val st = app().controller.state.value
        if (!st.busy && !st.connecting) {
            pendingProcessExit = true
            finishAndRemoveTask()
            return
        }
        backgroundExitJob = app().controller.scope.launch {
            var waited = 0L
            while (!isStarted && waited < MAX_BUSY_WAIT_MS) {
                val current = app().controller.state.value
                if (!current.busy && !current.connecting) break
                delay(200L)
                waited += 200L
            }
            if (!isStarted &&
                !isFinishing &&
                !isDestroyed &&
                app().controller.state.value.autoExitInBackground
            ) {
                pendingProcessExit = true
                finishAndRemoveTask()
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
        const val MAX_BUSY_WAIT_MS = 15_000L
        const val EXIT_SETTLE_MS = 80L
        val startedActivities = AtomicInteger(0)
    }
}
