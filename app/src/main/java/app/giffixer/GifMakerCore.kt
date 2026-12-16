package app.giffixer

import java.io.OutputStream

/** Frames in, GIF out, with no Android classes, so the whole pipeline can be tested on a PC. */
object GifMakerCore {
    /**
     * [forEachFrame] hands over frames 0 until count, in order.
     * [delayCs]: how long frame i shows, in 1/100 s.
     */
    fun encode(
        out: OutputStream, width: Int, height: Int,
        forEachFrame: ((index: Int, argb: IntArray) -> Unit) -> Unit,
        delayCs: (Int) -> Int,
    ) {
        val enc = GifEncoder(out, width, height)
        forEachFrame { i, argb -> enc.addFrame(argb, delayCs(i)) }
        enc.finish()
    }
}
