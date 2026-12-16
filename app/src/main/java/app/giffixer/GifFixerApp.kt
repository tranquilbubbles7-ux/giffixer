package app.giffixer

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.ImageDecoderDecoder
import coil.decode.VideoFrameDecoder

class GifFixerApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        Watcher.ensureScheduled(this)
    }

    // Animated thumbnails; Coil detects GIFs by content, so it works even for .jpg names.
    // Fixed videos show their first frame; broken ones a frame from a repaired copy (BrokenVideoThumb).
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            add(ImageDecoderDecoder.Factory())
            add(VideoFrameDecoder.Factory())
            add(BrokenVideoThumbFetcher.Factory())
            add(BrokenVideoThumbFetcher.Key())
        }
        .crossfade(true)
        .build()
}
