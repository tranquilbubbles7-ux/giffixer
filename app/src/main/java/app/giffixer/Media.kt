package app.giffixer

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import java.io.File
import java.nio.ByteBuffer

/** What's wrong with a file. */
enum class Kind(val label: String) {
    /** A GIF saved with a .jpg name (e.g. by the Reddit app). Fixed by renaming. */
    GIF_AS_JPG("GIF saved as .jpg"),
    /** An MP4 with uneven frame lengths (e.g. a Twitter GIF) that the gallery shows as 0:00. */
    BROKEN_VIDEO("Broken GIF"),
}

/** One row from Android's media database. */
data class MediaItem(
    val id: Long,
    val volume: String,
    val uri: Uri,
    val name: String,
    val relativePath: String,
    val size: Long,
    val dateModified: Long,   // seconds
    val dateAdded: Long,      // seconds
    val dateTaken: Long?,     // millis, may be null
    val kind: Kind = Kind.GIF_AS_JPG,
    /** Videos only: the length Android has on record (0 or null when it couldn't read the file). */
    val durationMs: Long? = null,
) {
    /** "Pictures/Reddit"; files on an SD card start with "SD card/". */
    val folderLabel: String get() = Sources.folderLabel(volume, relativePath)

    /** "Twitter", "Reddit" or "Other", from the file's name and folder. */
    val source: String get() = Sources.of(relativePath, name)

    val isVideo: Boolean get() = kind == Kind.BROKEN_VIDEO

    /** The date galleries generally sort by. */
    val galleryDateMillis: Long get() = dateTaken ?: (dateModified * 1000)

    val cacheKey: String get() = "$volume:$id:$size:$dateModified"
}

/**
 * Where a file came from: Twitter, Reddit or Other, going only by how it was saved. The Reddit
 * app names its files "RDT_…"; otherwise the folder has to name the app. (Twitter's video tag
 * isn't used: Twitter videos reposted on Reddit or saved from a browser carry it too.)
 */
object Sources {
    const val TWITTER = "Twitter"
    const val REDDIT = "Reddit"
    const val OTHER = "Other"

    fun of(folder: String, fileName: String): String = when {
        fileName.startsWith("RDT_", ignoreCase = true) -> REDDIT
        else -> fromFolder(folder) ?: OTHER
    }

    /** Twitter or Reddit if a folder name says so ("Download/Reddit downloads"); null otherwise. */
    private fun fromFolder(folder: String): String? {
        val names = folder.lowercase().split('/').filter { it.isNotBlank() }
        val words = names.flatMap { it.split(' ', '_', '-', '.') }
        return when {
            names.any { "reddit" in it } -> REDDIT
            names.any { "twitter" in it } || words.any { it == "x" } -> TWITTER
            else -> null
        }
    }

    fun folderLabel(volume: String, relativePath: String): String {
        val parts = relativePath.split('/').filter { it.isNotBlank() }
        return if (volume == MediaStore.VOLUME_EXTERNAL_PRIMARY) parts.joinToString("/").ifEmpty { "Main folder" }
        else (listOf("SD card") + parts).joinToString("/")
    }

    /** Folders saved by older versions start with "Internal storage/"; drop it. */
    fun shortFolder(saved: String): String {
        val f = saved.replace(" › ", "/") // entries saved by v1.0.1 used ›
        return when {
            f == "Internal storage" -> "Main folder"
            f.startsWith("Internal storage/") -> f.removePrefix("Internal storage/")
            else -> f
        }
    }
}

/** Videos you chose to ignore (found by mistake, e.g. silent videos that play fine), by uri. */
object Ignored {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)

    fun all(ctx: Context): Set<String> = prefs(ctx).getStringSet("ignored", null)?.toSet() ?: emptySet()

    fun add(ctx: Context, uri: String) = prefs(ctx).edit().putStringSet("ignored", all(ctx) + uri).apply()

    fun remove(ctx: Context, uri: String) = prefs(ctx).edit().putStringSet("ignored", all(ctx) - uri).apply()
}

/** What a full scan found, and how much it looked at. */
data class ScanResult(val found: List<MediaItem>, val jpgs: Int, val videos: Int)

object GifScanner {
    private val images: Uri get() = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    private val videos: Uri get() = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

