package io.github.hcen229.hyperosfcmfix.shizuku

import android.os.Process
import io.github.hcen229.hyperosfcmfix.BuildConfig
import io.github.hcen229.hyperosfcmfix.IPrivilegedService
import java.io.File
import kotlin.system.exitProcess

/**
 * Minimal Shizuku UserService. All policy, scheduling and persistence live in
 * the Rust core loaded below; this class only carries the AIDL binder and exits
 * the host process when Shizuku asks it to destroy the service.
 */
class ShizukuPrivilegedService : IPrivilegedService.Stub() {
    private val lock = Any()
    private var handle: Long = 0L

    init {
        System.loadLibrary("hfc_core")
        val uid = Process.myUid()
        val base = File("/data/local/tmp/hfc-shizuku-$uid")
        val state = File(base, "state").also { it.mkdirs() }
        val runtime = File(base, "runtime").also { it.mkdirs() }
        handle = nativeStart(
            state.absolutePath,
            runtime.absolutePath,
            BuildConfig.APPLICATION_ID,
            "",
            BuildConfig.VERSION_NAME,
        )
        check(handle != 0L) { "Unable to start Rust engine in Shizuku UserService" }
    }

    override fun request(requestJson: String): String {
        val current = synchronized(lock) { handle }
        check(current != 0L) { "Rust engine is stopped" }
        return nativeRequest(current, requestJson)
    }

    override fun destroy() {
        val current = synchronized(lock) {
            val value = handle
            handle = 0L
            value
        }
        if (current != 0L) {
            try {
                nativeRequest(current, """{"id":0,"method":"shutdown","params":{"cleanup":false}}""")
            } catch (_: Exception) {
            }
            try {
                nativeStop(current)
            } catch (_: Exception) {
            }
        }
        exitProcess(0)
    }

    private external fun nativeStart(
        stateDir: String,
        runtimeDir: String,
        packageName: String,
        token: String,
        version: String,
    ): Long

    private external fun nativeRequest(handle: Long, requestJson: String): String

    private external fun nativeStop(handle: Long)
}
