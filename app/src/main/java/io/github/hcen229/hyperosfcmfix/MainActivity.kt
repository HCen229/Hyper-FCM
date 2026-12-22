package io.github.hcen229.hyperosfcmfix

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.hcen229.hyperosfcmfix.core.SystemNotifier
import io.github.hcen229.hyperosfcmfix.ui.HfcApp
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    private var notificationPermission by mutableStateOf(false)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationPermission = granted
        if (granted) app().controller.postTestNotification()
    }

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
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
        Shizuku.addBinderReceivedListenerSticky(shizukuBinderAlive)
        Shizuku.addBinderDeadListener(shizukuBinderDead)
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        app().controller.refreshPlatformPublic()
    }

    override fun onStop() {
        Shizuku.removeBinderReceivedListener(shizukuBinderAlive)
        Shizuku.removeBinderDeadListener(shizukuBinderDead)
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        notificationPermission = SystemNotifier.hasPostPermission(this)
        app().controller.refreshStatus()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !SystemNotifier.hasPostPermission(this)
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
