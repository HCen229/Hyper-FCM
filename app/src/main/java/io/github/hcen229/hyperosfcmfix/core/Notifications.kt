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
    const val ACTION_EVENT = "io.github.hcen229.hyperosfcmfix.HFC_EVENT"
    private const val NOTIFICATION_ID = 0x4846

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "保护状态提醒",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "后台保护失败、恢复或需要重新授权时提醒"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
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

    fun openChannelSettings(context: Context) {
        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}

class NotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != SystemNotifier.ACTION_EVENT) return
        val provided = intent.getStringExtra("token").orEmpty()
        val expected = NotificationTokens.get(context)
        if (expected.isEmpty() || !constantTimeEquals(provided, expected)) return
        val event = intent.getStringExtra("event").orEmpty().ifBlank { "protection_failed" }
        val title = intent.getStringExtra("title").orEmpty().ifBlank { "HyperFCM 状态" }
        val body = intent.getStringExtra("body").orEmpty().ifBlank { "请打开应用查看诊断信息。" }
        SystemNotifier.post(context, event, title, body)
    }

    private fun constantTimeEquals(left: String, right: String): Boolean =
        MessageDigest.isEqual(left.toByteArray(Charsets.UTF_8), right.toByteArray(Charsets.UTF_8))
}
