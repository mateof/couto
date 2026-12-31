package io.github.mateof.couto.lockedboot

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

class LockedBootManifestTest {
    private fun components(manifest: String): List<Element> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(manifest))
        return listOf("application", "activity", "service", "receiver", "provider")
            .flatMap { tag -> document.getElementsByTagName(tag).let { List(it.length) { i -> it.item(i) as Element } } }
    }

    @Test
    fun `only the minimal mode runs before the unlock and no app can start it`() {
        val awake = listOf("src/main/AndroidManifest.xml", "src/debug/AndroidManifest.xml")
            .flatMap(::components)
            .filter { it.getAttribute("android:directBootAware") == "true" || it.getAttribute("android:defaultToDeviceProtectedStorage") == "true" }

        val minimal = listOf(".lockedboot.LostBeforeUnlockActivity", ".lockedboot.LockedBootService", ".lockedboot.LockedBootReceiver")
        assertEquals(minimal, awake.map { it.getAttribute("android:name") })
        assertEquals(setOf("false"), awake.map { it.getAttribute("android:exported") }.toSet())
    }
}