    private val baseProjection = arrayOf(
        MediaColumns._ID, MediaColumns.VOLUME_NAME, MediaColumns.DISPLAY_NAME,
        MediaColumns.RELATIVE_PATH, MediaColumns.SIZE, MediaColumns.DATE_MODIFIED,
        MediaColumns.DATE_ADDED, MediaColumns.DATE_TAKEN,
    )
    private val videoProjection = baseProjection + MediaColumns.DURATION

    /** true = GIF, false = not a GIF, null = couldn't read it. */
    fun isGif(resolver: ContentResolver, uri: Uri): Boolean? = try {
        resolver.openInputStream(uri)?.use { s ->
            val b = ByteArray(6)
            var n = 0
            while (n < 6) {
                val r = s.read(b, n, 6 - n)
                if (r < 0) break
                n += r
            }
            val head = String(b, 0, n, Charsets.US_ASCII)
            head == "GIF87a" || head == "GIF89a"
        }
    } catch (e: Exception) {
        null
    }

    /**
     * Reads only the video's index (the moov box, a few KB for a short clip): the box headers are
     * walked from the start, skipping over the video data. null = couldn't read it, or no index.
     */
    fun readMoov(resolver: ContentResolver, uri: Uri): ByteArray? = try {
        resolver.openFileDescriptor(uri, "r")?.let { pfd ->
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { stream ->
                val ch = stream.channel
                val fileSize = ch.size()
                var pos = 0L
                var result: ByteArray? = null
                while (pos + 8 <= fileSize) {
                    val head = ByteBuffer.allocate(16)
                    while (head.hasRemaining() && ch.read(head, pos + head.position()) > 0) Unit
                    val box = Mp4Fix.readHeader(head.array(), head.position(), pos, fileSize) ?: break
                    if (box.type == "moov") {
                        if (box.size > 16L * 1024 * 1024) break // not a short clip
                        val buf = ByteBuffer.allocate(box.size.toInt())
                        while (buf.hasRemaining() && ch.read(buf, pos + buf.position()) > 0) Unit
                        if (!buf.hasRemaining()) result = buf.array()
                        break
                    }
                    pos += box.size
                }
                result
            }
        }
    } catch (e: Exception) {
        null
    }

    /** null = couldn't read it. */
    fun checkVideo(resolver: ContentResolver, uri: Uri): Mp4Fix.Analysis? =
        readMoov(resolver, uri)?.let { runCatching { Mp4Fix.analyzeMoov(it) }.getOrNull() }

    /** All images named .jpg/.jpeg (or typed as JPEG) added after [addedAfterSec]. */
    fun queryJpegs(resolver: ContentResolver, addedAfterSec: Long = 0): List<MediaItem> {
        val sel = "(${MediaColumns.MIME_TYPE} = ? OR ${MediaColumns.DISPLAY_NAME} LIKE ? " +
            "OR ${MediaColumns.DISPLAY_NAME} LIKE ?) AND ${MediaColumns.DATE_ADDED} > ?"
        val args = arrayOf("image/jpeg", "%.jpg", "%.jpeg", addedAfterSec.toString())
        return query(resolver, images, sel, args, "${MediaColumns.DATE_ADDED} DESC")
    }

    /**
     * The only videos worth opening: MP4s Android couldn't read (no length on record), plus any
     * in a Twitter folder. Everything else has a length and is never opened, so this costs one
     * database query however many videos the phone has.
     */
    private const val VIDEO_CANDIDATES =
        "(${MediaColumns.MIME_TYPE} = 'video/mp4' OR ${MediaColumns.DISPLAY_NAME} LIKE '%.mp4') AND " +
            "(${MediaColumns.DURATION} IS NULL OR ${MediaColumns.DURATION} <= 0 OR ${MediaColumns.RELATIVE_PATH} LIKE '%Twitter%')"

    fun queryVideoCandidates(resolver: ContentResolver): List<MediaItem> =
        query(resolver, videos, VIDEO_CANDIDATES, null, "${MediaColumns.DATE_ADDED} DESC")

