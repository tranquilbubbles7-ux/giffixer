package app.giffixer

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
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
) {
    val isVideo: Boolean get() = kind == Kind.BROKEN_VIDEO

    /** The folder without the "Internal storage/" older versions saved. */
    val folderLabel: String get() = Sources.shortFolder(folder)

    val sourceLabel: String? get() = source ?: Sources.fromPath(folderLabel)

    fun toJson() = JSONObject()
        .put("uri", uri).put("oldName", oldName).put("newName", newName).put("folder", folder)
        .put("size", size).put("galleryDate", galleryDate).put("fixedAt", fixedAt)
        .put("ok", ok).put("datesKept", datesKept).put("error", error ?: JSONObject.NULL)
        .put("kind", kind.name).put("source", source ?: JSONObject.NULL)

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
        )
    }
}

object Fixer {
    /** Caller must already hold write access (MediaStore.createWriteRequest). */
    fun fix(ctx: Context, item: MediaItem): FixRecord =
        if (item.isVideo) fixVideo(ctx, item) else fixGif(ctx, item)

    /**
     * Rewrites a video's timing so every frame has the same length (see [Mp4Fix]), in place:
     * same gallery entry, same name. The fixed copy is checked with Android's own reader before
     * the original is touched, and the original is put back if writing fails.
     */
    private fun fixVideo(ctx: Context, item: MediaItem): FixRecord {
        val resolver = ctx.contentResolver
        var problem: String? = null
        var after: MediaItem? = null
        var newSize = item.size
        try {
            require(item.size in 1..200L * 1024 * 1024) { "Too large for a GIF" }
            val original = resolver.openInputStream(item.uri)?.use { it.readBytes() }
                ?: error("Couldn't read the file")
            // The creation time inside the file becomes its date taken, so it keeps its gallery spot.
            val fixed = Mp4Fix.retime(original, dateMillis = item.galleryDateMillis)
                ?: error("This video's layout isn't one GIF Fixer can repair")
            check(Mp4Fix.findMoov(fixed)?.let { Mp4Fix.analyzeMoov(it).fixable } == false) { "Repair didn't take" }
            val tmp = File(ctx.cacheDir, "check-${item.id}.mp4")
            try {
                tmp.writeBytes(fixed)
                check(readableDurationMs(tmp) > 0) { "Android can't read the repaired copy either" }
            } finally {
                tmp.delete()
            }
            try {
                resolver.openOutputStream(item.uri, "wt")?.use { it.write(fixed) } ?: error("Couldn't write the file")
            } catch (e: Exception) {
                runCatching { resolver.openOutputStream(item.uri, "wt")?.use { it.write(original) } }
                throw e
            }
            newSize = fixed.size.toLong()
            rescan(ctx, item.uri)
            after = GifScanner.queryOne(resolver, item.uri)
            if ((after?.durationMs ?: 0) <= 0) problem = "Repaired, but the gallery still lists it as 0:00"
        } catch (e: Exception) {
            problem = e.message ?: e.javaClass.simpleName
        }
        val ok = problem == null
        return FixRecord(
            uri = item.uri.toString(),
            oldName = item.name,
            newName = after?.name ?: item.name,
            folder = (after ?: item).folderLabel,
            size = newSize,
            galleryDate = item.galleryDateMillis,
            fixedAt = System.currentTimeMillis(),
            ok = ok,
            datesKept = after != null && after.galleryDateMillis / 1000 == item.galleryDateMillis / 1000,
            error = problem,
            kind = Kind.BROKEN_VIDEO,
            source = item.source,
        )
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

    /** Has Android read the file again (length, date taken) and waits for it, up to 10 s. */
    private fun rescan(ctx: Context, uri: Uri) {
        @Suppress("DEPRECATION")
        val path = ctx.contentResolver.query(uri, arrayOf(MediaColumns.DATA), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: return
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
        )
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
