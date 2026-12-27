package io.github.hcen229.hyperosfcmfix.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

val AppJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    isLenient = false
}

@Serializable
data class AppPolicy(
    @SerialName("package_name") val packageName: String = "",
    @SerialName("app_enabled") val appEnabled: Boolean = false,
    @SerialName("aurogon_enabled") val aurogonEnabled: Boolean = false,
    @SerialName("auto_unstop_enabled") val autoUnstopEnabled: Boolean = false,
    @SerialName("autostart_managed") val autostartManaged: Boolean = false,
    @SerialName("autostart_enabled") val autostartEnabled: Boolean = false,
    @SerialName("doze_managed") val dozeManaged: Boolean = false,
    @SerialName("doze_policy") val dozePolicy: String = "default",
) {
    fun withAppEnabled(enabled: Boolean, initializeDefaults: Boolean): AppPolicy {
        if (!enabled) return copy(appEnabled = false)
        return if (initializeDefaults) {
            copy(
                appEnabled = true,
                aurogonEnabled = true,
                autoUnstopEnabled = true,
                autostartManaged = true,
                autostartEnabled = true,
            )
        } else {
            copy(appEnabled = true)
        }
    }

    companion object {
        const val TELEGRAM = "org.telegram.messenger"

        fun defaultFor(packageName: String): AppPolicy =
            if (packageName == TELEGRAM) {
                AppPolicy(
                    packageName = packageName,
                    appEnabled = true,
                    aurogonEnabled = true,
                    autoUnstopEnabled = true,
                    autostartManaged = true,
                    autostartEnabled = true,
                    dozeManaged = true,
                    dozePolicy = "default",
                )
            } else {
                AppPolicy(packageName = packageName)
            }
    }
}

@Serializable
data class AndroidUserSelection(
    @SerialName("user_id") val userId: Int,
    val name: String,
    val enabled: Boolean,
)

@Serializable
data class GuardConfig(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    val enabled: Boolean = true,
    @SerialName("interval_minutes") val intervalMinutes: Long = 60L,
    @SerialName("poll_interval_secs") val pollIntervalSecs: Long = 30L,
    @SerialName("fcm_reconnect_enabled") val fcmReconnectEnabled: Boolean = true,
    @SerialName("nighttime_protection_enabled") val nighttimeProtectionEnabled: Boolean = false,
    @SerialName("nighttime_gms_preexisting") val nighttimeGmsPreexisting: Boolean? = null,
    val apps: Map<String, AppPolicy> = mapOf(
        AppPolicy.TELEGRAM to AppPolicy.defaultFor(AppPolicy.TELEGRAM),
    ),
    @SerialName("android_users") val androidUsers: List<AndroidUserSelection> = emptyList(),
    @SerialName("notifications_enabled") val notificationsEnabled: Boolean = false,
    @SerialName("auto_protect_new_apps") val autoProtectNewApps: Boolean = true,
) {
    fun policyFor(packageName: String): AppPolicy =
        apps[packageName] ?: AppPolicy.defaultFor(packageName)

    fun enabledApps(): List<AppPolicy> =
        apps.values.filter { it.appEnabled }.sortedBy { it.packageName }

    fun enabledUserIds(): List<Int> =
        if (androidUsers.isEmpty()) listOf(0, 999)
        else androidUsers.filter { it.enabled }.map { it.userId }.distinct().sorted()

    fun withPolicy(policy: AppPolicy): GuardConfig =
        copy(apps = apps + (policy.packageName to policy.copy(packageName = policy.packageName)))
}

@Serializable
data class BackendStatus(
    val protocol: Int = 1,
    val version: String = "",
    val backend: String = "",
    @SerialName("package_name") val packageName: String = "",
    val running: Boolean = false,
    val busy: Boolean = false,
    val generation: Long = 0L,
    val config: GuardConfig = GuardConfig(),
    @SerialName("last_run_ms") val lastRunMs: Long? = null,
    @SerialName("last_run_trigger") val lastRunTrigger: String = "",
    @SerialName("last_ok") val lastOk: Boolean? = null,
    @SerialName("last_report") val lastReport: String = "",
    @SerialName("last_error") val lastError: String? = null,
    @SerialName("next_poll_ms") val nextPollMs: Long? = null,
    @SerialName("next_recovery_ms") val nextRecoveryMs: Long? = null,
    @SerialName("next_enforcement_ms") val nextEnforcementMs: Long? = null,
    @SerialName("gms_present") val gmsPresent: Boolean? = null,
    @SerialName("fcm_connected") val fcmConnected: Boolean? = null,
    @SerialName("aurogon_effective") val aurogonEffective: Boolean? = null,
    @SerialName("nighttime_present") val nighttimePresent: Boolean? = null,
    @SerialName("notification_delivery") val notificationDelivery: String = "off",
    @SerialName("log_count") val logCount: Int = 0,
    @SerialName("uptime_seconds") val uptimeSeconds: Long = 0L,
)

@Serializable
data class LogEntry(
    @SerialName("ts_ms") val tsMs: Long,
    val level: String,
    val tag: String,
    val message: String,
)

@Serializable
data class LogsPayload(
    val items: List<LogEntry> = emptyList(),
    @SerialName("log_count") val logCount: Int = 0,
)

@Serializable
data class UsersPayload(
    val users: List<AndroidUserSelection> = emptyList(),
)

@Serializable
data class ApiError(val code: String = "unknown", val message: String = "Unknown error")

@Serializable
data class RpcEnvelope(
    val id: Long = 0,
    val ok: Boolean = false,
    val result: JsonElement? = null,
    val error: ApiError? = null,
)

@Serializable
data class PingPayload(
    val version: String = "",
    val protocol: Int = 0,
    val backend: String = "",
    @SerialName("now_ms") val nowMs: Long = 0L,
)

fun emptyJsonObject(): JsonObject = JsonObject(emptyMap())