    /**
     * Of these item uris, returns the ones no longer in the gallery:
     * uri -> true if it sits in the trash, false if it is deleted for good.
     */
    fun findGone(resolver: ContentResolver, uris: List<String>): Map<String, Boolean> {
        val out = mutableMapOf<String, Boolean>()
        uris.distinct().mapNotNull { s -> Uri.parse(s).let { u -> u.lastPathSegment?.toLongOrNull()?.let { Triple(s, u, it) } } }
            .groupBy { (_, u, _) -> u.buildUpon().path(u.path!!.substringBeforeLast('/')).build() }
            .forEach { (collection, list) ->
                list.chunked(500).forEach { chunk ->
                    val found = mutableMapOf<Long, Boolean>() // id -> trashed
                    val args = android.os.Bundle().apply {
                        putString(ContentResolver.QUERY_ARG_SQL_SELECTION,
                            "${MediaColumns._ID} IN (${chunk.joinToString(",") { it.third.toString() }})")
                        putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
                    }
                    resolver.query(collection, arrayOf(MediaColumns._ID, MediaColumns.IS_TRASHED), args, null)?.use { c ->
                        while (c.moveToNext()) found[c.getLong(0)] = c.getInt(1) == 1
                    }
                    chunk.forEach { (s, _, id) ->
                        when (val trashed = found[id]) {
                            null -> out[s] = false
                            true -> out[s] = true
                            false -> Unit
                        }
                    }
                }
            }
        return out
    }

    /**
     * JPGs added after the item [afterId] (ids only go up), plus any added in the last few minutes,
     * which catches a download that started earlier but finished later.
     */
    fun queryNewJpegs(resolver: ContentResolver, afterId: Long, addedAfterSec: Long): List<MediaItem> {
        val sel = "(${MediaColumns.MIME_TYPE} = ? OR ${MediaColumns.DISPLAY_NAME} LIKE ? " +
            "OR ${MediaColumns.DISPLAY_NAME} LIKE ?) AND (${MediaColumns._ID} > ? OR ${MediaColumns.DATE_ADDED} > ?)"
        val args = arrayOf("image/jpeg", "%.jpg", "%.jpeg", afterId.toString(), addedAfterSec.toString())
        return query(resolver, images, sel, args, null)
    }

    /** Video candidates (see [VIDEO_CANDIDATES]) added after [afterId] or in the last few minutes. */
    fun queryNewVideoCandidates(resolver: ContentResolver, afterId: Long, addedAfterSec: Long): List<MediaItem> {
        val sel = "$VIDEO_CANDIDATES AND (${MediaColumns._ID} > ? OR ${MediaColumns.DATE_ADDED} > ?)"
        return query(resolver, videos, sel, arrayOf(afterId.toString(), addedAfterSec.toString()), null)
    }

    /** Id of the newest picture or video in the gallery, or 0. Pictures and videos share one id sequence. */
    fun newestId(resolver: ContentResolver): Long = maxOf(newestId(resolver, images), newestId(resolver, videos))

