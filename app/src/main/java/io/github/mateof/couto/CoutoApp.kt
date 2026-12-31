package io.github.mateof.couto

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Network
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.alarm.Alarm
import io.github.mateof.couto.alarm.AlarmSpeaker
import io.github.mateof.couto.alarm.PhoneWaker
import io.github.mateof.couto.alarm.SystemSpeaker
import io.github.mateof.couto.apps.AppCatalog
import io.github.mateof.couto.data.NoticeLog
import io.github.mateof.couto.data.NoticeType
import io.github.mateof.couto.data.ReleaseReport
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.data.Storage
import io.github.mateof.couto.data.credentialStorage
import io.github.mateof.couto.data.suspendedApps
import io.github.mateof.couto.data.valueOrNull
import io.github.mateof.couto.location.LocationAccess
import io.github.mateof.couto.location.LocationNotifier
import io.github.mateof.couto.location.LocationService
import io.github.mateof.couto.location.LocationSharing
import io.github.mateof.couto.location.LocationSource
import io.github.mateof.couto.location.TrackLog
import io.github.mateof.couto.lock.CurrentCall
import io.github.mateof.couto.lock.ScreenLock
import io.github.mateof.couto.lockedboot.LockedBoot
import io.github.mateof.couto.lockedboot.forgetStates
import io.github.mateof.couto.lockedboot.keptForLockedBoot
import io.github.mateof.couto.monitor.CrashGuard
import io.github.mateof.couto.monitor.DeviceMonitor
import io.github.mateof.couto.monitor.MonitorService
import io.github.mateof.couto.monitor.TimeSource
import io.github.mateof.couto.policy.AppSuspender
import io.github.mateof.couto.policy.BaseRestrictions
import io.github.mateof.couto.policy.DialerRole
import io.github.mateof.couto.policy.HomeRole
import io.github.mateof.couto.policy.KeyboardRole
import io.github.mateof.couto.policy.PackageSuspender
import io.github.mateof.couto.policy.RoleFallback
import io.github.mateof.couto.policy.RoleKeeper
import io.github.mateof.couto.security.BootTime
import io.github.mateof.couto.security.KeystoreBox
import io.github.mateof.couto.security.PinVault
import io.github.mateof.couto.security.UnlockCodes
import io.github.mateof.couto.trebello.AndroidPhone
import io.github.mateof.couto.trebello.DeviceApi
import io.github.mateof.couto.trebello.EventStream
import io.github.mateof.couto.trebello.LinkStore
import io.github.mateof.couto.trebello.OrderRunner
import io.github.mateof.couto.trebello.Outbox
import io.github.mateof.couto.trebello.Reports
import io.github.mateof.couto.trebello.SyncPlan
import io.github.mateof.couto.trebello.Trebello
import io.github.mateof.couto.update.AndroidUpdatePhone
import io.github.mateof.couto.update.ReleaseServer
import io.github.mateof.couto.update.Updater
import io.github.mateof.couto.update.waitForRescue
import java.io.File
import java.net.URL
import java.net.URLConnection
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

