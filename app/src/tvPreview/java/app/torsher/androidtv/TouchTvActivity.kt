package app.torsher.androidtv

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewCompat
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val HOME_RENDERED =
    "['', '#', '#/'].includes(location.hash.split('?')[0]) && !!document.querySelector('main.home .rail')"

class TouchTvActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) =
        super.attachBaseContext(TouchLanguage.wrap(newBase))

    private val store by lazy { ServerStore(this) }

    // Декодеры и выход звука за время работы не меняются: профиль собираем раз
    private val profile by lazy { deviceProfile(this) }
    private val screen = mutableStateOf<ShellScreen>(ShellScreen.Address(""))

    private lateinit var root: FrameLayout
    private lateinit var shell: ComposeView
    private lateinit var player: NativePlayer
    private lateinit var lighting: HyperHdrSync
    private var showcase: Showcase? = null
    private var catalog by mutableStateOf<NativeCatalog?>(null)
    private var layer by mutableStateOf(TvLayer.SHOWCASE)
    private var landing: TvLayer? = TvLayer.HOME
    private var beforeMenu = TvLayer.SHOWCASE
    private var playing = false
    private var revision = 0L

    // Ответ прежней проверки, которую отменили «Сменить адрес», игнорируется
    private var attempt = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        ArtworkCache.install(applicationContext)
        shell = ComposeView(this).apply { setContent { TvContent() } }
        // Видео рисуется под витриной: поверхность — нижний слой окна
        val surface = VideoSurface(this).apply { visibility = View.GONE }
        lighting = HyperHdrSync(surface, lifecycleScope)
        player = NativePlayer(
            this,
            surface,
            send = { showcase?.send(it) },
            onPlaybackChanged = lighting::playback,
            onActiveChanged = { active ->
                playing = active
                if (active) showLayer(TvLayer.SHOWCASE) else catalog?.invalidateRows()
                surface.visibility = if (active) View.VISIBLE else View.GONE
                // Поля вокруг кадра — чёрные, как фон плеера витрины
                root.setBackgroundColor(if (active) Color.BLACK else Color.TRANSPARENT)
                showcase?.setTransparent(active)
            },
        )
        root = FrameLayout(this).apply {
            addView(surface)
            addView(shell, MATCH_PARENT, MATCH_PARENT)
        }
        setContentView(root)
        onBackPressedDispatcher.addCallback(this, back)

        val webView = WebViewCompat.getCurrentWebViewPackage(this)?.versionName
        if (isWebViewOutdated(webView)) screen.value = ShellScreen.Outdated(webView.orEmpty())
        else start()
    }

    @Composable
    private fun TvContent() {
        val api = catalog
        if (api == null) {
            val current = screen.value
            ShellApp(current, ::connect, { showAddress() }, ::start)
            if (current is ShellScreen.Address) {
                val focus = LocalFocusManager.current
                LaunchedEffect(current.input) { focus.moveFocus(FocusDirection.Next) }
            }
            return
        }
        key(api) {
            val state = rememberSaveableStateHolder()
            val mix = remember { HomeMix(api) }
            when (layer) {
                TvLayer.SHOWCASE -> Unit
                TvLayer.HUB -> TvHub(
                    onHome = { showLayer(TvLayer.HOME) },
                    onShowcase = ::useServer,
                    onPick = {
                        if (layer == TvLayer.HUB && catalog === api) showLayer(TvLayer.PICKER)
                    },
                    onExit = ::finish,
                    onAccounts = if (supportsAccounts()) ::switchAccount else null,
                    onTrailers = { showTrailerSettings() },
                    onPrivacy = { showPrivacyNotice() },
                    onLanguage = { showLanguagePicker() },
                    onLighting = { showHyperHdrSettings() },
                )
                TvLayer.HOME, TvLayer.PICKER -> Column(Modifier.fillMaxSize().background(Palette.bg)) {
                    TvTopTabs(layer) { target ->
                        when {
                            target == TvLayer.SHOWCASE -> useServer()
                            target == TvLayer.HOME && layer == TvLayer.HOME -> mix.shuffle("all")
                            target != layer -> showLayer(target)
                        }
                    }
                    state.SaveableStateProvider(layer.name) {
                        if (layer == TvLayer.HOME) {
                            TvHomeRows(api, mix, open = ::openTitle, fallback = ::useServer)
                        } else {
                            TvPicker(api, open = ::openTitle, close = ::useServer)
                        }
                    }
                }
            }
        }
    }

    override fun onPause() {
        lighting.foreground(false)
        super.onPause()
        player.pauseForBackground()
        showcase?.pause()
        // WebView пишет cookie на диск лениво: без этого сессия устройства
        // теряется, если систему выгрузит приложение из фона
        showcase?.cookies?.let(::flushSessionCookies)
    }

    override fun onResume() {
        super.onResume()
        lighting.foreground(true)
        showcase?.resume()
        player.resumeToForeground()
    }

    override fun onDestroy() {
        closeShowcase()
        super.onDestroy()
    }

    /** Сохранённый адрес проверяем и открываем сразу */
    private fun start() {
        val saved = store.load()
        if (saved != null) selectAccount(saved, startup = true) { connect(saved) } else showAddress()
    }

    private fun switchAccount() {
        val saved = store.load() ?: return
        selectAccount(saved, startup = false) {
            closeShowcase()
            connect(saved)
        }
    }

    private fun showAddress(input: String? = null, error: String? = null) {
        attempt++
        closeShowcase()
        screen.value = ShellScreen.Address(input ?: store.load()?.let(::displayAddress).orEmpty(), error, store.servers())
    }

    private fun connect(base: String) {
        val current = ++attempt
        screen.value = ShellScreen.Connecting(base)

        lifecycleScope.launch {
            val result = checkServer(base, reconnect = base == store.load())
            if (current != attempt) return@launch

            if (result == CheckResult.Ok) {
                store.save(base)
                openShowcase(base)
            } else {
                showAddress(displayAddress(base), errorText(result, base))
            }
        }
    }

    private fun errorText(result: CheckResult, base: String): String {
        val id = when (result) {
            CheckResult.Timeout -> R.string.shell_errors_timeout
            CheckResult.NotTorsher -> R.string.shell_errors_not_torsher
            else -> R.string.shell_errors_unreachable
        }
        return getString(id, displayAddress(base))
    }

    private fun catalogFor(base: String, opened: Showcase) = NativeCatalog(
        base, languageOverride = TouchLanguage.selected(this).metadata, cookieFor = opened.cookies::getCookie
    )

    private fun openShowcase(base: String) {
        landing = TvLayer.HOME
        val opened = Showcase(this, base, BuildConfig.VERSION_NAME, profile, ShowcaseEvents(base), tv = true)
        catalog = catalogFor(base, opened)
        showcase = opened
        root.addView(opened.view, MATCH_PARENT, MATCH_PARENT)
        shell.visibility = View.GONE
        opened.load()
    }

    private fun closeShowcase() {
        val opened = showcase ?: return
        revision++
        layer = TvLayer.SHOWCASE
        catalog?.clear()
        catalog = null
        showcase = null
        player.release()
        keepScreenOn(false)
        root.removeView(opened.view)
        opened.destroy()
        shell.visibility = View.VISIBLE
    }

    private fun showLayer(next: TvLayer) {
        val opened = showcase ?: return
        if (next != TvLayer.SHOWCASE && (playing || !opened.connected || opened.inPanel)) return
        revision++
        if (next == TvLayer.HUB && layer != next) beforeMenu = layer
        layer = next
        val web = next == TvLayer.SHOWCASE
        shell.visibility = if (web) View.GONE else View.VISIBLE
        opened.view.visibility = if (web) View.VISIBLE else View.INVISIBLE
        if (web) opened.view.requestFocus()
    }

    private fun useServer() {
        landing = null
        showLayer(TvLayer.SHOWCASE)
    }

    // The bridge may announce Ready before pairing or profile selection has finished.
    // Keep those screens visible and leave unknown server layouts usable as-is.
    private fun offerHome() {
        val opened = showcase ?: return
        val target = landing ?: return
        val ticket = revision
        fun valid() = showcase === opened && ticket == revision && !playing && !isFinishing &&
            opened.connected && !opened.inPanel && layer == TvLayer.SHOWCASE && landing == target
        fun checkHome(attempt: Int) {
            if (!valid()) return
            opened.view.evaluateJavascript(HOME_RENDERED) { home ->
                if (!valid()) return@evaluateJavascript
                if (home == "true") {
                    landing = null
                    showLayer(target)
                } else if (attempt < 20) {
                    opened.view.postDelayed({ checkHome(attempt + 1) }, 400L)
                }
            }
        }
        val route = opened.view.url?.substringAfter('#', "")?.substringBefore('?')
        if (route == "" || route == "/") checkHome(0)
    }

    // Back is also unhandled on the pairing and profile screens. Only the server's
    // rendered Home may open the picker. Ignore a late reply after navigation.
    private fun requestHub(exitIfUnavailable: Boolean) {
        val opened = showcase ?: return
        if (playing || layer != TvLayer.SHOWCASE) return
        val route = opened.view.url?.substringAfter('#', "")?.substringBefore('?')
        if (!exitIfUnavailable && supportsAccounts() &&
            (route == "/connect" || route == "/profiles" || route?.startsWith("/guest/") == true)) {
            switchAccount()
            return
        }
        if (!opened.connected || opened.inPanel) {
            if (exitIfUnavailable) finish()
            return
        }
        val ticket = ++revision
        opened.view.evaluateJavascript(HOME_RENDERED) { home ->
            if (showcase !== opened || ticket != revision || playing || isFinishing) return@evaluateJavascript
            if (home == "true") showLayer(TvLayer.HUB)
            else if (exitIfUnavailable) finish()
        }
    }

    private fun openTitle(id: String) {
        val opened = showcase ?: return
        if ((layer != TvLayer.PICKER && layer != TvLayer.HOME) ||
            playing || !opened.connected || opened.inPanel || id.isBlank()) return
        landing = layer
        val route = JSONObject.quote("/title/" + Uri.encode(id, ":"))
        showLayer(TvLayer.SHOWCASE)
        opened.view.evaluateJavascript("location.hash = $route", null)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_MENU || playing || showcase == null) {
            return super.onKeyDown(keyCode, event)
        }
        if (event.repeatCount == 0) {
            when (layer) {
                TvLayer.SHOWCASE -> if (showcase?.openTrailer() != true) requestHub(exitIfUnavailable = false)
                TvLayer.HUB -> showLayer(beforeMenu)
                TvLayer.HOME, TvLayer.PICKER -> showLayer(TvLayer.HUB)
            }
        }
        return true
    }

    private fun keepScreenOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private inner class ShowcaseEvents(private val base: String) : Showcase.Events {
        override fun onMessage(message: ShowcaseMessage) {
            when (message) {
                ShowcaseMessage.Ready -> offerHome()
                ShowcaseMessage.NetworkOnline -> Unit
                ShowcaseMessage.BackUnhandled -> requestHub(exitIfUnavailable = true)
                ShowcaseMessage.PlayerMenu -> Unit
                ShowcaseMessage.ChangeServer -> showAddress()
                is ShowcaseMessage.KeepScreenOn -> keepScreenOn(message.on)
                is ShowcaseMessage.Player -> player.handle(message.command)
            }
        }

        override fun onTouchReady(source: Showcase) = Unit

        override fun onRoute(route: String) {
            revision++
            val path = route.substringBefore('?')
            if (path == "/" || path.isEmpty()) {
                offerHome()
                return
            }
            if (layer != TvLayer.SHOWCASE) showLayer(TvLayer.SHOWCASE)
            if (path == "/profiles" || path == "/connect" || path.startsWith("/guest/")) {
                resetCatalog()
            }
        }

        private fun resetCatalog() {
            landing = TvLayer.HOME
            catalog?.clear()
            val opened = showcase ?: return
            catalog = catalogFor(base, opened)
        }

        override fun onPageStarted() {
            showLayer(TvLayer.SHOWCASE)
            resetCatalog()
            player.release()
        }

        // Система убила рендер WebView (обычно нехватка памяти на слабой
        // приставке): витрина открывается заново с проверкой сервера
        override fun onRenderProcessGone() {
            closeShowcase()
            connect(base)
        }

        override fun onLoadFailed() {
            showAddress(displayAddress(base), errorText(CheckResult.Unreachable, base))
        }
    }

    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            val opened = showcase
            when {
                layer == TvLayer.PICKER -> showLayer(TvLayer.HOME)
                layer == TvLayer.HOME -> showLayer(TvLayer.HUB)
                layer == TvLayer.HUB -> showLayer(beforeMenu)
                opened != null -> if (!opened.back()) finish()
                // Back на экране подключения возвращает к адресу, как на webOS
                screen.value is ShellScreen.Connecting -> showAddress()
                else -> finish()
            }
        }
    }
}

