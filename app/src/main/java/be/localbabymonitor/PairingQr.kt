package be.localbabymonitor

import be.localbabymonitor.security.Ticket
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.nio.ByteBuffer

/** The preview and decoder use exactly the same centered square of the Y plane. */
internal fun squareLuma(buffer: ByteBuffer, width: Int, height: Int, stride: Int): ByteArray {
    val size = minOf(width, height)
    val left = (width - size) / 2
    val top = (height - size) / 2
    val start = buffer.position()
    val pixels = ByteArray(size * size)
    repeat(size) { row ->
        buffer.position(start + (row + top) * stride + left)
        buffer.get(pixels, row * size, size)
    }
    return pixels
}

// null means keep looking. A decoded, unrelated QR is never opened as a URL.
internal fun readPairingQr(pixels: ByteArray, size: Int): String? {
    val source = PlanarYUVLuminanceSource(pixels, size, size, 0, 0, size, size, false)
    val text = try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
    } catch (_: ReaderException) {
        return null
    }
    return Ticket.parse(text).export()
}
