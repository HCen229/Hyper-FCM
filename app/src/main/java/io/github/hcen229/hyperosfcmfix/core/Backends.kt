package io.github.hcen229.hyperosfcmfix.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class BackendKind(val wire: String, val label: String) {
    ROOT("root", "Root"),
    SHIZUKU("shizuku", "Shizuku"),
}

enum class BackendMode(val storage: String, val label: String) {
    AUTO("auto", "自动（Root 优先）"),
    ROOT("root", "仅 Root"),
    SHIZUKU("shizuku", "仅 Shizuku"),
}

class BackendFailure(
    val code: String,
    override val message: String,
) : Exception(message)

interface PrivilegedBackend {
    val kind: BackendKind
    suspend fun ensureConnected(): BackendStatus
    suspend fun ping(): Boolean
    suspend fun replaceConfig(
        config: GuardConfig,
        expectedGeneration: Long?,
        apply: Boolean = true,
    ): BackendStatus
    suspend fun applyNow(): BackendStatus
    suspend fun reconnectFcm(): BackendStatus
    suspend fun listUsers(): List<AndroidUserSelection>
    suspend fun logs(limit: Int = 300): List<LogEntry>
    suspend fun setEventToken(token: String)
    suspend fun shutdown(cleanup: Boolean)
    suspend fun status(): BackendStatus
}

abstract class RpcBackend : PrivilegedBackend {
    protected abstract suspend fun request(
        method: String,
        params: JsonElement = JsonObject(emptyMap()),
        timeoutMs: Int = 30_000,
    ): JsonElement

    override suspend fun ping(): Boolean = runCatching {
        val payload = AppJson.decodeFromJsonElement(PingPayload.serializer(), request("ping", timeoutMs = 2_000))
        payload.protocol == 1
    }.getOrDefault(false)

    override suspend fun status(): BackendStatus =
        AppJson.decodeFromJsonElement(BackendStatus.serializer(), request("get_status"))

    override suspend fun replaceConfig(
        config: GuardConfig,
        expectedGeneration: Long?,
        apply: Boolean,
    ): BackendStatus {
        val params = buildJsonObject {
            put("config", AppJson.encodeToJsonElement(GuardConfig.serializer(), config))
            if (expectedGeneration != null) put("expected_generation", expectedGeneration)
            put("apply", apply)
        }
        return AppJson.decodeFromJsonElement(BackendStatus.serializer(), request("replace_config", params, 180_000))
    }

    override suspend fun applyNow(): BackendStatus =
        AppJson.decodeFromJsonElement(BackendStatus.serializer(), request("apply_now", timeoutMs = 180_000))

    override suspend fun reconnectFcm(): BackendStatus =
        AppJson.decodeFromJsonElement(BackendStatus.serializer(), request("reconnect_fcm", timeoutMs = 30_000))

    override suspend fun listUsers(): List<AndroidUserSelection> =
        AppJson.decodeFromJsonElement(
            UsersPayload.serializer(),
            request("list_users", timeoutMs = 15_000),
        ).users

    override suspend fun logs(limit: Int): List<LogEntry> {
        val params = buildJsonObject { put("limit", limit.coerceIn(1, 2000)) }
        return AppJson.decodeFromJsonElement(
            LogsPayload.serializer(),
            request("get_logs", params),
        ).items
    }

    override suspend fun setEventToken(token: String) {
        request("set_event_token", buildJsonObject { put("token", token) })
    }
}
