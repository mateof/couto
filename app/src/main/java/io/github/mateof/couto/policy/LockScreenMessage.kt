package io.github.mateof.couto.policy

import android.content.Context
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.engine.LostMode

class LockScreenMessage(context: Context) {
    private val owner = DeviceOwner(context)

    fun show(lostMode: LostMode?) {
        val text = lostMode?.lockScreenText()
        if (owner.policies.deviceOwnerLockScreenInfo?.toString() != text) owner.policies.setDeviceOwnerLockScreenInfo(owner.admin, text)
    }
}

fun LostMode.lockScreenText(): String? = listOfNotNull(message, phone).joinToString(" · ").ifEmpty { null }
