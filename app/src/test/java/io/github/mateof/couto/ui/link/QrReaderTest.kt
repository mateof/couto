package io.github.mateof.couto.ui.link

import io.github.mateof.couto.trebello.Invite
import io.github.mateof.couto.trebello.readInvite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrReaderTest {
    private val width = 320
    private val height = 240
    private val photo = checkNotNull(javaClass.getResource("/qr/panel.pgm")).readBytes().takeLast(width * height).toByteArray()

    @Test
    fun `a tilted and noisy picture of the QR of the panel is read`() {
        val scanned = checkNotNull(readQr(photo, width, width, height))

        assertEquals(Invite("https://trebello.example.com", "ABCDE-FGHJK"), readInvite(scanned))
    }

    @Test
    fun `the padding that some cameras add to each row does not matter`() {
        val rowStride = 384
        val padded = ByteArray(rowStride * (height - 1) + width)
        repeat(height) { row -> photo.copyInto(padded, row * rowStride, row * width, (row + 1) * width) }

        assertEquals(readQr(photo, width, width, height), readQr(padded, rowStride, width, height))
    }

    @Test
    fun `a picture without QR gives nothing`() {
        assertNull(readQr(ByteArray(width * height) { (it % 251).toByte() }, width, width, height))
    }
}
