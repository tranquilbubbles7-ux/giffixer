package app.giffixer

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/**
 * Writes a looping animated GIF from video frames, one frame at a time (memory stays small).
 *
 * - Each frame gets its own 255-color palette (median cut), so colors stay close to the video.
 * - Pixels that barely changed since the last frame are left transparent, and each frame is
 *   cropped to the area that changed. Video noise would otherwise redraw every pixel each frame.
 * - A frame that changes nothing adds its time to the previous one.
 *
 * Pure Kotlin, no Android classes, so it can be tested on a PC.
 */
class GifEncoder(private val out: OutputStream, private val width: Int, private val height: Int) {
    /** Displayed color of each pixel after the frames so far (what the next frame is compared with). */
    private val shown = IntArray(width * height)
    private var frames = 0
    private var pending: ByteArray? = null // image data of the last frame, waiting for its delay
    private var pendingDelay = 0
    private var pendingTransparent = false

    init {
        require(width in 1..65535 && height in 1..65535)
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        le16(width); le16(height)
        out.write(0x70) // no global color table, 8 bits of color resolution
        out.write(0); out.write(0)
        // Loop forever (NETSCAPE2.0 extension)
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 11))
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(3, 1, 0, 0, 0))
    }

    /** [argb]: width*height pixels. [delayCs]: how long it shows, in 1/100 s. */
    fun addFrame(argb: IntArray, delayCs: Int) {
        require(argb.size == width * height)
        val first = frames == 0
        frames++
        // Which pixels changed enough to redraw, and the box around them.
        val changed = BooleanArray(argb.size)
        var minX = width; var minY = height; var maxX = -1; var maxY = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val i = row + x
                if (first || differs(argb[i], shown[i])) {
                    changed[i] = true
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) { // nothing changed: show the previous frame longer
            pendingDelay += delayCs
            return
        }
        flush()
        val bw = maxX - minX + 1
        val bh = maxY - minY + 1

        // Palette from the pixels that will be drawn.
        val counts = IntArray(32768)
        val sumR = LongArray(32768); val sumG = LongArray(32768); val sumB = LongArray(32768)
        for (y in minY..maxY) for (x in minX..maxX) {
            val i = y * width + x
            if (!changed[i]) continue
            val c = argb[i]
            val k = key(c)
            counts[k]++
            sumR[k] += (c shr 16) and 0xFF; sumG[k] += (c shr 8) and 0xFF; sumB[k] += c and 0xFF
        }
        val (palette, lookup) = medianCut(counts, sumR, sumG, sumB, 255)
        val transparent = palette.size // the index after the last color

        // Indices for the box; update what's shown.
        val idx = ByteArray(bw * bh)
        var p = 0
        for (y in minY..maxY) for (x in minX..maxX) {
            val i = y * width + x
            if (changed[i]) {
                val ci = lookup[key(argb[i])]
                idx[p] = ci.toByte()
                shown[i] = palette[ci]
            } else {
                idx[p] = transparent.toByte()
            }
            p++
        }

        val img = ByteArrayOutputStream(bw * bh / 2 + 1024)
        img.write(0x2C)
        img.le16(minX); img.le16(minY); img.le16(bw); img.le16(bh)
        img.write(0x80 or 7) // local color table with 256 entries
        for (k in 0 until 256) {
            val c = if (k < palette.size) palette[k] else 0
            img.write((c shr 16) and 0xFF); img.write((c shr 8) and 0xFF); img.write(c and 0xFF)
        }
        lzw(idx, img)
        pending = img.toByteArray()
        pendingDelay = delayCs
        pendingTransparent = !first
    }

    fun finish() {
        flush()
        out.write(0x3B)
        out.flush()
    }

    private fun flush() {
        val img = pending ?: return
        val delay = pendingDelay.coerceIn(2, 65535) // most viewers treat 0-1 as "slow"
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4))
        // disposal 1 (leave in place), transparency flag
        out.write((1 shl 2) or (if (pendingTransparent) 1 else 0))
        le16(delay)
        out.write(if (pendingTransparent) 255 else 0) // transparent index: past every palette color
        out.write(0)
        out.write(img)
        pending = null
    }

    private fun le16(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
    private fun ByteArrayOutputStream.le16(v: Int) { write(v and 0xFF); write((v shr 8) and 0xFF) }

    companion object {
        /** Color difference above which a pixel is redrawn (per channel, 0-255). Hides video noise. */
        private const val TOLERANCE = 6

        private fun key(c: Int) = ((c shr 9) and 0x7C00) or ((c shr 6) and 0x3E0) or ((c shr 3) and 0x1F)

        private fun differs(a: Int, b: Int): Boolean =
            Math.abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)) > TOLERANCE ||
                Math.abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)) > TOLERANCE ||
                Math.abs((a and 0xFF) - (b and 0xFF)) > TOLERANCE

        /**
         * Splits the used colors into at most [max] boxes, biggest spread first.
         * Returns the palette (RGB) and, for each 15-bit color, its palette index.
         */
        internal fun medianCut(
            counts: IntArray, sumR: LongArray, sumG: LongArray, sumB: LongArray, max: Int,
        ): Pair<IntArray, IntArray> {
            val used = (0 until 32768).filter { counts[it] > 0 }.toIntArray()
            val boxes = mutableListOf(used)
            fun ch(k: Int, axis: Int) = when (axis) { 0 -> (k shr 10) and 31; 1 -> (k shr 5) and 31; else -> k and 31 }
            fun spread(b: IntArray): Pair<Int, Int> { // (range * pixels, axis)
                var best = -1; var axis = 0
                for (a in 0..2) {
                    var lo = 31; var hi = 0
                    for (k in b) { val v = ch(k, a); if (v < lo) lo = v; if (v > hi) hi = v }
                    if (hi - lo > best) { best = hi - lo; axis = a }
                }
                return best to axis
            }
            while (boxes.size < max) {
                var pick = -1; var score = 0L; var pickAxis = 0
                for ((i, b) in boxes.withIndex()) {
                    if (b.size < 2) continue
                    val (range, axis) = spread(b)
                    if (range == 0) continue
                    val s = range.toLong() * b.sumOf { counts[it].toLong() }
                    if (s > score) { score = s; pick = i; pickAxis = axis }
                }
                if (pick < 0) break
                val b = boxes[pick].sortedBy { ch(it, pickAxis) }
                val total = b.sumOf { counts[it].toLong() }
                var acc = 0L; var cut = 1
                for (j in b.indices) {
                    acc += counts[b[j]]
                    if (acc * 2 >= total) { cut = (j + 1).coerceIn(1, b.size - 1); break }
                }
                boxes[pick] = b.subList(0, cut).toIntArray()
                boxes.add(b.subList(cut, b.size).toIntArray())
            }
            val palette = IntArray(boxes.size)
            val lookup = IntArray(32768)
            boxes.forEachIndexed { i, b ->
                var n = 0L; var r = 0L; var g = 0L; var bl = 0L
                for (k in b) { n += counts[k]; r += sumR[k]; g += sumG[k]; bl += sumB[k]; lookup[k] = i }
                palette[i] = if (n == 0L) 0 else (((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (bl / n).toInt())
            }
            return palette to lookup
        }

        /** GIF LZW with 8-bit minimum code size, written in 255-byte sub-blocks. */
        internal fun lzw(data: ByteArray, out: ByteArrayOutputStream) {
            val minBits = 8
            val clear = 1 shl minBits
            val eoi = clear + 1
            out.write(minBits)
            val block = ByteArray(255)
            var blockLen = 0
            var bitBuf = 0L
            var bitCount = 0
            var codeBits = minBits + 1
            fun emit(code: Int) {
                bitBuf = bitBuf or (code.toLong() shl bitCount)
                bitCount += codeBits
                while (bitCount >= 8) {
                    block[blockLen++] = (bitBuf and 0xFF).toByte()
                    bitBuf = bitBuf ushr 8
                    bitCount -= 8
                    if (blockLen == 255) { out.write(255); out.write(block, 0, 255); blockLen = 0 }
                }
            }
            // Dictionary: open-addressing hash of (prefix code << 8 | next byte) -> code.
            val size = 8192
            val keys = IntArray(size) { -1 }
            val codes = IntArray(size)
            var next = eoi + 1
            fun reset() { keys.fill(-1); next = eoi + 1; codeBits = minBits + 1 }
            emit(clear)
            if (data.isNotEmpty()) {
                var prefix = data[0].toInt() and 0xFF
                for (i in 1 until data.size) {
                    val k = data[i].toInt() and 0xFF
                    val key = (prefix shl 8) or k
                    var h = ((key * -0x61c88647) ushr 19) and (size - 1)
                    var found = -1
                    while (keys[h] != -1) {
                        if (keys[h] == key) { found = codes[h]; break }
                        h = (h + 1) and (size - 1)
                    }
                    if (found >= 0) { prefix = found; continue }
                    emit(prefix)
                    if (next < 4096) {
                        keys[h] = key; codes[h] = next
                        // Grow the code width one entry late: decoders add each entry one code
                        // behind the encoder.
                        if (next == (1 shl codeBits) && codeBits < 12) codeBits++
                        next++
                    } else {
                        emit(clear)
                        reset()
                    }
                    prefix = k
                }
                emit(prefix)
            }
            emit(eoi)
            if (bitCount > 0) {
                block[blockLen++] = (bitBuf and 0xFF).toByte()
                if (blockLen == 255) { out.write(255); out.write(block, 0, 255); blockLen = 0 }
            }
            if (blockLen > 0) { out.write(blockLen); out.write(block, 0, blockLen) }
            out.write(0)
        }
    }
}
