package io.github.hcen229.hyperosfcmfix

import android.app.Application
import io.github.hcen229.hyperosfcmfix.core.AppController
import io.github.hcen229.hyperosfcmfix.core.SystemNotifier

class FcmFixApplication : Application() {
    lateinit var controller: AppController
        private set

    override fun onCreate() {
        super.onCreate()
        controller = AppController(this)
        SystemNotifier.ensureChannel(this)
    }
}
