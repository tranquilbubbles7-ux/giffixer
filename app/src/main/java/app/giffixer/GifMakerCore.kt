package app.giffixer

import java.io.OutputStream

/** Frames in, GIF out, with no Android classes, so the whole pipeline can be tested on a PC. */
object GifMakerCore {
    /**
     * Goes through the frames twice: once to pick one palette for the whole GIF, then to encode.
     * [forEachFrame] must hand over frames 0 until count, in order, each time it is called.
     * [delayCs]: how long frame i shows, in 1/100 s.
     */
    fun encode(
        out: OutputStream, width: Int, height: Int,
        forEachFrame: ((index: Int, argb: IntArray) -> Unit) -> Unit,
        delayCs: (Int) -> Int,
    ) {
        val colors = GifEncoder.Palette()
        forEachFrame { _, argb -> colors.add(argb) }
        val enc = GifEncoder(out, width, height, colors.build())
        forEachFrame { i, argb -> enc.addFrame(argb, delayCs(i)) }
        enc.finish()
    }
}
