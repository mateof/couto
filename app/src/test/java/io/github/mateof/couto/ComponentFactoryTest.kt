package io.github.mateof.couto

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComponentFactoryTest {
    private val source = File("src/main/java/io/github/mateof/couto/ComponentFactory.kt").readText()

    @Test
    fun `any component created after the unlock puts the usual guard before a late notice does`() {
        assertTrue("android:appComponentFactory=\".ComponentFactory\"" in File("src/main/AndroidManifest.xml").readText())
        listOf("Activity", "Service", "Receiver").forEach {
            val body = source.substringAfter("override fun instantiate${it}Compat(", "").substringBefore("override fun")
            assertEquals(it, "app?.startAfterUnlock()", body.lines().getOrNull(1)?.trim())
        }
    }

    @Test
    fun `a factory that Android creates again still knows the app`() {
        val companion = source.substringAfter("private companion object {")

        assertTrue("var app: CoutoApp? = null" in companion)
        assertFalse("var app" in source.substringBefore("private companion object {"))
    }

    @Test
    fun `the process is never ended by the unlock`() {
        listOf("CoutoApp.kt", "FullStart.kt", "ComponentFactory.kt").forEach {
            val code = File("src/main/java/io/github/mateof/couto/$it").readText()
            assertFalse(it, "killProcess" in code || "exitProcess" in code)
        }
    }
}
