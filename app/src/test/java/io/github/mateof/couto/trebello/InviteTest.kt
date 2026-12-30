package io.github.mateof.couto.trebello

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InviteTest {
    @Test
    fun `the QR of the panel has the address and the code`() {
        val invite = readInvite("""{"v":1,"url":"https://trebello.example.com","code":"ABCDE-FGHJK"}""")

        assertEquals(Invite("https://trebello.example.com", "ABCDE-FGHJK"), invite)
    }

    @Test
    fun `any other QR is not an invite`() {
        listOf(
            "", "https://example.org", "[]", "{}", "{\"v\":1}",
            """{"v":2,"url":"https://trebello.example.com","code":"ABCDE-FGHJK"}""",
            """{"v":1,"url":"https://trebello.example.com"}""",
        ).forEach { assertNull(it, readInvite(it)) }
    }

    @Test
    fun `the code is accepted in lowercase with spaces and with or without its dash`() {
        listOf("ABCDE-FGHJK", "abcdefghjk", " ab cde - fgh jk ").forEach { assertEquals("ABCDEFGHJK", PairingCode.normalize(it)) }
    }

    @Test
    fun `a code with another length or letters that are never used is wrong`() {
        listOf("", "ABCDE", "ABCDE-FGHJKL", "ABCDE-FGHJ0", "ABCDE-FGHI1", "ABCDE_FGHJK").forEach { assertNull(it, PairingCode.normalize(it)) }
    }
}
