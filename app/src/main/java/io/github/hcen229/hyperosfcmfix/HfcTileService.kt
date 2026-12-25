package io.github.hcen229.hyperosfcmfix

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.hcen229.hyperosfcmfix.core.AppJson
import io.github.hcen229.hyperosfcmfix.core.BackendStatus
import io.github.hcen229.hyperosfcmfix.core.DaemonClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File

class HfcTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private fun client(): DaemonClient = DaemonClient(File(filesDir, "hfc-daemon.sock").absolutePath)

    override fun onStartListening() {
        super.onStartListening()
        scope.launch { refreshTile() }
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            val tile = qsTile ?: return@launch
            tile.subtitle = getString(R.string.tile_sub_reconnecting)
            tile.updateTile()
            val status = runCatching {
                val json = client().call("reconnect_fcm", timeoutMs = 15_000)
                AppJson.decodeFromJsonElement(BackendStatus.serializer(), json)
            }.getOrNull()
            if (status != null) {
                applyStatusToTile(tile, status, justReconnected = true)
            } else {
                openApp()
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun refreshTile() {
        val tile = qsTile ?: return
        val status = runCatching {
            val json = client().call("get_status", timeoutMs = 2_000)
            AppJson.decodeFromJsonElement(BackendStatus.serializer(), json)
        }.getOrNull()
        if (status == null) {
            tile.state = Tile.STATE_INACTIVE
            tile.subtitle = getString(R.string.tile_sub_offline)
            tile.updateTile()
            return
        }
        applyStatusToTile(tile, status, justReconnected = false)
    }

    private fun applyStatusToTile(tile: Tile, status: BackendStatus, justReconnected: Boolean) {
        val enabled = status.config.enabled
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = when {
            !enabled -> getString(R.string.tile_sub_paused)
            status.fcmConnected == true -> getString(R.string.tile_sub_connected)
            justReconnected -> getString(R.string.tile_sub_reconnected)
            status.fcmConnected == false -> getString(R.string.tile_sub_disconnected)
            else -> getString(R.string.tile_sub_running)
        }
        tile.updateTile()
    }

    @Suppress("DEPRECATION")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pending)
        } else {
            startActivityAndCollapse(intent)
        }
    }
}
