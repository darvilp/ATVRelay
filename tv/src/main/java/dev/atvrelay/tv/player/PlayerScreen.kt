package dev.atvrelay.tv.player

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import java.util.Locale

private val mint = Color(0xff83edda)
private val white = Color(0xfff3f8fc)
private val navy = Color(0xff0a1d2a)
private val panel = Color(0xff112636)
private val pale = Color(0xffbdd2dc)
private val tile = Color(0xff203849)

internal fun clock(ms: Long): String {
    val t = ms.coerceAtLeast(0) / 1000
    return if (t >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", t / 3600, t / 60 % 60, t % 60)
    else String.format(Locale.ROOT, "%02d:%02d", t / 60, t % 60)
}

private enum class Layer { HIDDEN, CONTROLS, TIMELINE, QUEUE, ACTIONS, CLEAR, OPTIONS, TRACKS, PROBLEM }
private data class Choice(val label: String, val hint: String = "", val key: String = label, val run: () -> Unit)

@Composable
internal fun PlayerScreen(p: Playback) {
    val focus = remember { FocusRequester() }
    val tick = p.tick // Advances the displayed clock and the sampled native player properties.
    val current = p.active
    val engine = p.engine
    if (engine is EmbeddedEngine) {
        key(engine) { EmbeddedScreen(p, engine) }
        return
    }
    val playing = p.playing
    val itemId = current?.id.orEmpty()
    val revision = p.list.revision
    val upcoming = p.list.upcoming.toList()
    val position = p.position
    var layer by remember(itemId, p.showQueue, engine == null) {
        mutableStateOf(when {
            p.showQueue -> Layer.QUEUE
            engine == null -> Layer.PROBLEM
            else -> Layer.CONTROLS
        })
    }
    var cursor by remember(layer, itemId) { mutableIntStateOf(if (layer == Layer.CONTROLS) 2 else 0) }
    var selectedId by remember(itemId) { mutableStateOf("") }
    var preview by remember(itemId) { mutableStateOf<Long?>(null) }
    var activity by remember { mutableIntStateOf(0) }
    var confirmRevision by remember { mutableLongStateOf(0) }
    val selected = upcoming.find { it.id == selectedId }

    fun local(command: String, value: Any? = null) = p.local(command, value, itemId, revision)
    fun close() {
        when (layer) {
            Layer.QUEUE -> {
                p.showQueue = false
                if (engine == null) p.background() else layer = Layer.HIDDEN
            }
            Layer.ACTIONS, Layer.CLEAR -> layer = Layer.QUEUE
            Layer.HIDDEN, Layer.PROBLEM -> p.background()
            Layer.OPTIONS, Layer.TRACKS, Layer.TIMELINE -> {
                preview = null
                layer = if (engine != null) Layer.CONTROLS else Layer.PROBLEM
            }
            Layer.CONTROLS -> layer = Layer.HIDDEN
        }
        activity++
    }
    fun shift(step: Long) {
        if (engine?.seekable == true) {
            preview = ((preview ?: position) + step).coerceIn(0, p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
        } else p.flash("Seeking unavailable")
    }
    fun commit() {
        preview?.let { local("seek", it) }
        preview = null
    }
    fun queue() {
        selectedId = ""
        layer = Layer.QUEUE
    }
    fun toggle() {
        if (engine != null) {
            local(if (playing) "pause" else "play")
            if (layer == Layer.HIDDEN) p.flash(if (playing) "Paused" else "Playing")
        }
    }
    val controls = listOf(
        Choice("Previous") { local("previous") },
        Choice("−10") { shift(-10000); commit() },
        Choice(if (playing) "Pause" else "Play") { toggle() },
        Choice("+10") { shift(10000); commit() },
        Choice("Next") { if (upcoming.isEmpty()) p.flash("Nothing queued") else local("next") },
        Choice("Stop") { local("stop") },
        Choice("Audio & CC") { layer = Layer.TRACKS },
        Choice("Options") { layer = Layer.OPTIONS },
        Choice("Queue  ${upcoming.size}") { queue() }
    )
    val choices = buildList {
        when (layer) {
            Layer.QUEUE -> {
                for (item in upcoming) {
                    val hint = when {
                        item.local -> "Saved on TV"
                        item.needsPhone -> "Needs phone"
                        else -> "Direct"
                    }
                    add(Choice(item.title, hint, item.id) { selectedId = item.id; layer = Layer.ACTIONS })
                }
                if (current != null && engine == null) {
                    add(Choice("Resume", clock(position)) { p.showQueue = false; local("play") })
                    add(Choice("Start over") { p.showQueue = false; local("restart") })
                }
                if (upcoming.isNotEmpty()) add(Choice("Clear upcoming") {
                    confirmRevision = revision
                    layer = Layer.CLEAR
                })
                p.list.undoId(android.os.SystemClock.elapsedRealtime())?.let { id ->
                    add(Choice("Undo removal") { p.local("undo", id = id, revision = revision) })
                }
                if (isEmpty()) add(Choice("Close") { close() })
            }
            Layer.ACTIONS -> {
                val index = upcoming.indexOf(selected)
                if (selected != null) {
                    fun edit(action: String) {
                        p.local(action, id = selected.id, revision = revision)
                        if (action != "start") layer = Layer.QUEUE
                    }
                    add(Choice("Play now") { edit("start") })
                    if (index > 0) {
                        add(Choice("Play next") { edit("first") })
                        add(Choice("Move up") { edit("up") })
                    }
                    if (index < upcoming.lastIndex) add(Choice("Move down") { edit("down") })
                    add(Choice("Remove from queue") { edit("remove") })
                }
            }
            Layer.CLEAR -> {
                add(Choice("Keep upcoming") { close() })
                add(Choice("Clear ${upcoming.size} queued", "Playing video and files stay intact") {
                    p.local("clear", revision = confirmRevision)
                    close()
                })
            }
            Layer.TRACKS -> {
                engine?.tracks?.filter { it.type != "quality" }?.forEach { track ->
                    val name = if (track.type == "audio") "Audio" else "Captions"
                    add(Choice(track.label, name + if (track.selected) "  ·  Selected" else "", track.id) {
                        local("track", track.id)
                    })
                }
                if (isEmpty()) add(Choice("No other tracks available", "Back to playback") { close() })
            }
            Layer.OPTIONS, Layer.PROBLEM -> {
                if (engine == null && !p.preparingCache && current?.player != "ask") add(Choice("Retry") { local("retry") })
                if (engine?.live == true) add(Choice("Go live") { local("live"); close() })
                if (current?.canEmbed == true && current.route != "embedded")
                    add(Choice("Embedded player", "Open the original page on TV") { local("method", "embedded") })
                if (current?.route != "embedded") {
                    add(Choice("ExoPlayer", if (engine == null) "Play here" else "Built-in player") { local("player", "exo") })
                    if (current?.supportsMpv == true)
                        add(Choice("mpv", "Built-in player") { local("player", "mpv") })
                }
                if (engine != null) add(Choice("Automatic", "ExoPlayer with fallback") { local("player", "auto") })
                if (current?.canLaunch == true && upcoming.isEmpty())
                    add(Choice("External player", "Control in the other app") { local("player", "external") })
                if (current?.localRelayOverride == true && !p.viaPhone)
                    add(Choice("Through phone", "Keep the phone connected") { local("route", "phone") })
                if (current?.url?.isNotBlank() == true && p.viaPhone && current.route != "phone")
                    add(Choice("Direct", "TV fetches this video") { local("route", "direct") })
                if (engine != null) {
                    engine.tracks.filter { it.type == "quality" }.forEach { track ->
                        add(Choice(track.label, "Quality" + if (track.selected) "  ·  Selected" else "", track.id) {
                            local("track", track.id)
                        })
                    }
                    for (rate in listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f)) {
                        add(Choice("$rate×", "Speed" + if (p.rate == rate) "  ·  Selected" else "") {
                            local("speed", rate)
                        })
                    }
                    add(Choice("Volume up", "${p.volumeTarget}  ·  ${p.level}%") { local("volume", (p.level + 5).coerceAtMost(100)) })
                    add(Choice("Volume down", p.volumeTarget) { local("volume", (p.level - 5).coerceAtLeast(0)) })
                }
                if (upcoming.isNotEmpty()) add(Choice("Skip to next video") { local("next") })
                if (engine == null) add(Choice("Stop") { p.background() })
            }
            else -> Unit
        }
    }
    val drawer = layer !in setOf(Layer.CONTROLS, Layer.TIMELINE, Layer.HIDDEN)
    val target = if (layer == Layer.QUEUE && selected != null) upcoming.indexOf(selected) else cursor
    val index = target.coerceIn(0, (if (drawer) choices.lastIndex else controls.lastIndex).coerceAtLeast(0))
    fun select(row: Int) {
        cursor = row
        if (layer == Layer.QUEUE) selectedId = upcoming.getOrNull(row)?.id.orEmpty()
    }
    LaunchedEffect(layer, playing, activity) {
        if (layer == Layer.CONTROLS && playing) {
            delay(4300)
            layer = Layer.HIDDEN
        }
    }
    LaunchedEffect(layer, selectedId, revision) {
        if (layer == Layer.ACTIONS && selected == null) layer = Layer.QUEUE
        if (layer == Layer.QUEUE && selected == null) {
            selectedId = upcoming.getOrNull(index)?.id.orEmpty()
        }
    }
    LaunchedEffect(itemId, engine) { focus.requestFocus() }
    BackHandler { close() }

    Box(Modifier.fillMaxSize().background(if (engine != null) Color.Black else navy)
        .focusRequester(focus)
        .onPreviewKeyEvent { event ->
            val key = event.nativeKeyEvent
            val code = key.keyCode
            if (code == KeyEvent.KEYCODE_BACK) return@onPreviewKeyEvent false
            val left = code == KeyEvent.KEYCODE_DPAD_LEFT
            val right = code == KeyEvent.KEYCODE_DPAD_RIGHT
            if (key.action == KeyEvent.ACTION_UP) {
                if ((left || right) && layer == Layer.HIDDEN && preview != null) {
                    commit()
                    layer = Layer.CONTROLS
                    return@onPreviewKeyEvent true
                }
                return@onPreviewKeyEvent false
            }
            if (key.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
            activity++
            val first = key.repeatCount == 0
            when (code) {
                KeyEvent.KEYCODE_MEDIA_PLAY -> if (first) local("play")
                KeyEvent.KEYCODE_MEDIA_PAUSE -> if (first) local("pause")
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (first) toggle()
                KeyEvent.KEYCODE_MEDIA_NEXT -> if (first) local("next")
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (first) local("previous")
                KeyEvent.KEYCODE_MEDIA_STOP -> if (first) local("stop")
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (first) {
                    when (layer) {
                        Layer.HIDDEN -> toggle()
                        Layer.CONTROLS -> controls[index].run()
                        Layer.TIMELINE -> { commit(); layer = Layer.CONTROLS }
                        else -> choices.getOrNull(index)?.run?.invoke()
                    }
                }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> when (layer) {
                    Layer.HIDDEN, Layer.TIMELINE -> shift(if (left) -10000 else 10000)
                    Layer.CONTROLS -> select((index + if (left) -1 else 1).coerceIn(0, controls.lastIndex))
                    else -> if (first) {
                        if (left) close() else if (layer == Layer.QUEUE && index in upcoming.indices) choices[index].run()
                    }
                }
                KeyEvent.KEYCODE_DPAD_UP -> when (layer) {
                    Layer.HIDDEN -> layer = Layer.CONTROLS
                    Layer.CONTROLS -> if (engine?.seekable == true) { layer = Layer.TIMELINE; preview = position }
                    else -> if (drawer) select((index - 1).coerceAtLeast(0))
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> when (layer) {
                    Layer.HIDDEN, Layer.CONTROLS -> queue()
                    Layer.TIMELINE -> close()
                    else -> if (drawer) select((index + 1).coerceAtMost(choices.lastIndex))
                }
                else -> return@onPreviewKeyEvent false
            }
            true
        }.focusable()) {
        if (engine != null) key(engine) {
            AndroidView(factory = { engine.view }, modifier = Modifier.fillMaxSize())
        }
        if (engine?.buffering == true) CircularProgressIndicator(Modifier.align(Alignment.Center), color = mint)
        if (p.message.isNotBlank() && engine != null && !drawer) {
            Text(p.message, Modifier.align(Alignment.TopCenter).padding(top = 30.dp)
                .background(panel, RoundedCornerShape(16.dp)).padding(horizontal = 20.dp, vertical = 10.dp),
                color = white, fontSize = 17.sp)
        }
        if (layer == Layer.CONTROLS || preview != null) {
            Controls(p, controls, index, preview, tick, Modifier.align(Alignment.BottomCenter))
        }
        if (drawer) {
            val title = when (layer) {
                Layer.QUEUE -> if (upcoming.isEmpty()) "Nothing queued" else "Up next"
                Layer.ACTIONS -> selected?.title.orEmpty()
                Layer.CLEAR -> "Clear upcoming?"
                Layer.OPTIONS -> "Options"
                Layer.TRACKS -> "Audio & CC"
                Layer.PROBLEM -> if (p.preparingCache) "Phone cache" else "Playback"
                else -> "Playback"
            }
            val hint = when (layer) {
                Layer.PROBLEM -> p.message
                Layer.QUEUE -> current?.let { (if (engine == null) "Stopped" else "Now playing") + "   ·   " + it.title }.orEmpty()
                else -> current?.title.orEmpty()
            }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .25f)))
            Drawer(title, hint, choices, index, layer, Modifier.align(Alignment.CenterEnd))
        }
    }
}

