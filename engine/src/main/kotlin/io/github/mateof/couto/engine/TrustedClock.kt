package io.github.mateof.couto.engine

import kotlin.math.abs

private const val SUSPICIOUS_DIFFERENCE_MILLIS = 2 * 60 * 1000L

data class ClockAnchor(val trustedMillis: Long, val elapsedMillis: Long)

fun trustedMillis(anchor: ClockAnchor?, wallMillis: Long, elapsedMillis: Long): Long =
    if (anchor == null) wallMillis else anchor.trustedMillis + elapsedMillis - anchor.elapsedMillis

fun isClockSuspicious(anchor: ClockAnchor?, wallMillis: Long, elapsedMillis: Long): Boolean =
    abs(wallMillis - trustedMillis(anchor, wallMillis, elapsedMillis)) > SUSPICIOUS_DIFFERENCE_MILLIS
