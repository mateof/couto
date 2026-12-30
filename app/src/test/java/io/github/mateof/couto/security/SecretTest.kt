package io.github.mateof.couto.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretTest {
    @Test
    fun `only the right PIN matches and the PIN is not stored`() {
        val hash = SecretHash.of("482913")

        assertTrue(hash.matches("482913"))
        assertFalse(hash.matches("482914"))
        assertFalse(hash.hash.decodeToString().contains("482913"))
    }

    @Test
    fun `the same PIN gives a different hash each time`() {
        assertNotEquals(SecretHash.of("482913").hash.toList(), SecretHash.of("482913").hash.toList())
    }

    @Test
    fun `a recovery code can be typed in lower case and without separators`() {
        val code = RecoveryCode.generate()

        assertEquals(19, code.length)
        assertNotEquals(code, RecoveryCode.generate())
        assertEquals(RecoveryCode.normalize(code), RecoveryCode.normalize(code.lowercase().replace("-", " ")))
    }
}
