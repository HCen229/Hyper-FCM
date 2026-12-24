package io.github.hcen229.hyperosfcmfix

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val app = context.applicationContext as? FcmFixApplication ?: return
        val pending = goAsync()
        val job = app.controller.startBackground()
        app.controller.scope.launch {
            try {
                withTimeoutOrNull(9_000L) { job.join() }
            } finally {
                pending.finish()
            }
        }
    }
}
