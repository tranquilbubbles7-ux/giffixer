package app.giffixer

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.File

/**
 * Encodes real decoded video frames (example/frames/<name>.rgb: width, height, count, then RGB
 * bytes; made with OpenCV, not in git) to example/gif_preview/<name>_kotlin.gif, to compare
 * with the source frames. Skipped when the frame files are missing.
 */
class GifRealVideoTest {
    private fun encode(name: String, delayCs: (Int, Int) -> Int) {
        val src = File("../example/frames/$name.rgb")
        assumeTrue(src.exists())
        DataInputStream(src.inputStream().buffered(1 shl 20)).use { inp ->
            val w = inp.readInt(); val h = inp.readInt(); val n = inp.readInt()
            val rgb = ByteArray(w * h * 3)
            val frames = List(n) {
                inp.readFully(rgb)
                IntArray(w * h) { i ->
                    (0xFF shl 24) or ((rgb[i * 3].toInt() and 0xFF) shl 16) or
                        ((rgb[i * 3 + 1].toInt() and 0xFF) shl 8) or (rgb[i * 3 + 2].toInt() and 0xFF)
                }
            }
            val out = File("../example/gif_preview/${name}_kotlin.gif")
            out.outputStream().buffered().use { o ->
                GifMakerCore.encode(o, w, h, { use -> frames.forEachIndexed { i, f -> use(i, f) } }, { delayCs(it, n) })
            }
            println("$name: ${out.length() / 1024} KB")
        }
    }

    @Test fun twitterSample() = encode("2124859371993620533") { i, n -> ((i + 1L) * 560 / n - i.toLong() * 560 / n).toInt() }

    @Test fun pikachu() = encode("pikachu_cat") { _, _ -> 4 }
}
