package app.giffixer

import kotlinx.coroutines.Job
import android.os.Looper
import android.os.Handler
import android.database.ContentObserver
import android.app.Application
import android.content.IntentSender
import android.provider.MediaStore
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every file GIF Fixer fixes is a GIF, whatever was wrong with it. */
fun noun(kinds: Collection<Kind>, count: Int = kinds.size): String = if (count == 1) "GIF" else "GIFs"

data class UiState(
    val scanning: Boolean = false,
    val checked: Int = 0,
    val total: Int = 0,
    val scannedOnce: Boolean = false,
    val toFix: List<MediaItem> = emptyList(),
    /** What the last scan looked at: every .jpg, and the videos Android couldn't read. */
    val jpgsChecked: Int = 0,
    val videosChecked: Int = 0,
    val history: List<FixRecord> = emptyList(),
    val fixing: Boolean = false,
    val pendingRequest: IntentSender? = null,
    val message: String? = null,
    val watchEnabled: Boolean = false,
    val update: UpdateChecker.Update? = null,
    /** Bumped when opened from the alert, so the screen shows the Found tab. */
    val showFound: Int = 0,
    /** The scan has run long enough that "Checking X of Y" is worth showing. */
    val slowScan: Boolean = false,
    /** Android's "Move to trash?" prompt to show (skipped when media management is on). */
    val trashRequest: IntentSender? = null,
    /** Just moved to the trash: offer Undo. */
    val trashed: MediaItem? = null,
    /** Just ignored: offer Undo. */
    val ignored: MediaItem? = null,
    /** Every ignored file still on the phone, for the Ignored files screen. */
    val ignoredFiles: List<MediaItem> = emptyList(),
    /** Just removed from History: offer Undo. */
    val removedRecord: FixRecord? = null,
    /**
     * Items a Rescan added, or that an alert was about. They get a green highlight, and an
     * "X new" pill points up to them until they've been on screen.
     */
    val newUris: Set<String> = emptySet(),
    /** Bumped each time [newUris] is set, so the screen reacts once per scan. */
    val newFoundEvent: Int = 0,
    /** How many were new, for the pill. [newUris] shrinks as they're seen. */
    val newCount: Int = 0,
    /** The topmost new item; the pill stays until this one has been on screen. */
    val newTop: String? = null,
    /** The "X new" pill is showing. */
    val newPill: Boolean = false,
    /** Fixed files that are no longer in the gallery: uri -> true if in the trash, false if deleted. */
    val gone: Map<String, Boolean> = emptyMap(),
    val lastCheck: Long = 0L,
    /** The Fixed tab lists only fixes made after this time (its Clear list button sets it). */
    val fixedSince: Long = 0L,
    /** How broken Twitter GIFs are saved (Settings tab). */
    val twitterFormat: TwitterFormat = TwitterFormat.GIF,
    /** Undo buttons on the Fixed tab (Settings). */
    val undoEnabled: Boolean = false,
    /** Being undone right now. */
    val undoing: String? = null,
) {
    val fixedTab get() = history.filter { it.fixedAt > fixedSince }
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private val _state = MutableStateFlow(
        UiState(
            history = History.load(app), watchEnabled = Watcher.isEnabled(app), fixedSince = History.fixedSince(app),
            twitterFormat = Settings.twitterFormat(app), undoEnabled = Settings.undoEnabled(app),
        )
    )
    val state = _state.asStateFlow()

    private var awaitingApproval: List<MediaItem> = emptyList()
    private var awaitingSaveAs: SaveAs = SaveAs.GIF

    /** Opened from the alert: refresh the list and show the Found tab. Nothing is fixed until you tap Fix. */
    fun openedFromAlert() {
        alerted = Watcher.unseen(ctx) // before onResume marks them seen
        alertPending = true
        _state.update { it.copy(showFound = it.showFound + 1) }
        // Before the first scan the app's own start-up scan picks up alertPending.
        if (_state.value.scannedOnce) scan()
    }

    /** Opened from an alert: mark the items it was about once the scan finishes. */
    private var alertPending = false
    private var alerted = emptySet<String>()

    /** The app is on screen: the alert's GIFs are now in the list. */
    fun appResumed() {
        Watcher.appVisible = true
        Watcher.seenAll(ctx)
        // Back in the app after saving something: refresh the list if there are new pictures.
        refreshIfNew()
    }

    fun appPaused() { Watcher.appVisible = false }

    /** Rescans only if a picture was added since the last scan. New ones are highlighted. */
    private fun refreshIfNew() {
        val s = _state.value
        if (!s.scannedOnce || s.scanning || s.fixing || s.pendingRequest != null || s.trashRequest != null) return
        viewModelScope.launch {
            val newest = withContext(Dispatchers.IO) { runCatching { GifScanner.newestId(ctx.contentResolver) }.getOrNull() }
            if (newest != null && newest > scannedNewestId) scan(markNew = true)
        }
    }

    /** Items trashed or fixed (null) or restored (the item) since the current scan started. */
    private val removedMidScan = HashMap<String, MediaItem?>()

    /** Newest picture ID when the list was last scanned. */
    private var scannedNewestId = Long.MAX_VALUE

    /**
     * A GIF or WebP saved by a fix is a new file in the gallery, which would otherwise look like
     * a new download and start a scan. The lists are already up to date, so it counts as seen.
     */
    private fun markOwnFilesSeen() {
        if (scannedNewestId == Long.MAX_VALUE) return // no scan yet
        runCatching { scannedNewestId = GifScanner.newestId(ctx.contentResolver) }
    }

    // While the app is open, pick up GIFs as they're saved (instead of an alert).
    private val mediaObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (!Watcher.appVisible) return
            liveJob?.cancel()
            liveJob = viewModelScope.launch { delay(700); refreshIfNew() } // a save sends several changes
        }
    }
    private var liveJob: Job? = null

    init {
        ctx.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, mediaObserver)
        ctx.contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, mediaObserver)
    }

    override fun onCleared() = ctx.contentResolver.unregisterContentObserver(mediaObserver)

    /** The list is scrolled away from the new items: point up to them. */
    fun showNewPill() {
        val s = _state.value
        if (s.newTop != null && s.newTop in s.newUris && !s.newPill) {
            _state.update { it.copy(newPill = true) }
        }
    }

    fun hideNewPill() = _state.update { it.copy(newPill = false) }

    /** These items have been fully on screen: stop highlighting them. */
    fun newSeen(keys: Set<String>) {
        val s = _state.value
        val hit = keys intersect s.newUris
        if (hit.isEmpty()) return
        _state.update { it.copy(newUris = it.newUris - hit) }
        if (s.newPill && s.newTop in hit) hideNewPill()
    }

    /** Looks up which fixed files were deleted since, so the Fixed tab can say so. */
    fun refreshLastCheck() = _state.update { it.copy(lastCheck = Watcher.lastCheck(ctx)) }

    fun refreshGone() {
        val uris = _state.value.history.map { it.uri }
        viewModelScope.launch {
            val gone = withContext(Dispatchers.IO) {
                runCatching { GifScanner.findGone(ctx.contentResolver, uris) }.getOrElse { emptyMap() }
            }
            _state.update { it.copy(gone = gone) }
        }
    }

    /** Rescan button: same scan, but tells you how many new items it added to the list. */
    fun rescan() = scan(rescan = true)

    /**
     * [rescan]: from the Rescan button; new items get the pill even if they're in view.
     * [markNew]: highlight new items, and show the pill only if they're out of view.
     */
    fun scan(rescan: Boolean = false, markNew: Boolean = false) {
        if (_state.value.scanning) return
        val hadList = _state.value.scannedOnce
        val before = _state.value.toFix.map { it.uri.toString() }.toSet()
        viewModelScope.launch {
            removedMidScan.clear()
            _state.update { it.copy(scanning = true, slowScan = false, checked = 0, total = 0) }
            val started = System.currentTimeMillis()
            val slow = launch {
                delay(1000)
                _state.update { if (it.scanning) it.copy(slowScan = true) else it }
            }
            val result = withContext(Dispatchers.IO) {
                runCatching { scannedNewestId = GifScanner.newestId(ctx.contentResolver) }
                runCatching {
                    GifScanner.scanAll(ctx) { c, t -> _state.update { it.copy(checked = c, total = t) } }
                }.getOrElse { ScanResult(emptyList(), 0, 0) }
            }
            val scanned = result.found
            // A cached scan takes milliseconds; stay on "Scanning" long enough to read and see the bar fill.
            delay(800 - (System.currentTimeMillis() - started))
            slow.cancel()
            // Trashed, restored or fixed while the scan ran: the scan saw them as they were before.
            val restored = removedMidScan.values.filterNotNull().filter { r -> scanned.none { it.uri == r.uri } }
            val found = (scanned.filterNot { it.uri.toString() in removedMidScan && removedMidScan[it.uri.toString()] == null } + restored)
                .sortedByDescending { it.dateAdded }
            val fromAlert = alertPending
            alertPending = false
            val newUris = if (!rescan && !markNew && !fromAlert) emptySet() else found.map { it.uri.toString() }.filter { u ->
                // Not in the list before this scan; when the app was just opened by the alert,
                // there was no list yet, so use the files the alert was about.
                if (hadList) u !in before else u in alerted
            }.toSet()
            _state.update {
                if (newUris.isEmpty()) it.copy(scanning = false, slowScan = false, scannedOnce = true, toFix = found,
                    jpgsChecked = result.jpgs, videosChecked = result.videos)
                else it.copy(
                    scanning = false, slowScan = false, scannedOnce = true, toFix = found,
                    jpgsChecked = result.jpgs, videosChecked = result.videos,
                    newUris = newUris, newFoundEvent = it.newFoundEvent + 1, newCount = newUris.size,
                    newTop = found.first { f -> f.uri.toString() in newUris }.uri.toString(),
                    // The list shows the pill only if the new items are out of view (see showNewPill).
                    newPill = false,
                )
            }
            // Something may have been saved while this scan ran.
            if (Watcher.appVisible) refreshIfNew()
        }
    }

    fun setTwitterFormat(f: TwitterFormat) {
        Settings.setTwitterFormat(ctx, f)
        _state.update { it.copy(twitterFormat = f) }
    }

    /**
     * Asks Android for permission to change these files (one system dialog for all).
     * [saveAs]: for broken Twitter GIFs; null uses the setting.
     */
    fun requestFix(items: List<MediaItem>, saveAs: SaveAs? = null) {
        if (items.isEmpty() || _state.value.fixing) return
        awaitingApproval = items
        // "Choose each time" with no choice (Fix all) saves as GIF.
        awaitingSaveAs = saveAs ?: when (_state.value.twitterFormat) {
            TwitterFormat.MP4 -> SaveAs.MP4
            TwitterFormat.WEBP -> SaveAs.WEBP
            TwitterFormat.GIF, TwitterFormat.ASK -> SaveAs.GIF
        }
        val req = MediaStore.createWriteRequest(ctx.contentResolver, items.map { it.uri })
        _state.update { it.copy(pendingRequest = req.intentSender) }
    }

    fun setUndoEnabled(on: Boolean) {
        Settings.setUndoEnabled(ctx, on)
        _state.update { it.copy(undoEnabled = on) }
    }

    private var awaitingUndo: FixRecord? = null

    /** Asks for permission to change the fixed file (and its original), then puts it back. */
    fun requestUndo(r: FixRecord) {
        val s = _state.value
        if (s.fixing || s.undoing != null || awaitingUndo != null || !r.canUndo) return
        awaitingUndo = r
        val req = runCatching {
            val original = r.originalUri
            // Saved as GIF or WebP: Android's "restore from trash" prompt brings the MP4 back. The
            // new picture is the app's own file, so it can go to the trash without asking.
            if (r.isVideo && r.savedAs?.isPicture == true && original != null)
                MediaStore.createTrashRequest(ctx.contentResolver, listOf(Uri.parse(original)), false)
            else MediaStore.createWriteRequest(ctx.contentResolver, listOf(Uri.parse(r.uri)))
        }.getOrElse {
            awaitingUndo = null
            _state.update { s -> s.copy(message = "Couldn't undo: ${it.message ?: it.javaClass.simpleName}") }
            return
        }
        _state.update { it.copy(pendingRequest = req.intentSender) }
    }

    private fun finishUndo(r: FixRecord, approved: Boolean) {
        if (!approved) {
            _state.update { it.copy(message = "Nothing was changed.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(undoing = r.uri + r.fixedAt) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val original = Fixer.undo(ctx, r)
                    History.remove(ctx, r)
                    markOwnFilesSeen()
                    // Back in the Found tab if it's broken again (it should be).
                    GifScanner.queryOne(ctx.contentResolver, original)?.let { GifScanner.check(ctx.contentResolver, it) }
                        ?.takeIf { it !== GifScanner.NOT_BROKEN }
                }
            }
            val item = result.getOrNull()
            if (item != null) removedMidScan[item.uri.toString()] = item
            _state.update { s ->
                s.copy(
                    undoing = null,
                    history = History.load(ctx),
                    toFix = if (item == null) s.toFix
                        else (s.toFix.filterNot { it.uri == item.uri } + item).sortedByDescending { it.dateAdded },
                    message = result.exceptionOrNull()?.let { "Couldn't undo: ${it.message ?: it.javaClass.simpleName}" } ?: "Undone.",
                )
            }
        }
    }

    fun requestLaunched() = _state.update { it.copy(pendingRequest = null) }

    fun onWriteResult(approved: Boolean) {
        awaitingUndo?.let { awaitingUndo = null; finishUndo(it, approved); return }
        val items = awaitingApproval
        awaitingApproval = emptyList()
        if (!approved || items.isEmpty()) {
            _state.update { it.copy(message = "Nothing was changed.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(fixing = true) }
            val saveAs = awaitingSaveAs
            val results = withContext(Dispatchers.IO) {
                items.map { it to Fixer.fix(ctx, it, saveAs) }.also { r -> History.add(ctx, r.map { it.second }) }
                    .also { markOwnFilesSeen() }
            }
            val records = results.map { it.second }
            // A GIF made from a video is a new file, so match by the item that was fixed.
            val fixed = results.filter { it.second.ok }.map { it.first.uri.toString() }.toSet()
            val failed = records.count { !it.ok }
            val msg = buildString {
                append("Fixed ${fixed.size} ${noun(records.filter { it.ok }.map { it.kind }, fixed.size)}")
                if (failed > 0) append(", $failed couldn't be fixed")
                append(".")
            }
            fixed.forEach { removedMidScan[it] = null }
            _state.update { s ->
                s.copy(
                    fixing = false,
                    toFix = s.toFix.filterNot { it.uri.toString() in fixed },
                    history = History.load(ctx),
                    message = msg,
                )
            }
        }
    }

    fun setWatch(on: Boolean) {
        Watcher.setEnabled(ctx, on)
        _state.update { it.copy(watchEnabled = on) }
    }

    /** Empties the Fixed tab; the full list stays in History. */
    fun clearFixedTab() {
        val now = System.currentTimeMillis()
        History.setFixedSince(ctx, now)
        _state.update { it.copy(fixedSince = now) }
    }

    /** Deletes the whole history (asked to confirm first). */
    fun clearHistory() {
        History.clear(ctx)
        _state.update { it.copy(history = emptyList()) }
    }

    private var checkingUpdate = false

    /** Runs in viewModelScope so a redraw of the screen can't cancel it halfway. */
    fun checkForUpdate() {
        if (checkingUpdate || _state.value.update != null) return
        checkingUpdate = true
        viewModelScope.launch {
            try {
                UpdateChecker.checkThrottled()?.let { u -> _state.update { it.copy(update = u) } }
            } finally {
                checkingUpdate = false
            }
        }
    }

    fun dismissUpdate() = _state.update { it.copy(update = null) }

    fun messageShown() = _state.update { it.copy(message = null) }

    private var trashing: MediaItem? = null
    private var restoring = false

    /** Moves a GIF you don't want to the trash (Android keeps it there for 30 days). */
    fun requestTrash(item: MediaItem) = askTrash(item, restore = false)

    fun undoTrash(item: MediaItem) = askTrash(item, restore = true)

    private fun askTrash(item: MediaItem, restore: Boolean) {
        if (trashing != null) return
        trashing = item
        restoring = restore
        val req = MediaStore.createTrashRequest(ctx.contentResolver, listOf(item.uri), !restore)
        _state.update { it.copy(trashRequest = req.intentSender) }
    }

    fun trashRequestLaunched() = _state.update { it.copy(trashRequest = null) }

    fun onTrashResult(ok: Boolean) {
        val item = trashing ?: return
        trashing = null
        if (!ok) return
        removedMidScan[item.uri.toString()] = if (restoring) item else null
        _state.update { s ->
            if (restoring) s.copy(toFix = (s.toFix + item).sortedByDescending { it.dateAdded })
            else s.copy(toFix = s.toFix.filterNot { it.uri == item.uri }, trashed = item)
        }
    }

    fun trashedShown() = _state.update { it.copy(trashed = null) }

    /** Takes a video found by mistake off the list; scans and alerts skip it from now on. */
    fun ignore(item: MediaItem) {
        Ignored.add(ctx, item.uri.toString())
        removedMidScan[item.uri.toString()] = null
        _state.update { s -> s.copy(toFix = s.toFix.filterNot { it.uri == item.uri }, ignored = item) }
    }

    fun undoIgnore(item: MediaItem) {
        Ignored.remove(ctx, item.uri.toString())
        removedMidScan[item.uri.toString()] = item
        _state.update { s -> s.copy(toFix = (s.toFix.filterNot { it.uri == item.uri } + item).sortedByDescending { it.dateAdded }) }
    }

    fun ignoredShown() = _state.update { it.copy(ignored = null) }

    /** Looks up the ignored files for their screen; ones no longer on the phone are forgotten. */
    fun loadIgnored() {
        viewModelScope.launch {
            val files = withContext(Dispatchers.IO) {
                Ignored.all(ctx).mapNotNull { u ->
                    val item = runCatching { GifScanner.queryOne(ctx.contentResolver, Uri.parse(u)) }
                        .getOrElse { return@mapNotNull null } // couldn't look: don't forget it
                    if (item == null) Ignored.remove(ctx, u) // deleted since
                    item
                }.sortedByDescending { it.dateAdded }
            }
            _state.update { it.copy(ignoredFiles = files) }
        }
    }

    /** From Ignored files: back on the Found list if it still looks broken. */
    fun unignore(item: MediaItem) {
        Ignored.remove(ctx, item.uri.toString())
        _state.update { s -> s.copy(ignoredFiles = s.ignoredFiles.filterNot { it.uri == item.uri }) }
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) {
                runCatching { GifScanner.check(ctx.contentResolver, item) }.getOrNull()?.takeIf { it !== GifScanner.NOT_BROKEN }
            } ?: return@launch
            removedMidScan[found.uri.toString()] = found
            _state.update { s -> s.copy(toFix = (s.toFix.filterNot { it.uri == found.uri } + found).sortedByDescending { it.dateAdded }) }
        }
    }

    private var removedAt = -1

    /** Removes one entry from History (the file isn't touched). */
    fun removeRecord(r: FixRecord) {
        removedAt = History.remove(ctx, r)
        if (removedAt < 0) return
        _state.update { it.copy(history = History.load(ctx), removedRecord = r) }
    }

    fun undoRemoveRecord(r: FixRecord) {
        History.insert(ctx, removedAt, r)
        _state.update { it.copy(history = History.load(ctx)) }
    }

    fun removedRecordShown() = _state.update { it.copy(removedRecord = null) }
}
