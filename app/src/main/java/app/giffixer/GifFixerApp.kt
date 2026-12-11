package app.giffixer

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.ImageDecoderDecoder

class GifFixerApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        Watcher.ensureScheduled(this)
    }

    // Animated thumbnails; Coil detects GIFs by content, so it works even for .jpg names.
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components { add(ImageDecoderDecoder.Factory()) }
        .crossfade(true)
        .build()
}
