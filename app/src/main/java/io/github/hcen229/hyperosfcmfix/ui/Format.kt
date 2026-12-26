package io.github.hcen229.hyperosfcmfix.ui

import android.content.Context
import io.github.hcen229.hyperosfcmfix.R
import io.github.hcen229.hyperosfcmfix.core.BackendKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatClock(ms: Long?): String {
    if (ms == null) return "—"
    return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))
}

fun formatDateTime(context: Context, ms: Long?): String {
    if (ms == null) return context.getString(R.string.state_never_run)
    return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
}

fun formatDuration(context: Context, seconds: Long): String = when {
    seconds < 60 -> context.getString(R.string.fmt_seconds, seconds)
    seconds < 3600 -> context.getString(R.string.fmt_minutes, seconds / 60)
    seconds < 86_400 -> context.getString(R.string.fmt_hours_minutes, seconds / 3600, (seconds % 3600) / 60)
    else -> context.getString(R.string.fmt_days_hours, seconds / 86_400, (seconds % 86_400) / 3600)
}

fun formatTrigger(context: Context, trigger: String): String = when (trigger) {
    "" -> context.getString(R.string.state_waiting_first_run)
    "startup", "schedule:startup" -> context.getString(R.string.trigger_startup)
    "manual", "apply", "apply_now", "manual:apply" -> context.getString(R.string.trigger_manual)
    "manual:reconnect" -> context.getString(R.string.trigger_reconnect)
    "config", "config_change" -> context.getString(R.string.trigger_config)
    "schedule:poll" -> context.getString(R.string.trigger_poll)
    "schedule:recovery" -> context.getString(R.string.trigger_recovery)
    "schedule:enforcement" -> context.getString(R.string.trigger_enforcement)
    else -> trigger
}

fun formatNotificationDelivery(context: Context, delivery: String): String = when {
    delivery == "off" -> context.getString(R.string.delivery_off)
    delivery == "ready" -> context.getString(R.string.delivery_ready)
    delivery == "broadcast_sent" -> context.getString(R.string.delivery_sent)
    delivery == "system_managed" -> context.getString(R.string.delivery_system_managed)
    delivery.startsWith("broadcast_failed") -> context.getString(R.string.delivery_failed)
    else -> delivery
}

fun backendLabel(context: Context, kind: BackendKind?): String = when (kind) {
    BackendKind.ROOT -> "Root"
    BackendKind.SHIZUKU -> "Shizuku"
    null -> context.getString(R.string.state_disconnected)
}

fun countdown(context: Context, targetMs: Long?, nowMs: Long): String {
    if (targetMs == null) return "—"
    val remaining = (targetMs - nowMs).coerceAtLeast(0) / 1000
    return when {
        remaining < 1 -> context.getString(R.string.fmt_soon)
        remaining < 60 -> context.getString(R.string.fmt_seconds, remaining)
        remaining < 3600 -> context.getString(R.string.fmt_min_sec, remaining / 60, remaining % 60)
        else -> context.getString(R.string.fmt_hours, remaining / 3600)
    }
}
