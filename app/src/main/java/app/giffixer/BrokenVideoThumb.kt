package app.giffixer

import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.request.Options
import java.io.File

/**
 * Thumbnail of a broken video. Android can't read the file as it is (that's why the gallery shows
 * a gray square), so a repaired copy is made in memory, as a fix would, and a still taken from that.
 * [size] is part of the key, so a changed file gets a new thumbnail.
 */
data class BrokenVideoThumb(val uri: Uri, val size: Long)

/** What a Found item's thumbnail is loaded from. */
val MediaItem.thumbnailModel: Any get() = if (isVideo) BrokenVideoThumb(uri, size) else uri

class BrokenVideoThumbFetcher(private val data: BrokenVideoThumb, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val ctx = options.context
        if (data.size > MAX_BYTES) return null
        val bytes = ctx.contentResolver.openInputStream(data.uri)?.use { it.readBytes() } ?: return null
        val repaired = Mp4Fix.retime(bytes) ?: bytes
        val tmp = File.createTempFile("thumb", ".mp4", ctx.cacheDir)
        val r = MediaMetadataRetriever()
        try {
            tmp.writeBytes(repaired)
            r.setDataSource(tmp.path)
            val bmp = r.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, SIZE_PX, SIZE_PX)
                ?: error("No frame")
            return DrawableResult(BitmapDrawable(ctx.resources, bmp), isSampled = true, dataSource = DataSource.DISK)
        } finally {
            runCatching { r.release() }
            tmp.delete()
        }
    }

    class Factory : Fetcher.Factory<BrokenVideoThumb> {
        override fun create(data: BrokenVideoThumb, options: Options, imageLoader: ImageLoader) =
            BrokenVideoThumbFetcher(data, options)
    }

    /** Lets Coil keep made thumbnails in memory, so scrolling back doesn't make them again. */
    class Key : Keyer<BrokenVideoThumb> {
        override fun key(data: BrokenVideoThumb, options: Options) = "broken-video:${data.uri}:${data.size}"
    }

    private companion object {
        /** Bigger videos get the icon instead; reading them whole for a thumbnail isn't worth it. */
        const val MAX_BYTES = 50L * 1024 * 1024
        const val SIZE_PX = 256
    }
}
