package app.giffixer

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.TextureView
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.text.style.TextAlign
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.ButtonDefaults
import kotlinx.coroutines.delay
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_FROM_ALERT, false)) {
            vm.openedFromAlert()
        }
        setContent { GifFixerTheme { GifFixerScreen(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_FROM_ALERT, false)) vm.openedFromAlert()
    }

    companion object {
        const val EXTRA_FROM_ALERT = "from_alert"
    }
}

/** Photos for GIFs saved as .jpg, videos for Twitter GIFs that won't play. One "Photos and videos" prompt. */
private fun readPermissions() =
    if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

/** Needed (with media management) for Android to skip its "Allow…?" prompt. Comes with photo access, no dialog. */
private fun hasMediaLocation(ctx: Context) =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_MEDIA_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

private fun hasReadAccess(ctx: Context) = readPermissions().all {
    ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED
}

private fun openMedia(ctx: Context, uri: Uri, video: Boolean) {
    val i = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, if (video) "video/*" else "image/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        ctx.startActivity(i)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(ctx, "No app found to open this file", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) { // e.g. the file was deleted
        Toast.makeText(ctx, "Couldn't open this file", Toast.LENGTH_SHORT).show()
    }
}

private val dateFmt: DateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM)
private val dateTimeFmt: DateFormat = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)

@Composable
fun GifFixerTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        dark -> NavyDark
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(ctx)
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

