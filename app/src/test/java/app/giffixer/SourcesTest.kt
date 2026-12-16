package app.giffixer

import org.junit.Assert.assertEquals
import org.junit.Test

class SourcesTest {
    @Test fun redditFolderIsReddit() = assertEquals("Reddit", Sources.of("Download/Reddit downloads/", "clip.mp4"))

    @Test fun redditFileNameIsReddit() = assertEquals("Reddit", Sources.of("Pictures/", "RDT_20240101_123456.jpg"))

    @Test fun twitterFolderIsTwitter() = assertEquals("Twitter", Sources.of("Download/TwitterDownloads/", "2124859371993620533.mp4"))

    @Test fun xFolderIsTwitter() = assertEquals("Twitter", Sources.of("Pictures/X/", "a.mp4"))

    @Test fun downloadsIsOther() = assertEquals("Other", Sources.of("Download/", "2124859371993620533.mp4"))

    @Test fun plainJpgIsOther() = assertEquals("Other", Sources.of("DCIM/Camera/", "IMG_1234.jpg"))

    /** Words that merely contain an "x" don't count as the X app. */
    @Test fun xInsideAWordIsOther() = assertEquals("Other", Sources.of("Pictures/Xbox/", "a.jpg"))
}
