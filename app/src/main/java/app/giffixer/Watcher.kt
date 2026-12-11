package app.giffixer

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.WorkManager
import kotlin.concurrent.thread

/**
 * Asks Android to wake the app when a picture is added, then checks it and goes back to sleep.
 * Nothing runs between saves.
 */
object Watcher {
    private const val PREFS = "watcher"
    // Two job ids that take turns: the next one is armed before the current one looks,
    // so a picture saved while a check is running still wakes the app.
    private const val JOB_A = 61_000_001 // far from the small ids WorkManager uses
    private const val JOB_B = 61_000_002

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun jobs(ctx: Context) = ctx.getSystemService(JobScheduler::class.java)

    fun isEnabled(ctx: Context) = prefs(ctx).getBoolean("enabled", false)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit()
            .putBoolean("enabled", on)
            .putLong("since", System.currentTimeMillis() / 1000)
            .apply()
        jobs(ctx).cancel(JOB_A)
        jobs(ctx).cancel(JOB_B)
        if (on) schedule(ctx, JOB_A)
    }

    /** Called when the app starts, after an update and after a restart of the phone. */
    fun ensureScheduled(ctx: Context) {
        // Versions up to 1.0.4 used WorkManager for this; drop that so only one watcher runs.
        if (!prefs(ctx).getBoolean("migrated", false)) {
            runCatching { WorkManager.getInstance(ctx).cancelUniqueWork("new-gif-watch") }
            prefs(ctx).edit().putBoolean("migrated", true).apply()
        }
        if (!isEnabled(ctx)) return
        val js = jobs(ctx)
        if (js.getPendingJob(JOB_A) == null && js.getPendingJob(JOB_B) == null) schedule(ctx, JOB_A)
    }

    internal fun schedule(ctx: Context, id: Int) {
        val job = JobInfo.Builder(id, ComponentName(ctx, NewGifJob::class.java))
            .addTriggerContentUri(
                JobInfo.TriggerContentUri(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS,
                )
            )
            .setTriggerContentUpdateDelay(3_000)
            .setTriggerContentMaxDelay(20_000)
            .build()
        jobs(ctx).schedule(job)
    }

    internal fun other(id: Int) = if (id == JOB_A) JOB_B else JOB_A

    private fun since(ctx: Context) = prefs(ctx).getLong("since", System.currentTimeMillis() / 1000)
    private fun setSince(ctx: Context, v: Long) = prefs(ctx).edit().putLong("since", v).apply()
    private fun notified(ctx: Context): Set<String> = prefs(ctx).getStringSet("notified", emptySet())!!
    private fun setNotified(ctx: Context, v: Set<String>) = prefs(ctx).edit().putStringSet("notified", v).apply()
    /** Recent files already looked at, so a later check doesn't read them again. */
    private fun checked(ctx: Context): Set<String> = prefs(ctx).getStringSet("checked", emptySet())!!
    private fun setChecked(ctx: Context, v: Set<String>) = prefs(ctx).edit().putStringSet("checked", v).apply()

    /**
     * Looks at JPGs added in the last few minutes and notifies about any that are GIFs.
     * Only files not seen before are opened, and only their first 6 bytes are read.
     */
    internal fun check(ctx: Context) {
        val resolver = ctx.contentResolver
        // Look back a few minutes: a download can finish after a later one started.
        val since = since(ctx)
        val items = GifScanner.queryJpegs(resolver, since - 600)
        if (items.isNotEmpty()) setSince(ctx, maxOf(since, items.maxOf { it.dateAdded }))
        val seen = checked(ctx) // entries are "uri|1" for a GIF, "uri|0" for a real JPG
        val known = seen.associate { it.substringBeforeLast('|') to it.endsWith("|1") }
        val results = items.associate { item ->
            val key = item.uri.toString()
            key to (known[key] ?: (GifScanner.isGif(resolver, item.uri) == true))
        }
        setChecked(ctx, results.map { (k, gif) -> if (gif) "$k|1" else "$k|0" }.toSet())
        val gifs = results.filterValues { it }.keys
        val fresh = gifs - notified(ctx)
        setNotified(ctx, gifs)
        if (fresh.isNotEmpty()) Notifier.show(ctx, gifs.size)
    }
}

/** Runs only when a picture was added or changed. */
class NewGifJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val ctx = applicationContext
        if (!Watcher.isEnabled(ctx)) return false
        Watcher.schedule(ctx, Watcher.other(params.jobId)) // arm the next wake-up first
        thread(name = "gif-check") {
            runCatching { Watcher.check(ctx) }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false
}

/** Android forgets picture triggers when the phone restarts; set it again. */
class RearmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Watcher.ensureScheduled(context)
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
            .putExtra(MainActivity.EXTRA_FROM_ALERT, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(
            ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = if (count == 1) "A GIF was saved as a JPG" else "$count GIFs were saved as JPGs"
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_gif)
            .setContentTitle(title)
            .setContentText("Tap to see them")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(1, n)
    }

    fun cancel(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).cancel(1)
}
