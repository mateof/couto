package io.github.mateof.couto

import android.app.Application
import android.content.Context
import io.github.mateof.couto.apps.AppCatalog
import io.github.mateof.couto.data.NoticeLog
import io.github.mateof.couto.data.NoticeType
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.lock.ScreenLock
import io.github.mateof.couto.monitor.CrashGuard
import io.github.mateof.couto.monitor.DeviceMonitor
import io.github.mateof.couto.monitor.TimeSource
import io.github.mateof.couto.security.PinVault

class CoutoApp : Application() {
    val time by lazy { TimeSource() }
    val store by lazy { StateStore(this) }
    val notices by lazy { NoticeLog(this, time::instant) }
    val catalog by lazy { AppCatalog(this) }
    val pinVault by lazy { PinVault(this) { notices.add(NoticeType.PIN_FAILURES) } }
    val monitor by lazy { DeviceMonitor(this, store, notices, time, catalog, crashGuard) }

    private val crashGuard by lazy {
        CrashGuard(this) {
            ScreenLock(this).deactivate()
            notices.add(NoticeType.REPEATED_FAILURES)
        }
    }

    override fun onCreate() {
        super.onCreate()
        crashGuard.install()
    }
}

val Context.couto: CoutoApp
    get() = applicationContext as CoutoApp
