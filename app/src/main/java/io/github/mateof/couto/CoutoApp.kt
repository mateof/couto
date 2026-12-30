package io.github.mateof.couto

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import io.github.mateof.couto.apps.AppCatalog
import io.github.mateof.couto.data.NoticeLog
import io.github.mateof.couto.data.NoticeType
import io.github.mateof.couto.data.ReleaseReport
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.data.Storage
import io.github.mateof.couto.data.suspendedApps
import io.github.mateof.couto.lock.ScreenLock
import io.github.mateof.couto.monitor.CrashGuard
import io.github.mateof.couto.monitor.DeviceMonitor
import io.github.mateof.couto.monitor.TimeSource
import io.github.mateof.couto.policy.AppSuspender
import io.github.mateof.couto.policy.BaseRestrictions
import io.github.mateof.couto.policy.DeviceRoles
import io.github.mateof.couto.policy.PackageSuspender
import io.github.mateof.couto.security.BootTime
import io.github.mateof.couto.security.PinVault
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

open class CoutoApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val time by lazy { TimeSource() }
    val storage by lazy { Storage(filesDir, noBackupFilesDir) }
    val store by lazy { StateStore(storage, wasSetUp = BaseRestrictions(this)::areApplied) }
    val notices by lazy { NoticeLog(storage, time::instant) }
    val releaseReport by lazy { ReleaseReport(storage) }
    val catalog by lazy { AppCatalog(this) }
    val suspender by lazy { createSuspender() }
    val suspendedApps by lazy { storage.suspendedApps() }
    val roles by lazy { DeviceRoles(this) }
    val pinVault by lazy { PinVault(storage, ::bootTime) { notices.add(NoticeType.PIN_FAILURES) } }
    val monitor by lazy { DeviceMonitor(this, crashGuard) }

    private val crashGuard by lazy {
        CrashGuard(
            storage = storage,
            now = System::currentTimeMillis,
            releaseLock = { ScreenLock(this).deactivate() },
            reportRepeatedFailures = { notices.add(NoticeType.REPEATED_FAILURES) },
        )
    }

    override fun onCreate() {
        super.onCreate()
        crashGuard.install()
    }

    fun forgetEverything() {
        monitor.forget()
        crashGuard.forget()
        notices.clear()
        store.clear()
        storage.clear()
    }

    protected open fun createSuspender(): AppSuspender = PackageSuspender(this)

    private fun bootTime() = BootTime(
        bootCount = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT),
        elapsed = Duration.ofMillis(SystemClock.elapsedRealtime()),
        clock = Instant.now(),
    )
}

val Context.couto: CoutoApp
    get() = applicationContext as CoutoApp
