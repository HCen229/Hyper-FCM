package io.github.hcen229.hyperosfcmfix.core

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import io.github.hcen229.hyperosfcmfix.AutoProtectUndoReceiver
import io.github.hcen229.hyperosfcmfix.MainActivity
import io.github.hcen229.hyperosfcmfix.R
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

object NotificationTokens {
    const val PREFS = "hfc_ui"
    private const val KEY = "notify_token"

    fun getOrCreate(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY, null)?.takeIf { it.length >= 32 }?.let { return it }
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        prefs.edit().putString(KEY, token).apply()
        return token
    }

    fun get(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null).orEmpty()
}

object SystemNotifier {
    const val CHANNEL_ID = "hfc_protection_events"
    const val AUTO_PROTECT_CHANNEL_ID = "hfc_auto_protect"
    const val ACTION_EVENT = "io.github.hcen229.hyperosfcmfix.HFC_EVENT"
    private const val NOTIFICATION_ID = 0x4846
    private const val AUTO_PROTECT_NOTIFICATION_BASE = 0x5100

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        val autoProtectChannel = NotificationChannel(
            AUTO_PROTECT_CHANNEL_ID,
            context.getString(R.string.notif_auto_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notif_auto_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
        manager.createNotificationChannel(autoProtectChannel)
    }

    fun hasPostPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun post(context: Context, event: String, title: String, body: String): Boolean {
        if (!hasPostPermission(context)) return false
        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        val launch = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            0,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(title.take(60))
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body.take(500)))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setShowWhen(true)
            .build()
        return try {
            manager.notify(NOTIFICATION_ID, notification)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun postAutoProtect(context: Context, packageName: String, appLabel: String): Boolean {
        if (!hasPostPermission(context)) return false
        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        val notifId = AUTO_PROTECT_NOTIFICATION_BASE + (packageName.hashCode() and 0x0FFF)
        val launch = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            context,
            notifId,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val undoIntent = Intent(context, AutoProtectUndoReceiver::class.java).apply {
            action = AutoProtectUndoReceiver.ACTION_UNDO
            putExtra(AutoProtectUndoReceiver.EXTRA_PACKAGE_NAME, packageName)
            putExtra(AutoProtectUndoReceiver.EXTRA_NOTIFICATION_ID, notifId)
        }
        val undoPending = PendingIntent.getBroadcast(
            context,
            notifId,
            undoIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = context.getString(R.string.notif_auto_protect_title)
        val body = context.getString(R.string.notif_auto_protect_body, appLabel)
        val undoAction = Notification.Action.Builder(
            null,
            context.getString(R.string.action_undo),
            undoPending,
        ).build()
        val notification = Notification.Builder(context, AUTO_PROTECT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(contentPending)
            .addAction(undoAction)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setShowWhen(true)
            .build()
        return try {
            manager.notify(notifId, notification)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun cancel(context: Context, notificationId: Int) {
        try {
            context.getSystemService(NotificationManager::class.java).cancel(notificationId)
        } catch (_: Exception) {
        }
    }

    fun openChannelSettings(context: Context) {
        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }
}

class NotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != SystemNotifier.ACTION_EVENT) return
        val provided = intent.getStringExtra("token").orEmpty()
        val expected = NotificationTokens.get(context)
        if (expected.isEmpty() || !constantTimeEquals(provided, expected)) return
        val event = intent.getStringExtra("event").orEmpty().ifBlank { "protection_failed" }
        if (event == "auto_protect") {
            val packageName = intent.getStringExtra("title").orEmpty().trim()
            if (packageName.isNotEmpty()) {
                val label = InstalledApps.appLabel(context, packageName)
                SystemNotifier.postAutoProtect(context, packageName, label)
            }
            return
        }
        val title = intent.getStringExtra("title").orEmpty().ifBlank { context.getString(R.string.notif_default_title) }
        val body = intent.getStringExtra("body").orEmpty().ifBlank { context.getString(R.string.notif_default_body) }
        SystemNotifier.post(context, event, title, body)
    }

    private fun constantTimeEquals(left: String, right: String): Boolean =
        MessageDigest.isEqual(left.toByteArray(Charsets.UTF_8), right.toByteArray(Charsets.UTF_8))
}
