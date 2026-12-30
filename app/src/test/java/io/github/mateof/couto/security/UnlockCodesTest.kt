package io.github.mateof.couto.security

import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.engine.UnlockChoice
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlockCodesTest {
    private val key = UnlockKey.fromHex((0..31).joinToString("") { "%02x".format(it) })
    private var elapsed = Duration.ofHours(1)
    private var numbers = 0
    private var lockouts = 0
    private val vault = PinVault(TestStorage().open(), { BootTime(1, elapsed, Instant.EPOCH + elapsed) }, { lockouts++ })
        .also { assertTrue(it.save("482913", "ABCD-EFGH-JKMN-PQRS")) }
    private val codes = UnlockCodes(vault, { elapsed.toMillis() }) { numbers++ }

    private fun open(option: String, challenge: String = codes.challenge()) = codes.open(challenge, key.code(challenge, option), key)

    private fun fail() = codes.open(codes.challenge(), "00000000", key)

    @Test
    fun `the codes are the ones of the contract`() {
        val expected = mapOf(
            "482913" to listOf("88716998", "46051616", "37611771", "05791121"),
            "000007" to listOf("25337915", "98310584", "83606758", "39701767"),
        )

        expected.forEach { (challenge, values) ->
            assertEquals(values, listOf("15", "30", "60", "again").map { key.code(challenge, it) })
        }
    }

    @Test
    fun `each code opens for what it was made for and only once`() {
        val expected = mapOf(
            "15" to UnlockChoice.For(Duration.ofMinutes(15)),
            "30" to UnlockChoice.For(Duration.ofMinutes(30)),
            "60" to UnlockChoice.For(Duration.ofMinutes(60)),
            "again" to UnlockChoice.UntilLockedAgain,
        )

        expected.forEach { (option, choice) ->
            val challenge = codes.challenge()
            assertEquals(UnlockAttempt.Opened(choice), open(option, challenge))
            assertNotEquals(challenge, codes.challenge())
            assertEquals(UnlockAttempt.Expired, open(option, challenge))
        }
        assertEquals(PinResult.Wrong(4), vault.verify("111111"))
    }

    @Test
    fun `the number changes after ten minutes and the old code is not a failure`() {
        val challenge = codes.challenge()
        elapsed += Duration.ofMinutes(10).minusMillis(1)
        assertEquals(challenge, codes.challenge())
        elapsed += Duration.ofMillis(1)

        assertEquals(UnlockAttempt.Expired, open("15", challenge))
        assertEquals(PinResult.Wrong(4), vault.verify("111111"))
    }

    @Test
    fun `the number changes after five failures and the wait is the one of the PIN`() {
        val challenge = codes.challenge()
        repeat(4) { assertEquals(UnlockAttempt.Failed(PinResult.Wrong(4 - it)), fail()) }
        assertEquals(challenge, codes.challenge())

        assertEquals(UnlockAttempt.Failed(PinResult.Locked(Duration.ofSeconds(30))), fail())

        assertNotEquals(challenge, codes.challenge())
        assertEquals(1, lockouts)
        assertEquals(PinResult.Locked(Duration.ofSeconds(30)), vault.verify("482913"))
        assertEquals(UnlockAttempt.Failed(PinResult.Locked(Duration.ofSeconds(30))), open("15"))
        elapsed += Duration.ofSeconds(30)
        assertEquals(UnlockAttempt.Opened(UnlockChoice.For(Duration.ofMinutes(15))), open("15"))
    }

    @Test
    fun `failed PINs and failed codes add up`() {
        repeat(3) { vault.verify("111111") }

        assertEquals(UnlockAttempt.Failed(PinResult.Wrong(1)), fail())
        assertEquals(PinResult.Locked(Duration.ofSeconds(30)), vault.verify("111111"))
    }

    @Test
    fun `a code made with another key does not open`() {
        val challenge = codes.challenge()

        assertEquals(UnlockAttempt.Failed(PinResult.Wrong(4)), codes.open(challenge, UnlockKey.generate().code(challenge, "15"), key))
    }

    @Test
    fun `every key is new has 32 bytes and is the same after being saved`() {
        val hex = UnlockKey.generate().toHex()

        assertEquals(64, hex.length)
        assertNotEquals(hex, UnlockKey.generate().toHex())
        assertEquals(hex, UnlockKey.fromHex(hex).toHex())
    }

    @Test
    fun `the number has always six digits`() {
        assertEquals("000000", codes.challenge())
        assertTrue(UnlockCodes(vault, { 0 }).challenge().matches(Regex("[0-9]{6}")))
    }
}
