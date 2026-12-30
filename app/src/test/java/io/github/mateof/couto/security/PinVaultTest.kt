package io.github.mateof.couto.security

import io.github.mateof.couto.data.TestStorage
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinVaultTest {
    private val test = TestStorage()
    private var elapsed = Duration.ofHours(1)
    private var lockouts = 0

    private fun vault() = PinVault(
        test.open(),
        bootTime = { BootTime(1, elapsed, Instant.EPOCH + elapsed) },
        onLockout = { lockouts++ },
    )

    private fun savedVault() = vault().also { assertTrue(it.save("482913", "ABCD-EFGH-JKMN-PQRS")) }

    @Test
    fun `the right PIN opens and forgives the earlier failures`() {
        val vault = savedVault()

        assertEquals(PinResult.Wrong(4), vault.verify("111111"))
        assertEquals(PinResult.Correct, vault.verify("482913"))
        assertEquals(PinResult.Wrong(4), vault.verify("111111"))
    }

    @Test
    fun `failures survive the end of the process and the fifth makes even the right PIN wait`() {
        savedVault()
        repeat(4) { vault().verify("111111") }

        assertEquals(PinResult.Locked(Duration.ofSeconds(30)), vault().verify("111111"))
        assertEquals(PinResult.Locked(Duration.ofSeconds(30)), vault().verify("482913"))
        assertEquals(1, lockouts)
    }

    @Test
    fun `with a full disk failures are still counted after the end of the process`() {
        savedVault()
        test.disk.isFull = true

        assertEquals(PinResult.Wrong(4), vault().verify("111111"))
        assertEquals(PinResult.Wrong(3), vault().verify("111111"))
        assertEquals(PinResult.Correct, vault().verify("482913"))
    }

    @Test
    fun `when starting without being able to write the PIN waits and the recovery code opens`() {
        savedVault()
        test.disk.isReadOnly = true
        val vault = vault()

        assertEquals(PinResult.Locked(Duration.ofSeconds(30)), vault.verify("482913"))
        assertEquals(CodeResult.CORRECT, vault.checkRecoveryCode("ABCD-EFGH-JKMN-PQRS"))
        elapsed += Duration.ofSeconds(30)
        assertEquals(PinResult.Correct, vault.verify("482913"))
    }

    @Test
    fun `an attempt cut while being written keeps the earlier count`() {
        savedVault()
        repeat(2) { vault().verify("111111") }
        val vault = vault().apply { lockRemaining() }
        test.disk.cutAfterBytes = 15
        vault.verify("111111")
        test.disk.cutAfterBytes = null

        assertEquals(PinResult.Wrong(2), vault().verify("111111"))
    }

    @Test
    fun `when attempts cannot be written the right PIN opens and every failure makes wait`() {
        val vault = savedVault()
        test.disk.isReadOnly = true

        assertEquals(PinResult.Correct, vault.verify("482913"))
        assertEquals(PinResult.Locked(Duration.ofSeconds(30)), vault.verify("111111"))
        elapsed += Duration.ofSeconds(30)
        assertEquals(PinResult.Locked(Duration.ofMinutes(1)), vault.verify("111111"))
    }

    @Test
    fun `with one damaged copy the PIN still works`() {
        savedVault()
        test.damage("pin.json", test.main)

        assertEquals(PinResult.Correct, vault().verify("482913"))
    }

    @Test
    fun `with both copies damaged no PIN is right and the recovery code still opens`() {
        savedVault()
        test.damage("pin.json", test.main, test.backup)

        repeat(2) { assertEquals(PinResult.Unreadable, vault().verify("482913")) }
        assertEquals(CodeResult.WRONG, vault().checkRecoveryCode("ABCD-EFGH-JKMN-PQRT"))
        assertEquals(CodeResult.CORRECT, vault().checkRecoveryCode("abcd efgh jkmn pqrs"))
    }

    @Test
    fun `with the code damaged too nothing opens`() {
        savedVault()
        test.damage("pin.json", test.main, test.backup)
        test.damage("recovery.json", test.main, test.backup)

        assertEquals(PinResult.Unreadable, vault().verify("482913"))
        assertEquals(CodeResult.UNREADABLE, vault().checkRecoveryCode("ABCD-EFGH-JKMN-PQRS"))
    }

    @Test
    fun `a damaged count of attempts leaves only one before waiting`() {
        savedVault()
        test.damage("attempts.json.slots", test.main)

        assertEquals(PinResult.Locked(Duration.ofSeconds(30)), vault().verify("111111"))
    }

    @Test
    fun `a new PIN that cannot be saved leaves the old PIN and code working`() {
        val vault = savedVault()
        test.disk.isFull = true

        assertFalse(vault.save("735190", "ZZZZ-ZZZZ-ZZZZ-ZZZZ"))

        assertEquals(PinResult.Correct, vault.verify("482913"))
        assertEquals(CodeResult.CORRECT, vault.checkRecoveryCode("ABCD-EFGH-JKMN-PQRS"))
        assertEquals(CodeResult.WRONG, vault.checkRecoveryCode("ZZZZ-ZZZZ-ZZZZ-ZZZZ"))
    }

    @Test
    fun `when only the new PIN does not fit the old code comes back with the old PIN`() {
        val vault = savedVault()
        test.disk.isFull = true
        test.disk.fullFrom = "pin.json"

        assertFalse(vault.save("735190", "ZZZZ-ZZZZ-ZZZZ-ZZZZ"))

        assertEquals(PinResult.Correct, vault.verify("482913"))
        assertEquals(CodeResult.CORRECT, vault().checkRecoveryCode("ABCD-EFGH-JKMN-PQRS"))
    }
}
