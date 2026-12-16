package app.giffixer

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

data class FixRecord(
    val uri: String,
    val oldName: String,
    val newName: String,
    val folder: String,
    val size: Long,
    val galleryDate: Long,
    val fixedAt: Long,
    val ok: Boolean,
    val datesKept: Boolean,
    val error: String?,
    val kind: Kind = Kind.GIF_AS_JPG,
    /** "Twitter", "Reddit"… null when unknown. Older entries work it out from [folder]. */
    val source: String? = null,
    /** Broken Twitter GIFs: what they were saved as (entries from 1.1.x were saved as MP4). */
    val savedAs: SaveAs? = null,
    /** Fixed, with a side note (e.g. the original couldn't be moved to the trash). */
    val note: String? = null,
    /** Saved as GIF: the original MP4, now in the trash. For Undo. */
    val originalUri: String? = null,
    /** Repaired in place as MP4: a copy of the original file in app storage. For Undo. */
    val backup: String? = null,
    /** Size before fixing ([size] is after). Not saved by versions before 1.2.3. */
    val oldSize: Long? = null,
) {
    /** Undo can put the file back the way it was. */
    val canUndo: Boolean get() = ok && when {
        !isVideo -> true
        savedAs?.isPicture == true -> originalUri != null
        else -> backup != null
    }


    /** The file is a video now (a broken Twitter GIF kept as MP4). */
    val isVideoFile: Boolean get() = isVideo && savedAs?.isPicture != true

    /** "GIF", "MP4" or "WebP" for broken Twitter GIFs, null otherwise. */
    val savedAsLabel: String? get() = if (isVideo) (savedAs ?: SaveAs.MP4).label else null

    val isVideo: Boolean get() = kind == Kind.BROKEN_VIDEO

    /** The folder without the "Internal storage/" older versions saved. */
    val folderLabel: String get() = Sources.shortFolder(folder)

    /** Twitter, Reddit or Other, worked out again from the name and folder (older entries saved guesses). */
    val sourceLabel: String get() = Sources.of(folderLabel, oldName)

    fun toJson() = JSONObject()
        .put("uri", uri).put("oldName", oldName).put("newName", newName).put("folder", folder)
        .put("size", size).put("galleryDate", galleryDate).put("fixedAt", fixedAt)
        .put("ok", ok).put("datesKept", datesKept).put("error", error ?: JSONObject.NULL)
        .put("kind", kind.name).put("source", source ?: JSONObject.NULL)
        .put("savedAs", savedAs?.name ?: JSONObject.NULL).put("note", note ?: JSONObject.NULL)
        .put("originalUri", originalUri ?: JSONObject.NULL).put("backup", backup ?: JSONObject.NULL)
        .put("oldSize", oldSize ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject) = FixRecord(
            uri = o.getString("uri"), oldName = o.getString("oldName"),
            newName = o.getString("newName"), folder = o.getString("folder"),
            size = o.optLong("size"), galleryDate = o.optLong("galleryDate"),
            fixedAt = o.getLong("fixedAt"), ok = o.getBoolean("ok"),
            datesKept = o.optBoolean("datesKept"),
            error = if (o.isNull("error")) null else o.optString("error"),
            kind = runCatching { Kind.valueOf(o.optString("kind")) }.getOrDefault(Kind.GIF_AS_JPG),
            source = if (o.isNull("source")) null else o.optString("source").ifEmpty { null },
            savedAs = if (o.isNull("savedAs")) null else runCatching { SaveAs.valueOf(o.optString("savedAs")) }.getOrNull(),
            note = if (o.isNull("note")) null else o.optString("note").ifEmpty { null },
            originalUri = if (o.isNull("originalUri")) null else o.optString("originalUri").ifEmpty { null },
            backup = if (o.isNull("backup")) null else o.optString("backup").ifEmpty { null },
            oldSize = if (o.isNull("oldSize")) null else o.optLong("oldSize"),
        )
    }
}

/** What a broken Twitter GIF is saved as. */
enum class SaveAs(val label: String) {
    GIF("GIF"), MP4("MP4"), WEBP("WebP");

    /** Saved as a new picture next to the video (the video goes to the trash). */
    val isPicture: Boolean get() = this != MP4
}

object Fixer {
    /** Caller must already hold write access (MediaStore.createWriteRequest). */
    fun fix(ctx: Context, item: MediaItem, saveAs: SaveAs = SaveAs.GIF): FixRecord =
        if (item.isVideo) fixVideo(ctx, item, saveAs) else fixGif(ctx, item)

