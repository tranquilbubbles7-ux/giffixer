package app.giffixer

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import java.io.File
import kotlin.math.roundToInt

/** Turns a (repaired, readable) video into a looping GIF with the same frames and timing. */
object GifMaker {
    /** Frames decoded at a time: a handful of full-size bitmaps, so memory stays small. */
    private const val BATCH = 8

    fun make(video: File, gif: File) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(video.path)
            val count = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull()
                ?: error("Couldn't count the frames")
            val durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: error("Couldn't read the length")
            check(count > 0 && durationMs > 0) { "Empty video" }
            // GIF times are in 1/100 s: spread the rounding so the total length stays right.
            val totalCs = (durationMs / 10.0).roundToInt().coerceAtLeast(count)
            fun delay(i: Int) = ((i + 1L) * totalCs / count - i.toLong() * totalCs / count).toInt()

            val params = MediaMetadataRetriever.BitmapParams().apply { preferredConfig = Bitmap.Config.ARGB_8888 }
            val first = r.getFrameAtIndex(0, params) ?: error("Couldn't read the frames")
            val w = first.width
            val h = first.height
            first.recycle()
            val pixels = IntArray(w * h)
            // Decoded twice (palette, then encoding), a batch at a time.
            val forEachFrame: ((Int, IntArray) -> Unit) -> Unit = { use ->
                var i = 0
                while (i < count) {
                    val n = minOf(BATCH, count - i)
                    val frames = r.getFramesAtIndex(i, n, params)
                    check(frames.size == n) { "Couldn't read the frames" }
                    for (bmp in frames) {
                        check(bmp.width == w && bmp.height == h) { "Frames change size" }
                        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
                        bmp.recycle()
                        use(i, pixels)
                        i++
                    }
                }
            }
            gif.outputStream().buffered().use { out -> GifMakerCore.encode(out, w, h, forEachFrame, ::delay) }
        } finally {
            runCatching { r.release() }
        }
    }
}