@Composable
internal fun TvHub(onHome: () -> Unit, onShowcase: () -> Unit, onPick: () -> Unit, onExit: () -> Unit,
                   onTrailers: () -> Unit, onPrivacy: () -> Unit, onAccounts: (() -> Unit)?,
                   onLanguage: () -> Unit, onLighting: () -> Unit) {
    val first = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().background(Palette.bg), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(320.dp).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Label("Torsher Touch TV", 28, Modifier.padding(bottom = 12.dp), color = Palette.accent, bold = true)
            TvAction(stringResource(R.string.touch_home), Modifier.fillMaxWidth().focusRequester(first), onHome)
            TvAction(stringResource(R.string.pick_heading), Modifier.fillMaxWidth(), onPick)
            TvAction(stringResource(R.string.tv_showcase), Modifier.fillMaxWidth(), onShowcase)
            if (onAccounts != null) TvAction(stringResource(R.string.account_switch),
                Modifier.fillMaxWidth(), onAccounts)
            TvAction(stringResource(R.string.touch_language), Modifier.fillMaxWidth(), onLanguage)
            TvAction(stringResource(R.string.tv_hyperhdr), Modifier.fillMaxWidth(), onLighting)
            TvAction(stringResource(R.string.touch_trailers), Modifier.fillMaxWidth(), onTrailers)
            TvAction(stringResource(R.string.tv_privacy), Modifier.fillMaxWidth(), onPrivacy)
            TvAction(stringResource(R.string.tv_exit), Modifier.fillMaxWidth(), onExit)
        }
    }
    LaunchedEffect(first) { first.requestFocus() }
}
