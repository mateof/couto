package io.github.mateof.couto.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class NewAppPolicyTest {
    private val inventory = AppInventory(known = setOf("video", "chat"))

    @Test
    fun `an app that was not there is new and waits for review`() {
        val review = inventory.review(setOf("video", "chat", "game"), NewApps.BLOCK)

        assertEquals(setOf("game"), review.newApps)
        assertEquals(setOf("game"), review.inventory.unreviewed)
    }

    @Test
    fun `an update keeps the same name so it is not new`() {
        assertEquals(emptySet<String>(), inventory.review(setOf("video", "chat"), NewApps.BLOCK).newApps)
    }

    @Test
    fun `a new app is announced only once`() {
        val first = inventory.review(setOf("video", "chat", "game"), NewApps.BLOCK).inventory

        assertEquals(emptySet<String>(), first.review(setOf("video", "chat", "game"), NewApps.BLOCK).newApps)
    }

    @Test
    fun `installing again a known app does not need another review`() {
        val without = inventory.review(setOf("chat"), NewApps.BLOCK).inventory

        assertEquals(emptySet<String>(), without.review(setOf("chat", "video"), NewApps.BLOCK).newApps)
    }

    @Test
    fun `an unreviewed app that is removed and installed again needs review`() {
        val installed = inventory.review(setOf("game"), NewApps.BLOCK).inventory
        val removed = installed.review(emptySet(), NewApps.BLOCK).inventory

        assertEquals(setOf("game"), removed.review(setOf("game"), NewApps.BLOCK).newApps)
    }

    @Test
    fun `allowing new apps accepts the ones that were waiting and announces the next ones`() {
        val waiting = inventory.review(setOf("game"), NewApps.BLOCK).inventory
        val allowed = waiting.review(setOf("game", "maps"), NewApps.ALLOW)

        assertEquals(emptySet<String>(), allowed.inventory.unreviewed)
        assertEquals(setOf("maps"), allowed.newApps)
        assertEquals(emptySet<String>(), allowed.inventory.review(setOf("game", "maps"), NewApps.BLOCK).newApps)
    }
}
