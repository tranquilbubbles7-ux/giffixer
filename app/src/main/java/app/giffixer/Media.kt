package app.giffixer

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import java.io.File

/** One image row from Android's media database. */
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
) {
    /** "Internal storage/Pictures/Reddit" */
    val folderLabel: String
        get() {
            val root = if (volume == MediaStore.VOLUME_EXTERNAL_PRIMARY) "Internal storage" else "SD card"
            val parts = relativePath.split('/').filter { it.isNotBlank() }
            return (listOf(root) + parts).joinToString("/")
        }

    /** The date galleries generally sort by. */
    val galleryDateMillis: Long get() = dateTaken ?: (dateModified * 1000)

    val cacheKey: String get() = "$volume:$id:$size:$dateModified"
}

object GifScanner {
    private val collection: Uri
        get() = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

    private val projection = arrayOf(
        MediaColumns._ID, MediaColumns.VOLUME_NAME, MediaColumns.DISPLAY_NAME,
        MediaColumns.RELATIVE_PATH, MediaColumns.SIZE, MediaColumns.DATE_MODIFIED,
        MediaColumns.DATE_ADDED, MediaColumns.DATE_TAKEN,
    )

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

    /** All images named .jpg/.jpeg (or typed as JPEG) added after [addedAfterSec]. */
    fun queryJpegs(resolver: ContentResolver, addedAfterSec: Long = 0): List<MediaItem> {
        val sel = "(${MediaColumns.MIME_TYPE} = ? OR ${MediaColumns.DISPLAY_NAME} LIKE ? " +
            "OR ${MediaColumns.DISPLAY_NAME} LIKE ?) AND ${MediaColumns.DATE_ADDED} > ?"
        val args = arrayOf("image/jpeg", "%.jpg", "%.jpeg", addedAfterSec.toString())
        return query(resolver, collection, sel, args, "${MediaColumns.DATE_ADDED} DESC")
    }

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
        return query(resolver, collection, sel, args, null)
    }

    /** Id of the newest picture in the gallery, or 0. */
    fun newestId(resolver: ContentResolver): Long {
        val args = android.os.Bundle().apply {
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaColumns._ID))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT, 1)
        }
        return resolver.query(collection, arrayOf(MediaColumns._ID), args, null)?.use { c ->
            if (c.moveToFirst()) c.getLong(0) else 0L
        } ?: 0L
    }

    fun queryOne(resolver: ContentResolver, uri: Uri): MediaItem? =
        query(resolver, uri, null, null, null).firstOrNull()

    private fun query(
        resolver: ContentResolver, uri: Uri, sel: String?, args: Array<String>?, order: String?,
    ): List<MediaItem> {
        val out = mutableListOf<MediaItem>()
        resolver.query(uri, projection, sel, args, order)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaColumns._ID)
            val iVol = c.getColumnIndexOrThrow(MediaColumns.VOLUME_NAME)
            val iName = c.getColumnIndexOrThrow(MediaColumns.DISPLAY_NAME)
            val iPath = c.getColumnIndexOrThrow(MediaColumns.RELATIVE_PATH)
            val iSize = c.getColumnIndexOrThrow(MediaColumns.SIZE)
            val iMod = c.getColumnIndexOrThrow(MediaColumns.DATE_MODIFIED)
            val iAdd = c.getColumnIndexOrThrow(MediaColumns.DATE_ADDED)
            val iTaken = c.getColumnIndexOrThrow(MediaColumns.DATE_TAKEN)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val vol = c.getString(iVol) ?: MediaStore.VOLUME_EXTERNAL_PRIMARY
                out += MediaItem(
                    id = id,
                    volume = vol,
                    uri = ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(vol), id),
                    name = c.getString(iName) ?: "",
                    relativePath = c.getString(iPath) ?: "",
                    size = c.getLong(iSize),
                    dateModified = c.getLong(iMod),
                    dateAdded = c.getLong(iAdd),
                    dateTaken = if (c.isNull(iTaken)) null else c.getLong(iTaken),
                )
            }
        }
        return out
    }

    /**
     * Checks every .jpg on the phone. Files already known to be real JPEGs (same id, size
     * and modified date as last time) are skipped, so repeat scans are fast.
     */
    fun scanAll(ctx: Context, progress: (checked: Int, total: Int) -> Unit): List<MediaItem> {
        val resolver = ctx.contentResolver
        val items = queryJpegs(resolver)
        val cacheFile = File(ctx.filesDir, "known_jpegs.txt")
        val known = runCatching { cacheFile.readLines().toHashSet() }.getOrDefault(hashSetOf())
        val stillJpeg = HashSet<String>()
        val found = mutableListOf<MediaItem>()
        progress(0, items.size)
        items.forEachIndexed { i, item ->
            val key = item.cacheKey
            if (key in known) {
                stillJpeg += key
            } else when (isGif(resolver, item.uri)) {
                true -> found += item
                false -> stillJpeg += key
                null -> {} // unreadable right now; try again next scan
            }
            if (i % 25 == 0 || i == items.lastIndex) progress(i + 1, items.size)
        }
        runCatching { cacheFile.writeText(stillJpeg.joinToString("\n")) }
        return found
    }
}