private val NavyDark = darkColorScheme(
    primary = Color(0xFF5AA9FF),
    onPrimary = Color(0xFF06213F),
    primaryContainer = Color(0xFF1D3B60),
    onPrimaryContainer = Color(0xFFD2E6FF),
    inversePrimary = Color(0xFF1F5FA8),
    secondary = Color(0xFFB4C6E0),
    onSecondary = Color(0xFF1E2C3F),
    secondaryContainer = Color(0xFF18263B),
    onSecondaryContainer = Color(0xFFCFE4FF),
    tertiary = Color(0xFF8FD0C8),
    onTertiary = Color(0xFF00332F),
    background = Color(0xFF0E1520),
    onBackground = Color(0xFFE1E5EC),
    surface = Color(0xFF0E1520),
    onSurface = Color(0xFFE1E5EC),
    surfaceVariant = Color(0xFF1F2A3A),
    onSurfaceVariant = Color(0xFFBDC5D2),
    surfaceTint = Color(0xFF5AA9FF),
    surfaceBright = Color(0xFF232E40),
    surfaceDim = Color(0xFF0E1520),
    surfaceContainerLowest = Color(0xFF0A0F18),
    surfaceContainerLow = Color(0xFF111A27),
    surfaceContainer = Color(0xFF121C2B),
    surfaceContainerHigh = Color(0xFF182232),
    surfaceContainerHighest = Color(0xFF1F2A3A),
    inverseSurface = Color(0xFFDDE3EC),
    inverseOnSurface = Color(0xFF1A2230),
    outline = Color(0xFF87909E),
    outlineVariant = Color(0xFF2B3546),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GifFixerScreen(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showIgnored by rememberSaveable { mutableStateOf(false) }
    val picker = remember { SaveAsPicker() }
    BackHandler(enabled = picker.key != null) { picker.key = null }
    var hasAccess by remember { mutableStateOf(hasReadAccess(ctx)) }
    val pager = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    LaunchedEffect(state.showFound) { if (state.showFound > 0) { showHistory = false; showSettings = false; showIgnored = false; pager.scrollToPage(0) } }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { hasAccess = hasReadAccess(ctx) }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        vm.setWatch(true)
        if (!granted) Toast.makeText(ctx, "Notifications are off, so you won't be alerted.", Toast.LENGTH_LONG).show()
    }
    val writeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { vm.onWriteResult(it.resultCode == Activity.RESULT_OK) }
    val trashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { vm.onTrashResult(it.resultCode == Activity.RESULT_OK) }
    LaunchedEffect(state.trashRequest) {
        state.trashRequest?.let {
            vm.trashRequestLaunched()
            trashLauncher.launch(IntentSenderRequest.Builder(it).build())
        }
    }
    LaunchedEffect(state.removedRecord) {
        val r = state.removedRecord ?: return@LaunchedEffect
        val res = snackbar.showSnackbar("Removed from History", actionLabel = "Undo", duration = SnackbarDuration.Short)
        vm.removedRecordShown()
        if (res == SnackbarResult.ActionPerformed) vm.undoRemoveRecord(r)
    }
    LaunchedEffect(state.trashed) {
        val item = state.trashed ?: return@LaunchedEffect
        val r = snackbar.showSnackbar("Moved to trash", actionLabel = "Undo", duration = SnackbarDuration.Short)
        vm.trashedShown() // only after the snackbar closes: clearing it restarts this effect
        if (r == SnackbarResult.ActionPerformed) vm.undoTrash(item)
    }
    LaunchedEffect(state.ignored) {
        val item = state.ignored ?: return@LaunchedEffect
        val r = snackbar.showSnackbar("Ignored", actionLabel = "Undo", duration = SnackbarDuration.Short)
        vm.ignoredShown()
        if (r == SnackbarResult.ActionPerformed) vm.undoIgnore(item)
    }

    // Android's "Allow GIF Fixer to modify…?" prompt can be skipped once media management is on.
    var canManageMedia by remember { mutableStateOf(MediaAccess.canManage(ctx)) }
    var offerManageMedia by remember { mutableStateOf(false) }
    var afterManageMedia by remember { mutableStateOf<(() -> Unit)?>(null) }
    val manageMediaSettings = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        canManageMedia = MediaAccess.canManage(ctx)
        afterManageMedia?.invoke()
        afterManageMedia = null
    }
    fun openManageMedia() {
        try {
            manageMediaSettings.launch(
                Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, Uri.parse("package:${ctx.packageName}"))
            )
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(ctx, "Not available on this phone", Toast.LENGTH_SHORT).show()
            afterManageMedia?.invoke()
            afterManageMedia = null
        }
    }
    /** Offers "stop asking" once, before the first fix; then fixes. */
    fun askToFix(items: List<MediaItem>, saveAs: SaveAs? = null) {
        if (MediaAccess.canOffer && !MediaAccess.canManage(ctx) && !MediaAccess.wasOffered(ctx)) {
            MediaAccess.setOffered(ctx)
            afterManageMedia = { vm.requestFix(items, saveAs) }
            offerManageMedia = true
        } else {
            vm.requestFix(items, saveAs)
        }
    }
    // With "Choose each time", Fix all saves broken Twitter GIFs as GIF (see MainViewModel.requestFix).
    fun fixAll(items: List<MediaItem>) = askToFix(items)

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasAccess = hasReadAccess(ctx)
        canManageMedia = MediaAccess.canManage(ctx)
        vm.checkForUpdate() // each time the app comes to the foreground, at most once a minute
        vm.appResumed()
        vm.refreshGone() // files may have been deleted in the gallery meanwhile
        vm.refreshLastCheck()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { vm.appPaused() }
    LaunchedEffect(state.history) { vm.refreshGone() }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(hasAccess) {
        // Apps updated from 1.0.1 have photo access but not this yet; it is granted without a dialog.
        if (hasAccess && !hasMediaLocation(ctx)) locationLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
        if (hasAccess && !state.scannedOnce) vm.scan()
    }
    LaunchedEffect(state.pendingRequest) {
        state.pendingRequest?.let {
            vm.requestLaunched()
            writeLauncher.launch(IntentSenderRequest.Builder(it).build())
        }
    }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    // The bell in the top bar. A small notice confirms the change, since it's only an icon.
    fun setAlerts(on: Boolean) {
        if (on && Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        else vm.setWatch(on)
    }

    Scaffold(
        modifier = with(picker) { Modifier.closeOnTapOutside() },
        topBar = {
            TopAppBar(title = {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("GIF Fixer")
                    Text(
                        " v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, bottom = 3.dp),
                    )
                }
            }, actions = {
                if (hasAccess) {
                    IconButton(onClick = vm::rescan, enabled = !state.scanning && !state.fixing) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Rescan")
                    }
                }
                IconButton(onClick = { showSettings = true }) { Icon(Icons.Filled.Settings, contentDescription = "Settings") }
                IconButton(onClick = { showHistory = true }) { Icon(HistoryIcon, contentDescription = "History") }
            })
        },
        bottomBar = {
            if (hasAccess && pager.currentPage == 0 && state.toFix.isNotEmpty()) {
                Surface(tonalElevation = 3.dp) {
                    Button(
                        onClick = { fixAll(state.toFix) },
                        enabled = !state.fixing && !state.scanning,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 8.dp).height(42.dp),
                    ) {
                        val n = state.toFix.size
                        Text(if (state.fixing) "Fixing…" else "Fix all $n ${noun(state.toFix.map { it.kind })}")
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            state.update?.let { u ->
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    UpdateBanner(u, onDismiss = vm::dismissUpdate)
                }
            }
            if (!hasAccess) {
                AccessCard(
                    onAllow = { permLauncher.launch(readPermissions() + Manifest.permission.ACCESS_MEDIA_LOCATION) },
                    onSettings = {
                        ctx.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", ctx.packageName, null))
                        )
                    },
                )
            } else {
                StatusHeader(state)
                if (MediaAccess.canOffer && !canManageMedia) StopAskingRow(onTurnOn = ::openManageMedia)
                TabRow(selectedTabIndex = pager.currentPage) {
                    Tab(selected = pager.currentPage == 0, onClick = { scope.launch { pager.animateScrollToPage(0) } },
                        text = { Text("Found (${state.toFix.size})") })
                    Tab(selected = pager.currentPage == 1, onClick = { scope.launch { pager.animateScrollToPage(1) } },
                        text = { Text("Fixed (${state.fixedTab.count { it.ok }})") })
                }
                // Swipe left/right between the tabs.
                HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.Top) { page ->
                    when (page) {
                        0 -> ToFixList(state, vm, onOpen = { openMedia(ctx, it.uri, it.isVideo) },
                            onFix = { item, saveAs -> askToFix(listOf(item), saveAs) }, onTrash = vm::requestTrash,
                            picker = picker)
                        else -> FixedList(state.fixedTab, state.gone, onOpen = { openMedia(ctx, Uri.parse(it.uri), it.isVideoFile) },
                            onClear = vm::clearFixedTab, since = state.fixedSince,
                            onUndo = if (state.undoEnabled) vm::requestUndo else null,
                            undoBusy = state.fixing || state.undoing != null)
                    }
                }
            }
        }
    }

    if (offerManageMedia) {
        val notNow = {
            offerManageMedia = false
            afterManageMedia?.invoke()
            afterManageMedia = null
        }
        AlertDialog(
            onDismissRequest = notNow,
            title = { Text("Stop asking each time?") },
            text = { Text("Turn on media management for GIF Fixer on the next screen.") },
            confirmButton = {
                TextButton(onClick = { offerManageMedia = false; openManageMedia() }) { Text("Open settings") }
            },
            dismissButton = { TextButton(onClick = notNow) { Text("Not now") } },
        )
    }

    BackHandler(enabled = showSettings) { showSettings = false }
    AnimatedVisibility(
        visible = showSettings,
        enter = slideInHorizontally(tween(300)) { it },
        exit = slideOutHorizontally(tween(250)) { it },
    ) {
        // Each time Settings opens, so the Ignored files screen is ready. Not without access: every file
        // would look deleted and be forgotten.
        LaunchedEffect(hasAccess) { if (hasAccess) vm.loadIgnored() }
        SettingsScreen(state, onBack = { showSettings = false }, onAlerts = ::setAlerts, onFormat = vm::setTwitterFormat,
            onUndo = vm::setUndoEnabled, onIgnored = { showIgnored = true })
    }

    // Over Settings, so Back (registered after Settings' own) returns there.
    BackHandler(enabled = showIgnored) { showIgnored = false }
    AnimatedVisibility(
        visible = showIgnored,
        enter = slideInHorizontally(tween(300)) { it },
        exit = slideOutHorizontally(tween(250)) { it },
    ) {
        IgnoredScreen(state.ignoredFiles, onBack = { showIgnored = false },
            onOpen = { openMedia(ctx, it.uri, it.isVideo) }, onUnignore = vm::unignore)
    }

    BackHandler(enabled = showHistory) { showHistory = false }
    // History slides in from the right and back out, like opening a page.
    AnimatedVisibility(
        visible = showHistory,
        enter = slideInHorizontally(tween(300)) { it },
        exit = slideOutHorizontally(tween(250)) { it },
    ) {
        HistoryScreen(state, onBack = { showHistory = false },
            onOpen = { openMedia(ctx, Uri.parse(it.uri), it.isVideoFile) }, onClear = vm::clearHistory, onRemove = vm::removeRecord)
    }

    // Short notices ("Moved to trash", "Fixed 1 GIF") as a small floating pill, above the Fix all bar.
    // Always just above where the Fix all bar sits, on every screen, so it never moves or covers it.
    // A new notice replaces the current one by crossfading in the same spot (centered), instead of
    // the default host's handoff, which shoves the old one aside.
    val notice = snackbar.currentSnackbarData
    LaunchedEffect(notice) {
        if (notice == null) return@LaunchedEffect
        delay(4000)
        notice.dismiss()
    }
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 70.dp), contentAlignment = Alignment.BottomCenter) {
        AnimatedContent(
            targetState = notice,
            transitionSpec = {
                (fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.9f)) togetherWith
                    fadeOut(tween(150)) using SizeTransform(clip = false)
            },
            contentAlignment = Alignment.BottomCenter,
            label = "notice",
        ) { data ->
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.BottomCenter) {
                if (data != null) CompactNotice(data)
            }
        }
    }
}