open class CoutoApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val time by lazy { TimeSource() }
    val storage by lazy { credentialStorage(filesDir, noBackupFilesDir, isUnlocked) }
    val lockedBoot by lazy {
        val storage = createDeviceProtectedStorageContext().run { Storage(filesDir, noBackupFilesDir) }
        LockedBoot(this, storage, speaker, scope)
    }
    val store by lazy {
        StateStore(storage, wasSetUp = BaseRestrictions(this)::areApplied).also(lockedBoot.work::handOver)
    }
    val notices by lazy { NoticeLog(storage, onAdded = { trebello.noticed(it) }, now = time::instant) }
    val releaseReport by lazy { ReleaseReport(storage) }
    val catalog by lazy { AppCatalog(this) }
    val suspender by lazy { createSuspender() }
    val suspendedApps by lazy { storage.suspendedApps() }
    val roles: RoleFallback by lazy {
        RoleKeeper(
            keyboard = KeyboardRole(this),
            dialer = DialerRole(this),
            launcher = HomeRole(this),
            background = Dispatchers.IO.asExecutor(),
            elapsedMillis = SystemClock::elapsedRealtime,
            onChanged = { monitor.evaluateSoon() },
            onFailure = { Log.e("CoutoRoles", "Android did not change a default app", it) },
        )
    }
    val pinVault by lazy { PinVault(storage, ::bootTime) { notices.add(NoticeType.PIN_FAILURES) } }
    val unlockCodes by lazy { UnlockCodes(pinVault, SystemClock::elapsedRealtime) }
    val monitor by lazy { DeviceMonitor(this, crashGuard) }

    private val speaker by lazy { createSpeaker() }
    private val phoneWaker by lazy { PhoneWaker(this) { alarm.check() } }
    val alarm: Alarm by lazy {
        Alarm(store, speaker, CurrentCall(this)::isActive, SystemClock::elapsedRealtime, phoneWaker::wakeIn) {
            Log.e("CoutoAlarm", "The alarm could not sound", it)
        }
    }

    val positions by lazy { LocationSource(this, time) }
    val location by lazy {
        val notifier = LocationNotifier(this)
        LocationSharing(store, LocationAccess(this), positions, time::instant, showService = { LocationService.start(this) }, showAsked = notifier::showAsked)
    }

    val trebello by lazy {
        val track = TrackLog(storage, ZoneId::systemDefault)
        val phone = AndroidPhone(this)
        val outbox = Outbox(storage, SystemClock::elapsedRealtime)
        val links = LinkStore(storage, KeystoreBox { Log.e("CoutoTrebello", "The Keystore failed", it) })
        val api = DeviceApi(SystemClock::elapsedRealtime)
        val reports = Reports(outbox, phone, SystemClock::elapsedRealtime)
        Trebello(
            links = links,
            store = store,
            api = api,
            plan = SyncPlan(SystemClock::elapsedRealtime, Random::nextDouble),
            phone = phone,
            outbox = outbox,
            reports = reports,
            events = EventStream(links, api, phone, SystemClock::elapsedRealtime, Random::nextDouble),
            orders = OrderRunner(storage, links, outbox, reports, phone, track, SystemClock::elapsedRealtime),
            track = track,
        )
    }

    val updater: Updater? by lazy {
        try {
            Updater(storage, File(noBackupFilesDir, "update"), ReleaseServer(SystemClock::elapsedRealtime), AndroidUpdatePhone(this))
        } catch (error: Throwable) {
            Log.e("CoutoUpdate", "Could not prepare the updates", error)
            null
        }
    }

    private val crashGuard by lazy {
        CrashGuard(
            storage = storage,
            version = BuildConfig.VERSION_CODE,
            now = System::currentTimeMillis,
            releaseLock = { ScreenLock(this).deactivate() },
            reportRepeatedFailures = { notices.add(NoticeType.REPEATED_FAILURES) },
        )
    }

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = startAfterUnlock()
    }

    private val fullStart by lazy {
        FullStart(
            scope = scope,
            isUnlocked = ::isUnlocked,
            installGuard = { crashGuard.install() },
            isFailing = { crashGuard.isFailing() },
            rescue = { waitForRescue(scope) { updating(it) } },
            endLockedBoot = ::endLockedBoot,
            wasReleaseCutOff = { releaseReport.wasInterrupted },
            startServices = ::startServices,
            canManage = { releaseReport.canManage(DeviceOwner(this).isActive) },
            launchMonitor = { MonitorService.start(this) },
        )
    }

    val isUnlocked: Boolean
        get() = getSystemService(UserManager::class.java).isUserUnlocked

    val isReady: StateFlow<Boolean>
        get() = fullStart.isReady

    override fun onCreate() {
        super.onCreate()
        registerReceiver(unlockReceiver, IntentFilter(Intent.ACTION_USER_UNLOCKED))
        if (isUnlocked) fullStart.startWithProcess() else lockedBoot.crashGuard.install()
    }

    fun startAfterUnlock() = fullStart.startAfterUnlock()

    fun startMonitor() = fullStart.startMonitor()

    private fun endLockedBoot() {
        val isLockReleased = crashGuard.isLockReleased()
        lockedBoot.work.continueWith(alarm, isLost = !isLockReleased)
    }

    protected open fun startServices() {
        unregisterReceiver(unlockReceiver)
        recoverInterruptedRelease()
        scope.launch { trebello.run() }
        scope.launch { alarm.run() }
        updateSoon()
        scope.launch { store.state.map { it.keptForLockedBoot() }.distinctUntilChanged().collect(lockedBoot.data::keep) }
    }

    fun updateSoon() {
        scope.launch { updating { updateWhenPossible() } }
    }

    suspend fun <T> updating(action: suspend Updater.() -> T): T? = try {
        updater?.action()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        Log.e("CoutoUpdate", "The updater failed", error)
        null
    }

    open fun openUpdateConnection(network: Network, url: URL): URLConnection = network.openConnection(url)

    fun forgetEverything() {
        trebello.forget()
        monitor.forget()
        crashGuard.forget()
        notices.clear()
        updater?.forget()
        forgetStates(store, storage, lockedBoot.data)
    }

    private fun recoverInterruptedRelease() {
        releaseReport.recover(
            isDeviceOwner = DeviceOwner(this)::isActive,
            pausedApps = { suspendedApps.read().valueOrNull().orEmpty().filter(suspender::isSuspended).toSet() },
            onStillManaged = { notices.add(NoticeType.RELEASE_INTERRUPTED) },
            onReleased = ::forgetEverything,
        )
    }

    protected open fun createSuspender(): AppSuspender = PackageSuspender(this)

    protected open fun createSpeaker(): AlarmSpeaker = SystemSpeaker(this)

    private fun bootTime() = BootTime(
        bootCount = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT),
        elapsed = Duration.ofMillis(SystemClock.elapsedRealtime()),
        clock = Instant.now(),
    )
}

val Context.couto: CoutoApp
    get() = applicationContext as CoutoApp
