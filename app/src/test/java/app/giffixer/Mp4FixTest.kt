package app.giffixer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Uses the sample in the project's example/ folder (not in git). Skipped when it's missing.
 * variants/v3_retime30.mp4 is the hand-made fix that was confirmed to play on the phone.
 */
class Mp4FixTest {
    private val dir = File("../example")
    private val sample = File(dir, "2124859371993620533.mp4")
    private val confirmed = File(dir, "variants/v3_retime30.mp4")

    /** Even frames but Twitter's 1/100 s clock: also broken on the phone. */
    private val evenSample = File(dir, "pikachu_cat.mp4")

    @Test fun detectsTwitterSampleWithEvenFrames() {
        assumeTrue(evenSample.exists())
        val orig = evenSample.readBytes()
        val a = Mp4Fix.analyzeMoov(Mp4Fix.findMoov(orig)!!)
        assertTrue(a.fixable)
        assertTrue(a.twitter)
        val fixed = Mp4Fix.retime(orig)!!
        val moov = Mp4Fix.findMoov(fixed)!!
        assertFalse(Mp4Fix.analyzeMoov(moov).fixable)
        // mdhd timescale is now 30000 (25 fps: 1200 per frame)
        val i = String(moov, Charsets.ISO_8859_1).indexOf("mdhd") + 4
        val ts = ((moov[i + 12].toLong() and 0xFF) shl 24) or ((moov[i + 13].toLong() and 0xFF) shl 16) or
            ((moov[i + 14].toLong() and 0xFF) shl 8) or (moov[i + 15].toLong() and 0xFF)
        assertEquals(30_000L, ts)
        val o = Mp4Fix.topLevel(orig)!!.single { it.type == "mdat" }
        val f = Mp4Fix.topLevel(fixed)!!.single { it.type == "mdat" }
        assertArrayEquals(
            orig.copyOfRange(o.start.toInt(), (o.start + o.size).toInt()),
            fixed.copyOfRange(f.start.toInt(), (f.start + f.size).toInt()),
        )
    }

    /** A silent phone recording: frame lengths 3781-3820 at 1/90000 s (rounding), plays fine. */
    @Test fun phoneRecordingWithoutSoundIsNotFlagged() {
        val mute = File(dir, "mute.mp4")
        assumeTrue(mute.exists())
        val bytes = mute.readBytes()
        assertFalse(Mp4Fix.analyzeMoov(Mp4Fix.findMoov(bytes)!!).fixable)
        assertNull(Mp4Fix.retime(bytes))
    }

    @Test fun detectsTwitterSample() {
        assumeTrue(sample.exists())
        val a = Mp4Fix.analyzeMoov(Mp4Fix.findMoov(sample.readBytes())!!)
        assertTrue(a.fixable)
        assertTrue(a.twitter)
    }

    @Test fun matchesTheVersionThatPlayedOnThePhone() {
        assumeTrue(sample.exists() && confirmed.exists())
        val fixed = Mp4Fix.retime(sample.readBytes())
        assertNotNull(fixed)
        assertArrayEquals(confirmed.readBytes(), fixed)
    }

    @Test fun fixedFileIsNoLongerFlaggedAndCannotBeFixedTwice() {
        assumeTrue(sample.exists())
        val fixed = Mp4Fix.retime(sample.readBytes(), dateMillis = 1_700_000_000_000)!!
        assertFalse(Mp4Fix.analyzeMoov(Mp4Fix.findMoov(fixed)!!).fixable)
        assertNull(Mp4Fix.retime(fixed))
    }

    @Test fun keepsVideoDataAndWritesDate() {
        assumeTrue(sample.exists())
        val orig = sample.readBytes()
        val fixed = Mp4Fix.retime(orig, dateMillis = 1_700_000_000_000)!!
        val o = Mp4Fix.topLevel(orig)!!.single { it.type == "mdat" }
        val f = Mp4Fix.topLevel(fixed)!!.single { it.type == "mdat" }
        assertArrayEquals(
            orig.copyOfRange(o.start.toInt(), (o.start + o.size).toInt()),
            fixed.copyOfRange(f.start.toInt(), (f.start + f.size).toInt()),
        )
        val moov = Mp4Fix.findMoov(fixed)!!
        val i = String(moov, Charsets.ISO_8859_1).indexOf("mvhd") + 4
        val created = ((moov[i + 4].toLong() and 0xFF) shl 24) or ((moov[i + 5].toLong() and 0xFF) shl 16) or
            ((moov[i + 6].toLong() and 0xFF) shl 8) or (moov[i + 7].toLong() and 0xFF)
        assertEquals(1_700_000_000L + 2_082_844_800L, created)
    }
}
