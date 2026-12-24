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

enum class UpdateStatus {
    OFF,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    NO_RELEASES,
    NO_CHANNEL_RELEASE,
    RATE_LIMITED,
    HTTP_ERROR,
    ERROR,
}

data class UpdateInfo(
    val release: GithubRelease?,
    val newer: Boolean,
    val status: UpdateStatus,
    val httpCode: Int? = null,
    val errorDetail: String? = null,
)

object UpdateChecker {
    const val REPO_URL = "https://github.com/HCen229/Hyper-FCM"
    private const val RELEASES_API_URL =
        "https://api.github.com/repos/HCen229/Hyper-FCM/releases?per_page=20"
    private const val RELEASES_ATOM_URL =
        "https://github.com/HCen229/Hyper-FCM/releases.atom"

    @Volatile private var cachedEtag: String? = null
    @Volatile private var cachedReleases: List<GithubRelease>? = null

    suspend fun check(channel: UpdateChannel, currentVersion: String): UpdateInfo =
        withContext(Dispatchers.IO) {
            if (channel == UpdateChannel.OFF) {
                return@withContext UpdateInfo(null, false, UpdateStatus.OFF)
            }
            val apiResult = runCatching { fetchFromApi(currentVersion) }
            val releases = apiResult.getOrNull()
            if (releases != null) {
                return@withContext evaluateReleases(releases, channel, currentVersion)
            }
            val apiFailure = apiResult.exceptionOrNull()
            if (apiFailure is ApiStatusException && apiFailure.code == 404) {
                return@withContext UpdateInfo(null, false, UpdateStatus.NO_RELEASES)
            }
            val atomResult = runCatching { fetchFromAtom(currentVersion) }
            val atomReleases = atomResult.getOrNull()
            if (atomReleases != null) {
                return@withContext evaluateReleases(atomReleases, channel, currentVersion)
            }
            val error = apiFailure ?: atomResult.exceptionOrNull()
            when {
                error is ApiStatusException && (error.code == 403 || error.code == 429) ->
                    UpdateInfo(null, false, UpdateStatus.RATE_LIMITED, httpCode = error.code)
                error is ApiStatusException ->
                    UpdateInfo(null, false, UpdateStatus.HTTP_ERROR, httpCode = error.code)
                else ->
                    UpdateInfo(null, false, UpdateStatus.ERROR, errorDetail = error?.message ?: error?.javaClass?.simpleName)
            }
        }

    private fun evaluateReleases(
        releases: List<GithubRelease>,
        channel: UpdateChannel,
        currentVersion: String,
    ): UpdateInfo {
        val candidates = releases.filter { release ->
            !release.draft && when (channel) {
                UpdateChannel.STABLE -> !release.prerelease
                UpdateChannel.PRERELEASE -> true
                UpdateChannel.OFF -> false
            }
        }
        val latest = candidates.firstOrNull()
        return if (latest == null) {
            UpdateInfo(null, false, UpdateStatus.NO_CHANNEL_RELEASE)
        } else {
            val newer = isNewer(latest.tagName, currentVersion)
            UpdateInfo(
                release = latest,
                newer = newer,
                status = if (newer) UpdateStatus.UPDATE_AVAILABLE else UpdateStatus.UP_TO_DATE,
            )
        }
    }

    private fun fetchFromApi(currentVersion: String): List<GithubRelease> {
        val connection = (URL(RELEASES_API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Hyper-FCM/$currentVersion")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            cachedEtag?.let { setRequestProperty("If-None-Match", it) }
        }
        try {
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                cachedReleases?.let { return it }
            }
            if (code !in 200..299) {
                throw ApiStatusException(code)
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val releases = AppJson.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(GithubRelease.serializer()),
                body,
            )
            connection.getHeaderField("ETag")?.takeIf { it.isNotBlank() }?.let { cachedEtag = it }
            cachedReleases = releases
            return releases
        } finally {
            connection.disconnect()
        }
    }

    private fun fetchFromAtom(currentVersion: String): List<GithubRelease> {
        val connection = (URL(RELEASES_ATOM_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/atom+xml, application/xml")
            setRequestProperty("User-Agent", "Hyper-FCM/$currentVersion")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw ApiStatusException(code)
            }
            val xml = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return parseAtomReleases(xml)
        } finally {
            connection.disconnect()
        }
    }

    internal fun parseAtomReleases(xml: String): List<GithubRelease> {
        val entryRegex = Regex("<entry>([\\s\\S]*?)</entry>")
        val linkRegex = Regex("<link[^>]*href=\"([^\"]+)\"")
        val titleRegex = Regex("<title[^>]*>([\\s\\S]*?)</title>")
        val updatedRegex = Regex("<updated>([^<]+)</updated>")
        val contentRegex = Regex("<content[^>]*>([\\s\\S]*?)</content>")
        return entryRegex.findAll(xml).mapNotNull { match ->
            val block = match.groupValues[1]
            val htmlUrl = linkRegex.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val tagName = htmlUrl.substringAfter("/releases/tag/", "").substringBefore('?').trim()
            if (tagName.isBlank()) return@mapNotNull null
            val title = decodeHtmlEntities(titleRegex.find(block)?.groupValues?.getOrNull(1).orEmpty()).trim()
            val updated = updatedRegex.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val rawHtml = decodeHtmlEntities(contentRegex.find(block)?.groupValues?.getOrNull(1).orEmpty())
            val plainBody = htmlToPlainText(rawHtml)
            GithubRelease(
                tagName = tagName,
                name = title,
                htmlUrl = htmlUrl,
                body = plainBody,
                draft = false,
                prerelease = tagName.contains('-'),
                publishedAt = updated,
                assets = emptyList(),
            )
        }.toList()
    }

    private fun htmlToPlainText(html: String): String {
        if (html.isBlank()) return ""
        return html
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)<li[^>]*>"), "• ")
            .replace(Regex("(?i)</li>"), "\n")
            .replace(Regex("(?i)</(p|h[1-6]|div|ul|ol|pre)>"), "\n\n")
            .replace(Regex("<[^>]+>"), "")
            .let(::decodeHtmlEntities)
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun decodeHtmlEntities(text: String): String =
        text.replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")

    private class ApiStatusException(val code: Int) : Exception("HTTP $code")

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

    fun formatReleaseNotes(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace(Regex("<!--[\\s\\S]*?-->"), "")
            .replace(Regex("\\[([^\\]]+)]\\(([^)]+)\\)"), "$1")
            .lines()
            .mapNotNull { line ->
                val trimmed = line.trimEnd()
                val plain = trimmed
                    .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
                    .replace(Regex("__([^_]+)__"), "$1")
                    .replace("`", "")
                when {
                    plain.trim().startsWith("Full Changelog:", ignoreCase = true) -> null
                    trimmed.matches(Regex("^\\s*[-*_]{3,}\\s*$")) -> ""
                    else -> plain
                        .replace(Regex("^\\s*#{1,6}\\s+"), "")
                        .replace(Regex("^(\\s*)[-*+]\\s+"), "$1• ")
                }
            }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }
}
