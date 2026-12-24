package io.github.hcen229.hyperosfcmfix.core

import android.content.Context
import android.net.Uri
import android.os.Build
import io.github.hcen229.hyperosfcmfix.BuildConfig
import io.github.hcen229.hyperosfcmfix.R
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

    fun environmentSummary(context: Context, state: UiState): String {
        val status = state.status
        val modeLabel = when (state.mode) {
            BackendMode.AUTO -> context.getString(R.string.backend_mode_auto)
            BackendMode.ROOT -> context.getString(R.string.backend_mode_root)
            BackendMode.SHIZUKU -> context.getString(R.string.backend_mode_shizuku)
        }
        val backend = when (state.activeBackend) {
            BackendKind.ROOT -> context.getString(R.string.fb_backend_root)
            BackendKind.SHIZUKU -> context.getString(R.string.fb_backend_shizuku)
            null -> context.getString(R.string.fb_backend_disconnected, modeLabel)
        }
        val enabledApps = status?.config?.enabledApps()?.size ?: 0
        val lastOk = when (status?.lastOk) {
            true -> context.getString(R.string.diag_last_ok_true)
            false -> context.getString(R.string.diag_last_ok_false)
            null -> context.getString(R.string.state_never_run)
        }
        return buildString {
            appendLine(context.getString(R.string.fb_app_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
            appendLine(context.getString(R.string.fb_device, deviceLabel()))
            appendLine(context.getString(R.string.fb_os, osVersionLabel()))
            appendLine(context.getString(R.string.fb_backend, backend))
            if (status != null) {
                val guardState = if (status.config.enabled) {
                    context.getString(R.string.fb_protection_running)
                } else {
                    context.getString(R.string.fb_protection_paused)
                }
                appendLine(context.getString(R.string.fb_protection, guardState, enabledApps))
                appendLine(context.getString(R.string.fb_gms_aurogon, tri(context, status.gmsPresent), tri(context, status.aurogonEffective)))
                appendLine(context.getString(R.string.fb_last_run, lastOk, formatDateTime(context, status.lastRunMs)))
                if (!status.lastError.isNullOrBlank()) {
                    appendLine(context.getString(R.string.fb_last_error, status.lastError))
                }
            } else if (!state.connectionError.isNullOrBlank()) {
                appendLine(context.getString(R.string.fb_conn_error, state.connectionError))
            }
        }.trimEnd()
    }

    fun buildIssueUrl(context: Context, state: UiState): String {
        val env = environmentSummary(context, state)
        val body = buildString {
            appendLine("## Problem Description / 问题描述")
            appendLine("<!-- Describe the issue and steps to reproduce / 请描述遇到的问题以及复现步骤 -->")
            appendLine()
            appendLine("## Environment / 设备与运行环境")
            appendLine("```")
            appendLine(env)
            appendLine("```")
            appendLine()
            appendLine("## Logs (Optional) / 补充日志（可选）")
            appendLine("<!-- Paste copied diagnostics here / 可粘贴在应用内复制的诊断信息 -->")
        }
        return Uri.parse("${UpdateChecker.REPO_URL}/issues/new")
            .buildUpon()
            .appendQueryParameter("title", "[Bug] ")
            .appendQueryParameter("body", body)
            .build()
            .toString()
    }

    fun buildDiagnosticClipboardText(context: Context, state: UiState): String {
        val status = state.status
        return buildString {
            appendLine(environmentSummary(context, state))
            if (status != null && status.lastReport.isNotBlank()) {
                appendLine()
                appendLine("--- Latest Report ---")
                appendLine(status.lastReport)
            }
            if (state.logs.isNotEmpty()) {
                appendLine()
                appendLine("--- Recent Logs ---")
                state.logs.takeLast(80).forEach { entry ->
                    appendLine("${formatClock(entry.tsMs)} ${entry.level}/${entry.tag}: ${entry.message}")
                }
            }
        }.trimEnd().takeLast(120_000)
    }

    private fun tri(context: Context, value: Boolean?): String = when (value) {
        true -> context.getString(R.string.state_normal)
        false -> context.getString(R.string.state_no)
        null -> context.getString(R.string.state_unknown)
    }

    private fun systemProperty(key: String): String? = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        val method = clazz.getMethod("get", String::class.java, String::class.java)
        (method.invoke(null, key, "") as? String)?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()
}