    private fun newestId(resolver: ContentResolver, collection: Uri): Long {
        val args = android.os.Bundle().apply {
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaColumns._ID))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT, 1)
        }
        return resolver.query(collection, arrayOf(MediaColumns._ID), args, null)?.use { c ->
            if (c.moveToFirst()) c.getLong(0) else 0L
        } ?: 0L
    }

    private fun isVideoUri(uri: Uri) = uri.pathSegments.contains("video")

    fun queryOne(resolver: ContentResolver, uri: Uri): MediaItem? =
        query(resolver, uri, null, null, null).firstOrNull()

    private fun query(
        resolver: ContentResolver, uri: Uri, sel: String?, args: Array<String>?, order: String?,
    ): List<MediaItem> {
        val video = isVideoUri(uri)
        val out = mutableListOf<MediaItem>()
        resolver.query(uri, if (video) videoProjection else baseProjection, sel, args, order)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaColumns._ID)
            val iVol = c.getColumnIndexOrThrow(MediaColumns.VOLUME_NAME)
            val iName = c.getColumnIndexOrThrow(MediaColumns.DISPLAY_NAME)
            val iPath = c.getColumnIndexOrThrow(MediaColumns.RELATIVE_PATH)
            val iSize = c.getColumnIndexOrThrow(MediaColumns.SIZE)
            val iMod = c.getColumnIndexOrThrow(MediaColumns.DATE_MODIFIED)
            val iAdd = c.getColumnIndexOrThrow(MediaColumns.DATE_ADDED)
            val iTaken = c.getColumnIndexOrThrow(MediaColumns.DATE_TAKEN)
            val iDur = if (video) c.getColumnIndexOrThrow(MediaColumns.DURATION) else -1
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val vol = c.getString(iVol) ?: MediaStore.VOLUME_EXTERNAL_PRIMARY
                out += MediaItem(
                    id = id,
                    volume = vol,
                    uri = ContentUris.withAppendedId(
                        if (video) MediaStore.Video.Media.getContentUri(vol) else MediaStore.Images.Media.getContentUri(vol), id,
                    ),
                    name = c.getString(iName) ?: "",
                    relativePath = c.getString(iPath) ?: "",
                    size = c.getLong(iSize),
                    dateModified = c.getLong(iMod),
                    dateAdded = c.getLong(iAdd),
                    dateTaken = if (c.isNull(iTaken)) null else c.getLong(iTaken),
                    kind = if (video) Kind.BROKEN_VIDEO else Kind.GIF_AS_JPG,
                    durationMs = if (video && !c.isNull(iDur)) c.getLong(iDur) else null,
                )
            }
        }
        return out
    }

    /** Whether a checked item needs fixing. null = couldn't read it. */
    fun check(resolver: ContentResolver, item: MediaItem): MediaItem? = when (item.kind) {
        Kind.GIF_AS_JPG -> when (isGif(resolver, item.uri)) {
            true -> item
            false -> NOT_BROKEN
            null -> null
        }
        Kind.BROKEN_VIDEO -> when (val a = checkVideo(resolver, item.uri)) {
            null -> null
            else -> if (a.fixable) item else NOT_BROKEN
        }
    }

    /** Marker from [check]: the file is fine. */
    val NOT_BROKEN = MediaItem(0, "", Uri.EMPTY, "", "", 0, 0, 0, null)

    /**
     * Bump when video detection changes: videos remembered as fine are then checked again.
     * (1.2.0 missed Twitter GIFs with even frames that 1.1.x had remembered as fine.)
     */
    private const val VIDEO_CHECK_VERSION = 2

    /**
     * Checks every .jpg, and the few videos Android couldn't read. Files already known to be fine
     * (same id, size and modified date as last time) are skipped, so repeat scans are fast.
     */
    fun scanAll(ctx: Context, progress: (checked: Int, total: Int) -> Unit): ScanResult {
        val resolver = ctx.contentResolver
        val jpgs = queryJpegs(resolver)
        val vids = runCatching { queryVideoCandidates(resolver) }.getOrDefault(emptyList())
        val all = jpgs + vids
        val jpgCache = File(ctx.filesDir, "known_jpegs.txt")
        val videoCache = File(ctx.filesDir, "known_videos_v$VIDEO_CHECK_VERSION.txt")
        // Older versions kept videos in known_jpegs.txt too; only its JPGs are trusted.
        val knownJpgs = runCatching { jpgCache.readLines().toHashSet() }.getOrDefault(hashSetOf())
        val knownVideos = runCatching { videoCache.readLines().toHashSet() }.getOrDefault(hashSetOf())
        val fineJpgs = HashSet<String>()
        val fineVideos = HashSet<String>()
        val found = mutableListOf<MediaItem>()
        val ignored = Ignored.all(ctx)
        progress(0, all.size)
        all.forEachIndexed { i, item ->
            val key = item.cacheKey
            val fine = if (item.isVideo) fineVideos else fineJpgs
            if (item.uri.toString() in ignored) {
                // Ignored: not checked, and not remembered as fine, so it shows again if un-ignored.
            } else if (key in (if (item.isVideo) knownVideos else knownJpgs)) {
                fine += key
            } else when (val r = check(resolver, item)) {
                null -> {} // unreadable right now; try again next scan
                NOT_BROKEN -> fine += key
                else -> found += r
            }
            if (i % 25 == 0 || i == all.lastIndex) progress(i + 1, all.size)
        }
        runCatching { jpgCache.writeText(fineJpgs.joinToString("\n")) }
        runCatching { videoCache.writeText(fineVideos.joinToString("\n")) }
        // Remembered by older versions' detection: no longer trusted.
        ctx.filesDir.listFiles { f -> f.name.startsWith("known_videos_") && f != videoCache }?.forEach { it.delete() }
        return ScanResult(found, jpgs.size, vids.size)
    }
}
