package io.github.hcen229.hyperosfcmfix.core

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import io.github.hcen229.hyperosfcmfix.BuildConfig
import io.github.hcen229.hyperosfcmfix.IPrivilegedService
import io.github.hcen229.hyperosfcmfix.R
import io.github.hcen229.hyperosfcmfix.shizuku.ShizukuPrivilegedService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import rikka.shizuku.Shizuku
import java.util.concurrent.atomic.AtomicLong

class ShizukuBackend(
    private val context: Context,
    private val tokenProvider: () -> String,
) : RpcBackend() {
    override val kind: BackendKind = BackendKind.SHIZUKU

    private val ids = AtomicLong(10_000)
    private val bindMutex = Mutex()
    @Volatile private var service: IPrivilegedService? = null
    @Volatile private var waiter: CompletableDeferred<IPrivilegedService>? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val connected = IPrivilegedService.Stub.asInterface(binder)
            service = connected
            waiter?.complete(connected)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            waiter?.completeExceptionally(
                BackendFailure("shizuku_disconnected", context.getString(R.string.err_shizuku_disconnected)),
            )
        }
    }

    private val serviceArgs: Shizuku.UserServiceArgs
        get() = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, ShizukuPrivilegedService::class.java.name),
        )
            .daemon(true)
            .processNameSuffix("shizuku")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE + 1000)

    fun binderAlive(): Boolean = runCatching {
        Shizuku.pingBinder() && !Shizuku.isPreV11()
    }.getOrDefault(false)

    fun permissionGranted(): Boolean = binderAlive() && runCatching {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun requestPermission() {
        if (binderAlive()) Shizuku.requestPermission(REQUEST_CODE)
    }

    fun openManager() {
        try {
            val intent = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
            if (intent != null) context.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    override suspend fun ensureConnected(): BackendStatus {
        if (!binderAlive()) {
            throw BackendFailure("shizuku_unavailable", context.getString(R.string.err_shizuku_start_first))
        }
        if (!permissionGranted()) {
            throw BackendFailure("shizuku_permission_required", context.getString(R.string.err_shizuku_no_permission))
        }
        val current = status()
        try { setEventToken(tokenProvider()) } catch (_: Exception) {}
        return current
    }

    override suspend fun request(method: String, params: JsonElement, timeoutMs: Int): JsonElement {
        val call = buildJsonObject {
            put("id", ids.incrementAndGet())
            put("method", method)
            put("params", params)
        }
        val payload = AppJson.encodeToString(JsonObject.serializer(), call)
        var lastError: Exception? = null
        repeat(2) { attempt ->
            try {
                val connected = connect()
                val response = withContext(Dispatchers.IO) { connected.request(payload) }
                val envelope = AppJson.decodeFromString(RpcEnvelope.serializer(), response)
                if (!envelope.ok) {
                    val error = envelope.error ?: ApiError()
                    throw BackendFailure(error.code, error.message)
                }
                return envelope.result ?: JsonObject(emptyMap())
            } catch (failure: BackendFailure) {
                if (failure.code == "shizuku_disconnected" && attempt == 0) {
                    lastError = failure
                    service = null
                } else {
                    throw failure
                }
            } catch (error: Exception) {
                lastError = error
                service = null
                if (attempt == 1) {
                    throw BackendFailure(
                        "shizuku_call_failed",
                        error.message ?: context.getString(R.string.err_shizuku_call_failed),
                    )
                }
            }
        }
        throw BackendFailure(
            "shizuku_call_failed",
            lastError?.message ?: context.getString(R.string.err_shizuku_call_failed),
        )
    }

    private suspend fun connect(): IPrivilegedService {
        service?.let { existing ->
            if (existing.asBinder().pingBinder()) return existing
            service = null
        }
        return bindMutex.withLock {
            service?.let { existing ->
                if (existing.asBinder().pingBinder()) return@withLock existing
            }
            if (!binderAlive()) {
                throw BackendFailure("shizuku_unavailable", context.getString(R.string.err_shizuku_not_running))
            }
            if (!permissionGranted()) {
                throw BackendFailure("shizuku_permission_required", context.getString(R.string.err_shizuku_no_permission))
            }
            val pending = CompletableDeferred<IPrivilegedService>()
            waiter = pending
            try {
                withContext(Dispatchers.Main.immediate) {
                    Shizuku.bindUserService(serviceArgs, connection)
                }
            } catch (error: Exception) {
                waiter = null
                throw BackendFailure(
                    "shizuku_bind_failed",
                    context.getString(R.string.err_shizuku_bind_failed, error.message ?: error.javaClass.simpleName),
                )
            }
            val result = try {
                withTimeout(20_000) { pending.await() }
            } catch (error: Exception) {
                waiter = null
                throw BackendFailure(
                    "shizuku_bind_failed",
                    context.getString(R.string.err_shizuku_not_ready, error.message ?: error.javaClass.simpleName),
                )
            }
            waiter = null
            result
        }
    }

    override suspend fun shutdown(cleanup: Boolean) {
        try {
            request("shutdown", buildJsonObject { put("cleanup", cleanup) }, 30_000)
        } catch (_: Exception) {
        }
        service = null
        try {
            withContext(Dispatchers.Main.immediate) {
                Shizuku.unbindUserService(serviceArgs, connection, true)
            }
        } catch (_: Exception) {
        }
    }

    private companion object {
        const val REQUEST_CODE = 4319
    }
}
