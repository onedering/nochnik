package app.torsher.androidtv

import androidx.compose.foundation.Image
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
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

val Gold = Color(0xffe8b84a)
private val touchFont = FontFamily(Font(R.font.onest))

@Composable
fun Label(text:String, size:Int=16, color:Color=Color.White, bold:Boolean=false,
          modifier:Modifier=Modifier, lines:Int=2) {
    BasicText(text, modifier, style=TextStyle(color=color, fontSize=size.sp,
        lineHeight=(size*1.28f).sp, fontFamily=touchFont,
        fontWeight=if(bold) FontWeight.Bold else FontWeight.Normal),
        maxLines=lines, overflow=TextOverflow.Ellipsis)
}

@Composable
fun Art(api:NativeCatalog, path:String, modifier:Modifier) {
    val bitmap by produceState<android.graphics.Bitmap?>(null,api,path) {
        value=null
        if(path.isBlank() || path=="null") return@produceState
        value=api.image(path)
        if(value==null) { delay(600); value=api.image(path) }
    }
    Box(modifier.background(Color(0xff141922))) {
        bitmap?.let { Image(it.asImageBitmap(),null,Modifier.matchParentSize(),contentScale=ContentScale.Crop) }
    }
}

internal class NativeScreens(activity:MainActivity, base:String,
    private val toWeb:(String)->Unit, private val highlight:(String)->Unit) {
    val api=NativeCatalog(base)
    var mode by mutableStateOf("all")
        private set
    private var stack by mutableStateOf(emptyList<String>())
    private var generation by mutableIntStateOf(0)
    val route get() = when(mode) {
        "all" -> "/"
        "library" -> "/library"
        "watchlist","continue" -> "/mine?section=$mode"
        else -> "/$mode"
    }
    val view = ComposeView(activity).apply {
        visibility=android.view.View.GONE
        setContent {
            key(generation) {
                val holder = rememberSaveableStateHolder()
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    holder.SaveableStateProvider(mode) {
                        if (mode=="watchlist" || mode=="continue") NativeMine(api,mode,::open) { toWeb(route) }
                        else if (mode=="discover") NativeDiscover(api,::open) { toWeb("/discover") }
                        else NativeHome(api, mode, ::select, ::open) { toWeb(route) }
                    }
                    val id = stack.lastOrNull()
                    if(id!=null) {
                        Box(Modifier.matchParentSize().background(Color.Black).clickable(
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
    fun clear() { api.clear(); generation++; stack=emptyList(); mode="all" }
    private fun open(id:String) {
        if(id.isNotBlank() && id!=stack.lastOrNull()) stack=stack.takeLast(9)+id
    }
    fun select(next:String) {
        stack=emptyList()
        mode=next
        highlight(route)
    }
    fun back():Boolean {
        if(stack.isNotEmpty()) { stack=stack.dropLast(1);return true }
        if(mode!="all") { select("all");return true }
        return false
    }
}
