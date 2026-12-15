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
            gif.outputStream().buffered().use { out ->
                var encoder: GifEncoder? = null
                var pixels = IntArray(0)
                var i = 0
                while (i < count) {
                    val n = minOf(BATCH, count - i)
                    val frames = r.getFramesAtIndex(i, n, params)
                    check(frames.size == n) { "Couldn't read the frames" }
                    for (bmp in frames) {
                        val enc = encoder ?: GifEncoder(out, bmp.width, bmp.height).also {
                            encoder = it
                            pixels = IntArray(bmp.width * bmp.height)
                        }
                        bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                        bmp.recycle()
                        enc.addFrame(pixels, delay(i))
                        i++
                    }
                }
                encoder!!.finish()
            }
        } finally {
            runCatching { r.release() }
        }
    }
}
