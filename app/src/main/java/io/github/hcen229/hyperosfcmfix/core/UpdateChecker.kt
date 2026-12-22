package io.github.hcen229.hyperosfcmfix.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.HttpURLConnection
import java.net.URL

enum class UpdateChannel(val storage: String, val label: String) {
    OFF("off", "关闭"),
    STABLE("stable", "稳定版"),
    PRERELEASE("prerelease", "预发布"),
}

@Serializable
data class GithubAsset(
    val name: String = "",
    @SerialName("browser_download_url") val downloadUrl: String = "",
    val size: Long = 0,
)

@Serializable
data class GithubRelease(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val body: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("published_at") val publishedAt: String = "",
    val assets: List<GithubAsset> = emptyList(),
) {
    val apkAsset: GithubAsset?
        get() = assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
}

data class UpdateInfo(
    val release: GithubRelease?,
    val newer: Boolean,
    val message: String,
)

object UpdateChecker {
    private const val RELEASES_URL =
        "https://api.github.com/repos/HCen229/Hyper-FCM/releases?per_page=20"

    suspend fun check(channel: UpdateChannel, currentVersion: String): UpdateInfo =
        withContext(Dispatchers.IO) {
            if (channel == UpdateChannel.OFF) {
                return@withContext UpdateInfo(null, false, "更新检查已关闭")
            }
            val connection = (URL(RELEASES_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "HyperOS-FCM-Fix/$currentVersion")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            }
            try {
                val code = connection.responseCode
                if (code == 404) {
                    return@withContext UpdateInfo(null, false, "GitHub 仓库尚未发布 Release")
                }
                if (code == 403) {
                    return@withContext UpdateInfo(null, false, "GitHub API 请求受限，请稍后再试")
                }
                if (code !in 200..299) {
                    return@withContext UpdateInfo(null, false, "检查更新失败：HTTP $code")
                }
                val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val releases = AppJson.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(GithubRelease.serializer()),
                    body,
                )
                val candidates = releases.filter { release ->
                    !release.draft && when (channel) {
                        UpdateChannel.STABLE -> !release.prerelease
                        UpdateChannel.PRERELEASE -> true
                        UpdateChannel.OFF -> false
                    }
                }
                val latest = candidates.firstOrNull()
                if (latest == null) {
                    UpdateInfo(null, false, "该通道暂无可用 Release")
                } else {
                    val newer = isNewer(latest.tagName, currentVersion)
                    UpdateInfo(
                        release = latest,
                        newer = newer,
                        message = if (newer) "发现新版本 ${latest.tagName}" else "已是最新版本（${latest.tagName}）",
                    )
                }
            } catch (error: Exception) {
                UpdateInfo(null, false, "检查更新失败：${error.message ?: error.javaClass.simpleName}")
            } finally {
                connection.disconnect()
            }
        }

    internal fun isNewer(remoteTag: String, currentVersion: String): Boolean {
        val remote = parseVersion(remoteTag)
        val current = parseVersion(currentVersion)
        val max = maxOf(remote.size, current.size)
        for (index in 0 until max) {
            val left = remote.getOrElse(index) { 0 }
            val right = current.getOrElse(index) { 0 }
            if (left != right) return left > right
        }
        return false
    }

    private fun parseVersion(value: String): List<Int> =
        value.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-')
            .split('.')
            .mapNotNull { it.toIntOrNull() }
}
