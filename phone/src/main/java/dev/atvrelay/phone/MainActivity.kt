package dev.atvrelay.phone

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val model: PhoneModel by viewModels()
    private val browser by lazy { Browser(this, model) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) model.share(intent)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Night, surface = Panel, surfaceVariant = Tile, onSurfaceVariant = Dim,
                primary = Mint, onPrimary = Color(0xff052d2c), onBackground = White, onSurface = White,
                secondary = Mint, onSecondary = Night, outline = Border, error = Rose
            )) { Sender(model, browser) }
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        model.share(intent)
    }
    override fun onStart() { super.onStart(); model.visible(true); browser.resume() }
    override fun onStop() { model.visible(false); browser.pause(); super.onStop() }
    override fun onDestroy() { browser.destroy(); super.onDestroy() }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val delta = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> 5
            KeyEvent.KEYCODE_VOLUME_DOWN -> -5
            else -> return super.dispatchKeyEvent(event)
        }
        val value = model.state.optInt("volume", -1)
        if (model.foreground && hasWindowFocus() && model.connected && model.tab == Tab.Remote &&
            model.busy && value in 0..100) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount % 3 == 0)
                model.control("volume", (value + delta).coerceIn(0, 100))
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

internal val Mint = Color(0xff84ecd6)
internal val Rose = Color(0xffffc1b7)
internal val Night = Color(0xff09151f)
internal val Panel = Color(0xff102333)
internal val Tile = Color(0xff182f40)
internal val Border = Color(0xff395565)
internal val Dim = Color(0xffb9ced8)
internal val White = Color(0xfff6faff)

@Composable
internal fun Heading(title: String, size: Int = 28) {
    Text(title, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp, fontSize = size.sp, lineHeight = (size+5).sp)
}
@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier, color: Color = Dim) {
    Text(text, modifier = modifier, color = color, fontSize = 14.sp, lineHeight = 20.sp)
}
@Composable
internal fun IconAction(label: String, image: ImageVector, enabled: Boolean = true, color: Color = Mint,
                        action: () -> Unit) {
    IconButton(action, enabled = enabled) { Icon(image, label, tint = if (enabled) color else Border) }
}
@Composable
internal fun Action(title: String, modifier: Modifier = Modifier, primary: Boolean = false,
                    enabled: Boolean = true, danger: Boolean = false, click: () -> Unit) {
    Button(onClick = click, modifier = modifier.heightIn(min = 48.dp), enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) Mint else if (danger) Color(0xff492d35) else Color(0xff244354),
            contentColor = if (primary) Color(0xff072f32) else if (danger) Rose else White),
        contentPadding = PaddingValues(horizontal = 15.dp, vertical = 9.dp)) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
    }
}
@Composable
internal fun Notice(m: PhoneModel) {
    if (m.notice.isNotEmpty()) {
        Surface(shape = RoundedCornerShape(16.dp), color = Color(0xffd2f8ef), contentColor = Night,
            modifier = Modifier.fillMaxWidth().clickable { m.notice = "" }) {
            Text(m.notice, Modifier.padding(13.dp), fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
internal fun MenuChoice(label: String, value: String, choices: Map<String,String>, change: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().heightIn(min=50.dp).clickable { open = true },
            verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f))
            Hint(choices[value] ?: value, color = Mint)
            Icon(Icons.Default.KeyboardArrowDown, null, tint=Mint)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { (k,v) ->
                DropdownMenuItem({ Text(v, color = if (k == value) Mint else White) },
                    onClick = { open = false; change(k) })
            }
        }
    }
}

@Composable
private fun TabIcon(tab: Tab, color: Color) {
    if (tab == Tab.Send) {
        Icon(Icons.AutoMirrored.Filled.Send, null, tint=color)
        return
    }
    Canvas(Modifier.size(24.dp)) {
        val stroke = 1.8.dp.toPx()
        val u = size.width / 24
        fun pt(x: Int, y: Int) = Offset(x*u,y*u)
        when (tab) {
            Tab.Browse -> {
                drawCircle(color, u*10, style=Stroke(stroke))
                drawPath(Path().apply { moveTo(17*u,7*u); lineTo(10*u,10*u); lineTo(7*u,17*u); lineTo(14*u,14*u); close() },
                    color, style = Stroke(stroke))
            }
            Tab.Remote -> {
                drawRoundRect(color, pt(6,1), Size(12*u,22*u), CornerRadius(5*u), style=Stroke(stroke))
                drawCircle(color, 3*u, pt(12,8), style=Stroke(stroke))
                drawCircle(color, u, pt(12,17))
            }
            else -> {
                for (i in 0..2) drawLine(color, pt(2, 5+i*7),pt(if(i==0)21 else 12,5+i*7),stroke,StrokeCap.Round)
                drawPath(Path().apply {moveTo(16*u,10*u);lineTo(23*u,15*u);lineTo(16*u,20*u);close()},color)
            }
        }
    }
}

