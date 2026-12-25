package app.nochnik

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import app.torsher.androidtv.MobileNav
import app.torsher.androidtv.PlayerPip
import app.torsher.androidtv.TouchLanguage
import app.torsher.androidtv.TouchAction
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.*

class NightActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) =
        super.attachBaseContext(TouchLanguage.wrap(newBase))

    private val pip by lazy { PlayerPip(this, window.decorView) { 16f / 9f } }
    private var small by mutableStateOf(false)

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        pip.leaving()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        addOnPictureInPictureModeChangedListener { info ->
            small = info.isInPictureInPictureMode
            pip.modeChanged(small)
        }
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        val preferences = getSharedPreferences("appearance", MODE_PRIVATE)
        val root = File(cacheDir, "streams")
        if (firstLaunch) {
            firstLaunch = false
            // A killed process may leave an abandoned download behind.
            val abandoned = root.listFiles().orEmpty()
            cleanup.execute { abandoned.forEach { it.deleteRecursively() } }
        }
        setContent {
            var oled by remember { mutableStateOf(preferences.getBoolean("oled", false)) }
            val scope = rememberCoroutineScope()
            val controller = remember { SessionController(root, scope) }
            val library = remember { NightLibrary(applicationContext) }
            val discovery = remember {
                Discovery(AccountStore(applicationContext), scope, resources.configuration.locales[0].toLanguageTag())
            }
            LaunchedEffect(discovery) { discovery.initialize() }
            val changeTheme: (Boolean) -> Unit = { black ->
                oled = black
                preferences.edit { putBoolean("oled", black) }
            }
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) controller.open { inspect(contentResolver.readMetadata(uri)) }
            }
            DisposableEffect(controller) {
                val listener = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_STOP) controller.visible(false)
                    if (event == Lifecycle.Event.ON_START) controller.visible(true)
                }
                lifecycle.addObserver(listener)
                onDispose {
                    lifecycle.removeObserver(listener)
                    controller.finish()
                }
            }
            fun back() {
                if (controller.page !is Page.Home) controller.finish()
                else {
                    controller.dismissError()
                    discovery.back()
                }
            }
            fun navigate(destination: Destination) {
                controller.dismissError()
                discovery.show(destination)
            }
            val saved = rememberSaveableStateHolder()
            val page = controller.page
            BackHandler(page !is Page.Home || discovery.canGoBack, ::back)
            val background = if (oled) Color.Black else Ink
            if (page is Page.Playing) {
                val title = page.title
                val timer = remember(page) { WatchTimer() }
                val start = remember(page) { title?.let { library.resume(it, page.mediaId) } ?: 0L }
                NightPlayer(
                    title?.name ?: page.filename, page.source, startMs = start,
                    onProgress = { position, duration ->
                        if (title != null) library.progress(title, page.mediaId, position, duration, timer.consume())
                    },
                    onPlaying = { active ->
                        timer.playing(active)
                        pip.playbackChanged(active)
                    },
                    inPictureInPicture = small,
                    deferPause = { pip.deferPause },
                    onPictureInPicture = if (pip.supported) ({ pip.enter() }) else null,
                    onClose = controller::finish,
                )
            }
            else Column(Modifier.fillMaxSize().background(background).navigationBarsPadding()) {
                Box(Modifier.weight(1f)) {
                    if (page is Page.Home && discovery.destination != Destination.Manual) {
                        saved.SaveableStateProvider(discovery.destination.name) {
                            DiscoverScreen(discovery, page.error, oled, changeTheme,
                                navigate = ::navigate,
                                server = { startActivity(Intent(this@NightActivity, app.torsher.androidtv.MainActivity::class.java)) },
                                download = { release ->
                                    val title = discovery.selected
                                    discovery.download(release) { data ->
                                        controller.open(title, release.id) { inspect(data) }
                                    }
                                },
                                library = library,
                                pick = { picker.launch(arrayOf("*/*")) },
                                onBack = ::back,
                            )
                        }
                    } else NightHome(
                        page, oled, changeTheme,
                        pick = { picker.launch(arrayOf("*/*")) },
                        magnet = { link -> controller.open { resolve(link) } },
                        play = controller::play,
                        cancel = ::back,
                        resume = {
                            CatalogShelf(app.torsher.androidtv.R.string.catalog_continue_watching,
                                library.continuing, discovery.catalog, panelColor(oled),
                                wide = true, library = library, open = discovery::openTitle)
                        },
                    )
                }
                if (page is Page.Home) AndroidView(
                    modifier = Modifier.fillMaxWidth().imePadding(),
                    factory = { context ->
                        MobileNav(context) { action ->
                            val next = when (action) {
                                TouchAction.Home -> Destination.Catalog
                                TouchAction.Search -> Destination.Search
                                TouchAction.Player -> Destination.Manual
                                TouchAction.Discover -> Destination.Picks
                                else -> Destination.Profile
                            }
                            if (next == Destination.Catalog && discovery.destination == next) discovery.refresh()
                            else navigate(next)
                        }
                    },
                    update = { it.updateColors(discovery.tab.route, background.toArgb(), Clay.toArgb(), Muted.toArgb()) },
                )
            }
        }
    }

    private companion object { var firstLaunch = true }
}

