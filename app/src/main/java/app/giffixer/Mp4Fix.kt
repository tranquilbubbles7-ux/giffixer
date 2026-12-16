package app.giffixer

import java.io.ByteArrayOutputStream

/**
 * Repairs MP4s whose frames have uneven lengths, such as the "GIFs" the Twitter app saves.
 * Its muxer counts time in 1/100 s, so 30 fps frames last 3 or 4 ticks; some phones (Samsung's
 * gallery and player) refuse such files and list them as 0:00. The same frames spaced evenly play.
 *
 * Only the index (the moov box) is rewritten. The video data is copied byte for byte.
 * Pure Kotlin, no Android classes, so it can be tested on a PC.
 */
object Mp4Fix {
    private val CONTAINERS = setOf("moov", "trak", "mdia", "minf", "stbl", "edts", "dinf")
    private const val MAC_EPOCH_OFFSET = 2_082_844_800L // seconds from 1904-01-01 to 1970-01-01

    /**
     * fixable: one video track whose timing some phones can't read: uneven frame lengths, or
     * Twitter's 1/100 s clock (its files fail even with even frames). twitter: written by Twitter's muxer.
     */
    data class Analysis(val fixable: Boolean, val twitter: Boolean)

    /** Twitter's muxer counts time in 1/100 s; a fixed file counts in 1/30000 s or finer. */
    private const val COARSE_TIMESCALE = 1000

    class Box(val type: String, var payload: ByteArray, val children: MutableList<Box>?) {
        fun child(t: String) = children?.firstOrNull { it.type == t }
        fun find(vararg path: String): Box? {
            var b: Box? = this
            for (p in path) b = b?.child(p)
            return b
        }
        fun size(): Long = 8L + (children?.sumOf { it.size() } ?: payload.size.toLong())
        fun writeTo(out: ByteArrayOutputStream) {
            val s = size()
            require(s <= 0xFFFF_FFFFL) { "box too large" }
            out.write(be32(s)); out.write(type.toByteArray(Charsets.ISO_8859_1))
            if (children != null) children.forEach { it.writeTo(out) } else out.write(payload)
        }
    }

    /** A top-level box: where it is in the file. */
    data class Range(val type: String, val start: Long, val size: Long, val header: Int)

