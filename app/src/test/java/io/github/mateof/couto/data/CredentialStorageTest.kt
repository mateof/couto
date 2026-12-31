package io.github.mateof.couto.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CredentialStorageTest {
    @Test
    fun `before the unlock the rules cannot be taken for lost nor written over`() {
        val test = TestStorage()

        assertThrows(IllegalStateException::class.java) {
            StateStore(credentialStorage(test.main, test.backup, isUnlocked = false)) { true }
        }

        assertEquals(emptyList<File>(), listOf(test.main, test.backup).flatMap { it.listFiles().orEmpty().toList() })
    }
}
