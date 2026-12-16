package app.giffixer

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Puts still WebP frames (the .webp files in example/webp_frames/<name>, made from the decoded videos; not in
 * git) together into example/gif_preview/<name>_anim.webp, to check with a WebP decoder.
 * Skipped when the frames are missing. The structure checks run on the output either way.
 */
class WebpAnimTest {
    private fun le32(b: ByteArray, at: Int) =
        (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or
            ((b[at + 2].toInt() and 0xFF) shl 16) or ((b[at + 3].toInt() and 0xFF) shl 24)

    private fun le24(b: ByteArray, at: Int) = le32(b, at) and 0xFFFFFF

    private fun build(name: String, w: Int, h: Int, durationMs: (Int) -> Int): ByteArray {
        val dir = File("../example/webp_frames/$name")
        assumeTrue(dir.isDirectory)
        val stills = dir.listFiles { f -> f.extension == "webp" }!!.sortedBy { it.name }
        val anim = WebpAnim(w, h)
        stills.forEachIndexed { i, f -> anim.add(f.readBytes(), durationMs(i)) }
        val out = ByteArrayOutputStream()
        anim.finish(out)
        val bytes = out.toByteArray()
        File("../example/gif_preview/${name}_anim.webp").writeBytes(bytes)
        println("$name: ${stills.size} frames, ${bytes.size / 1024} KB")
        checkStructure(bytes, w, h, stills.size)
        return bytes
    }

    /** RIFF size, VP8X animated flag and canvas, loop forever, and one ANMF per frame. */
    private fun checkStructure(b: ByteArray, w: Int, h: Int, frames: Int) {
        assertEquals("RIFF", String(b, 0, 4)); assertEquals("WEBP", String(b, 8, 4))
        assertEquals(b.size - 8, le32(b, 4))
        assertEquals("VP8X", String(b, 12, 4))
        assertEquals(0x02, b[20].toInt() and 0x02)
        assertEquals(w - 1, le24(b, 24)); assertEquals(h - 1, le24(b, 27))
        assertEquals("ANIM", String(b, 30, 4))
        assertEquals(0, (b[42].toInt() and 0xFF) or ((b[43].toInt() and 0xFF) shl 8))
        var p = 44; var n = 0
        while (p < b.size) {
            assertEquals("ANMF", String(b, p, 4))
            val size = le32(b, p + 4)
            assertEquals(w - 1, le24(b, p + 14)); assertEquals(h - 1, le24(b, p + 17))
            p += 8 + size + (size and 1); n++
        }
        assertEquals(b.size, p)
        assertEquals(frames, n)
    }

    @Test fun twitterSample() { build("2124859371993620533", 720, 400) { i -> ((i + 1L) * 5600 / 168 - i * 5600L / 168).toInt() } }

    @Test fun pikachu() { build("pikachu_cat", 450, 326) { 40 } }

    /** A still with an odd-length chunk keeps its padding byte. */
    @Test fun oddChunkIsPadded() {
        val still = ByteArrayOutputStream().apply {
            write("RIFF".toByteArray()); write(byteArrayOf(17, 0, 0, 0)); write("WEBP".toByteArray())
            write("VP8 ".toByteArray()); write(byteArrayOf(5, 0, 0, 0)); write(byteArrayOf(1, 2, 3, 4, 5, 0))
        }.toByteArray()
        val anim = WebpAnim(2, 2)
        anim.add(still, 100)
        val out = ByteArrayOutputStream().also { anim.finish(it) }.toByteArray()
        checkStructure(out, 2, 2, 1)
        assertEquals(16 + 14, le32(out, 48)) // ANMF size: frame header + VP8 chunk with its pad byte
    }
}
