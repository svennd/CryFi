package be.localbabymonitor

import be.localbabymonitor.security.Ticket
import be.localbabymonitor.security.randomBytes
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class PairingQrTest {
    private val side = 480
    private fun render(text: String, rotate: Boolean = false): ByteArray {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, side, side)
        return ByteArray(side * side) {
            val x = it % side
            val y = it / side
            val dark = if (rotate) matrix[y, side - 1 - x] else matrix[x, y]
            if (dark) 12 else 242.toByte()
        }
    }

    @Test fun rotatedInviteSurvivesCameraPadding() {
        val ticket = Ticket("192.168.1.23", 49152, randomBytes(32), randomBytes(32)).export()
        val pixels = render(ticket, rotate = true)
        val plane = ByteBuffer.allocate(672 * side)
        for (row in 0 until side) {
            plane.position(row * 672 + 80)
            plane.put(pixels, row * side, side)
        }
        plane.rewind()
        val cropped = squareLuma(plane, 640, side, 672)
        assertArrayEquals(pixels,cropped)
        assertEquals(ticket, readPairingQr(cropped,side))
    }

    @Test fun ipv6InviteDecodes() {
        val ticket = Ticket("fd00::7", 4433, randomBytes(32), randomBytes(32)).export()
        assertEquals(ticket, readPairingQr(render(ticket), side))
    }

    @Test fun unrelatedAndMalformedCodesCannotPair() {
        for (other in listOf("https://example.org", "LB1|broken", "x".repeat(257))) {
            assertThrows(IllegalArgumentException::class.java) { readPairingQr(render(other), side) }
        }
    }

    @Test fun blankFrameKeepsScanning() {
        assertNull(readPairingQr(ByteArray(side * side),side))
    }
}