    /**
     * First repairs the video's timing (see [Mp4Fix]) and checks that Android can read it. Then:
     * - MP4: writes the repaired video over the original (same gallery entry, same name).
     * - GIF or WebP: turns it into a looping picture saved next to it, and moves the original to the trash.
     * Either way the file's dates are set back to the original's, so it keeps its gallery spot.
     */
    private fun fixVideo(ctx: Context, item: MediaItem, saveAs: SaveAs): FixRecord {
        val resolver = ctx.contentResolver
        var problem: String? = null
        var note: String? = null
        var resultUri = item.uri
        var after: MediaItem? = null
        var newSize = item.size
        var originalUri: String? = null
        var backup: File? = null
        try {
            require(item.size in 1..200L * 1024 * 1024) { "File is too large" }
            val original = resolver.openInputStream(item.uri)?.use { it.readBytes() }
                ?: error("Couldn't read the file")
            // The creation time inside the file becomes its date taken.
            val repaired = Mp4Fix.retime(original, dateMillis = item.galleryDateMillis)
                ?: error("Unsupported video format")
            check(Mp4Fix.findMoov(repaired)?.let { Mp4Fix.analyzeMoov(it).fixable } == false) { "Repair failed" }
            val tmp = File(ctx.cacheDir, "repair-${item.id}.mp4")
            try {
                tmp.writeBytes(repaired)
                check(readableDurationMs(tmp) > 0) { "Still unreadable after repair" }
                when (saveAs) {
                    SaveAs.MP4 -> {
                        // A copy of the original, so Undo can put it back.
                        backup = Backups.save(ctx, item, original)
                        try {
                            resolver.openOutputStream(item.uri, "wt")?.use { it.write(repaired) }
                                ?: error("Couldn't write the file")
                        } catch (e: Exception) {
                            runCatching { resolver.openOutputStream(item.uri, "wt")?.use { it.write(original) } }
                            throw e
                        }
                        newSize = repaired.size.toLong()
                    }
                    SaveAs.GIF, SaveAs.WEBP -> {
                        val gif = saveAs == SaveAs.GIF
                        val ext = if (gif) "gif" else "webp"
                        val picture = File(ctx.cacheDir, "picture-${item.id}.$ext")
                        try {
                            if (gif) GifMaker.make(tmp, picture) else WebpMaker.make(tmp, picture)
                            resultUri = savePictureNextTo(resolver, item, picture, ext, "image/$ext", saveAs.label)
                            newSize = picture.length()
                        } finally {
                            picture.delete()
                        }
                        originalUri = item.uri.toString()
                        if (!trash(resolver, item.uri)) note = "Original MP4 kept"
                    }
                }
            } finally {
                tmp.delete()
            }
            keepDates(ctx, resultUri, item)
            after = GifScanner.queryOne(resolver, resultUri)
            if (saveAs == SaveAs.MP4 && (after?.durationMs ?: 0) <= 0) problem = "Gallery still shows 0:00"
        } catch (e: Exception) {
            problem = e.message ?: e.javaClass.simpleName
        }
        if (problem != null && saveAs == SaveAs.MP4) backup?.delete()
        return FixRecord(
            uri = resultUri.toString(),
            oldName = item.name,
            newName = after?.name ?: item.name,
            folder = (after ?: item).folderLabel,
            size = newSize,
            galleryDate = item.galleryDateMillis,
            fixedAt = System.currentTimeMillis(),
            ok = problem == null,
            datesKept = after != null && after.dateModified == item.dateModified &&
                after.galleryDateMillis / 1000 == item.galleryDateMillis / 1000,
            error = problem,
            kind = Kind.BROKEN_VIDEO,
            source = item.source,
            savedAs = saveAs,
            note = note,
            originalUri = originalUri,
            backup = backup?.path,
            oldSize = item.size,
        )
    }