    // ---------- byte helpers ----------
    private fun u32(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFF) shl 24) or ((b[o + 1].toLong() and 0xFF) shl 16) or
            ((b[o + 2].toLong() and 0xFF) shl 8) or (b[o + 3].toLong() and 0xFF)
    private fun s32(b: ByteArray, o: Int): Int = u32(b, o).toInt()
    private fun u64(b: ByteArray, o: Int): Long = (u32(b, o) shl 32) or u32(b, o + 4)
    private fun be32(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
    private fun put32(b: ByteArray, o: Int, v: Long) = be32(v).copyInto(b, o)
    private fun put64(b: ByteArray, o: Int, v: Long) { put32(b, o, v ushr 32); put32(b, o + 4, v and 0xFFFF_FFFFL) }
    private fun type(b: ByteArray, o: Int) = String(b, o, 4, Charsets.ISO_8859_1)

    /** Reads one top-level box header from [head] (at least 16 bytes, or fewer at the end of the file). */
    fun readHeader(head: ByteArray, headLen: Int, pos: Long, fileSize: Long): Range? {
        if (headLen < 8) return null
        var size = u32(head, 0)
        var hdr = 8
        when (size) {
            1L -> { if (headLen < 16) return null; size = u64(head, 8); hdr = 16 }
            0L -> size = fileSize - pos
        }
        if (size < hdr || pos + size > fileSize) return null
        return Range(type(head, 4), pos, size, hdr)
    }

    fun topLevel(file: ByteArray): List<Range>? {
        val out = mutableListOf<Range>()
        var pos = 0L
        while (pos + 8 <= file.size) {
            val n = minOf(16L, file.size - pos).toInt()
            val r = readHeader(file.copyOfRange(pos.toInt(), pos.toInt() + n), n, pos, file.size.toLong()) ?: return null
            out += r
            pos += r.size
        }
        return out
    }

    private fun parse(b: ByteArray, start: Int, end: Int): MutableList<Box> {
        val out = mutableListOf<Box>()
        var pos = start
        while (pos + 8 <= end) {
            val size = u32(b, pos)
            require(size >= 8 && pos + size <= end) { "bad box size at $pos" }
            val t = type(b, pos + 4)
            val e = (pos + size).toInt()
            out += if (t in CONTAINERS) Box(t, ByteArray(0), parse(b, pos + 8, e))
            else Box(t, b.copyOfRange(pos + 8, e), null)
            pos = e
        }
        return out
    }

    /** [moov] is the whole moov box, header included. */
    private fun parseMoov(moov: ByteArray): Box = Box("moov", ByteArray(0), parse(moov, 8, moov.size))

    private class Track(val trak: Box, val stbl: Box, val mdhd: Box, val stts: Box)

    /** The single video track, or null if the file isn't the simple one-track kind we fix. */
    private fun onlyVideoTrack(moov: Box): Track? {
        val traks = moov.children!!.filter { it.type == "trak" }
        if (traks.size != 1) return null
        val trak = traks[0]
        val hdlr = trak.find("mdia", "hdlr") ?: return null
        if (hdlr.payload.size < 12 || type(hdlr.payload, 8) != "vide") return null
        val stbl = trak.find("mdia", "minf", "stbl") ?: return null
        val mdhd = trak.find("mdia", "mdhd") ?: return null
        val stts = stbl.child("stts") ?: return null
        if (stbl.child("stsz") == null && stbl.child("stz2") == null) return null
        if (stbl.child("stco") == null && stbl.child("co64") == null) return null
        return Track(trak, stbl, mdhd, stts)
    }

    private fun sttsEntries(stts: Box): List<Pair<Long, Long>> {
        val p = stts.payload
        return List(u32(p, 4).toInt()) { k -> u32(p, 8 + 8 * k) to u32(p, 12 + 8 * k) }
    }

    /**
     * Frame lengths differ by more than [UNEVEN_RATIO] (the last frame doesn't count). Twitter's
     * alternate 3 and 4 ticks (33% apart), which the phone can't play. Phone recordings vary by a
     * tick or so of rounding (about 1%) and play fine.
     */
    private fun uneven(entries: List<Pair<Long, Long>>): Boolean {
        var min = Long.MAX_VALUE
        var max = 0L
        entries.forEachIndexed { i, (count, delta) ->
            val c = if (i == entries.lastIndex) count - 1 else count
            if (c > 0 && delta > 0) { min = minOf(min, delta); max = maxOf(max, delta) }
        }
        return max > 0 && max > min * UNEVEN_RATIO
    }

    private const val UNEVEN_RATIO = 1.1

    private fun timescale(mdhd: Box): Long =
        if (mdhd.payload[0].toInt() == 1) u32(mdhd.payload, 20) else u32(mdhd.payload, 12)

    private fun isTwitter(trak: Box): Boolean {
        val hdlr = trak.find("mdia", "hdlr")!!.payload
        val name = if (hdlr.size > 24) String(hdlr, 24, hdlr.size - 24, Charsets.ISO_8859_1) else ""
        return name.contains("Twitter", ignoreCase = true)
    }

    private fun needsFix(t: Track): Boolean =
        uneven(sttsEntries(t.stts)) || (isTwitter(t.trak) && timescale(t.mdhd) < COARSE_TIMESCALE)

    fun analyzeMoov(moov: ByteArray): Analysis {
        val box = parseMoov(moov)
        val track = onlyVideoTrack(box) ?: return Analysis(false, false)
        return Analysis(needsFix(track), isTwitter(track.trak))
    }

    /** The moov box (header included) of a whole file in memory. */
    fun findMoov(file: ByteArray): ByteArray? {
        val r = topLevel(file)?.singleOrNull { it.type == "moov" } ?: return null
        return file.copyOfRange(r.start.toInt(), (r.start + r.size).toInt())
    }

    private tailrec fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)

    /**
     * Returns the file with every frame the same length, or null if it isn't a file this can fix.
     * The total length stays the same. Frames keep their order and the start offset is kept.
     * [dateMillis]: written as the file's creation time, which Android reads back as its date
     * taken, so the video keeps its place in the gallery. null leaves it as it is.
     */
    fun retime(file: ByteArray, dateMillis: Long? = null): ByteArray? {
        val tops = topLevel(file) ?: return null
        val moovRange = tops.singleOrNull { it.type == "moov" } ?: return null
        if (moovRange.header != 8) return null
        val oldMoovStart = moovRange.start.toInt()
        val oldMoovEnd = (moovRange.start + moovRange.size).toInt()
        val moov = parseMoov(file.copyOfRange(oldMoovStart, oldMoovEnd))
        val t = onlyVideoTrack(moov) ?: return null
        val entries = sttsEntries(t.stts)
        if (!needsFix(t)) return null

        // Decode and presentation times as they are now.
        val n = entries.sumOf { it.first }.toInt()
        if (n < 2) return null
        val dts = LongArray(n)
        run {
            var i = 0; var time = 0L
            for ((count, delta) in entries) repeat(count.toInt()) { dts[i++] = time; time += delta }
        }
        val offs = LongArray(n)
        t.stbl.child("ctts")?.let { ctts ->
            val p = ctts.payload
            var i = 0
            for (k in 0 until u32(p, 4).toInt()) {
                val count = u32(p, 8 + 8 * k).toInt()
                val o = s32(p, 12 + 8 * k).toLong()
                repeat(count) { if (i < n) offs[i++] = o }
            }
        }
        val pts = LongArray(n) { dts[it] + offs[it] }
        val order = (0 until n).sortedWith(compareBy({ pts[it] }, { it }))
        val rank = IntArray(n).also { r -> order.forEachIndexed { pos, i -> r[i] = pos } }
        val shift = maxOf(0, (0 until n).maxOf { it - rank[it] })

        // New timing: the same total length split into n equal frames, without rounding.
        val md = t.mdhd.payload
        val v1 = md[0].toInt() == 1
        val oldTs = if (v1) u32(md, 20) else u32(md, 12)
        val oldDur = if (v1) u64(md, 24) else u32(md, 16)
        val total = if (oldDur > 0) oldDur else entries.sumOf { it.first * it.second }
        if (oldTs <= 0 || total <= 0) return null
        val g = gcd(total, n.toLong())
        var ts = oldTs * (n / g)
        var delta = total / g
        if (ts > Int.MAX_VALUE) {
            ts = 90_000
            delta = maxOf(1L, Math.round(total * 90_000.0 / (oldTs.toDouble() * n)))
        } else {
            // Scale up to a common timescale (e.g. 300 -> 30000), as tested on a phone.
            val k = maxOf(1L, 30_000L / ts)
            ts *= k; delta *= k
        }
        val newDur = delta * n
        if (!v1 && newDur > 0xFFFF_FFFFL) return null

        // Presentation start: the edit list started at a time; keep the same frame at the start.
        fun newStartFor(mediaTime: Long): Long {
            val skipped = pts.count { it < mediaTime }
            return (shift + skipped).toLong() * delta
        }

        // stts: one entry
        t.stts.payload = ByteArray(16).also { put32(it, 4, 1); put32(it, 8, n.toLong()); put32(it, 12, delta) }
        // ctts: run-length encoded, version 0 (all offsets are >= 0)
        val newOffs = LongArray(n) { (rank[it] + shift - it).toLong() * delta }
        val hadCtts = t.stbl.child("ctts") != null
        if (hadCtts || newOffs.any { it != 0L }) {
            val runs = mutableListOf<LongArray>()
            for (o in newOffs) if (runs.isNotEmpty() && runs.last()[1] == o) runs.last()[0]++ else runs += longArrayOf(1, o)
            val p = ByteArray(8 + 8 * runs.size)
            put32(p, 4, runs.size.toLong())
            runs.forEachIndexed { k, r -> put32(p, 8 + 8 * k, r[0]); put32(p, 12 + 8 * k, r[1]) }
            if (hadCtts) t.stbl.child("ctts")!!.payload = p
            else t.stbl.children!!.add(t.stbl.children.indexOf(t.stts) + 1, Box("ctts", p, null))
        }
        // mdhd
        if (v1) { put32(md, 20, ts); put64(md, 24, newDur) } else { put32(md, 12, ts); put32(md, 16, newDur) }
        // elst: media times are in the track's timescale; segment durations (movie timescale) stay
        t.trak.child("edts")?.child("elst")?.let { elst ->
            val p = elst.payload
            val ev1 = p[0].toInt() == 1
            val step = if (ev1) 20 else 12
            for (k in 0 until u32(p, 4).toInt()) {
                val o = 8 + step * k
                if (ev1) {
                    val mt = u64(p, o + 8)
                    if (mt != -1L) put64(p, o + 8, newStartFor(mt))
                } else {
                    val mt = s32(p, o + 4).toLong()
                    if (mt != -1L) put32(p, o + 4, newStartFor(mt))
                }
            }
        }
        // mvhd creation time = the date the gallery showed
        if (dateMillis != null) moov.child("mvhd")?.let { mvhd ->
            val secs = dateMillis / 1000 + MAC_EPOCH_OFFSET
            if (mvhd.payload[0].toInt() == 1) put64(mvhd.payload, 4, secs) else put32(mvhd.payload, 4, secs)
        }

        // The moov may have changed size: move chunk offsets that point past it.
        val sizeDelta = moov.size() - (oldMoovEnd - oldMoovStart)
        t.stbl.child("stco")?.let { stco ->
            val p = stco.payload
            for (k in 0 until u32(p, 4).toInt()) {
                val o = 8 + 4 * k
                val v = u32(p, o)
                if (v >= oldMoovEnd) {
                    val nv = v + sizeDelta
                    if (nv !in 0..0xFFFF_FFFFL) return null
                    put32(p, o, nv)
                }
            }
        }
        t.stbl.child("co64")?.let { co ->
            val p = co.payload
            for (k in 0 until u32(p, 4).toInt()) {
                val o = 8 + 8 * k
                val v = u64(p, o)
                if (v >= oldMoovEnd) put64(p, o, v + sizeDelta)
            }
        }

        val out = ByteArrayOutputStream(file.size + 64)
        out.write(file, 0, oldMoovStart)
        moov.writeTo(out)
        out.write(file, oldMoovEnd, file.size - oldMoovEnd)
        return out.toByteArray()
    }
}