@Composable
internal fun PausePlay(m: PhoneModel, prominent: Boolean = false) {
    val playing = m.state.optBoolean("playing")
    val label = if (playing) "Pause" else "Play"
    val color = if (prominent) Night else White
    Box(Modifier.size(if (prominent) 66.dp else 48.dp).clip(CircleShape)
        .background(if (prominent) Mint else Color.Transparent)
        .semantics { contentDescription = label }
        .clickable(enabled = m.connected) { m.control(if (playing) "pause" else "play") },
        contentAlignment = Alignment.Center) {
        if (playing) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(2) { Box(Modifier.width(5.dp).height(20.dp).background(color, RoundedCornerShape(3.dp))) }
        } else Icon(Icons.Default.PlayArrow, null, tint = color, modifier=Modifier.size(33.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sender(m: PhoneModel, b: Browser) {
    BackHandler(m.sheet == null && (m.tab != Tab.Browse || b.visible)) {
        if (m.tab != Tab.Browse) m.tab = Tab.Browse else b.back()
    }
    LaunchedEffect(m.pauseAfterCast) {
        if (m.pauseAfterCast.isNotEmpty()) {
            if (b.visible) b.view.evaluateJavascript("document.querySelectorAll('video,audio').forEach(v=>v.pause())", null)
            m.pauseAfterCast = ""
        }
    }
    LaunchedEffect(m.messageId) { delay(5000); m.notice = "" }
    LaunchedEffect(m.foreground, b.visible, m.tab) {
        if (b.visible && m.foreground) {
            if (m.tab == Tab.Browse) b.resume() else b.pause()
        }
        while (m.foreground && b.visible && m.tab == Tab.Browse) { b.inspect(); delay(1350) }
    }
    val gradient = Brush.linearGradient(listOf(Color(0xff0c1a28),Color(0xff113c44),Night), end = Offset(1180f,1900f))
    Surface(color=Night, modifier=Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(gradient).safeDrawingPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start=18.dp,end=4.dp,top=5.dp,bottom=5.dp),
                verticalAlignment=Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Heading("ATVRelay",21)
                Spacer(Modifier.weight(0.2f))
                Surface(color=Color(0xff0b2830), shape=CircleShape,
                    border=androidx.compose.foundation.BorderStroke(1.dp,Border),
                    modifier = Modifier.weight(1.8f,fill=false).heightIn(min=44.dp).clip(CircleShape)
                        .clickable { m.sheet = Sheet.Devices }) {
                    Row(Modifier.padding(horizontal=11.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                        Box(Modifier.size(9.dp).background(if(m.connected) Mint else Dim,CircleShape))
                        Text(m.state.optString("name").ifBlank { m.peer?.name ?: "Choose TV" },
                            Modifier.weight(1f,fill=false), color=if(m.connected) Mint else White, fontSize=14.sp,
                            overflow=TextOverflow.Ellipsis,maxLines=1)
                        Icon(Icons.Default.KeyboardArrowDown, "Choose TV", tint=Dim, modifier=Modifier.size(18.dp))
                    }
                }
                IconAction("Settings",Icons.Default.MoreVert) { m.sheet = Sheet.Settings }
            }
            if (m.peer != null && !m.connected) {
                Hint("Reconnecting · Open ATVRelay on the TV", Modifier.padding(horizontal=17.dp,vertical=3.dp))
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when(m.tab) {
                    Tab.Browse -> BrowseScreen(m,b)
                    Tab.Send -> SendScreen(m,b)
                    Tab.Remote -> RemoteScreen(m)
                    Tab.Queue -> QueueScreen(m)
                }
                if (m.sheet == null) Box(Modifier.align(Alignment.BottomCenter).padding(12.dp)) { Notice(m) }
            }
            if (m.uploading || m.retry != null) {
                Column(Modifier.background(Tile).fillMaxWidth().padding(horizontal=14.dp,vertical=5.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Hint(if(m.uploading) m.progressLabel else "Receipt missing · Retry safely",
                            Modifier.weight(1f))
                        if (m.uploading) TextButton(m::cancel) { Text("Cancel") }
                        else {
                            TextButton(m::retrySend, enabled=m.able) { Text("Retry") }
                            IconAction("Dismiss retry",Icons.Default.Close) { m.retry=null }
                        }
                    }
                    val size = m.cacheSize.takeIf { it > 0 } ?: m.file?.length ?: 0
                    if (m.uploading && size > 0) LinearProgressIndicator(
                        progress = { (m.transferred / size.toFloat()).coerceIn(0f,1f) }, modifier=Modifier.fillMaxWidth())
                }
            }
            if (m.connected && m.busy && m.tab in listOf(Tab.Send, Tab.Browse)) {
                Row(Modifier.fillMaxWidth().padding(9.dp).clip(RoundedCornerShape(16.dp))
                    .background(Color(0xff193944)).clickable { m.tab = Tab.Remote }
                    .padding(start=16.dp,end=5.dp,top=7.dp,bottom=7.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.state.optString("title"), fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Hint("${routeName(m.state.optString("route"), m.state.optBoolean("cached"))} · ${m.queue.size} in queue")
                    }
                    if (m.state.optString("player") == "site" || m.state.optString("player") == "embedded" &&
                        !m.state.optBoolean("canControl")) Text("D-pad", color=Mint)
                    else PausePlay(m)
                }
            }
            HorizontalDivider(color=Border)
            Row(Modifier.fillMaxWidth().background(Night)) {
                Tab.entries.forEach { tab ->
                    val active = tab == m.tab
                    val color = if (active) Mint else Dim
                    Column(Modifier.weight(1f).clickable { m.tab = tab }.padding(vertical=7.dp),
                        horizontalAlignment=Alignment.CenterHorizontally) {
                        Box(Modifier.width(61.dp).height(32.dp)
                            .background(if(active) Color(0xff20514c) else Color.Transparent, CircleShape),
                            contentAlignment=Alignment.Center) { TabIcon(tab,color) }
                        Text(tab.name, color=color, fontSize=13.sp,
                            fontWeight=if(active) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
        val sheet = m.sheet
        if (sheet != null) {
            fun close() { m.stopPairing(); m.sheet = null }
            val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(onDismissRequest = ::close, sheetState=state,containerColor=Panel, dragHandle=null) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start=20.dp,end=20.dp,top=14.dp,bottom=24.dp),
                    verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            Heading(when(sheet) {
                                Sheet.Devices -> "Your TVs"
                                Sheet.Settings -> "Settings"
                                Sheet.Videos -> "Videos on this page"
                                Sheet.Tracks -> "Audio & CC"
                                Sheet.Options -> "Playback options"
                                Sheet.Methods -> "Try another player"
                                Sheet.Favorite -> if(b.edit==null) "Add favorite" else "Edit favorite"
                            },22)
                        }
                        IconAction("Close", Icons.Default.Close, action=::close)
                    }
                    Notice(m)
                    when(sheet) {
                        Sheet.Devices -> Devices(m)
                        Sheet.Settings -> Settings(m,b)
                        Sheet.Videos -> VideoSheet(m,b)
                        Sheet.Tracks,Sheet.Options -> Tracks(m,sheet)
                        Sheet.Methods -> MethodPicker(m)
                        Sheet.Favorite -> FavoriteSheet(b)
                    }
                }
            }
        }
        m.diagnosticHost?.let { target ->
            PhoneDiagnostics(m, target) { m.diagnosticHost = null }
        }
        if (m.connected && RelayService.owns(m.current) && m.state.optBoolean("needsPhone") && m.state.optBoolean("supportsRelay")) {
            AlertDialog(onDismissRequest={},title={ Text("Play through this phone?") },
                text={ Text("Keep your phone connected to the TV while this video plays.") },
                confirmButton={ TextButton({ RelayService.approve(m.current); m.control("route","phone") }) { Text("Use phone") } },
                dismissButton={ TextButton({ m.control("stop") }) { Text("Stop") } })
        }
    }
}
