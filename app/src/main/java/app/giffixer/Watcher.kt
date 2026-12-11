package app.giffixer

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.Duration

/** Wakes up whenever a new picture is saved and notifies if it is a GIF saved as .jpg. */
object Watcher {
    private const val PREFS = "watcher"
    private const val WORK = "new-gif-watch"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context) = prefs(ctx).getBoolean("enabled", false)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit()
            .putBoolean("enabled", on)
            .putLong("since", System.currentTimeMillis() / 1000)
            .apply()
        if (on) schedule(ctx, ExistingWorkPolicy.REPLACE)
        else WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
    }

    fun ensureScheduled(ctx: Context) {
        if (isEnabled(ctx)) schedule(ctx, ExistingWorkPolicy.KEEP)
    }

    internal fun schedule(ctx: Context, policy: ExistingWorkPolicy) {
        val constraints = Constraints.Builder()
            .addContentUriTrigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true)
            .setTriggerContentUpdateDelay(Duration.ofSeconds(3))
            .setTriggerContentMaxDelay(Duration.ofSeconds(20))
            .build()
        val req = OneTimeWorkRequestBuilder<NewGifWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(WORK, policy, req)
    }

    internal fun since(ctx: Context) = prefs(ctx).getLong("since", System.currentTimeMillis() / 1000)
    internal fun setSince(ctx: Context, v: Long) = prefs(ctx).edit().putLong("since", v).apply()
    internal fun notified(ctx: Context): Set<String> = prefs(ctx).getStringSet("notified", emptySet())!!
    internal fun setNotified(ctx: Context, v: Set<String>) = prefs(ctx).edit().putStringSet("notified", v).apply()
}

class NewGifWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!Watcher.isEnabled(ctx)) return Result.success()
        try {
            // Look back a few minutes too: a download can finish after a later one started.
            val since = Watcher.since(ctx)
            val items = GifScanner.queryJpegs(ctx.contentResolver, since - 600)
            if (items.isNotEmpty()) Watcher.setSince(ctx, maxOf(since, items.maxOf { it.dateAdded }))
            val already = Watcher.notified(ctx)
            val gifs = items.filter { GifScanner.isGif(ctx.contentResolver, it.uri) == true }
            val fresh = gifs.filter { it.uri.toString() !in already }
            Watcher.setNotified(ctx, gifs.map { it.uri.toString() }.toSet())
            if (fresh.isNotEmpty()) Notifier.show(ctx, gifs.size)
        } catch (_: Exception) {
            // Never fail: a failed run would stop the chain of future checks.
        }
        Watcher.schedule(ctx, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }
}

object Notifier {
    private const val CHANNEL = "new_gifs"

    fun show(ctx: Context, count: Int) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "GIFs saved as JPG", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val intent = Intent(ctx, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_AUTO_FIX, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(
            ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = if (count == 1) "A GIF was saved as a JPG" else "$count GIFs were saved as JPGs"
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_gif)
            .setContentTitle(title)
            .setContentText("Tap to fix")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(1, n)
    }

    fun cancel(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).cancel(1)
}