/** Every file ever fixed. Clearing it asks first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryScreen(
    state: UiState, onBack: () -> Unit, onOpen: (FixRecord) -> Unit, onClear: () -> Unit, onRemove: (FixRecord) -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("History") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    if (state.history.isNotEmpty()) TextButton(onClick = { confirm = true }) { Text("Clear") }
                },
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad)) {
            FixedList(state.history, state.gone, onOpen = onOpen, onClear = null, emptyText = "No fixed files yet", onRemove = onRemove)
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Clear history?") },
            text = { Text("Removes ${state.history.size} item${if (state.history.size == 1) "" else "s"} from History. Your files aren't changed.") },
            confirmButton = {
                TextButton(onClick = { confirm = false; onClear() }) {
                    Text("Clear", color = goneColor())
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

/** Material "history" icon (clock with a counter-clockwise arrow). */
private val HistoryIcon: ImageVector by lazy {
    ImageVector.Builder("History", 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(
            "M13,3c-4.97,0 -9,4.03 -9,9L1,12l3.89,3.89 0.07,0.14L9,12L6,12c0,-3.87 3.13,-7 7,-7s7,3.13 7,7 " +
                "-3.13,7 -7,7c-1.93,0 -3.68,-0.79 -4.94,-2.06l-1.42,1.42C8.27,19.99 10.51,21 13,21c4.97,0 9,-4.03 " +
                "9,-9s-4.03,-9 -9,-9zM12,8v5l4.28,2.54 0.72,-1.21 -3.5,-2.08V8H12z"
        ),
        fill = SolidColor(Color.Black),
    ).build()
}

@Composable
private fun StopAskingRow(onTurnOn: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Fix without asking", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Skip Android's prompt before each fix",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        FilledTonalButton(onClick = onTurnOn) { Text("Turn on") }
    }
}

@Composable
private fun AccessCard(onAllow: () -> Unit, onSettings: () -> Unit) {
    Card(Modifier.padding(16.dp).fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Photo and video access needed", style = MaterialTheme.typography.titleMedium)
            Text(
                "GIF Fixer checks your photos and videos to find broken GIFs saved as JPGs or MP4s " +
                    "and turns them back into GIFs without changing their place in your gallery. " +
                    "Choose \"Allow all\"."
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAllow) { Text("Allow access") }
                OutlinedButton(onClick = onSettings) { Text("Open settings") }
            }
        }
    }
}

