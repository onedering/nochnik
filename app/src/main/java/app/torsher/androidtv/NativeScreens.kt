package app.torsher.androidtv

import androidx.compose.foundation.Image
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun Label(text: String, size: Int, modifier: Modifier = Modifier, color: Color = Palette.text,
          bold: Boolean = false, lines: Int = 2) {
    BasicText(text, modifier, style=TextStyle(color=color, fontSize=size.sp,
        lineHeight=(size*1.28f).sp, fontFamily=Onest,
        fontWeight=if(bold) FontWeight.Bold else FontWeight.Normal),
        maxLines=lines, overflow=TextOverflow.Ellipsis)
}

@Composable
fun Art(api:NativeCatalog, path:String, modifier:Modifier) {
    key(api, path) {
        val small = remember(path) { previewPath(path) }
        var displayPath by remember { mutableStateOf(path.takeIf { small == null }) }
        val requested = displayPath
        val bitmap by produceState(api.cachedImage(path) ?: small?.let(api::cachedImage), requested) {
            if (path.isBlank() || path == "null") return@produceState
            if (requested == null) return@produceState
            api.imageForDisplay(path, requested)?.let {
                value = it
                return@produceState
            }
            if (value == null) {
                delay(600)
                value = api.image(path)
            }
        }
        val measured = if (small == null) modifier else modifier.onSizeChanged { size ->
            displayPath = if (size.width > 0 && size.height > 0) {
                displayArtworkPath(path, size.width, size.height)
            } else null
        }
        Crossfade(bitmap, measured.background(Palette.surface), tween(EnterMillis), label = "Artwork") { image ->
            if (image != null) Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

internal class NativeScreens(activity:android.content.Context, val api:NativeCatalog,
    private val toWeb:(String)->Unit, private val highlight:(String)->Unit,
    private val titleReady: () -> Boolean = { true },
    private val showProfile: () -> Unit = {}) {
    private data class Visit(val tab: String, val profile: Boolean)
    private val history = ArrayDeque<Visit>()
    var mode by mutableStateOf("all")
        private set
    private var stack by mutableStateOf(emptyList<String>())
    private var generation by mutableIntStateOf(0)
    private var active by mutableStateOf(false)
    private var refresh by mutableIntStateOf(0)
    private var resume by mutableIntStateOf(0)
    private var refreshPending = false
    internal val homeMix = HomeMix(api)
    val route get() = when(mode) {
        "all" -> "/"
        "library" -> "/library"
        "watchlist","watched","continue" -> "/mine?section=$mode"
        else -> "/$mode"
    }
    val view = ComposeView(activity).apply {
        visibility=android.view.View.GONE
        setContent {
            // Attaching a GONE ComposeView still creates its composition.
            if (!active) return@setContent
            key(generation) {
                val holder = rememberSaveableStateHolder()
                Box(Modifier.fillMaxSize().background(Palette.bg)) {
                    val screenKey = homeScreenKey(mode)
                    Box(Modifier.fillMaxSize().enterContent(screenKey)) {
                      holder.SaveableStateProvider(screenKey) {
                        if (mode=="watchlist" || mode=="watched" || mode=="continue") key(refresh) {
                            NativeMine(api,mode,::open) { toWeb(route) }
                        }
                        else if (mode=="discover") key(refresh) { NativeDiscover(api,::open) { toWeb("/discover") } }
                        else NativeHome(api, mode, ::select, ::open, refresh, resume, homeMix) { toWeb(route) }
                      }
                    }
                    val id = stack.lastOrNull()
                    if(id!=null) {
                        Box(Modifier.matchParentSize().enterContent(id).background(Palette.bg).clickable(
                            indication=null,interactionSource=remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                        ) { }) {
                            key(id) {
                                NativeTitle(api,id,{ back() },::open,toWeb) {
                                    toWeb("/title/"+android.net.Uri.encode(id,":"))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    fun activate(next: String?, fromProfile: Boolean = false) {
        if (next != null) navigate(next, fromProfile)
        if (refreshPending) {
            api.invalidateRows()
            refresh++
            refreshPending = false
        }
        active = true
    }

    fun refreshOnReturn() { refreshPending = true }

    fun refreshHomeOnResume() {
        if (active && stack.isEmpty() && homeScreenKey(mode) == "home") resume++
    }

    fun clear() {
        history.clear()
        active = false
        refreshPending = false
        api.clear()
        generation++
        stack = emptyList()
        mode = "all"
    }
    private fun open(id:String) {
        if (id.isBlank() || id == stack.lastOrNull()) return
        // Use the full page directly. The native fallback is only for a reloading WebView.
        if (titleReady()) {
            stack = emptyList()
            toWeb("/title/" + android.net.Uri.encode(id, ":"))
        } else {
            stack = stack.takeLast(9) + id
        }
    }
    fun select(next: String) = navigate(next, false)

    private fun navigate(next: String, fromProfile: Boolean) {
        if (active && (next != mode || fromProfile)) {
            if (history.size >= 32) history.removeFirst()
            history.addLast(Visit(mode, fromProfile))
        }
        stack=emptyList()
        mode=next
        highlight(route)
    }
    fun back():Boolean {
        if(stack.isNotEmpty()) { stack=stack.dropLast(1);return true }
        val previous = history.removeLastOrNull() ?: return false
        mode = previous.tab
        highlight(route)
        if (previous.profile) showProfile()
        return true
    }
}
