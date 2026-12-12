package app.giffixer

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore.MediaColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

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
) {
    fun toJson() = JSONObject()
        .put("uri", uri).put("oldName", oldName).put("newName", newName).put("folder", folder)
        .put("size", size).put("galleryDate", galleryDate).put("fixedAt", fixedAt)
        .put("ok", ok).put("datesKept", datesKept).put("error", error ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject) = FixRecord(
            uri = o.getString("uri"), oldName = o.getString("oldName"),
            newName = o.getString("newName"), folder = o.getString("folder"),
            size = o.optLong("size"), galleryDate = o.optLong("galleryDate"),
            fixedAt = o.getLong("fixedAt"), ok = o.getBoolean("ok"),
            datesKept = o.optBoolean("datesKept"),
            error = if (o.isNull("error")) null else o.optString("error"),
        )
    }
}

object Fixer {
    /**
     * Renames the file through Android's media database rather than the raw file system.
     * That updates the existing gallery entry in place (same id, same dates), so the GIF
     * stays exactly where it was in the gallery instead of showing up as a "new" item.
     * Caller must already hold write access (MediaStore.createWriteRequest).
     */
    fun fix(ctx: Context, item: MediaItem): FixRecord {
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