/** One line under the top bar: scan result and alert status, with the scan's progress bar. */
@Composable
private fun StatusHeader(state: UiState) {
    // The bar always takes its space, so nothing below it moves when a scan starts or ends.
    val target = when {
        state.scanning && state.total > 0 -> state.checked.toFloat() / state.total
        state.scanning -> 0f
        state.scannedOnce -> 1f
        else -> 0f
    }
    val progress by animateFloatAsState(target, tween(if (target == 0f) 0 else 600), label = "scan")
    val scan = when {
        // Counts only when the scan is slow enough to read them (e.g. the first one).
        state.scanning && state.slowScan && state.total > 0 -> "Checking ${state.checked} of ${state.total} files…"
        state.scanning -> "Scanning…"
        state.scannedOnce -> {
            val j = state.jpgsChecked
            val v = state.videosChecked
            "$j JPG${if (j == 1) "" else "s"}" + (if (v > 0) ", $v video${if (v == 1) "" else "s"}" else "") + " checked" +
                // When save alerts last looked for new files.
                (if (state.watchEnabled && state.lastCheck > 0) " · Last checked ${lastCheckFmt(state.lastCheck)}" else "")
        }
        else -> "Not scanned yet"
    }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
        Text(
            scan,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        // The percentage makes a full bar read as "done" rather than a plain line.
        Row(verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.weight(1f),
                drawStopIndicator = {}, // no dot at the end of the bar
            )
            Text(
                "${(progress * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.width(36.dp),
            )
        }
    }
}

/**
 * Keeps added items in view. Normally the list holds the current top item in place, so anything
 * added at or above it ends up just off screen.
 * - At the very top: stay at the top, so new GIFs show up there.
 * - One item put back (Undo) right where the top visible row is: it takes that spot, at the same
 *   scroll position, and the rest moves down.
 * [header] is how many rows come before the items (e.g. the Fixed tab's summary line).
 */
@Composable
private fun KeepAddedInView(list: LazyListState, keys: List<String>, header: Int = 0) {
    val last = remember { arrayOfNulls<Set<String>>(1) }
    remember(keys) {
        val before = last[0]
        last[0] = keys.toSet()
        Snapshot.withoutReadObservation {
            val first = list.firstVisibleItemIndex
            val offset = list.firstVisibleItemScrollOffset
            val added = if (before == null) emptyList() else keys.filter { it !in before }
            when {
                added.isEmpty() -> {}
                first == 0 && offset == 0 -> list.requestScrollToItem(0)
                added.size == 1 && keys.indexOf(added[0]) + header == first -> list.requestScrollToItem(first, offset)
            }
        }
        keys
    }
}

/** Keys of list items that are completely on screen. */
private fun fullyVisibleKeys(list: LazyListState): Set<String> {
    val info = list.layoutInfo
    return info.visibleItemsInfo
        .filter { it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }
        .mapNotNull { it.key as? String }.toSet()
}

/** Small rounded floating notice with an optional action (e.g. Undo). */
@Composable
private fun CompactNotice(data: SnackbarData) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shadowElevation = 4.dp,
    ) {
        Row(Modifier.heightIn(min = 32.dp).height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Text(
                data.visuals.message, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f, fill = false).padding(
                    start = 14.dp, end = if (data.visuals.actionLabel != null) 4.dp else 14.dp, top = 6.dp, bottom = 6.dp,
                ),
            )
            data.visuals.actionLabel?.let { label ->
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.inversePrimary,
                    modifier = Modifier.fillMaxHeight().clickable { data.performAction() }
                        .padding(start = 8.dp, end = 14.dp).wrapContentHeight(),
                )
            }
        }
    }
}

/** Strong red for "Deleted" and destructive buttons: the theme's error red is too pale. */
@Composable
private fun goneColor() = if (isSystemInDarkTheme()) Color(0xFFE5483F) else Color(0xFF9A0E0E)

/** "3:45 PM", or the date too if not today. Spaces don't break, so "PM" stays with the time. */
private fun lastCheckFmt(ms: Long): String =
    (if (android.text.format.DateUtils.isToday(ms)) DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))
    else dateTimeFmt.format(Date(ms))).replace(' ', ' ').replace(' ', ' ')

/**
 * "Choose each time": which Found row shows "Save as: GIF / MP4" in place of Fix. A tap anywhere
 * outside that row, or Back, puts Fix back. Each row's place on screen is kept for that check (a
 * row only reports its place when it moves, so it's kept for every row).
 */
private class SaveAsPicker {
    var key by mutableStateOf<String?>(null)
    val rows = HashMap<String, LayoutCoordinates>()
    var screen: LayoutCoordinates? = null

    /** Watches taps on the whole screen without taking them, so the tapped button still works. */
    fun Modifier.closeOnTapOutside(): Modifier = onGloballyPositioned { screen = it }.pointerInput(key) {
        val chosen = key ?: return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val row = rows[chosen]?.takeIf { it.isAttached }
            val s = screen?.takeIf { it.isAttached }
            if (row == null || s == null || !s.localBoundingBoxOf(row).contains(down.position)) key = null
        }
    }
}

