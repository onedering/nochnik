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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                    discovery.show(Destination.Catalog)
                }
            }
            BackHandler(controller.page !is Page.Home || discovery.destination != Destination.Catalog, ::back)
            when (val page = controller.page) {
                is Page.Playing -> NightPlayer(page.title, page.source, controller::finish)
                else -> if (page is Page.Home && discovery.destination != Destination.Manual) {
                    DiscoverScreen(discovery, page.error, oled, changeTheme,
                        navigate = { controller.dismissError(); discovery.show(it) },
                        server = { startActivity(Intent(this, app.torsher.androidtv.MainActivity::class.java)) },
                        download = { release -> discovery.download(release) { data -> controller.open { inspect(data) } } },
                    )
                } else NightHome(
                    page, oled, changeTheme,
                    pick = { picker.launch(arrayOf("*/*")) },
                    magnet = { link -> controller.open { resolve(link) } },
                    play = controller::play,
                    cancel = ::back,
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
    data class Playing(val title: String, val source: DataSource.Factory) : Page
}

private class SessionController(private val root: File, private val scope: CoroutineScope) {
    var page by mutableStateOf<Page>(Page.Home())
        private set
    private var engine: NightEngine? = null
    private var task: Job? = null

    fun dismissError() {
        if (page is Page.Home) page = Page.Home()
    }

    fun open(load: NightEngine.() -> List<VideoEntry>) {
        if (engine != null) return
        val current = NightEngine(root)
        engine = current
        run(current, R.string.opening) { Page.Choose(current.load()) }
    }

    @OptIn(UnstableApi::class)
    fun play(video: VideoEntry) {
        if (page !is Page.Choose) return
        val current = engine ?: return
        run(current, R.string.starting) {
            val stream = current.start(video.index)
            Page.Playing(video.name, DataSource.Factory { PieceSource(stream) })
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
