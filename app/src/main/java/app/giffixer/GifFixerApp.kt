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
    // Videos show their first frame (once fixed; Android can't read them before).
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            add(ImageDecoderDecoder.Factory())
            add(VideoFrameDecoder.Factory())
        }
        .crossfade(true)
        .build()
}