@Composable
private fun Drawer(title: String, hint: String, choices: List<Choice>, cursor: Int, layer: Layer,
                   modifier: Modifier) {
    val state = rememberLazyListState()
    LaunchedEffect(cursor, layer, choices.size) {
        if (choices.isNotEmpty()) {
            val layout = state.layoutInfo
            val item = layout.visibleItemsInfo.find { it.index == cursor }
            if (item == null || item.offset < 0 || item.offset + item.size > layout.viewportEndOffset)
                state.scrollToItem(cursor)
        }
    }
    Column(modifier.fillMaxHeight().fillMaxWidth(if (layer == Layer.PROBLEM) .62f else .46f)
        .background(panel).padding(horizontal = 32.dp, vertical = 30.dp)) {
        Text(title, color = white, fontSize = 26.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (hint.isNotBlank()) Text(hint, color = mint, fontSize = 16.sp,
            modifier = Modifier.padding(top = 8.dp), maxLines = 3, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(18.dp))
        LazyColumn(state = state, modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(choices, key = { i, c -> "$i:${c.key}" }) { i, item ->
                val active = cursor == i
                val shape = RoundedCornerShape(13.dp)
                Column(Modifier.fillMaxWidth().border(2.dp, if (active) white else Color.Transparent, shape)
                    .padding(4.dp).clip(RoundedCornerShape(10.dp)).background(if (active) mint else tile)
                    .focusProperties { canFocus = false }.clickable(onClick = item.run)
                    .padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(item.label, color = if (active) navy else white, fontSize = 17.sp,
                        fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (item.hint.isNotEmpty()) Text(item.hint, fontSize = 14.sp,
                        color = if (active) navy else pale)
                }
            }
        }
        Text("Back  ·  Close", color = pale, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun Controls(p: Playback, controls: List<Choice>, cursor: Int, preview: Long?,
                     @Suppress("UNUSED_PARAMETER") tick: Long, modifier: Modifier) {
    val selectedEngine = when (p.engineName) { "mpv" -> "mpv"; else -> "ExoPlayer" }
    val route = when (p.route) {
        "local" -> "Saved on TV"
        "phone" -> if (p.usingCache) "Phone cache" else "Through phone"
        else -> "Direct"
    }
    val quality = p.engine?.tracks?.firstOrNull { it.type == "quality" && it.selected }?.label
    val position = preview ?: p.position
    val duration = p.duration
    val progress = (position.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)
    val end = if (p.engine?.live == true) "Live" else if (duration == 0L) "–:–" else clock(duration)
    Column(modifier.fillMaxWidth().background(Brush.verticalGradient(
        listOf(Color.Transparent, navy.copy(alpha = .84f), navy.copy(alpha = .98f))
    )).padding(start = 42.dp, end = 42.dp, bottom = 26.dp, top = 54.dp)) {
        Text(p.active?.title.orEmpty(), color = white, fontSize = 27.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Text(listOfNotNull(selectedEngine, route, quality).joinToString("  ·  "), color = pale, fontSize = 16.sp,
                modifier = Modifier.weight(1f))
            Text("${clock(position)}  /  $end", color = if (preview != null) mint else white, fontSize = 16.sp)
        }
        Canvas(Modifier.fillMaxWidth().height(40.dp)) {
            val y = size.height / 2
            val x = size.width * progress
            val width = if (preview != null) 7.dp.toPx() else 4.dp.toPx()
            drawLine(pale.copy(alpha = .5f), Offset(0f,y), Offset(size.width,y), width)
            drawLine(mint, Offset(0f,y), Offset(x,y), width)
            drawCircle(if (preview != null) white else mint, 7.dp.toPx(), Offset(x, y))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            controls.forEachIndexed { n, choice ->
                val active = preview == null && cursor == n
                val color = if (active) navy else white
                Box(Modifier.weight(if (n < 6) 1f else 2.1f).height(54.dp)
                    .border(2.dp, if (active) white else Color.Transparent, CircleShape)
                    .padding(4.dp).clip(CircleShape)
                    .background(if (active) mint else if (n < 6) Color.Transparent else tile)
                    .focusProperties { canFocus = false }.clickable(onClick = choice.run)
                    .semantics { contentDescription = choice.label }, contentAlignment = Alignment.Center) {
                    if (n in listOf(0, 2, 4, 5)) {
                        Canvas(Modifier.size(19.dp)) {
                            val w = size.width
                            val h = size.height
                            when {
                                n == 5 -> drawRect(color, Offset(w*.12f, h*.12f), Size(w*.76f, h*.76f))
                                n == 2 && p.playing -> for (x in listOf(.16f, .58f))
                                    drawRect(color, Offset(w*x,h*.08f), Size(w*.24f, h*.84f))
                                else -> {
                                    val reverse = n == 0
                                    val base = if (reverse) .9f else .1f
                                    val tip = if (reverse) .24f else .76f
                                    val triangle = Path().apply {
                                        moveTo(w * base, h*.08f)
                                        lineTo(w * tip, h*.5f)
                                        lineTo(w * base, h*.92f)
                                        close()
                                    }
                                    drawPath(triangle, color)
                                    if (n != 2) drawRect(color, Offset(w * (if (reverse) .05f else .82f), h*.08f),
                                        Size(w*.12f, h*.84f))
                                }
                            }
                        }
                    } else Text(choice.label, color = color, fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun EmbeddedScreen(p: Playback, engine: EmbeddedEngine) {
    val view = engine.view
    val page = engine.page
    p.tick // Recompose when asynchronous WebView samples change.
    BackHandler {
        if (!view.exitFullscreen()) {
            if (page.focused || page.looking) engine.fullPage() else p.background()
        }
    }
    // The main playback clock also samples the page. Show each transition once.
    val hint = when {
        page.looking -> "Finding player · Back shows the full page"
        page.focused -> "Embedded player · OK taps · Back shows the full page"
        else -> "Full page · Arrows move · OK taps · Back exits"
    }
    var showHint by remember(hint) { mutableStateOf(true) }
    LaunchedEffect(hint) { delay(5000); showHint = false }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        if (showHint || p.message.isNotEmpty()) {
            Text(p.message.ifBlank { "${engine.host}   ·   $hint" }, color = white,
                modifier = Modifier.align(Alignment.TopCenter).padding(12.dp)
                    .background(Color(0xe6071a24)).padding(12.dp))
        }
    }
}
