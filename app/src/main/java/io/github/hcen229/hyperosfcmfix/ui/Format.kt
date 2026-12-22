package io.github.hcen229.hyperosfcmfix.ui

import io.github.hcen229.hyperosfcmfix.core.BackendKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatClock(ms: Long?): String {
    if (ms == null) return "—"
    return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))
}

fun formatDateTime(ms: Long?): String {
    if (ms == null) return "尚未执行"
    return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
}

fun formatDuration(seconds: Long): String = when {
    seconds < 60 -> "${seconds} 秒"
    seconds < 3600 -> "${seconds / 60} 分钟"
    seconds < 86_400 -> "${seconds / 3600} 小时 ${(seconds % 3600) / 60} 分"
    else -> "${seconds / 86_400} 天 ${(seconds % 86_400) / 3600} 小时"
}

fun formatMinutes(minutes: Long): String = when (minutes) {
    0L -> "关闭"
    else -> "每 $minutes 分钟"
}

fun formatPoll(seconds: Long): String = "${seconds} 秒"

fun formatTrigger(trigger: String): String = when (trigger) {
    "" -> "等待首次执行"
    "startup", "schedule:startup" -> "启动"
    "manual", "apply", "apply_now" -> "手动"
    "config", "config_change" -> "配置变更"
    "schedule:poll" -> "轮询"
    "schedule:recovery" -> "恢复"
    "schedule:enforcement" -> "周期执行"
    else -> trigger
}

fun formatNotificationDelivery(delivery: String): String = when {
    delivery == "off" -> "已关闭"
    delivery == "ready" -> "就绪"
    delivery == "broadcast_sent" -> "已投递"
    delivery.startsWith("broadcast_failed") -> "投递失败"
    else -> delivery
}

fun backendLabel(kind: BackendKind?): String = when (kind) {
    BackendKind.ROOT -> "Root"
    BackendKind.SHIZUKU -> "Shizuku"
    null -> "未连接"
}

fun countdown(targetMs: Long?, nowMs: Long): String {
    if (targetMs == null) return "—"
    val remaining = (targetMs - nowMs).coerceAtLeast(0) / 1000
    return when {
        remaining < 1 -> "即将"
        remaining < 60 -> "${remaining} 秒"
        remaining < 3600 -> "${remaining / 60} 分 ${remaining % 60} 秒"
        else -> "${remaining / 3600} 小时"
    }
}
