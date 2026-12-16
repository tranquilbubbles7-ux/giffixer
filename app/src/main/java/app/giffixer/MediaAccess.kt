package app.giffixer

import android.content.Context
import android.os.Build
import android.provider.MediaStore

/** Android 12+ can let an app rename photos without asking each time, if the user switches it on. */
object MediaAccess {
    val canOffer: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    fun canManage(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && MediaStore.canManageMedia(ctx)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)

    /** The "Stop asking each time?" dialog is shown once, before the first fix. */
    fun wasOffered(ctx: Context) = prefs(ctx).getBoolean("manage_media_offered", false)
    fun setOffered(ctx: Context) = prefs(ctx).edit().putBoolean("manage_media_offered", true).apply()
}

/** How broken Twitter GIFs are saved. */
enum class TwitterFormat { GIF, MP4, WEBP, ASK }

object Settings {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)

    fun twitterFormat(ctx: Context): TwitterFormat =
        runCatching { TwitterFormat.valueOf(prefs(ctx).getString("twitterFormat", null)!!) }.getOrDefault(TwitterFormat.GIF)

    fun setTwitterFormat(ctx: Context, f: TwitterFormat) = prefs(ctx).edit().putString("twitterFormat", f.name).apply()

    /** Undo buttons on the Fixed tab, for testing. Off by default. */
    fun undoEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("undoEnabled", false)

    fun setUndoEnabled(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("undoEnabled", on).apply()
}
