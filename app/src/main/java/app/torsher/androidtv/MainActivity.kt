package app.torsher.androidtv

import android.graphics.Color
import android.widget.LinearLayout
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewCompat
import kotlinx.coroutines.launch

/**
 * Одна Activity: экраны оболочки на Compose, затем витрина сервера в WebView
 * поверх них. Поведение экрана адреса — как у обёртки webOS.
 */
class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) =
        super.attachBaseContext(TouchLanguage.wrap(newBase))

    private val nav by lazy { MobileNav(this, ::selectAction) }
    private lateinit var content: LinearLayout
    private var stage: CatalogStage? = null
    private val menu by lazy { PlayerMenuView(this, ::selectAction) }

    private var native: NativeScreens? = null
    private var showingNative = false
    private var autoNative = true
    private var returnToNative = false
    private var webHomeRequested = false
    private var webTitleRoot: String? = null
    private var underProfile = false
    private var guestMode = false
    private var transition = 0L

    private fun finishTransition() {
        transition++
        stage?.cancelTransition()
    }

    // A hidden WebView can still hold a frame from the last title. Don't reveal it during navigation.
    private fun openTitle(opened: Showcase, target: String) {
        val view = opened.view
        val ticket = ++transition
        stage?.prepareTitle()
        fun reveal() {
            if (ticket != transition || showcase !== opened) return
            transition++
            opened.deferImages(false)
            stage?.showTitle()
        }
        val check = "location.hash.slice(1).split('?')[0].replace(/%3A/gi,':') === $target && " +
            "!!document.querySelector('main.title')"
        fun waitForPage(frame: Int) {
            if (ticket != transition || showcase !== opened) return
            view.evaluateJavascript(check) { ok ->
                if (ticket != transition || showcase !== opened) return@evaluateJavascript
                if (ok == "true") {
                    opened.deferImages(false)
                    view.postVisualStateCallback(ticket, object : android.webkit.WebView.VisualStateCallback() {
                        override fun onComplete(requestId: Long) = reveal()
                    })
                    // Some WebViews delay visual callbacks after becoming visible.
                    // Only fall back if the requested page is still the active one.
                    view.postDelayed({
                        if (ticket == transition && showcase === opened) {
                            view.evaluateJavascript(check) { current ->
                                if (current == "true") view.postOnAnimation { reveal() }
                            }
                        }
                    }, 800)
                } else if (frame < 3) {
                    // Vue usually mounts on the next frame. Avoid a fixed 100 ms delay on warm opens.
                    view.postOnAnimation { waitForPage(frame + 1) }
                } else view.postDelayed({ waitForPage(frame) }, 100)
            }
        }
        view.evaluateJavascript("window.touchNavigate($target)") { waitForPage(0) }
        view.postDelayed({
            if (ticket == transition && showcase === opened) {
                android.util.Log.w("TouchNavigation", "Title transition timed out")
                displayNative()
                android.widget.Toast.makeText(this, R.string.title_retry, android.widget.Toast.LENGTH_SHORT).show()
            }
        }, 8_000)
    }

    private fun displayNative(next: String? = null, fromProfile: Boolean = false) {
        val pages = native ?: return
        val opened = showcase ?: return
        if (playing) return
        if (stage?.waiting == true) {
            opened.view.evaluateJavascript("window.touchCancel && window.touchCancel()", null)
        }
        finishTransition()
        autoNative = false
        showingNative = true
        returnToNative = false
        webHomeRequested = false
        webTitleRoot = null
        pages.activate(next, fromProfile)
        pages.view.visibility = View.VISIBLE
        opened.deferImages(true)
        opened.view.visibility = View.GONE
        nav.update(pages.route)
    }

    private fun hideNative() {
        showingNative = false
        native?.view?.visibility = View.GONE
        showcase?.view?.visibility = View.VISIBLE
    }

    private fun serverScreen(path: String) {
        val opened = showcase ?: return
        autoNative = false
        returnToNative = true
        webHomeRequested = path == "/"
        webTitleRoot = path.takeIf { it.startsWith("/title/") && !it.substringAfter("/title/").contains('/') && '?' !in it }
        if (webTitleRoot == null) {
            hideNative()
            opened.deferImages(false)
        } else showingNative = false
        if (path == "/discover") {
            picking = true
            opened.view.evaluateJavascript("window.touchPick(true)", null)
        } else {
            if (path.startsWith("/mine?")) mineRoute=path
            val target = org.json.JSONObject.quote(path)
            if (webTitleRoot != null) openTitle(opened, target)
            else opened.view.evaluateJavascript("window.touchNavigate($target)", null)
        }
    }

    private fun tryStartNative(source: Showcase, tries: Int = 24) {
        if (source !== showcase || !ready || !autoNative || playing || profilePage != null ||
            admin != null || about != null || picking) return
        source.view.evaluateJavascript(
            "window.touchNavigate && document.querySelector('main.home .rail') ? " +
                "(document.querySelector('main.home .rail__avatar') ? 1 : 2) : 0"
        ) { ok ->
            if (source !== showcase || !autoNative || playing || !ready || profilePage != null ||
                admin != null || about != null || picking) return@evaluateJavascript
            if (ok == "1" || ok == "2") {
                guestMode = ok == "2"
                if (guestMode) native?.api?.useGuestRoute()
                displayNative("all")
            }
            else if (tries > 0) source.view.postDelayed({ tryStartNative(source,tries-1) },250)
            else source.deferImages(false)
        }
    }

    private var playing = false
    private lateinit var pip: PlayerPip
    private var adjustments: PlayerAdjustments? = null
    private var picking = false

    private fun smallWindow() {
        if (playing && !pip.enter()) {
            android.widget.Toast.makeText(this, R.string.pip_denied, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private var profilePage: ProfilePage? = null
    private var lastRoute = "/"
    private var ready = false
    private var queued: TouchAction? = null
    private var admin: AdminPage? = null
    private var about: AboutPage? = null

    private fun hideAbout() {
        val page = about ?: return
        about = null
        stage?.view?.removeView(page)
        page.dispose()
        showcase?.view?.visibility = View.VISIBLE
        nav.update(lastRoute)
    }

    private fun showAbout(opened: Showcase) {
        val page = AboutPage(this) {
            if (showcase === opened && about != null) selectAction(TouchAction.Profile)
        }
        about = page
        opened.view.visibility = View.GONE
        stage?.view?.addView(page)
        nav.update("/profile")
    }

    private fun addServer() {
        showAddServerDialog(::errorText) { base ->
            closeShowcase()
            store.save(base)
            openShowcase(base)
        }
    }

    private fun systemBars(video: Boolean) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.isAppearanceLightStatusBars = !video && TouchTheme.isLight
        bars.isAppearanceLightNavigationBars = !video && TouchTheme.isLight
        if (video) immersive() else {
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            bars.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun hideAdmin() {
        val page = admin ?: return
        admin = null
        stage?.view?.removeView(page)
        page.dispose()
        val profile = profilePage
        if (profile != null) {
            profile.visibility = View.VISIBLE
            nav.update("/profile")
        } else {
            showcase?.view?.visibility = View.VISIBLE
            nav.update(lastRoute)
        }
    }

    private fun showAdmin(opened: Showcase, stock: Boolean = false) {
        val page = AdminPage(this, stock) {
            if (showcase === opened && admin != null) {
                if (profilePage != null) hideAdmin() else selectAction(TouchAction.Profile)
            }
        }
        admin = page
        profilePage?.visibility = View.GONE
        opened.view.visibility = View.GONE
        stage?.view?.addView(page)
        nav.update("/profile")
    }
    private var mineRoute = "/mine" 

    private fun hideProfile() {
        val page = profilePage ?: return
        profilePage = null
        stage?.view?.removeView(page)
        showcase?.view?.visibility = View.VISIBLE
        nav.update(lastRoute)
    }

    private fun showProfile(opened: Showcase) {
        opened.view.evaluateJavascript("window.touchCancel && window.touchCancel(); window.touchDismiss && window.touchDismiss()", null)
        val page = ProfilePage(this, ::selectAction) { base ->
            closeShowcase()
            connect(base)
        }
        page.guestMode = guestMode
        page.onThemeChanged = {
            if (page === profilePage) {
                applyTheme()
                nav.update("/profile")
            }
        }
        profilePage = page
        opened.view.visibility = View.GONE
        stage?.view?.addView(page)
        nav.update("/profile")
        if (guestMode) return
        val catalog = native?.api
        if (catalog != null) page.loadStats(catalog) else page.loadStats(opened.view)
        opened.view.evaluateJavascript("window.touchViewer ? window.touchViewer() : null") {
            if (page === profilePage) page.bind(it ?: "null")
        }
    }

    private fun closePicker() {
        picking = false
        showcase?.view?.let { web ->
            web.evaluateJavascript("window.touchPick && window.touchPick(false)", null)
            nav.update(lastRoute)
        }
    }

    private fun selectAction(action: TouchAction) {
        if (action == TouchAction.Language) return showLanguagePicker()
        if (action == TouchAction.Accounts) {
            val base = store.load() ?: return
            selectAccount(base, startup = false) {
                closeShowcase()
                shell.visibility = View.VISIBLE
                connect(base)
            }
            return
        }
        if (action == TouchAction.Trailers) return showTrailerSettings()
        if (action == TouchAction.ImportRatings) {
            val page = profilePage ?: return
            val screens = native ?: return
            if (!guestMode && !page.guestMode) showKinopoiskImport(screens.api) {
                if (screens === native) {
                    screens.refreshOnReturn()
                    if (page === profilePage) page.refreshStats(screens.api)
                }
            }
            return
        }
        val opened = showcase ?: return
        finishTransition()
        // The owner's login can land on the panel dashboard if the browser was already signed in.
        if (opened.inPanel && action.key == null && action != TouchAction.Server) {
            queued = action.takeUnless { it == TouchAction.Home }
            autoNative = true
            ready = false
            opened.load()
            return
        }
        if (!ready && action.key == null && action != TouchAction.Server &&
            action != TouchAction.Profile && action != TouchAction.Stock && action != TouchAction.Panel) {
            queued = action
            return
        }
        queued = null
        if (action == TouchAction.Server) return addServer()
        val fromNative = showingNative
        val fromProfile = profilePage != null && underProfile
        if (about != null) hideAbout()
        if (admin != null) hideAdmin()
        if (profilePage != null && action != TouchAction.Stock) hideProfile()
        if (picking) closePicker()
        if (action.path != null || action == TouchAction.Profile || action == TouchAction.Discover) {
            androidx.core.view.WindowCompat.getInsetsController(window, opened.view)
                .hide(androidx.core.view.WindowInsetsCompat.Type.ime())
            opened.view.evaluateJavascript("document.activeElement && document.activeElement.blur()", null)
        }
        if (action.key == null && action != TouchAction.Pip && !playing) {
            val mode = when (action) {
                TouchAction.Home -> "all"
                TouchAction.Discover -> "discover"
                TouchAction.Search -> "search"
                TouchAction.Library -> "library"
                TouchAction.Movies -> "movies"
                TouchAction.Series -> "series"
                TouchAction.Catalog -> "catalog"
                TouchAction.Mine -> "watchlist"
                TouchAction.Watched -> "watched"
                TouchAction.Player -> "continue"
                else -> null
            }
            if (mode != null && !autoNative) {
                if (action == TouchAction.Home) native?.homeMix?.shuffle("all")
                displayNative(mode, fromProfile)
                underProfile = false
                return
            }
            if (fromNative) {
                underProfile = true
                hideNative()
            }
            if (action == TouchAction.Profiles) {
                native?.clear()
                webTitleRoot = null
                autoNative = true
                underProfile = false
            }
        }
        when (action) {
            TouchAction.Discover -> {
                picking = true
                opened.deferImages(false)
                nav.update("/discover")
                opened.view.evaluateJavascript("window.touchPick(true)", null)
            }
            TouchAction.Profile -> showProfile(opened)
            TouchAction.Panel -> showAdmin(opened)
            TouchAction.Stock -> showAdmin(opened, stock = true)
            TouchAction.About -> showAbout(opened)
            TouchAction.Pip -> smallWindow()
            else -> {
                action.path?.let { path ->
                    opened.deferImages(false)
                    if (path.startsWith("/mine?")) mineRoute = path
                    nav.update(path)
                    val target = org.json.JSONObject.quote(path)
                    opened.view.evaluateJavascript(
                        "window.touchNavigate ? window.touchNavigate($target) : (location.hash = $target)", null
                    )
                }
                action.key?.let { opened.sendKey(it) }
            }
        }
    }

    private val store by lazy { ServerStore(this) }

    // Декодеры и выход звука за время работы не меняются: профиль собираем раз
    private val profile by lazy { deviceProfile(this) }
    private val screen = mutableStateOf<ShellScreen>(ShellScreen.Address(""))

    private lateinit var root: FrameLayout
    private lateinit var controlsLayer: FrameLayout
    private lateinit var shell: ComposeView
    internal lateinit var player: NativePlayer
        private set
    private var showcase: Showcase? = null

    // Ответ прежней проверки, которую отменили «Сменить адрес», игнорируется
    private var attempt = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ArtworkCache.install(applicationContext)
        TouchTheme.restore(this)

        addOnPictureInPictureModeChangedListener { info ->
            val small = info.isInPictureInPictureMode
            player.pictureInPicture(small)
            pip.modeChanged(small)
            if (small) adjustments?.reset()
            menu.dismiss()
            showcase?.view?.evaluateJavascript(
                "document.documentElement.classList.toggle('tt-pip', $small)", null
            )
            if (!small) systemBars(playing)
        }
        shell = ComposeView(this).apply {
            setContent {
                ShellApp(
                    screen = screen.value,
                    onConnect = ::submit,
                    onChangeAddress = { showAddress() },
                    onContinueOutdated = ::start,
                )
            }
        }
        // Видео рисуется под витриной: поверхность — нижний слой окна
        val surface = VideoSurface(this).apply { visibility = View.GONE }
        pip = PlayerPip(this, surface) { player.sourceAspectRatio() }
        player = NativePlayer(
            this,
            surface,
            send = { showcase?.send(it) },
            onPlaybackChanged = pip::playbackChanged,
            onActiveChanged = { active ->
                if (active) {
                    finishTransition()
                    if (showingNative) hideNative()
                    hideAbout()
                    hideAdmin()
                    hideProfile()
                    if (picking) closePicker()
                }
                systemBars(active)
                playing = active
                adjustments?.reset()
                adjustments = if (active && PlayerPreferences.gesturesEnabled(this)) {
                    PlayerAdjustments(this, root)
                } else null
                if (!active) {
                    menu.dismiss()
                    native?.refreshOnReturn()
                }
                nav.visibility = if (active) View.GONE else View.VISIBLE
                surface.visibility = if (active) View.VISIBLE else View.GONE
                // Поля вокруг кадра — чёрные, как фон плеера витрины
                root.setBackgroundColor(if (active) Color.BLACK else Color.TRANSPARENT)
                showcase?.setTransparent(active)
            },
        )
        controlsLayer = FrameLayout(this).apply {
            fitDevice()
            addView(shell, MATCH_PARENT, MATCH_PARENT)
        }
        // The picture can extend behind the camera cutout. Keep touch targets inside safe insets.
        root = FrameLayout(this).apply {
            addView(surface)
            addView(controlsLayer, MATCH_PARENT, MATCH_PARENT)
        }
        setContentView(root)
        applyTheme()
        onBackPressedDispatcher.addCallback(this, back)

        val webView = WebViewCompat.getCurrentWebViewPackage(this)?.versionName
        if (isWebViewOutdated(webView)) screen.value = ShellScreen.Outdated(webView.orEmpty())
        else start()
    }

    private fun applyTheme() {
        window.setBackgroundDrawable(Palette.bg.toArgb().toDrawable())
        root.setBackgroundColor(if (playing) Color.BLACK else Palette.bg.toArgb())
        systemBars(playing)
        showcase?.applyTheme(playing)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val controls = adjustments
        val page = showcase
        if (controls != null && page != null && !menu.isOpen && !isInPictureInPictureMode) {
            val consumed = controls.handle(
                event,
                hitTest = { result -> controls.checkVideoPoint(page.view, event.x, event.y, result) },
                cancelTouch = { super.dispatchTouchEvent(it) },
            )
            if (consumed) return true
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        pip.leaving()
    }

    private var backgroundPaused = false
    private var foreground = false

    private fun pausePlayback() {
        if (backgroundPaused) return
        backgroundPaused = true
        player.pauseForBackground()
        showcase?.pause()
    }

    override fun onPause() {
        foreground = false
        super.onPause()
        // Android can report onPause before the PiP mode callback. If entry
        // is denied or the window is dismissed, onStop still pauses playback.
        if (!pip.deferPause) pausePlayback()
        // WebView пишет cookie на диск лениво: без этого сессия устройства
        // теряется, если систему выгрузит приложение из фона
        showcase?.cookies?.let(::flushSessionCookies)
    }

    override fun onStop() {
        if (playing) pausePlayback()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        backgroundPaused = false
        systemBars(playing)
        showcase?.resume()
        refreshNativeHome()
        player.resumeToForeground()
    }

    private fun refreshNativeHome() {
        if (foreground && showingNative && !playing) native?.refreshHomeOnResume()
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

    private fun submit(input: String) {
        val base = normalizeAddress(input)
        if (base == null) {
            showAddress(input, getString(R.string.shell_errors_invalid))
            return
        }
        connect(base)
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

    private fun openShowcase(base: String) {
        val opened = Showcase(this, base, BuildConfig.VERSION_NAME, profile, ShowcaseEvents(base))
        showcase = opened
        autoNative = true
        showingNative = false
        underProfile = false
        returnToNative = false
        webHomeRequested = false
        val api = NativeCatalog(
            base, languageOverride = TouchLanguage.selected(this).metadata,
            cookieFor = opened.cookies::getCookie, renewHomeSession = opened::renewHomeSession,
            onHomeSessionExpired = {
                if (foreground && showcase === opened && showingNative && !playing) opened.recheckExpiredSession()
            },
        )
        val pages = NativeScreens(this, api, ::serverScreen, nav::update, titleReady = { ready }) {
            selectAction(TouchAction.Profile)
        }
        native = pages
        nav.visibility = View.VISIBLE
        menu.dismiss()
        val layers = CatalogStage(pages.view, opened.view)
        stage = layers
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(layers.view, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(nav, MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        controlsLayer.addView(content, MATCH_PARENT, MATCH_PARENT)
        controlsLayer.addView(menu, MATCH_PARENT, MATCH_PARENT)
        shell.visibility = View.GONE
        opened.load()
    }

    private fun closeShowcase() {
        val opened = showcase ?: return
        player.release()
        picking = false
        profilePage = null
        hideAbout()
        hideAdmin()
        ready = false
        queued = null
        lastRoute = "/"
        mineRoute = "/mine"
        showcase = null
        keepScreenOn(false)
        controlsLayer.removeView(menu)
        native?.view?.disposeComposition()
        native?.api?.clear()
        native = null
        guestMode = false
        finishTransition()
        stage?.view?.removeAllViews()
        stage = null
        content.removeAllViews()
        controlsLayer.removeView(content)
        opened.destroy()
        shell.visibility = View.VISIBLE
    }

    private fun keepScreenOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private inner class ShowcaseEvents(private val base: String) : Showcase.Events {
        override fun onMessage(message: ShowcaseMessage) {
            when (message) {
                ShowcaseMessage.Ready -> Unit
                ShowcaseMessage.NetworkOnline -> refreshNativeHome()
                ShowcaseMessage.PlayerMenu -> if (playing && !isInPictureInPictureMode) {
                    menu.show(player::playbackStats, player.scale, player::changeScale)
                }
                ShowcaseMessage.BackUnhandled -> if (returnToNative && !playing) displayNative() else finish()
                ShowcaseMessage.ChangeServer -> showAddress()
                is ShowcaseMessage.KeepScreenOn -> keepScreenOn(message.on)
                is ShowcaseMessage.Player -> player.handle(message.command)
            }
        }

        override fun onRoute(route: String) {
            // The first push can publish a replacement for the old history entry.
            // An update for home is not a request to cancel a pending title.
            if (stage?.ignoreHistoryUpdate(route) == true) return
            lastRoute = if (route == "/mine") mineRoute else route
            if (picking && route.startsWith("/title/")) closePicker()
            val path = route.substringBefore('?')
            if (path != "/") webHomeRequested = false
            if (path == "/connect" || path == "/profiles" || path == "/guest/login") {
                finishTransition()
                showcase?.deferImages(false)
                guestMode = false
                if (picking) closePicker()
                if (showingNative) hideNative()
                hideProfile()
                underProfile = false
                native?.clear()
                webTitleRoot = null
                autoNative = true
                returnToNative = false
            }
            if (!picking && profilePage == null && admin == null && about == null) {
                if (path == "/" && !playing && !webHomeRequested) {
                    if (returnToNative) displayNative()
                    else if (autoNative) showcase?.let { tryStartNative(it) }
                    else if (!showingNative) displayNative("all")
                }
                if (!showingNative) nav.update(if (returnToNative && webTitleRoot != null) native?.route ?: lastRoute else lastRoute)
            }
        }
        override fun onTouchReady(source: Showcase) {
            if (source !== showcase || ready) return
            ready = true
            queued?.let(::selectAction)
            tryStartNative(source)
        }

        override fun onPageStarted() {
            ready = false
            picking = false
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
                menu.isOpen -> menu.back()
                stage?.waiting == true -> displayNative()
                about != null -> selectAction(TouchAction.Profile)
                admin != null -> admin?.back()
                profilePage != null -> {
                    if (profilePage?.closeSettings() == true) return
                    hideProfile()
                    if (underProfile && !autoNative) displayNative()
                    underProfile = false
                }
                showingNative -> if (native?.back() != true) finish()
                picking -> {
                    closePicker()
                    if (returnToNative) displayNative()
                }
                opened != null && ready && !playing -> {
                    val expectedRoute = lastRoute
                    val rootTitle = webTitleRoot?.let { org.json.JSONObject.quote(it) } ?: "null"
                    opened.view.evaluateJavascript("window.touchAtRoot && window.touchAtRoot($rootTitle)") { atRoot ->
                        if (opened !== showcase || lastRoute != expectedRoute || showingNative ||
                            admin != null || about != null || profilePage != null || picking || playing
                        ) return@evaluateJavascript
                        if (atRoot == "true" && returnToNative) displayNative()
                        else if (atRoot == "true") finish()
                        else if (!opened.back()) { if (returnToNative) displayNative() else finish() }
                    }
                }
                opened != null -> if (!opened.back()) moveTaskToBack(true)
                // Back на экране подключения возвращает к адресу, как на webOS
                screen.value is ShellScreen.Connecting -> showAddress()
                else -> finish()
            }
        }
    }
}