@Composable
private fun ToFixList(
    state: UiState, vm: MainViewModel, onOpen: (MediaItem) -> Unit,
    /** saveAs: chosen on the row ("Choose each time"), or null to use the setting. */
    onFix: (MediaItem, SaveAs?) -> Unit, onTrash: (MediaItem) -> Unit,
    picker: SaveAsPicker,
) {
    var choosing by picker::key
    val ctx = LocalContext.current
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // New items (from Rescan or an alert): green until they've been fully on screen, then it fades.
    // The "X new" pill stays until the top new item has been seen.
    val newUris = state.newUris
    LaunchedEffect(state.newFoundEvent) {
        if (state.newUris.isEmpty()) return@LaunchedEffect
        withFrameNanos { } // let the list lay out the new items first
        // From an alert: only point up if the new items are out of view.
        if (state.newTop !in fullyVisibleKeys(list)) vm.showNewPill()
        snapshotFlow { fullyVisibleKeys(list) }.collect { vm.newSeen(it) }
    }
    KeepAddedInView(list, state.toFix.map { it.uri.toString() })
    val newColor = Color(0xFF2E9E4F)
    // Clipped so the "X new" pill slides away behind the tabs instead of over them.
    Box(Modifier.fillMaxSize().clipToBounds()) {
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(vertical = 8.dp)) {
        if (state.toFix.isEmpty()) {
            item(key = "empty") {
                EmptyNote(
                    modifier = Modifier.emptyAnimation(this),
                    text = when {
                        state.scanning -> "Scanning…"
                        state.scannedOnce -> "Nothing to fix"
                        else -> ""
                    }
                )
            }
        }
        items(state.toFix, key = { it.uri.toString() }) { item ->
            val key = item.uri.toString()
            val tint by animateFloatAsState(
                if (key in newUris) 1f else 0f, tween(2500, delayMillis = 800), label = "new",
            )
            MediaRow(
                modifier = Modifier.rowAnimation(this)
                    .onGloballyPositioned { picker.rows[key] = it },
                highlight = newColor.copy(alpha = 0.28f * tint),
                model = item.thumbnailModel,
                title = item.name,
                source = item.source,
                problem = item.kind.label,
                lines = listOf(
                    folderText(item.folderLabel),
                    "${Formatter.formatShortFileSize(ctx, item.size)} · ${dateFmt.format(Date(item.galleryDateMillis))}",
                ),
                onClick = { onOpen(item) },
                thumbnailOpens = true,
                trailing = {
                    IconButton(onClick = { onTrash(item) }, enabled = !state.fixing) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Move to trash",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // Same width either way, so the file's details never move.
                    // Fix fades and shrinks away as the Save as buttons fade and grow in, and back.
                    AnimatedContent(
                        targetState = choosing == key,
                        modifier = Modifier.width(FIX_SLOT),
                        contentAlignment = Alignment.Center,
                        // The same quick timing both ways. The slot's size jumps (no size animation),
                        // so nothing lags behind the fade.
                        transitionSpec = {
                            (fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.85f)) togetherWith
                                (fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.85f)) using
                                SizeTransform(clip = false) { _, _ -> snap() } // the Save as stack reaches past its slot
                        },
                        label = "saveAs",
                    ) { showChoice ->
                        if (showChoice) {
                            SaveAsChoice(enabled = !state.fixing) { choosing = null; onFix(item, it) }
                        } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            FilledTonalButton(
                                onClick = {
                                    if (item.isVideo && state.twitterFormat == TwitterFormat.ASK) choosing = key
                                    else onFix(item, null)
                                },
                                enabled = !state.fixing,
                            ) { Text("Fix") }
                            // Videos only: some that play fine (e.g. with no sound) can look broken.
                            if (item.isVideo) TextButton(
                                onClick = { vm.ignore(item) }, enabled = !state.fixing,
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                modifier = Modifier.height(24.dp),
                            ) { Text("Ignore", style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                },
            )
        }
    }
    AnimatedVisibility(
        visible = state.newPill,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = Modifier.align(Alignment.TopCenter),
    ) {
        Surface(
            modifier = Modifier.padding(top = 8.dp),
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shadowElevation = 4.dp,
            onClick = { vm.hideNewPill(); scope.launch { list.animateScrollToItem(0) } },
        ) {
            Row(Modifier.padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("${state.newCount} new", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    }
}

@Composable
private fun FixedList(
    history: List<FixRecord>,
    gone: Map<String, Boolean>,
    onOpen: (FixRecord) -> Unit,
    onClear: (() -> Unit)?,
    emptyText: String = "Files you fix will be listed here.",
    /** History only: an X on each row removes that entry from the list. */
    onRemove: ((FixRecord) -> Unit)? = null,
    /** Fixed tab: when it was last cleared (0 = never), for the summary line. */
    since: Long = 0,
    /** Fixed tab with Undo turned on in Settings: an Undo button where Fix was. */
    onUndo: ((FixRecord) -> Unit)? = null,
    undoBusy: Boolean = false,
) {
    val ctx = LocalContext.current
    val list = rememberLazyListState()
    KeepAddedInView(list, history.map { it.uri + it.fixedAt }, header = if (onClear != null) 1 else 0)
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(vertical = 8.dp)) {
        if (history.isEmpty()) {
            item(key = "empty") { EmptyNote(emptyText, Modifier.emptyAnimation(this)) }
        } else if (onClear != null) {
            item(key = "summary") {
                // "3 fixed since 5:45 PM" on the left, Clear on the right.
                val n = history.count { it.ok }
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "$n fixed" + if (since > 0) " since ${lastCheckFmt(since)}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onClear) { Text("Clear") }
                }
            }
        }
        items(history, key = { it.uri + it.fixedAt }) { r ->
            val trashed = gone[r.uri]
            val (status, color) = when {
                trashed == true -> "In the trash" to goneColor()
                trashed == false -> "Deleted" to goneColor()
                !r.ok -> "Couldn't fix: ${r.error}" to MaterialTheme.colorScheme.error
                !r.datesKept -> "${if (r.isVideo) "Fixed" else "Renamed"}, but Android changed its date" to
                    MaterialTheme.colorScheme.tertiary
                r.note != null -> r.note to MaterialTheme.colorScheme.tertiary
                else -> null to Color.Unspecified
            }
            MediaRow(
                modifier = Modifier.rowAnimation(this),
                model = Uri.parse(r.uri),
                title = r.newName,
                source = r.sourceLabel,
                problem = r.kind.label,
                lines = listOf(
                    folderText(r.folderLabel),
                    // "86 kB → 1.2 MB" when the size changed.
                    r.oldSize?.takeIf { it != r.size }
                        ?.let { "${Formatter.formatShortFileSize(ctx, it)} → ${Formatter.formatShortFileSize(ctx, r.size)}" }
                        ?: Formatter.formatShortFileSize(ctx, r.size),
                    "${r.savedAsLabel?.let { "Saved as $it" } ?: "Fixed"} ${dateTimeFmt.format(Date(r.fixedAt))}",
                ),
                statusLine = status,
                statusColor = color,
                onClick = { onOpen(r) },
                thumbnailOpens = true,
                missing = trashed != null,
                playVideo = r.isVideoFile && r.ok && trashed == null,
                trailing = when {
                    onRemove != null -> {
                        {
                            IconButton(onClick = { onRemove(r) }) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove from History",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    onUndo != null && r.canUndo && trashed == null -> {
                        {
                            Box(Modifier.width(FIX_SLOT), contentAlignment = Alignment.Center) {
                                FilledTonalButton(onClick = { onUndo(r) }, enabled = !undoBusy,
                                    contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Undo") }
                            }
                        }
                    }
                    // Deleted, not fixed, or fixed before the app kept what Undo needs.
                    onUndo != null -> {
                        {
                            Box(Modifier.width(FIX_SLOT), contentAlignment = Alignment.Center) {
                                Text(
                                    "Can't undo", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                    else -> null
                },
            )
        }
    }
}

@Composable
private fun MediaRow(
    model: Any,
    title: String,
    lines: List<String>,
    onClick: () -> Unit,
    /** The app the file came from ("Twitter"), shown as a colored label; null hides it. */
    source: String? = null,
    /** What was wrong with it ("GIF saved as .jpg"), shown as a gray label next to [source]. */
    problem: String? = null,
    statusLine: String? = null,
    statusColor: Color = Color.Unspecified,
    trailing: (@Composable () -> Unit)? = null,
    /** true: only the thumbnail opens the file, and tapping the text shrinks a cut-off name to fit. */
    thumbnailOpens: Boolean = false,
    /** The file is gone: show a trash can instead of the picture, and don't open it. */
    missing: Boolean = false,
    /** Row background (green for new items). */
    highlight: Color = Color.Transparent,
    /** The file is a video: play it on a loop in the thumbnail. */
    playVideo: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var fitted by rememberSaveable { mutableStateOf(false) }
    var cutOff by remember { mutableStateOf(false) }
    Column(modifier) {
    Row(
        Modifier.fillMaxWidth()
            .background(highlight)
            .then(if (thumbnailOpens) Modifier else Modifier.clickable(onClick = onClick))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (missing) {
            Box(
                Modifier.size(64.dp).clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.Delete, contentDescription = "Deleted",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(28.dp),
                )
            }
        } else Box(
            // The gray shows when there's no picture to draw (a video Android can't read yet).
            Modifier.size(64.dp).clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .then(if (thumbnailOpens) Modifier.clickable(onClick = onClick) else Modifier),
        ) {
            Thumbnail(model, Modifier.fillMaxSize(), contentDescription = if (thumbnailOpens) "Open" else null)
            // Drawn over the still picture once it starts.
            if (playVideo && model is Uri) LoopingVideo(model, Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(12.dp))
        Column(
            Modifier.weight(1f).then(
                if (thumbnailOpens) Modifier.clip(RoundedCornerShape(4.dp))
                    .clickable(enabled = cutOff) { fitted = !fitted }
                else Modifier
            )
        ) {
            FitTitle(title, fitted = fitted && thumbnailOpens, onCutOff = { cutOff = it })
            if (source != null || problem != null) {
                Row(Modifier.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    source?.let {
                        val (container, content) = sourceColors(it)
                        Tag(it, container, content)
                    }
                    problem?.let {
                        Tag(it, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            lines.forEach {
                Text(
                    it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (statusLine != null) {
                Text(statusLine, style = MaterialTheme.typography.bodySmall, color = statusColor, fontWeight = FontWeight.Medium)
            }
        }
        trailing?.invoke()
    }
    HorizontalDivider()
    }
}

/** Width of the Fix button's spot, shared by the Save as choice. */
private val FIX_SLOT = 72.dp

/**
 * "Save as:" over thin GIF, MP4 and WebP buttons stacked in the Fix button's spot once it's tapped.
 * Sized to fit the row's full height (about 94dp with its padding): 14 + 3 x 25 + 3 x 1.
 */
@Composable
private fun SaveAsChoice(enabled: Boolean, onPick: (SaveAs) -> Unit) {
    Column(
        // Tells the row it takes no height and is drawn centered over it, reaching into the row's
        // padding, so the row stays the same size as with the Fix button.
        Modifier.layout { m, c ->
            val p = m.measure(c.copy(minHeight = 0, maxHeight = Constraints.Infinity))
            layout(p.width, 0) { p.place(0, -p.height / 2) }
        },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(
            "Save as:", style = MaterialTheme.typography.labelSmall.copy(lineHeight = 14.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SaveAs.entries.forEach { format ->
            FilledTonalButton(
                onClick = { onPick(format) }, enabled = enabled,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.fillMaxWidth().height(25.dp),
            ) { Text(format.label, style = MaterialTheme.typography.labelMedium) }
        }
    }
}

/** Opened from the gear in the top bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    state: UiState, onBack: () -> Unit, onAlerts: (Boolean) -> Unit, onFormat: (TwitterFormat) -> Unit,
    onUndo: (Boolean) -> Unit, onIgnored: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad)) { SettingsList(state, onAlerts, onFormat, onUndo, onIgnored) }
    }
}

@Composable
private fun SwitchSetting(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SettingsList(
    state: UiState, onAlerts: (Boolean) -> Unit, onFormat: (TwitterFormat) -> Unit, onUndo: (Boolean) -> Unit,
    onIgnored: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            SwitchSetting("Notify when a broken GIF is saved", state.watchEnabled, onAlerts)
            SwitchSetting("Undo button for Fixed GIFs", state.undoEnabled, onUndo)
            HorizontalDivider()
        }
        item {
            Text(
                "Save Twitter GIFs as",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
            )
        }
        val options = listOf(
            Triple(TwitterFormat.GIF, "GIF", "Loops in the gallery. Largest file size."),
            Triple(TwitterFormat.MP4, "MP4", "Smallest file size. Plays as a video."),
            Triple(TwitterFormat.WEBP, "WebP", "Loops in the gallery. Smaller than GIF."),
            Triple(TwitterFormat.ASK, "Choose each time", "Pick GIF, MP4 or WebP when you tap Fix. Fix all saves as GIFs."),
        )
        items(options, key = { it.first.name }) { (format, title, detail) ->
            Row(
                Modifier.fillMaxWidth().clickable { onFormat(format) }.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = state.twitterFormat == format, onClick = { onFormat(format) })
                Column(Modifier.padding(start = 4.dp)) {
                    Text(title, style = MaterialTheme.typography.bodyLarge)
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            HorizontalDivider(Modifier.padding(top = 8.dp))
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onIgnored).padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Ignored files", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
        }
    }
}

/** Opened from Settings only: the ignored videos, listed like History. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IgnoredScreen(
    files: List<MediaItem>, onBack: () -> Unit, onOpen: (MediaItem) -> Unit, onUnignore: (MediaItem) -> Unit,
) {
    val ctx = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ignored files") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (files.isEmpty()) {
                item(key = "empty") { EmptyNote("No ignored files", Modifier.emptyAnimation(this)) }
            }
            items(files, key = { it.uri.toString() }) { item ->
                MediaRow(
                    modifier = Modifier.rowAnimation(this),
                    model = item.thumbnailModel,
                    title = item.name,
                    source = item.source,
                    lines = listOf(
                        folderText(item.folderLabel),
                        "${Formatter.formatShortFileSize(ctx, item.size)} · ${dateFmt.format(Date(item.galleryDateMillis))}",
                    ),
                    onClick = { onOpen(item) },
                    thumbnailOpens = true,
                    trailing = { TextButton(onClick = { onUnignore(item) }) { Text("Unignore") } },
                )
            }
        }
    }
}

/**
 * A file's picture, on gray while it loads. Broken videos get a still from a repaired copy
 * ([BrokenVideoThumb]); if even that can't be read, a "broken video" icon.
 */
@Composable
private fun Thumbnail(model: Any, modifier: Modifier, contentDescription: String? = null) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        var failed by remember(model) { mutableStateOf(false) }
        if (failed && model is BrokenVideoThumb) Icon(
            BrokenVideoIcon, contentDescription = "Can't show this video",
            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxSize(0.45f),
        ) else AsyncImage(
            model = model, contentDescription = contentDescription, contentScale = ContentScale.Crop,
            onError = { failed = true }, modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Material "videocam off" icon (a video camera with a slash), for videos that can't be shown. */
private val BrokenVideoIcon: ImageVector by lazy {
    ImageVector.Builder("BrokenVideo", 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(
            "M21,6.5l-4,4V7c0,-0.55 -0.45,-1 -1,-1H9.82L21,17.18V6.5zM3.27,2L2,3.27 4.73,6H4c-0.55,0 -1,0.45 " +
                "-1,1v10c0,0.55 0.45,1 1,1h12c0.21,0 0.39,-0.08 0.54,-0.18L19.73,21 21,19.73 3.27,2z"
        ),
        fill = SolidColor(Color.Black),
    ).build()
}

/**
 * A muted video playing on a loop, cropped to fill. The player is released when the row
 * scrolls away (its surface goes with it). Shows nothing until the first frame is ready.
 */
@Composable
private fun LoopingVideo(uri: Uri, modifier: Modifier) {
    AndroidView(modifier = modifier, factory = { c ->
        TextureView(c).apply {
            alpha = 0f
            var player: MediaPlayer? = null
            fun fill(vw: Int, vh: Int) {
                if (vw <= 0 || vh <= 0 || width <= 0 || height <= 0) return
                val s = maxOf(width / vw.toFloat(), height / vh.toFloat())
                setTransform(Matrix().apply { setScale(vw * s / width, vh * s / height, width / 2f, height / 2f) })
            }
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                    player = runCatching {
                        MediaPlayer().apply {
                            setDataSource(c, uri)
                            setSurface(android.view.Surface(st))
                            isLooping = true
                            setVolume(0f, 0f)
                            setOnVideoSizeChangedListener { _, vw, vh -> fill(vw, vh) }
                            setOnInfoListener { _, what, _ ->
                                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) alpha = 1f
                                false
                            }
                            setOnErrorListener { _, _, _ -> true } // keep the still picture
                            setOnPreparedListener { it.start() }
                            prepareAsync()
                        }
                    }.getOrNull()
                }

                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                    player?.let { runCatching { fill(it.videoWidth, it.videoHeight) } }
                }

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    player?.release()
                    player = null
                    return true
                }

                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
        }
    })
}

/** Label colors (background, text): Twitter blue, Reddit orange, Other a gray darker than the problem label. */
@Composable
private fun sourceColors(source: String): Pair<Color, Color> {
    val dark = isSystemInDarkTheme()
    return when (source) {
        Sources.TWITTER -> if (dark) Color(0xFF0E3A5E) to Color(0xFFBFE0FB) else Color(0xFFD3E9FC) to Color(0xFF0B4F85)
        Sources.REDDIT -> if (dark) Color(0xFF5C2408) to Color(0xFFFFCDB5) else Color(0xFFFFDCCC) to Color(0xFF8F2C00)
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.28f else 0.2f) to MaterialTheme.colorScheme.onSurface
    }
}

/** A folder with a "/" at the end, so it reads as a folder. */
private fun folderText(folder: String) = if (folder.endsWith("/") || folder == "Main folder") folder else "$folder/"

/** Small rounded label, e.g. the app a file came from. */
@Composable
private fun Tag(text: String, container: Color, content: Color) {
    Surface(shape = RoundedCornerShape(6.dp), color = container, contentColor = content) {
        Text(
            text, style = MaterialTheme.typography.labelSmall, maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

/** The empty-list note waits for the last row to fade out before it fades in. */
private fun Modifier.emptyAnimation(scope: LazyItemScope) = with(scope) {
    animateItem(fadeInSpec = tween(250, delayMillis = 250), placementSpec = null, fadeOutSpec = tween(150))
}

/** Removed rows fade out and the rest slide up into place. */
private fun Modifier.rowAnimation(scope: LazyItemScope) = with(scope) {
    animateItem(fadeInSpec = tween(250), placementSpec = tween(300), fadeOutSpec = tween(250))
}

/**
 * File name on one line. When [fitted], a name too long for the line is drawn smaller until all
 * of it fits; if it still doesn't fit at [MIN_ONE_LINE_SP], it goes on two half-height lines.
 * The title keeps the same height either way, so the row doesn't change size.
 */
@Composable
private fun FitTitle(text: String, fitted: Boolean, onCutOff: (Boolean) -> Unit) {
    val base = LocalTextStyle.current.copy(fontWeight = FontWeight.SemiBold)
    val lineHeight = if (base.lineHeight.isSp) base.lineHeight else 24.sp
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().height(with(density) { lineHeight.toDp() })) {
        val maxWidth = constraints.maxWidth
        fun fits(style: TextStyle, lines: Int) = !measurer.measure(
            text, style, maxLines = lines, softWrap = lines > 1, overflow = TextOverflow.Clip,
            constraints = Constraints(maxWidth = maxWidth),
        ).let { it.hasVisualOverflow || (lines == 1 && it.size.width > maxWidth) }
        val cutOff = remember(text, base, maxWidth) { !fits(base, 1) }
        LaunchedEffect(cutOff) { onCutOff(cutOff) }
        val (style, lines) = remember(text, base, maxWidth, fitted, cutOff) {
            if (!fitted || !cutOff) return@remember base to 1
            // Smaller on one line, half a point at a time.
            var size = base.fontSize.value
            while (size >= MIN_ONE_LINE_SP) {
                val s = base.copy(fontSize = size.sp, lineHeight = lineHeight)
                if (fits(s, 1)) return@remember s to 1
                size -= 0.5f
            }
            // Two lines in the space of one; smaller still if needed.
            val half = (lineHeight.value / 2).sp
            size = half.value * 0.85f
            var s = base.copy(fontSize = size.sp, lineHeight = half)
            while (size > MIN_TWO_LINE_SP && !fits(s, 2)) {
                size -= 0.5f
                s = base.copy(fontSize = size.sp, lineHeight = half)
            }
            s to 2
        }
        Text(
            text, style = style, maxLines = lines, softWrap = lines > 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.CenterStart),
        )
    }
}

private const val MIN_ONE_LINE_SP = 11f
private const val MIN_TWO_LINE_SP = 7f

@Composable
private fun EmptyNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.fillMaxWidth().padding(32.dp),
    )
}

/** "Update available" card: one tap downloads the new APK from GitHub and starts Android's installer. */
@Composable
private fun UpdateBanner(u: UpdateChecker.Update, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var status by remember { mutableStateOf("You have v${BuildConfig.VERSION_NAME}") }

    fun start() {
        progress = 0f
        status = "Downloading…"
        scope.launch {
            try {
                UpdateInstaller.downloadAndInstall(context, u.downloadUrl) { p -> progress = p }
                status = "Installing…"
            } catch (e: Exception) {
                status = "Update failed: ${e.message}"
            }
            progress = null
        }
    }

    // Android needs a one-time "Install unknown apps" permission for GIF Fixer; continue right after.
    val allowInstalls = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (UpdateInstaller.canInstall(context)) start() else status = "Allow installs to update"
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Update available: v${u.version}",
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(onClickLabel = "Open release page") {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u.pageUrl)))
                            } catch (_: ActivityNotFoundException) {
                                status = "No browser found"
                            }
                        }.padding(vertical = 4.dp),
                    )
                    Text(status, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (progress == null) {
                    TextButton(onClick = onDismiss) { Text("Later") }
                    Button(onClick = {
                        if (UpdateInstaller.canInstall(context)) start()
                        else allowInstalls.launch(
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        )
                    }) { Text("Update") }
                }
            }
            progress?.let { p ->
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { p },
                    modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                    drawStopIndicator = {}, // no dot at the end of the bar
                )
            }
        }
    }
}
