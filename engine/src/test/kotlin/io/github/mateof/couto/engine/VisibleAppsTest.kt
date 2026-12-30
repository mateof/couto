package io.github.mateof.couto.engine

import io.github.mateof.couto.engine.ActivityChange.DESTROYED
import io.github.mateof.couto.engine.ActivityChange.PAUSED
import io.github.mateof.couto.engine.ActivityChange.RESUMED
import io.github.mateof.couto.engine.ActivityChange.STOPPED
import org.junit.Assert.assertEquals
import org.junit.Test

class VisibleAppsTest {
    private val home = setOf(VisibleActivity("launcher", "h"))

    private fun after(vararg changes: Pair<String, ActivityChange>) =
        changes.fold(VisibleApps()) { state, (name, change) ->
            val (app, activity) = name.split("/")
            state.after(app, activity, change, home)
        }

    @Test
    fun `both halves of a split screen are visible`() {
        assertEquals(setOf("video", "chat"), after("video/a" to RESUMED, "chat/a" to RESUMED).packages)
    }

    @Test
    fun `an app in a floating window stays visible although it is paused`() {
        assertEquals(setOf("video", "launcher"), after("video/a" to RESUMED, "video/a" to PAUSED, "launcher/h" to RESUMED).packages)
    }

    @Test
    fun `an app leaves when it stops`() {
        assertEquals(
            setOf("launcher"),
            after("video/a" to RESUMED, "video/a" to PAUSED, "launcher/h" to RESUMED, "video/a" to STOPPED).packages,
        )
    }

    @Test
    fun `a late stop of one screen does not hide another copy of the same screen`() {
        assertEquals(
            setOf("web"),
            after("web/tab" to RESUMED, "web/tab" to PAUSED, "web/tab" to RESUMED, "web/tab" to STOPPED, "web/tab" to DESTROYED).packages,
        )
    }

    @Test
    fun `an app that crashed without pausing is forgotten when the launcher appears`() {
        assertEquals(setOf("launcher"), after("game/a" to RESUMED, "launcher/h" to RESUMED).packages)
    }

    @Test
    fun `another screen of the launcher app beside a game does not hide it`() {
        assertEquals(setOf("game", "launcher"), after("game/a" to RESUMED, "launcher/settings" to RESUMED).packages)
    }
}