private val cleanup = Executors.newSingleThreadExecutor()

internal sealed interface Page {
    data class Home(val error: Int? = null) : Page
    data class Busy(val label: Int) : Page
    data class Choose(val videos: List<VideoEntry>) : Page
    data class Playing(val filename: String, val source: DataSource.Factory,
                       val title: Title?, val mediaId: String) : Page
}

private class SessionController(private val root: File, private val scope: CoroutineScope) {
    var page by mutableStateOf<Page>(Page.Home())
        private set
    private var engine: NightEngine? = null
    private var task: Job? = null
    private var catalogTitle: Title? = null
    private var releaseId: Long? = null

    fun dismissError() {
        if (page is Page.Home) page = Page.Home()
    }

    fun open(title: Title? = null, release: Long? = null, load: NightEngine.() -> List<VideoEntry>) {
        if (engine != null) return
        val current = NightEngine(root)
        engine = current
        catalogTitle = title
        releaseId = release
        run(current, R.string.opening) { Page.Choose(current.load()) }
    }

    @OptIn(UnstableApi::class)
    fun play(video: VideoEntry) {
        if (page !is Page.Choose) return
        val current = engine ?: return
        val title = catalogTitle
        val mediaId = "$releaseId:${video.index}:${video.length}"
        run(current, R.string.starting) {
            val stream = current.start(video.index)
            Page.Playing(video.name, DataSource.Factory { PieceSource(stream) }, title, mediaId)
        }
    }

    private fun run(current: NightEngine, label: Int, load: () -> Page) {
        page = Page.Busy(label)
        task = scope.launch {
            try {
                val result = runInterruptible(Dispatchers.IO) { load() }
                if (engine === current) page = result
            } catch (e: CancellationException) {
                throw e
            } catch (_: LinkageError) {
                if (engine === current) fail(R.string.missing_engine)
            } catch (e: Exception) {
                if (engine === current) fail((e as? SourceProblem)?.reason ?: R.string.error)
            }
        }
    }

    private fun fail(reason: Int) {
        finish()
        page = Page.Home(reason)
    }

    fun visible(value: Boolean) {
        val current = engine ?: return
        if (!value && page is Page.Busy) finish()
        else cleanup.execute { current.setVisible(value) }
    }

    fun finish() {
        val current = engine ?: return
        engine = null
        catalogTitle = null
        releaseId = null
        current.cancel()
        task?.cancel()
        cleanup.execute { current.close() }
        page = Page.Home()
    }
}

private fun ContentResolver.readMetadata(uri: Uri): ByteArray {
    val result = ByteArrayOutputStream()
    val block = ByteArray(16384)
    (openInputStream(uri) ?: throw SourceProblem(R.string.bad_file)).use { input ->
        while (true) {
            val n = input.read(block)
            if (n < 0) break
            if (result.size() + n > MAX_METADATA) throw SourceProblem(R.string.bad_file)
            result.write(block, 0, n)
        }
    }
    return result.toByteArray()
}
