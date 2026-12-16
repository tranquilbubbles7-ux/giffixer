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
    /** The app is on screen: it shows new GIFs itself, so no alert. */
    @Volatile var appVisible = false

    private const val PREFS = "watcher"
    // Two job ids that take turns: the next one is armed before the current one looks,
    // so a picture saved while a check is running still wakes the app.
    private const val JOB_A = 61_000_001 // far from the small ids WorkManager uses
    private const val JOB_B = 61_000_002

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun jobs(ctx: Context) = ctx.getSystemService(JobScheduler::class.java)

    fun isEnabled(ctx: Context) = prefs(ctx).getBoolean("enabled", false)

    fun setEnabled(ctx: Context, on: Boolean) {
        val newest = if (on) runCatching { GifScanner.newestId(ctx.contentResolver) }.getOrDefault(0L) else 0L
        prefs(ctx).edit()
            .putBoolean("enabled", on)
            .putLong("lastId", newest)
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
            .addTriggerContentUri(
                JobInfo.TriggerContentUri(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS,
                )
            )
            .setTriggerContentUpdateDelay(1_000)
            .setTriggerContentMaxDelay(5_000)
            .build()
        jobs(ctx).schedule(job)
    }

    internal fun other(id: Int) = if (id == JOB_A) JOB_B else JOB_A

    /** When the last check ran (ms), or 0. Shown under the switch so you can see alerts are alive. */
    fun lastCheck(ctx: Context) = prefs(ctx).getLong("lastCheck", 0L)
    private fun notified(ctx: Context): Set<String> = prefs(ctx).getStringSet("notified", emptySet())!!
    private fun setNotified(ctx: Context, v: Set<String>) = prefs(ctx).edit().putStringSet("notified", v).apply()

    /** Ones already seen in the app; the alert only counts the rest. */
    private fun seenInApp(ctx: Context): Set<String> = prefs(ctx).getStringSet("seenInApp", emptySet())!!

    /** GIFs the alert is about that haven't been seen in the app yet. */
    fun unseen(ctx: Context): Set<String> = notified(ctx) - seenInApp(ctx)

    /** The app was opened: clear the alert, and don't count these again. */
    fun seenAll(ctx: Context) {
        prefs(ctx).edit().putStringSet("seenInApp", notified(ctx)).apply()
        Notifier.cancel(ctx)
    }
    /** Recent files already looked at, so a later check doesn't read them again. */
    private fun checked(ctx: Context): Set<String> = prefs(ctx).getStringSet("checked", emptySet())!!
    private fun setChecked(ctx: Context, v: Set<String>) = prefs(ctx).edit().putStringSet("checked", v).apply()

    /**
     * Looks at JPGs and unreadable videos added in the last few minutes and notifies about any
     * that need fixing. Only files not seen before are opened: the first 6 bytes of a JPG,
     * the index (a few KB) of a video.
     */
    internal fun check(ctx: Context) {
        val resolver = ctx.contentResolver
        // New files are found by id, which only goes up; dates can't be trusted (an app can save
        // a file with a date in the future). The last 10 minutes are looked at again too,
        // for a download that started earlier but finished later.
        val p = prefs(ctx)
        if (!p.contains("lastId")) { // turned on in an older version: start from the newest picture
            p.edit().putLong("lastId", GifScanner.newestId(resolver)).apply()
        }
        val lastId = p.getLong("lastId", 0L)
        val now = System.currentTimeMillis()
        val since = now / 1000 - 600
        val items = GifScanner.queryNewJpegs(resolver, lastId, since) +
            runCatching { GifScanner.queryNewVideoCandidates(resolver, lastId, since) }.getOrDefault(emptyList())
        // Pictures and videos share one id sequence, so one lastId covers both.
        p.edit().putLong("lastId", maxOf(lastId, items.maxOfOrNull { it.id } ?: 0L)).putLong("lastCheck", now).apply()
        val seen = checked(ctx) // entries are "uri|1" for a file to fix, "uri|0" for one that's fine
        val known = seen.associate { it.substringBeforeLast('|') to it.endsWith("|1") }
        val ignored = Ignored.all(ctx)
        val results = items.filter { it.uri.toString() !in ignored }.associate { item ->
            val key = item.uri.toString()
            key to (known[key] ?: GifScanner.check(resolver, item).let { it != null && it != GifScanner.NOT_BROKEN })
        }
        setChecked(ctx, results.map { (k, gif) -> if (gif) "$k|1" else "$k|0" }.toSet())
        val gifs = results.filterValues { it }.keys
        val fresh = gifs - notified(ctx)
        setNotified(ctx, gifs)
        if (appVisible) { // they show up in the open app instead
            prefs(ctx).edit().putStringSet("seenInApp", gifs).apply()
            return
        }
        prefs(ctx).edit().putStringSet("seenInApp", seenInApp(ctx) intersect gifs).apply()
        if (fresh.isNotEmpty()) {
            val unseen = gifs - seenInApp(ctx)
            val videos = unseen.count { android.net.Uri.parse(it).pathSegments.contains("video") }
            Notifier.show(ctx, gifs = unseen.size - videos, videos = videos)
        }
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

    fun show(ctx: Context, gifs: Int, videos: Int) {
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
        val title = when {
            videos == 0 -> if (gifs == 1) "GIF saved as .jpg" else "$gifs GIFs saved as .jpg"
            else -> if (gifs + videos == 1) "Broken GIF saved" else "${gifs + videos} broken GIFs saved"
        }
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_gif)
            .setContentTitle(title)
            .setContentText("Tap to review")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(1, n)
    }

    fun cancel(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).cancel(1)
}
