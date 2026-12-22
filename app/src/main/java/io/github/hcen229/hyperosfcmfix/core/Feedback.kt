package io.github.hcen229.hyperosfcmfix.core

import android.net.Uri
import android.os.Build
import io.github.hcen229.hyperosfcmfix.BuildConfig
import io.github.hcen229.hyperosfcmfix.ui.formatClock
import io.github.hcen229.hyperosfcmfix.ui.formatDateTime

object FeedbackBuilder {
    fun osVersionLabel(): String {
        val hyperOs = systemProperty("ro.mi.os.version.incremental")
            ?: systemProperty("ro.mi.os.version.name")
            ?: systemProperty("ro.miui.ui.version.name")
        val androidPart = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        return if (!hyperOs.isNullOrBlank()) "$hyperOs · $androidPart" else androidPart
    }

    fun deviceLabel(): String {
        val brand = Build.BRAND.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        return if (model.startsWith(brand, ignoreCase = true) || brand.isBlank()) {
            model.ifBlank { Build.DEVICE }
        } else {
            "$brand $model"
        }
    }

    fun environmentSummary(state: UiState): String {
        val status = state.status
        val backend = when (state.activeBackend) {
            BackendKind.ROOT -> "Root 原生守护"
            BackendKind.SHIZUKU -> "Shizuku"
            null -> "未连接（模式：${state.mode.label}）"
        }
        val enabledApps = status?.config?.enabledApps()?.size
        val lastOk = when (status?.lastOk) {
            true -> "正常"
            false -> "有失败"
            null -> "未执行"
        }
        return buildString {
            appendLine("应用版本：HyperFCM ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("设备型号：${deviceLabel()}")
            appendLine("系统版本：${osVersionLabel()}")
            appendLine("后端状态：$backend")
            if (status != null) {
                appendLine("保护状态：${if (status.config.enabled) "运行中" else "已暂停"}（已启用 ${enabledApps ?: 0} 个应用）")
                appendLine("GMS / Aurogon：${tri(status.gmsPresent)} / ${tri(status.aurogonEffective)}")
                appendLine("最近执行：$lastOk（${formatDateTime(status.lastRunMs)}）")
                if (!status.lastError.isNullOrBlank()) {
                    appendLine("最近错误：${status.lastError}")
                }
            } else if (!state.connectionError.isNullOrBlank()) {
                appendLine("连接错误：${state.connectionError}")
            }
        }.trimEnd()
    }

    fun buildIssueUrl(state: UiState): String {
        val env = environmentSummary(state)
        val body = buildString {
            appendLine("## 问题描述")
            appendLine("<!-- 请描述遇到的问题以及复现步骤 -->")
            appendLine()
            appendLine("## 设备与运行环境")
            appendLine("```")
            appendLine(env)
            appendLine("```")
            appendLine()
            appendLine("## 补充日志（可选）")
            appendLine("<!-- 如在应用内复制了诊断信息，可粘贴到此处 -->")
        }
        return Uri.parse("${UpdateChecker.REPO_URL}/issues/new")
            .buildUpon()
            .appendQueryParameter("title", "[Bug] ")
            .appendQueryParameter("body", body)
            .build()
            .toString()
    }

    fun buildDiagnosticClipboardText(state: UiState): String {
        val status = state.status
        return buildString {
            appendLine(environmentSummary(state))
            if (status != null && status.lastReport.isNotBlank()) {
                appendLine()
                appendLine("--- 最近报告 ---")
                appendLine(status.lastReport)
            }
            if (state.logs.isNotEmpty()) {
                appendLine()
                appendLine("--- 最近日志 ---")
                state.logs.takeLast(80).forEach { entry ->
                    appendLine("${formatClock(entry.tsMs)} ${entry.level}/${entry.tag}: ${entry.message}")
                }
            }
        }.trimEnd().takeLast(120_000)
    }

    private fun tri(value: Boolean?): String = when (value) {
        true -> "正常"
        false -> "否"
        null -> "未确认"
    }

    private fun systemProperty(key: String): String? = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        val method = clazz.getMethod("get", String::class.java, String::class.java)
        (method.invoke(null, key, "") as? String)?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()
}
