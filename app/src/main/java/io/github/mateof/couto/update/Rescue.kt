package io.github.mateof.couto.update

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

const val LONGEST_RESCUE_WAIT_MILLIS = 4_000L

suspend fun waitForRescue(
    scope: CoroutineScope,
    longestMillis: Long = LONGEST_RESCUE_WAIT_MILLIS,
    updating: suspend (action: suspend Updater.() -> Unit) -> Unit,
) {
    val rescue = scope.launch {
        updating {
            rescue()
            status.first { it.record.installing == null }
        }
    }
    withTimeoutOrNull(longestMillis) { rescue.join() }
}