    /**
     * Puts a fixed file back the way it was: renames a GIF back to .jpg, writes the original MP4
     * back from its copy, or brings the original MP4 back from the trash and trashes the GIF or WebP.
     * Returns the original file's uri. Caller must first hold write access to the file, or for a
     * GIF or WebP made from an MP4, have had Android restore the MP4 from the trash.
     */
    fun undo(ctx: Context, r: FixRecord): Uri {
        val resolver = ctx.contentResolver
        val uri = Uri.parse(r.uri)
        when {
            !r.isVideo -> {
                try {
                    resolver.update(uri, ContentValues().apply {
                        put(MediaColumns.DISPLAY_NAME, r.oldName)
                        put(MediaColumns.MIME_TYPE, "image/jpeg")
                    }, null, null)
                } catch (e: Exception) {
                    resolver.update(uri, ContentValues().apply { put(MediaColumns.DISPLAY_NAME, r.oldName) }, null, null)
                }
                return uri
            }
            r.savedAs?.isPicture == true -> {
                // Android's restore prompt has already brought the MP4 back from the trash.
                val original = Uri.parse(r.originalUri ?: error("Can't undo this one"))
                check(GifScanner.queryOne(resolver, original) != null) { "The original MP4 is gone" }
                trash(resolver, uri)
                return original
            }
            else -> {
                val copy = File(r.backup ?: error("Can't undo this one"))
                check(copy.exists()) { "The original copy is gone" }
                val before = GifScanner.queryOne(resolver, uri) ?: error("The file is gone")
                resolver.openOutputStream(uri, "wt")?.use { out -> copy.inputStream().use { it.copyTo(out) } }
                    ?: error("Couldn't write the file")
                keepDates(ctx, uri, before.copy(dateTaken = r.galleryDate))
                copy.delete()
                return uri
            }
        }
    }

    /**
     * A new GIF or WebP ([ext], [mime]) in the same folder as the video. Android takes pictures only
     * in DCIM/ and Pictures/ (pictures collection) and Download/ (downloads collection); for any
     * other folder, such as Movies/, it goes in Pictures/ under the same subfolders. [what] names it
     * in error messages.
     */
    private fun savePictureNextTo(
        resolver: ContentResolver, item: MediaItem, picture: File, ext: String, mime: String, what: String,
    ): Uri {
        val parts = item.relativePath.split('/').filter { it.isNotBlank() }
        val top = parts.firstOrNull() ?: ""
        val images = MediaStore.Images.Media.getContentUri(item.volume)
        val pictures = images to (listOf("Pictures") + parts.drop(1))
        val places = when {
            top.equals("DCIM", true) || top.equals("Pictures", true) -> listOf(images to parts, pictures)
            top.equals("Download", true) -> listOf(MediaStore.Downloads.getContentUri(item.volume) to parts, pictures)
            else -> listOf(pictures)
        }
        val name = item.name.substringBeforeLast('.', item.name) + ".$ext"
        var uri: Uri? = null
        for ((collection, folder) in places) {
            val values = ContentValues().apply {
                put(MediaColumns.DISPLAY_NAME, name)
                put(MediaColumns.MIME_TYPE, mime)
                put(MediaColumns.RELATIVE_PATH, folder.joinToString("/") + "/")
                put(MediaColumns.DATE_TAKEN, item.galleryDateMillis) // the time the gallery shows
                put(MediaColumns.IS_PENDING, 1)
            }
            uri = runCatching { resolver.insert(collection, values) }.getOrNull()
            if (uri != null) break
        }
        uri ?: error("Couldn't create the $what")
        try {
            resolver.openOutputStream(uri)?.use { out -> picture.inputStream().use { it.copyTo(out) } }
                ?: error("Couldn't write the $what")
            resolver.update(uri, ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return uri
    }

    /** Moves the original to the trash (Android keeps it there for 30 days). */
    private fun trash(resolver: ContentResolver, uri: Uri): Boolean = runCatching {
        resolver.update(uri, ContentValues().apply { put(MediaColumns.IS_TRASHED, 1) }, null, null) > 0
    }.getOrDefault(false)

    /**
     * Writing a file sets its modified date to now, which moves it in the gallery. Sets it back
     * on the file itself and has Android read the file again; then sets the date taken (the time
     * the gallery shows) if reading the file cleared it.
     */
    private fun keepDates(ctx: Context, uri: Uri, item: MediaItem) {
        val path = dataPath(ctx, uri) ?: return
        runCatching { File(path).setLastModified(item.dateModified * 1000) }
        rescan(ctx, path)
        val now = GifScanner.queryOne(ctx.contentResolver, uri) ?: return
        if (now.dateTaken?.div(1000) != item.galleryDateMillis / 1000) runCatching {
            ctx.contentResolver.update(uri, ContentValues().apply { put(MediaColumns.DATE_TAKEN, item.galleryDateMillis) }, null, null)
        }
    }

    /** Length in ms as Android's media scanner would read it; 0 if it can't. */
    private fun readableDurationMs(file: File): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.path)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            runCatching { r.release() }
        }
    }

    @Suppress("DEPRECATION")
    private fun dataPath(ctx: Context, uri: Uri): String? =
        ctx.contentResolver.query(uri, arrayOf(MediaColumns.DATA), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    /** Has Android read the file again (length, dates) and waits for it, up to 10 s. */
    private fun rescan(ctx: Context, path: String) {
        val done = CountDownLatch(1)
        MediaScannerConnection.scanFile(ctx, arrayOf(path), null) { _, _ -> done.countDown() }
        done.await(10, TimeUnit.SECONDS)
    }

    /**
     * Renames the file through Android's media database rather than the raw file system.
     * That updates the existing gallery entry in place (same id, same dates), so the GIF
     * stays exactly where it was in the gallery instead of showing up as a "new" item.
     */
    private fun fixGif(ctx: Context, item: MediaItem): FixRecord {
        val resolver = ctx.contentResolver
        val newName = item.name.substringBeforeLast('.', item.name) + ".gif"
        var error: String? = null
        try {
            resolver.update(item.uri, ContentValues().apply {
                put(MediaColumns.DISPLAY_NAME, newName)
                put(MediaColumns.MIME_TYPE, "image/gif")
            }, null, null)
        } catch (e: Exception) {
            // Some Android versions refuse a MIME_TYPE change; the new extension sets it anyway.
            try {
                resolver.update(item.uri, ContentValues().apply {
                    put(MediaColumns.DISPLAY_NAME, newName)
                }, null, null)
            } catch (e2: Exception) {
                error = e2.message ?: e2.javaClass.simpleName
            }
        }
        val after = GifScanner.queryOne(resolver, item.uri)
        val finalName = after?.name ?: item.name
        val ok = after != null && finalName.endsWith(".gif", ignoreCase = true)
        val datesKept = after != null &&
            after.dateModified == item.dateModified &&
            after.dateAdded == item.dateAdded &&
            after.dateTaken == item.dateTaken
        return FixRecord(
            uri = item.uri.toString(),
            oldName = item.name,
            newName = finalName,
            folder = (after ?: item).folderLabel,
            size = item.size,
            galleryDate = item.galleryDateMillis,
            fixedAt = System.currentTimeMillis(),
            ok = ok,
            datesKept = datesKept,
            error = if (ok) null else (error ?: "Android left the name as \"$finalName\""),
            kind = Kind.GIF_AS_JPG,
            source = item.source,
            oldSize = item.size,
        )
    }
}

