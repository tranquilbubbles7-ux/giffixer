package app.giffixer

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/**
 * Writes a looping animated GIF the standard way: every frame is stored whole, with its own
 * palette of up to 256 colors picked from that frame (median cut), and no dithering.
 * Nothing is skipped or left transparent, so each frame is as close to the video as a GIF allows.
 *
 * Pure Kotlin, no Android classes, so it can be tested on a PC.
 */
class GifEncoder(
    private val out: OutputStream,
    private val width: Int,
    private val height: Int,
) {
    /** Palette index for each 18-bit color in the current frame. */
    private val nearest = IntArray(1 shl 18)
    private val counts = IntArray(1 shl 18)
    private val sumR = LongArray(1 shl 18)
    private val sumG = LongArray(1 shl 18)
    private val sumB = LongArray(1 shl 18)

    init {
        require(width in 1..65535 && height in 1..65535)
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        le16(width); le16(height)
        out.write(0) // no global color table: each frame has its own
        out.write(0); out.write(0)
        // Loop forever (NETSCAPE2.0 extension)
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 11))
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(3, 1, 0, 0, 0))
    }

    /** [argb]: width*height pixels. [delayCs]: how long it shows, in 1/100 s. */
    fun addFrame(argb: IntArray, delayCs: Int) {
        require(argb.size == width * height)
        counts.fill(0); sumR.fill(0); sumG.fill(0); sumB.fill(0)
        for (c in argb) {
            val k = key18(c)
            counts[k]++
            sumR[k] += (c shr 16) and 0xFF; sumG[k] += (c shr 8) and 0xFF; sumB[k] += c and 0xFF
        }
        val palette = medianCut(counts, sumR, sumG, sumB, 256)
        val used = (0 until (1 shl 18)).filter { counts[it] > 0 }.toIntArray()
        // Each color is the average of its pixels; match it to the closest palette color, then
        // move each palette color to the average of what it got. Two rounds of this sharpen it.
        val mean = IntArray(used.size) { j ->
            val k = used[j]; val n = counts[k]
            (((sumR[k] / n).toInt()) shl 16) or (((sumG[k] / n).toInt()) shl 8) or (sumB[k] / n).toInt()
        }
        repeat(REFINE_ROUNDS + 1) { round ->
            for (j in used.indices) nearest[used[j]] = closest(palette, mean[j])
            if (round == REFINE_ROUNDS) return@repeat
            val n = LongArray(palette.size); val r = LongArray(palette.size)
            val g = LongArray(palette.size); val b = LongArray(palette.size)
            for (k in used) {
                val p = nearest[k]
                n[p] += counts[k]; r[p] += sumR[k]; g[p] += sumG[k]; b[p] += sumB[k]
            }
            for (p in palette.indices) if (n[p] > 0) {
                palette[p] = ((r[p] / n[p]).toInt() shl 16) or ((g[p] / n[p]).toInt() shl 8) or (b[p] / n[p]).toInt()
            }
        }
        val idx = ByteArray(argb.size)
        for (i in argb.indices) idx[i] = nearest[key18(argb[i])].toByte()
        // Graphic control: disposal 1 (leave in place), no transparency.
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, (1 shl 2).toByte()))
        le16(delayCs.coerceIn(2, 65535)) // most viewers treat 0-1 as "slow"
        out.write(0); out.write(0)
        // Image descriptor with a local color table of 256 entries.
        out.write(0x2C)
        le16(0); le16(0); le16(width); le16(height)
        out.write(0x80 or 7)
        for (j in 0 until 256) {
            val c = if (j < palette.size) palette[j] else 0
            out.write((c shr 16) and 0xFF); out.write((c shr 8) and 0xFF); out.write(c and 0xFF)
        }
        val img = ByteArrayOutputStream(argb.size / 2 + 64)
        lzw(idx, img)
        img.writeTo(out)
    }

    fun finish() {
        out.write(0x3B)
        out.flush()
    }

    private fun le16(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }

    companion object {
        private fun key18(c: Int) = ((c shr 6) and 0x3F000) or ((c shr 4) and 0xFC0) or ((c shr 2) and 0x3F)

        private const val REFINE_ROUNDS = 2

        /** The palette index closest to an RGB color. */
        private fun closest(palette: IntArray, c: Int): Int {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            var best = 0; var bestD = Int.MAX_VALUE
            for (i in palette.indices) {
                val c = palette[i]
                val dr = ((c shr 16) and 0xFF) - r; val dg = ((c shr 8) and 0xFF) - g; val db = (c and 0xFF) - b
                val d = 2 * dr * dr + 4 * dg * dg + 3 * db * db // eyes are most sensitive to green
                if (d < bestD) { bestD = d; best = i }
            }
            return best
        }

        /**
         * Splits the used colors into at most [max] boxes, biggest spread first.
         * Colors are 18-bit keys (6 bits per channel). Returns the palette (RGB, each the average of its pixels).
         */
        internal fun medianCut(
            counts: IntArray, sumR: LongArray, sumG: LongArray, sumB: LongArray, max: Int,
        ): IntArray {
            val used = (0 until (1 shl 18)).filter { counts[it] > 0 }.toIntArray()
            val boxes = mutableListOf(used)
            fun ch(k: Int, axis: Int) = when (axis) { 0 -> (k shr 12) and 63; 1 -> (k shr 6) and 63; else -> k and 63 }
            fun spread(b: IntArray): Pair<Int, Int> { // (range, axis)
                var best = -1; var axis = 0
                for (a in 0..2) {
                    var lo = 63; var hi = 0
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
            return IntArray(boxes.size) { i ->
                var n = 0L; var r = 0L; var g = 0L; var bl = 0L
                for (k in boxes[i]) { n += counts[k]; r += sumR[k]; g += sumG[k]; bl += sumB[k] }
                if (n == 0L) 0 else (((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (bl / n).toInt())
            }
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
