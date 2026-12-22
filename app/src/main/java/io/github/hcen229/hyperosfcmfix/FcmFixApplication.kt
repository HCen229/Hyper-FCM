package io.github.hcen229.hyperosfcmfix

import android.app.Application
import android.content.ComponentCallbacks2
import io.github.hcen229.hyperosfcmfix.core.AppController
import io.github.hcen229.hyperosfcmfix.core.AppIconCache
import io.github.hcen229.hyperosfcmfix.core.SystemNotifier

class FcmFixApplication : Application() {
    lateinit var controller: AppController
        private set

    override fun onCreate() {
        super.onCreate()
        controller = AppController(this)
        SystemNotifier.ensureChannel(this)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            AppIconCache.clear()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        AppIconCache.clear()
    }
}
