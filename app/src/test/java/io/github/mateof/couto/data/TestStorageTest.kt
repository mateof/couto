package io.github.mateof.couto.data

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TestStorageTest {
    @Test
    fun `the folders of the tests stay inside the build folder, which every run empties`() {
        val build = File("build").canonicalFile
        val test = TestStorage()

        listOf(test.main, test.backup).forEach {
            assertTrue("$it is outside $build", it.canonicalFile.startsWith(build))
        }
    }
}
