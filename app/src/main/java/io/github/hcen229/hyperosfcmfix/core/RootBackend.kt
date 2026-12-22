package io.github.hcen229.hyperosfcmfix.core

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Process
import io.github.hcen229.hyperosfcmfix.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.concurrent.TimeUnit

class RootBackend(
    private val context: Context,
    private val tokenProvider: () -> String,
) : RpcBackend() {
    override val kind: BackendKind = BackendKind.ROOT

    private val socketFile = File(context.filesDir, "hfc-daemon.sock")
    private val client = DaemonClient(socketFile.absolutePath)
    private val binaryFile = File(context.applicationInfo.nativeLibraryDir, "libhfc_daemon.so")

    override suspend fun request(method: String, params: JsonElement, timeoutMs: Int): JsonElement =
        try {
            client.call(method, params, timeoutMs)
        } catch (error: RpcException) {
            throw BackendFailure(error.code, error.message ?: "Root daemon 返回错误")
        } catch (error: Exception) {
            throw BackendFailure("root_disconnected", error.message ?: "无法连接 Root daemon")
        }

    fun hasSuBinary(): Boolean =
        listOf("/system/bin/su", "/system/xbin/su", "/debug_ramdisk/su").any { File(it).exists() }

    override suspend fun ensureConnected(): BackendStatus {
        if (ping()) {
            val currentVersion = runCatching {
                AppJson.decodeFromJsonElement(
                    PingPayload.serializer(),
                    request("ping", timeoutMs = 2_000),
                ).version
            }.getOrNull()
            if (currentVersion == BuildConfig.VERSION_NAME) {
                runCatching { setEventToken(tokenProvider()) }
                return status()
            }
            runCatching { request("shutdown", buildJsonObject { put("cleanup", false) }) }
            delay(250)
        }
        val binary = binaryFile
        if (!binary.exists() || !binary.canExecute()) {
            throw BackendFailure("root_binary_missing", "APK 的 Root 守护程序不存在或不可执行")
        }
        val stateDir = "/data/adb/hyperos-fcm-fix"
        val stateQuote = shellQuote(stateDir)
        runSu("${shellQuote(binary.absolutePath)} --stop --state-dir $stateQuote", 15_000)
        runCatching { socketFile.delete() }
        val token = tokenProvider()
        val command = buildString {
            append(shellQuote(binary.absolutePath))
            append(" --serve --daemonize")
            append(" --socket ").append(shellQuote(socketFile.absolutePath))
            append(" --state-dir ").append(stateQuote)
            append(" --runtime-dir ").append(shellQuote("$stateDir/runtime"))
            append(" --client-uid ").append(Process.myUid())
            append(" --package ").append(shellQuote(context.packageName))
            append(" --token ").append(shellQuote(token))
            append(" --version ").append(shellQuote(BuildConfig.VERSION_NAME))
        }
        val result = runSu(command, 60_000)
        if (result.exitCode != 0) {
            throw BackendFailure(
                "root_denied",
                "Root 启动失败（退出码 ${result.exitCode}）：${result.output.takeLast(400).ifBlank { "root 管理器拒绝或守护程序未能启动" }}",
            )
        }
        repeat(50) {
            if (ping()) {
                runCatching { setEventToken(token) }
                return status()
            }
            delay(160)
        }
        throw BackendFailure("root_start_timeout", "Root 守护程序已执行，但本地服务未就绪")
    }

    override suspend fun shutdown(cleanup: Boolean) {
        runCatching {
            request("shutdown", buildJsonObject { put("cleanup", cleanup) }, 30_000)
        }
        repeat(20) {
            if (!ping()) return
            delay(100)
        }
    }

    private suspend fun runSu(
        command: String,
        timeoutMs: Long,
    ): ShellResult = withContext(Dispatchers.IO) {
        val process = try {
            ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Exception) {
            val raw = error.message ?: error.javaClass.simpleName
            val guidance = if (raw.contains("Permission denied", ignoreCase = true) || raw.contains("error=13")) {
                "Root 未授权。KernelSU 默认不会弹出授权框：请打开 KernelSU 管理器 → 超级用户，手动开启本应用的“超级用户”开关后，再回来点“重新连接”。"
            } else if (raw.contains("No such file", ignoreCase = true) || raw.contains("error=2")) {
                "未找到 su。请确认设备已通过 KernelSU / Magisk / APatch 取得 Root。"
            } else {
                "无法执行 su：$raw"
            }
            throw BackendFailure("root_denied", guidance)
        }
        val output = StringBuilder()
        val reader = Thread {
            runCatching {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        synchronized(output) {
                            output.append(line).append('\n')
                            if (output.length > 131_072) output.delete(0, output.length - 131_072)
                        }
                    }
                }
            }
        }.apply {
            isDaemon = true
            name = "hfc-su-reader"
            start()
        }
        val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
            process.destroyForcibly()
            reader.join(500)
            throw BackendFailure("root_timeout", "等待 Root 授权或启动命令超时")
        }
        reader.join(800)
        ShellResult(process.exitValue(), synchronized(output) { output.toString().trim() })
    }

    private data class ShellResult(val exitCode: Int, val output: String)

    companion object {
        fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
    }
}
