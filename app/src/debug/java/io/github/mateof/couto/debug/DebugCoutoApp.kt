package io.github.mateof.couto.debug

import android.annotation.SuppressLint
import android.content.Context
import android.net.Network
import android.os.Handler
import io.github.mateof.couto.CoutoApp
import io.github.mateof.couto.alarm.AlarmSpeaker
import io.github.mateof.couto.policy.AppSuspender
import java.net.URL
import java.net.URLConnection

class DebugCoutoApp : CoutoApp() {
    @Volatile
    var refusedApp: String? = null

    @Volatile
    var isSpeakerBroken = false

    private val updateTests by lazy { getSharedPreferences("update-tests", Context.MODE_PRIVATE) }

    var updateServer: String?
        get() = updateTests.getString("server", null)
        set(server) = updateTests.edit().putString("server", server).apply()

    var crashingVersion: Int
        get() = updateTests.getInt("crashing", 0)
        set(versionCode) = updateTests.edit().putInt("crashing", versionCode).apply()

    private val lockedTests by lazy { createDeviceProtectedStorageContext().getSharedPreferences("locked-tests", Context.MODE_PRIVATE) }

    var crashesBeforeUnlock: Int
        get() = lockedTests.getInt("crashes", 0)
        @SuppressLint("ApplySharedPref")
        set(count) {
            lockedTests.edit().putInt("crashes", count).commit()
        }

    override fun onCreate() {
        super.onCreate()
        if (isUnlocked || crashesBeforeUnlock == 0) return
        crashesBeforeUnlock--
        Handler(mainLooper).postDelayed({ error("Crash before the first unlock requested over adb") }, 8_000)
    }

    override fun startServices() {
        super.startServices()
        val installed = packageManager.getPackageInfo(packageName, 0).longVersionCode
        if (installed == crashingVersion.toLong()) error("Crash on start requested over adb")
    }

    override fun openUpdateConnection(network: Network, url: URL): URLConnection =
        super.openUpdateConnection(network, updateServer?.let { URL(it + url.path) } ?: url)

    override fun createSuspender(): AppSuspender = RefusingSuspender(super.createSuspender()) { refusedApp }

    override fun createSpeaker(): AlarmSpeaker = BreakableSpeaker(super.createSpeaker()) { isSpeakerBroken }
}

private class BreakableSpeaker(private val speaker: AlarmSpeaker, private val isBroken: () -> Boolean) : AlarmSpeaker by speaker {
    override fun play() {
        if (isBroken()) error("The speaker was broken over adb")
        speaker.play()
    }
}

private class RefusingSuspender(
    private val suspender: AppSuspender,
    private val refusedApp: () -> String?,
) : AppSuspender by suspender {
    override fun setSuspended(apps: Set<String>, isSuspended: Boolean): Set<String> {
        val refused = if (isSuspended) emptySet() else apps.filter { it == refusedApp() }.toSet()
        return suspender.setSuspended(apps - refused, isSuspended) + refused
    }
}
