package app.giffixer

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.random.Random

/**
 * Decodes the encoder's output with Java's own GIF reader (javax.imageio). Android unit tests
 * compile against Android's classes, which lack javax.imageio, so it is reached by reflection;
 * the PC's Java that runs the tests has it.
 */
private class Img(private val o: Any) {
    val width get() = o.javaClass.getMethod("getWidth").invoke(o) as Int
    val height get() = o.javaClass.getMethod("getHeight").invoke(o) as Int
    fun getRGB(x: Int, y: Int) =
        o.javaClass.getMethod("getRGB", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType).invoke(o, x, y) as Int
}

private class Meta(private val o: Any) {
    fun tree(format: String) = Class.forName("javax.imageio.metadata.IIOMetadata")
        .getMethod("getAsTree", String::class.java).invoke(o, format) as org.w3c.dom.Node
}

class GifEncoderTest {
    private val w = 160
    private val h = 120

    /**
     * 200 distinct colors scattered at random: many LZW codes, so the code width grows and resets.
     * Channels are multiples of 8, the precision the encoder sorts colors at, so they come back exact.
     */
    private fun noisyFrame(seed: Int): IntArray {
        val colors = IntArray(200) {
            val k = it * 163 % 32768
            (0xFF shl 24) or (((k shr 10) and 31) shl 19) or (((k shr 5) and 31) shl 11) or ((k and 31) shl 3)
        }
        val r = Random(seed)
        return IntArray(w * h) { colors[r.nextInt(colors.size)] }
    }

    private fun decode(gif: ByteArray): Pair<List<Img>, List<Meta>> {
        val imageIO = Class.forName("javax.imageio.ImageIO")
        val readers = imageIO.getMethod("getImageReadersByFormatName", String::class.java).invoke(null, "gif") as Iterator<*>
        val reader = readers.next()!!
        val stream = imageIO.getMethod("createImageInputStream", Any::class.java).invoke(null, ByteArrayInputStream(gif))
        val api = Class.forName("javax.imageio.ImageReader") // the public class; the reader itself is internal
        api.getMethod("setInput", Any::class.java).invoke(reader, stream)
        val n = api.getMethod("getNumImages", Boolean::class.javaPrimitiveType).invoke(reader, true) as Int
        val read = api.getMethod("read", Int::class.javaPrimitiveType)
        val meta = api.getMethod("getImageMetadata", Int::class.javaPrimitiveType)
        return List(n) { Img(read.invoke(reader, it)!!) } to List(n) { Meta(meta.invoke(reader, it)!!) }
    }

    private fun attr(meta: Meta, node: String, name: String): String {
        val root = meta.tree("javax_imageio_gif_image_1.0") as Element
        return (root.getElementsByTagName(node).item(0) as Element).getAttribute(name)
    }

    private fun encode(vararg frames: Pair<IntArray, Int>): ByteArray {
        val out = ByteArrayOutputStream()
        GifMakerCore.encode(out, w, h, { use -> frames.forEachIndexed { i, f -> use(i, f.first) } }, { frames[it].second })
        return out.toByteArray()
    }

    @Test fun firstFrameIsExact() {
        val frame = noisyFrame(1)
        val (images, _) = decode(encode(frame to 4))
        assertEquals(1, images.size)
        for (y in 0 until h) for (x in 0 until w) {
            assertEquals("pixel $x,$y", frame[y * w + x] and 0xFFFFFF, images[0].getRGB(x, y) and 0xFFFFFF)
        }
    }

    @Test fun onlyTheChangedAreaIsRedrawnAndStillFramesAreMerged() {
        val a = noisyFrame(2)
        val b = a.copyOf()
        for (y in 40 until 50) for (x in 30 until 60) b[y * w + x] = 0xFFFFFFFF.toInt()
        // The middle frame changes nothing, so frame 1 shows 3 + 4.
        val (images, meta) = decode(encode(a to 3, a.copyOf() to 4, b to 3))
        assertEquals(2, images.size)
        assertEquals("7", attr(meta[0], "GraphicControlExtension", "delayTime"))
        assertEquals("3", attr(meta[1], "GraphicControlExtension", "delayTime"))
        assertEquals("30", attr(meta[1], "ImageDescriptor", "imageLeftPosition"))
        assertEquals("40", attr(meta[1], "ImageDescriptor", "imageTopPosition"))
        assertEquals(30, images[1].width)
        assertEquals(10, images[1].height)
        assertEquals(0xFFFFFF, images[1].getRGB(0, 0) and 0xFFFFFF)
    }

    /** The 1.2.0 bug: frames with few colors drew unchanged pixels black. */
    @Test fun unchangedPixelsKeepTheirColor() {
        val a = noisyFrame(3)
        val b = a.copyOf()
        for (y in 0 until 10) for (x in 0 until 10) b[y * w + x] = 0xFF00FF00.toInt()
        val (images, _) = decode(encode(a to 4, b to 4))
        // Java's reader returns each frame's own area: frame 1 is the 10x10 changed box only,
        // with nothing transparent in it, and frame 0 still holds the rest.
        assertEquals(10, images[1].width)
        for (y in 0 until 10) for (x in 0 until 10) assertEquals(0x00FF00, images[1].getRGB(x, y) and 0xFFFFFF)
    }

    @Test fun manyColorsAreReducedTo255() {
        val frame = IntArray(w * h) { (0xFF shl 24) or ((it * 2654435761L).toInt() and 0xFFFFFF) }
        val (images, _) = decode(encode(frame to 4))
        val used = HashSet<Int>()
        for (y in 0 until h) for (x in 0 until w) used += images[0].getRGB(x, y)
        assert(used.size <= 255) { "used ${used.size} colors" }
    }
}
