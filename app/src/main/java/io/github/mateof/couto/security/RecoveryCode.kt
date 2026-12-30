package io.github.mateof.couto.security

import java.security.SecureRandom

object RecoveryCode {
    private const val UNAMBIGUOUS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private const val LENGTH = 16
    private const val GROUP = 4

    fun generate(): String {
        val random = SecureRandom()
        return List(LENGTH) { UNAMBIGUOUS[random.nextInt(UNAMBIGUOUS.length)] }
            .chunked(GROUP)
            .joinToString("-") { it.joinToString("") }
    }

    fun normalize(typed: String): String = typed.uppercase().filter { it in UNAMBIGUOUS }
}
