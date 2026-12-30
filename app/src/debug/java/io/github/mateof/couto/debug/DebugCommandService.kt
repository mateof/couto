package io.github.mateof.couto.debug

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.lock.ScreenLock
import io.github.mateof.couto.policy.BaseRestrictions
import io.github.mateof.couto.policy.DeviceRelease
import io.github.mateof.couto.policy.EssentialPackages
import io.github.mateof.couto.policy.PackageSuspender

class DebugCommandService : Service() {
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) return START_NOT_STICKY
        val delayMillis = intent.getIntExtra("delaySeconds", 0) * 1000L
        handler.postDelayed({
            Log.i(TAG, "${intent.action}: ${execute(intent)}")
            stopSelf(startId)
        }, delayMillis)
        return START_NOT_STICKY
    }

    private fun execute(intent: Intent): Any {
        val packages = intent.getStringExtra("packages")?.split(",").orEmpty().toSet()
        return when (intent.action) {
            "status" -> status()
            "essentials" -> EssentialPackages(this).resolve()
            "suspend" -> "not applied=${PackageSuspender(this).suspend(packages)}"
            "resume" -> "not applied=${PackageSuspender(this).resume(packages)}"
            "restrict" -> BaseRestrictions(this).apply()
            "lock" -> ScreenLock(this).activate()
            "unlock" -> ScreenLock(this).deactivate()
            "release" -> DeviceRelease(this).run()
            else -> "unknown command"
        }
    }

    private fun status(): String {
        val owner = DeviceOwner(this)
        return "deviceOwner=${owner.isActive} locked=${ScreenLock(this).isActive}"
    }

    private companion object {
        const val TAG = "CoutoDebug"
    }
}
