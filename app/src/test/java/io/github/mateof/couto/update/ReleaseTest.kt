package io.github.mateof.couto.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseTest {
    private val sha256 = "ab".repeat(32)
    private val url = "https://github.com/mateof/couto/releases/download/v0.2.0/couto.apk"

    private fun announcement(version: String = "\"0.2.0\"", versionCode: String = "2000", hash: String = "\"$sha256\"", url: String = this.url) =
        """{"version":$version,"versionCode":$versionCode,"sha256":$hash,"url":"$url"}"""

    @Test
    fun `an announcement as the workflow writes it is a release`() {
        assertEquals(Release("0.2.0", 2000, sha256), releaseFrom(announcement()))
        assertEquals(url, releaseFrom(announcement())?.url)
    }

    @Test
    fun `a hash in capitals is the same hash`() {
        assertEquals(sha256, releaseFrom(announcement(hash = "\"${sha256.uppercase()}\""))?.sha256)
    }

    @Test
    fun `only the file of that version in the releases of Couto is accepted`() = listOf(
        "http://github.com/mateof/couto/releases/download/v0.2.0/couto.apk",
        "https://github.com/other/couto/releases/download/v0.2.0/couto.apk",
        "https://github.com/mateof/couto/releases/download/v0.3.0/couto.apk",
        "https://github.com/mateof/couto/releases/download/v0.2.0/other.apk",
        "https://github.com.example.org/mateof/couto/releases/download/v0.2.0/couto.apk",
        "https://github.com@example.org/mateof/couto/releases/download/v0.2.0/couto.apk",
        "https://github.com/mateof/couto/releases/download/v0.2.0/couto.apk?x=1",
        "",
    ).forEach { assertNull(it, releaseFrom(announcement(url = it))) }

    @Test
    fun `an announcement with a missing or strange field is not a release`() = listOf(
        "",
        "[]",
        "{}",
        "not json",
        "[".repeat(16_000),
        announcement(version = "\"../../x\""),
        announcement(version = "2"),
        announcement(versionCode = "0"),
        announcement(versionCode = "-5"),
        announcement(versionCode = "\"2000\""),
        announcement(versionCode = "99999999999"),
        announcement(hash = "null"),
        announcement(hash = "\"abc\""),
    ).forEach { assertNull(it.take(80), releaseFrom(it)) }
}