/** Copies of MP4s from before they were repaired in place, so Undo can put them back. */
object Backups {
    private const val MAX_BYTES = 300L * 1024 * 1024

    fun save(ctx: Context, item: MediaItem, bytes: ByteArray): File {
        val dir = File(ctx.filesDir, "originals").apply { mkdirs() }
        val f = File(dir, "${item.volume}-${item.id}-${System.currentTimeMillis()}.mp4")
        f.writeBytes(bytes)
        // Oldest copies go first once they add up to more than MAX_BYTES.
        var total = 0L
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.forEach {
            total += it.length()
            if (total > MAX_BYTES && it != f) it.delete()
        }
        return f
    }
}

object History {
    private fun file(ctx: Context) = File(ctx.filesDir, "history.json")

    @Synchronized
    fun load(ctx: Context): List<FixRecord> = runCatching {
        val arr = JSONArray(file(ctx).readText())
        List(arr.length()) { FixRecord.fromJson(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    @Synchronized
    fun add(ctx: Context, records: List<FixRecord>) {
        val all = (records + load(ctx)).take(20_000)
        file(ctx).writeText(JSONArray(all.map { it.toJson() }).toString())
    }

    /** Removes one entry; returns where it was, for Undo. */
    @Synchronized
    fun remove(ctx: Context, record: FixRecord): Int {
        val all = load(ctx).toMutableList()
        val i = all.indexOfFirst { it.uri == record.uri && it.fixedAt == record.fixedAt }
        if (i < 0) return -1
        all.removeAt(i)
        save(ctx, all)
        return i
    }

    @Synchronized
    fun insert(ctx: Context, index: Int, record: FixRecord) {
        val all = load(ctx).toMutableList()
        all.add(index.coerceIn(0, all.size), record)
        save(ctx, all)
    }

    private fun save(ctx: Context, all: List<FixRecord>) =
        file(ctx).writeText(JSONArray(all.map { it.toJson() }).toString())

    @Synchronized
    fun clear(ctx: Context) {
        file(ctx).delete()
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)
    fun fixedSince(ctx: Context) = prefs(ctx).getLong("fixedSince", 0L)
    fun setFixedSince(ctx: Context, ms: Long) = prefs(ctx).edit().putLong("fixedSince", ms).apply()
}
