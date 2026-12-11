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
    /** "Internal storage › Pictures › Reddit" */
    val folderLabel: String
        get() {
            val root = if (volume == MediaStore.VOLUME_EXTERNAL_PRIMARY) "Internal storage" else "SD card"
            val parts = relativePath.split('/').filter { it.isNotBlank() }
            return (listOf(root) + parts).joinToString(" › ")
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
