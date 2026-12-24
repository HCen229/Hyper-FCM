package io.github.hcen229.hyperosfcmfix.core

import android.net.LocalSocket
import android.net.LocalSocketAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

class RpcException(val code: String, message: String) : IOException(message)

class DaemonClient(private val socketPath: String) {
    private val ids = AtomicLong(0)

    suspend fun call(
        method: String,
        params: JsonElement = JsonObject(emptyMap()),
        timeoutMs: Int = 30_000,
    ): JsonElement = withContext(Dispatchers.IO) {
        val socket = LocalSocket()
        try {
            socket.connect(LocalSocketAddress(socketPath, LocalSocketAddress.Namespace.FILESYSTEM))
            socket.soTimeout = timeoutMs
            val request = buildJsonObject {
                put("id", ids.incrementAndGet())
                put("method", method)
                put("params", params)
            }
            val output = BufferedOutputStream(socket.outputStream)
            output.write(AppJson.encodeToString(JsonObject.serializer(), request).toByteArray(Charsets.UTF_8))
            output.write('\n'.code)
            output.flush()
            val line = readLine(BufferedInputStream(socket.inputStream))
                ?: throw RpcException("empty_response", "Empty response from backend")
            val envelope = AppJson.decodeFromString(RpcEnvelope.serializer(), line)
            if (!envelope.ok) {
                val error = envelope.error ?: ApiError()
                throw RpcException(error.code, error.message)
            }
            envelope.result ?: JsonObject(emptyMap())
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte == -1) {
                return if (buffer.size() == 0) null else buffer.toString(Charsets.UTF_8.name())
            }
            if (byte == '\n'.code) {
                return buffer.toString(Charsets.UTF_8.name())
            }
            if (buffer.size() >= MAX_RESPONSE_BYTES) {
                throw RpcException("response_too_large", "Backend response exceeded 2 MiB limit")
            }
            buffer.write(byte)
        }
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    }
}
