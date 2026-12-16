package app.giffixer

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/**
 * Puts still WebP images together into a looping animated WebP. Each frame is a whole still
 * picture (Android can make those, but not animated ones), shown for its own time.
 *
 * Pure Kotlin, no Android classes, so it can be tested on a PC.
 */
class WebpAnim(private val width: Int, private val height: Int) {
    private val frames = ByteArrayOutputStream()
    private var alpha = false
    var count = 0
        private set

    init {
        require(width in 1..(1 shl 24) && height in 1..(1 shl 24))
    }

    /** [still]: a complete still .webp file, [width] x [height]. */
    fun add(still: ByteArray, durationMs: Int) {
        require(still.size >= 20 && fourCC(still, 0) == "RIFF" && fourCC(still, 8) == "WEBP") { "Not a WebP image" }
        // The picture's own chunks: ALPH (transparency, optional) then VP8 (lossy) or VP8L (lossless).
        val data = ByteArrayOutputStream()
        var hasImage = false
        var p = 12
        while (p + 8 <= still.size) {
            val id = fourCC(still, p)
            val size = le32(still, p + 4)
            require(size >= 0 && p + 8 + size <= still.size) { "Broken WebP image" }
            if (id == "ALPH" || id == "VP8 " || id == "VP8L") {
                data.write(still, p, 8 + size)
                if (size and 1 == 1) data.write(0) // chunks are padded to an even length
                if (id != "VP8 ") alpha = true // VP8L may hold transparency too
                if (id != "ALPH") hasImage = true
            }
            p += 8 + size + (size and 1)
        }
        require(hasImage) { "WebP image has no picture" }
        val payload = data.toByteArray()
        frames.writeFourCC("ANMF")
        frames.le32(16 + payload.size)
        frames.le24(0); frames.le24(0) // at the top left
        frames.le24(width - 1); frames.le24(height - 1)
        frames.le24(durationMs.coerceIn(1, 0xFFFFFF))
        frames.write(0b10) // don't blend with the previous frame; leave it in place
        frames.write(payload)
        count++
    }

    fun finish(out: OutputStream) {
        require(count > 0) { "No frames" }
        val body = frames.toByteArray()
        val header = ByteArrayOutputStream()
        header.writeFourCC("VP8X"); header.le32(10)
        header.write(0x02 or (if (alpha) 0x10 else 0)) // animated, maybe with transparency
        header.write(0); header.write(0); header.write(0)
        header.le24(width - 1); header.le24(height - 1)
        header.writeFourCC("ANIM"); header.le32(6)
        header.le32(0) // background color
        header.write(0); header.write(0) // loop forever
        val head = header.toByteArray()
        val riff = ByteArrayOutputStream(12)
        riff.writeFourCC("RIFF"); riff.le32(4 + head.size + body.size); riff.writeFourCC("WEBP")
        riff.writeTo(out)
        out.write(head)
        out.write(body)
        out.flush()
    }

    private companion object {
        fun fourCC(b: ByteArray, at: Int) = String(b, at, 4, Charsets.US_ASCII)
        fun le32(b: ByteArray, at: Int) =
            (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or
                ((b[at + 2].toInt() and 0xFF) shl 16) or ((b[at + 3].toInt() and 0xFF) shl 24)

        fun ByteArrayOutputStream.writeFourCC(s: String) = write(s.toByteArray(Charsets.US_ASCII))
        fun ByteArrayOutputStream.le24(v: Int) { write(v and 0xFF); write((v shr 8) and 0xFF); write((v shr 16) and 0xFF) }
        fun ByteArrayOutputStream.le32(v: Int) { le24(v); write((v ushr 24) and 0xFF) }
    }
}
