package io.github.hcen229.hyperosfcmfix

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.hcen229.hyperosfcmfix.core.AppJson
import io.github.hcen229.hyperosfcmfix.core.BackendStatus
import io.github.hcen229.hyperosfcmfix.core.DaemonClient
import io.github.hcen229.hyperosfcmfix.core.GuardConfig
import io.github.hcen229.hyperosfcmfix.core.SystemNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

class AutoProtectUndoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_UNDO) return
        val packageName = intent.getStringExtra(EXTRA_PACKAGE_NAME)?.trim().orEmpty()
        val notifId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        if (notifId >= 0) {
            SystemNotifier.cancel(context, notifId)
        }
        if (packageName.isEmpty()) return

        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(8_000L) {
                    undoAutoProtect(context.applicationContext, packageName)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun undoAutoProtect(context: Context, packageName: String) {
        val client = DaemonClient(File(context.filesDir, "hfc-daemon.sock").absolutePath)
        val status = runCatching {
            val json = client.call("get_status", timeoutMs = 2_500)
            AppJson.decodeFromJsonElement(BackendStatus.serializer(), json)
        }.getOrNull() ?: return

        val existing = status.config.apps[packageName] ?: return
        if (!existing.appEnabled) return

        val updated = status.config.withPolicy(existing.withAppEnabled(enabled = false, initializeDefaults = false))
        val params = buildJsonObject {
            put("config", AppJson.encodeToJsonElement(GuardConfig.serializer(), updated))
            put("expected_generation", status.generation)
            put("apply", true)
        }
        try {
            client.call("replace_config", params, timeoutMs = 6_000)
        } catch (_: Exception) {
        }
        (context as? FcmFixApplication)?.controller?.refreshStatus()
    }

    companion object {
        const val ACTION_UNDO = "io.github.hcen229.hyperosfcmfix.ACTION_UNDO_AUTO_PROTECT"
        const val EXTRA_PACKAGE_NAME = "package_name"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
    }
}
