package app.giffixer

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

/** Reads a (repaired, readable) video's frames, a few at a time so memory stays small. */
private object VideoFrames {
    private const val BATCH = 8

    class Info(val count: Int, val durationMs: Long, val width: Int, val height: Int) {
        /** How long frame [i] shows, in [units] per second, spread so the total length stays right. */
        fun delay(i: Int, units: Int): Int {
            val total = (durationMs * units / 1000.0).roundToInt().coerceAtLeast(count)
            return ((i + 1L) * total / count - i.toLong() * total / count).toInt()
        }
    }

    /** Calls [use] with the video's info and a function that hands over every frame in order. */
    fun read(video: File, use: (Info, forEachFrame: ((Int, Bitmap) -> Unit) -> Unit) -> Unit) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(video.path)
            val count = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull()
                ?: error("Couldn't count the frames")
            val durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: error("Couldn't read the length")
            check(count > 0 && durationMs > 0) { "Empty video" }
            val params = MediaMetadataRetriever.BitmapParams().apply { preferredConfig = Bitmap.Config.ARGB_8888 }
            val first = r.getFrameAtIndex(0, params) ?: error("Couldn't read the frames")
            val info = Info(count, durationMs, first.width, first.height)
            first.recycle()
            use(info) { frame ->
                var i = 0
                while (i < count) {
                    val n = minOf(BATCH, count - i)
                    val frames = r.getFramesAtIndex(i, n, params)
                    check(frames.size == n) { "Couldn't read the frames" }
                    for (bmp in frames) {
                        check(bmp.width == info.width && bmp.height == info.height) { "Frames change size" }
                        frame(i, bmp)
                        bmp.recycle()
                        i++
                    }
                }
            }
        } finally {
            runCatching { r.release() }
        }
    }
}

/** Turns a video into a looping GIF with the same frames and timing. */
object GifMaker {
    fun make(video: File, gif: File) = VideoFrames.read(video) { info, forEachFrame ->
        val pixels = IntArray(info.width * info.height)
        gif.outputStream().buffered().use { out ->
            GifMakerCore.encode(out, info.width, info.height, { use ->
                forEachFrame { i, bmp ->
                    bmp.getPixels(pixels, 0, info.width, 0, 0, info.width, info.height)
                    use(i, pixels)
                }
            }, { info.delay(it, 100) }) // GIF times are in 1/100 s
        }
    }
}

/** Turns a video into a looping animated WebP: each frame compressed as a still WebP (see [WebpAnim]). */
object WebpMaker {
    /** WebP quality 0-100. 90 looks as close to the video as the GIF does, at a fraction of the size. */
    private const val QUALITY = 90

    fun make(video: File, webp: File) = VideoFrames.read(video) { info, forEachFrame ->
        val anim = WebpAnim(info.width, info.height)
        val still = ByteArrayOutputStream()
        forEachFrame { i, bmp ->
            still.reset()
            check(bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, QUALITY, still)) { "Couldn't make the WebP" }
            anim.add(still.toByteArray(), info.delay(i, 1000))
        }
        webp.outputStream().buffered().use { anim.finish(it) }
    }
}
