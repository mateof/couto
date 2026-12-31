package io.github.mateof.couto.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.URL
import java.time.Duration

private const val LARGEST_ANNOUNCEMENT_BYTES = 16L * 1024
const val LARGEST_APK_BYTES = 64L * 1024 * 1024

fun interface UpdateNetwork {
    @Throws(IOException::class)
    fun open(url: URL): HttpURLConnection
}

sealed interface Announcement {
    data class Latest(val release: Release) : Announcement
    data object NoReleases : Announcement
    data object NoConnection : Announcement
    data object Unexpected : Announcement
}

private class UntrustedAddress : IOException()

private class DiskFailure(cause: IOException) : IOException(cause)

class ReleaseServer(private val elapsedMillis: () -> Long) {
    fun latest(network: UpdateNetwork): Announcement = try {
        fetch(network, LATEST_RELEASE_URL) { connection ->
            when (connection.responseCode) {
                HttpURLConnection.HTTP_OK -> readAnnouncement(connection)
                HttpURLConnection.HTTP_NOT_FOUND -> Announcement.NoReleases
                else -> Announcement.Unexpected
            }
        }
    } catch (_: UntrustedAddress) {
        Announcement.Unexpected
    } catch (_: IOException) {
        Announcement.NoConnection
    }

    fun download(
        network: UpdateNetwork,
        release: Release,
        target: File,
        hasRoomFor: (Long) -> Boolean,
        onProgress: (percent: Int?) -> Unit,
    ): UpdateProblem? = try {
        val saved = target.length()
        fetch(network, release.url, start = saved) { connection ->
            val start = if (connection.responseCode == HttpURLConnection.HTTP_PARTIAL) saved else 0
            val announced = connection.contentLengthLong.takeIf { it >= 0 }
            when {
                !connection.isFileFrom(start) -> UpdateProblem.UNEXPECTED_ANSWER
                announced != null && start + announced > LARGEST_APK_BYTES -> UpdateProblem.TOO_LARGE
                !hasRoomFor(announced ?: LARGEST_APK_BYTES) -> UpdateProblem.NO_SPACE
                else -> save(connection, start, announced?.plus(start), target, onProgress)
            }
        }
    } catch (_: UntrustedAddress) {
        UpdateProblem.UNEXPECTED_ANSWER
    } catch (_: DiskFailure) {
        UpdateProblem.NO_SPACE
    } catch (_: IOException) {
        UpdateProblem.NO_CONNECTION
    }

    private fun <T> fetch(network: UpdateNetwork, address: String, start: Long = 0, read: (HttpURLConnection) -> T): T {
        var url = URL(address)
        repeat(MOST_REDIRECTS + 1) {
            val connection = network.open(url)
            try {
                prepare(connection)
                if (start > 0) connection.setRequestProperty("Range", "bytes=$start-")
                if (connection.responseCode !in redirects) return read(connection)
                url = redirect(url, connection.getHeaderField("Location"))
            } finally {
                connection.disconnect()
            }
        }
        throw UntrustedAddress()
    }

    private fun prepare(connection: HttpURLConnection) {
        connection.apply {
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = CONNECT_MILLIS
            readTimeout = READ_MILLIS
            setRequestProperty("User-Agent", "Couto")
            setRequestProperty("Accept-Encoding", "identity")
        }
    }

    private fun HttpURLConnection.isFileFrom(start: Long): Boolean = when (responseCode) {
        HttpURLConnection.HTTP_OK -> true
        HttpURLConnection.HTTP_PARTIAL -> start > 0 && getHeaderField("Content-Range").orEmpty().startsWith("bytes $start-")
        else -> false
    }

    private fun redirect(from: URL, location: String?): URL {
        val next = try {
            URL(from, location ?: throw UntrustedAddress())
        } catch (_: MalformedURLException) {
            throw UntrustedAddress()
        }
        if (next.protocol != "https" || next.userInfo != null) throw UntrustedAddress()
        return next
    }

    private fun readAnnouncement(connection: HttpURLConnection): Announcement {
        val content = ByteArrayOutputStream()
        val isWhole = copy(connection, LARGEST_ANNOUNCEMENT_BYTES, longestAnnouncement, content::write)
        val release = if (isWhole) releaseFrom(content.toByteArray().decodeToString()) else null
        return release?.let(Announcement::Latest) ?: Announcement.Unexpected
    }

    private fun save(
        connection: HttpURLConnection,
        start: Long,
        announced: Long?,
        target: File,
        onProgress: (Int?) -> Unit,
    ): UpdateProblem? {
        var saved = start
        onProgress(null)
        val isWhole = onDisk { FileOutputStream(target, start > 0) }.use { output ->
            copy(connection, LARGEST_APK_BYTES - start, longestDownload) { chunk, offset, count ->
                onDisk { output.write(chunk, offset, count) }
                saved += count
                onProgress(announced?.takeIf { it > 0 }?.let { (saved * 100 / it).toInt() })
            }.also { onDisk { output.fd.sync() } }
        }
        return when {
            !isWhole -> UpdateProblem.TOO_LARGE
            announced != null && saved != announced -> UpdateProblem.NO_CONNECTION
            else -> null
        }
    }

    private fun copy(connection: HttpURLConnection, largest: Long, longest: Duration, write: (ByteArray, Int, Int) -> Unit): Boolean {
        val deadline = elapsedMillis() + longest.toMillis()
        val chunk = ByteArray(CHUNK_BYTES)
        var total = 0L
        connection.inputStream.use { input ->
            while (true) {
                val count = input.read(chunk)
                if (count == -1) return true
                total += count
                if (total > largest) return false
                if (elapsedMillis() > deadline) throw IOException("The answer took too long")
                write(chunk, 0, count)
            }
        }
    }

    private fun <T> onDisk(action: () -> T): T = try {
        action()
    } catch (error: IOException) {
        throw DiskFailure(error)
    }

    companion object {
        private const val MOST_REDIRECTS = 5
        private const val CONNECT_MILLIS = 15_000
        private const val READ_MILLIS = 30_000
        private const val CHUNK_BYTES = 64 * 1024
        private val redirects = setOf(301, 302, 303, 307, 308)
        private val longestAnnouncement = Duration.ofSeconds(30)
        val longestDownload: Duration = Duration.ofMinutes(15)
    }
}
