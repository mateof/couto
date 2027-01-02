package io.github.mateof.couto.lock

interface LockPieces {
    val isPermitted: Boolean
    val isScreenEnabled: Boolean
    val isOwner: Boolean

    fun allowed(): Set<String>

    fun allow(packages: Set<String>)

    fun setFeatures()

    fun pinHome()

    fun unpinHome()

    fun enableScreen(isEnabled: Boolean)

    fun leaving(change: () -> Unit)

    fun open()
}

class LockSwitch(private val pieces: LockPieces) {
    val isComplete: Boolean
        get() = pieces.isPermitted && pieces.isScreenEnabled

    val hasRemains: Boolean
        get() = pieces.isPermitted || pieces.isScreenEnabled

    fun isOnWith(packages: Set<String>): Boolean = isComplete && pieces.allowed() == packages

    fun turnOn(packages: Set<String>) {
        val wasComplete = isComplete
        pieces.allow(packages)
        if (wasComplete) return
        pieces.setFeatures()
        pieces.pinHome()
        pieces.enableScreen(true)
        pieces.open()
    }

    fun turnOff() {
        if (!pieces.isOwner) return pieces.enableScreen(false)
        pieces.leaving {
            pieces.unpinHome()
            pieces.allow(emptySet())
            pieces.enableScreen(false)
        }
    }

    fun clearRemains() {
        if (!pieces.isPermitted && pieces.isScreenEnabled) turnOff()
    }

    fun openIfComplete() {
        if (isComplete) pieces.open()
    }
}
