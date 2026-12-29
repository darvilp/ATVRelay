package dev.atvrelay.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.rotate
import dev.atvrelay.protocol.DpadKey
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun routeName(route: String, cached: Boolean = false) = when(route) {
    "phone" -> if (cached) "Phone cache" else "Through phone"
    "local" -> "Saved on TV"
    "embedded" -> "Embedded player"
    else -> "Direct"
}

@Composable
private fun ActiveTitle(m: PhoneModel) {
    val s = m.state
    val engine = s.optString("player")
    val quality = s.rows("tracks").firstOrNull { it.optString("type")=="quality" && it.optBoolean("selected") }
    val detail = listOfNotNull(players[engine] ?: engine.takeUnless { it == "embedded" }, routeName(s.optString("route"), s.optBoolean("cached")),
        quality?.optString("label")).filter(String::isNotBlank)
    Heading(s.optString("title").take(100),24)
    Hint(detail.joinToString(" · "))
    if (s.optBoolean("cached")) RelayService.cacheStatus(m.current)?.let {
        Hint(it.collectAsState().value)
    }
    if (s.optString("message").isNotEmpty()) Hint(s.optString("message"),color=Mint)
}

@Composable
private fun Dpad(press: (DpadKey) -> Unit) {
    Column(full, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = stack) {
        Hint("Navigate ATVRelay on the TV")
        Box(Modifier.size(224.dp).background(Tile, CircleShape).border(1.dp, Border, CircleShape),
            contentAlignment = Alignment.Center) {
            @Composable fun arrow(key: DpadKey, label: String, position: Alignment, angle: Float) {
                IconButton({ press(key) }, Modifier.align(position).size(72.dp)) {
                    Icon(Icons.Default.KeyboardArrowUp, label, Modifier.size(36.dp).rotate(angle), tint = White)
                }
            }
            arrow(DpadKey.UP, "Up", Alignment.TopCenter, 0f)
            arrow(DpadKey.LEFT, "Left", AbsoluteAlignment.CenterLeft, -90f)
            arrow(DpadKey.RIGHT, "Right", AbsoluteAlignment.CenterRight, 90f)
            arrow(DpadKey.DOWN, "Down", Alignment.BottomCenter, 180f)
            Button({ press(DpadKey.OK) }, Modifier.size(72.dp), shape = CircleShape,
                contentPadding = PaddingValues(0.dp)) {
                Text("OK", fontWeight = FontWeight.Bold, fontSize = 19.sp)
            }
        }
        OutlinedButton({ press(DpadKey.BACK) }, Modifier.heightIn(min = 48.dp).widthIn(min = 144.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
            Spacer(Modifier.width(8.dp))
            Text("Back")
        }
    }
}

@Composable
internal fun RemoteScreen(m: PhoneModel) {
    val s=m.state
    val id=m.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(19.dp),
        verticalArrangement=stack) {
        if (!m.connected) {
            Heading("Remote")
            Hint("Choose a TV to navigate ATVRelay and control playback.")
            Action("Choose TV",full,primary=true) { m.sheet=Sheet.Devices }
            return@Column
        }
        val supported = s.optBoolean("dpad")
        if (supported && s.optString("player") == "site") {
            Heading("Site player")
            Hint("Move the pointer with the arrows. OK taps. Move past the top or bottom to scroll. Back leaves fullscreen or closes the page.")
            Dpad(m::navigate)
            return@Column
        }
        val embedded = s.optString("player") == "embedded"
        val canControl = s.optBoolean("canControl", !embedded)
        var showPad by remember(m.peer?.pin, id) { mutableStateOf(id.isEmpty()) }
        if (id.isEmpty()) Heading("Remote")
        else if (supported) SingleChoiceSegmentedButtonRow(full) {
            listOf("Playback", "D-pad").forEachIndexed { index, title ->
                SegmentedButton(selected = showPad == (index == 1), onClick = { showPad = index == 1 },
                    shape = SegmentedButtonDefaults.itemShape(index, 2)) { Text(title) }
            }
        }
        if (embedded && supported && showPad) {
            Hint("Move the pointer with the arrows. OK taps. Back leaves the player view or exits the page.")
            PageViewButton(m)
        }
        if (id.isEmpty() || supported && showPad) {
            if (supported) Dpad(m::navigate)
            else Hint("Update ATVRelay on the TV to use the D-pad.")
            Action("Up next · ${m.queue.size}", full) { m.tab=Tab.Queue }
            return@Column
        }
        Hint(when {
            !m.busy -> "Resume"
            embedded && !canControl -> "Site controls"
            s.optBoolean("preparingCache") -> "Preparing phone cache"
            !canControl -> "Playback needs attention"
            s.optBoolean("playing") -> "Now playing"
            else -> "Playback"
        },color=Mint)
        ActiveTitle(m)
        val canChoose = s.optBoolean("sourcePhone") &&
            (s.optBoolean("supportsDirect") || s.optBoolean("supportsRelay") && RelayService.owns(id))
        if (canChoose) Action("Try another player",full,primary=!canControl && !embedded) { m.sheet=Sheet.Methods }
        if (embedded) {
            PageViewButton(m)
            if (!canControl) {
                Hint(if (s.optBoolean("looking")) "Looking for the site’s video. Some players need a tap to start."
                    else "Use the D-pad to start playback or choose a video. Media controls appear when the site provides them.")
                Action("Use D-pad",full,primary=true) { showPad=true }
                if (m.queue.isNotEmpty()) Action("Skip to next",full) { m.control("next",id=id) }
            }
        }
        val seekable = s.optBoolean("seekable")
        val duration=s.optLong("duration").coerceAtLeast(0)
        val pos=s.optLong("position").coerceAtLeast(0)
        val external = s.optString("player")=="external"
        if (external) {
            Hint("Control this video in the external TV app.")
        } else if (!m.busy) {
            Row(full,horizontalArrangement=stack) {
                Action("Resume",Modifier.weight(1f),primary=true){m.control("play")}
                Action("Start over",Modifier.weight(1f)){m.control("restart")}
            }
        } else if (!canControl && !embedded) {
            if (s.optBoolean("preparingCache")) LinearProgressIndicator(modifier = full)
            else Action("Retry",full) { m.control("retry",id=id) }
            if (m.queue.isNotEmpty()) Action("Skip to next",full) { m.control("next",id=id) }
        } else if (canControl) key(id,s.optString("player")) {
            var drag by remember { mutableStateOf<Float?>(null) }
            if (duration>0) {
                Column {
                    Slider(value=drag ?: (pos/duration.toFloat()).coerceIn(0f,1f),
                        modifier=full.semantics { contentDescription="Playback position" },
                        onValueChange={ drag=it }, enabled=seekable,
                        onValueChangeFinished={ drag?.let { m.control("seek",(it*duration).toLong(),id) };drag=null })
                    Row(full,horizontalArrangement=Arrangement.SpaceBetween) {
                        Hint(duration(drag?.let { (it*duration).toLong() } ?: pos))
                        Hint(duration(duration))
                    }
                }
            }
            if(s.optBoolean("live")) TextButton({m.control("live")}) {Text("Go live")}
            Row(full,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                IconAction("Previous", Icons.AutoMirrored.Filled.ArrowBack) { m.control("previous") }
                TextButton({m.control("seek",(pos-10000).coerceAtLeast(0))},
                    enabled=seekable,modifier=Modifier.width(49.dp),contentPadding=PaddingValues(1.dp)) {Text("−10",fontSize=16.sp)}
                PausePlay(m,true)
                TextButton({m.control("seek",pos+10000)},enabled=seekable,modifier=Modifier.width(49.dp),
                    contentPadding=PaddingValues(1.dp)) {Text("+10",fontSize=16.sp)}
                IconAction("Next", Icons.AutoMirrored.Filled.ArrowForward,m.queue.isNotEmpty()) {m.control("next")}
            }
            val volume = s.optInt("volume",-1)
            if(volume in 0..100) {
                var volumeDrag by remember { mutableStateOf<Float?>(null) }
                Row(full,horizontalArrangement=Arrangement.SpaceBetween) {
                    Text(s.optString("volumeTarget","TV volume"),fontWeight=FontWeight.SemiBold)
                    Hint("${volumeDrag?.toInt() ?: volume}%")
                }
                Slider(value=volumeDrag ?: volume.toFloat(),onValueChange={volumeDrag=it},valueRange=0f..100f,
                    modifier=full.semantics { contentDescription="Volume" },
                    onValueChangeFinished={ volumeDrag?.let { m.control("volume",it.toInt(),id) };volumeDrag=null })
            } else Hint("Use TV remote for volume")
            if (embedded) {
                val muted = s.optBoolean("muted")
                Action(if (muted) "Unmute site" else "Mute site",full) { m.control("mute",!muted,id) }
                Speed(m,id)
                Hint("Use the D-pad for the site’s own audio, captions and quality settings.")
            } else Row(full,horizontalArrangement=stack) {
                Action("Audio & CC",Modifier.weight(1f)) {m.sheet=Sheet.Tracks}
                Action("Options",Modifier.weight(1f)) {m.sheet=Sheet.Options}
            }
            if(!embedded && s.optString("message").isNotBlank() && !s.optBoolean("playing"))
                Action("Retry",full) { m.control("retry") }
        }
        Row(full,horizontalArrangement=Arrangement.SpaceBetween, verticalAlignment=Alignment.CenterVertically) {
            TextButton({m.tab=Tab.Queue}) {Text("Up next · ${m.queue.size}")}
            if (m.busy) TextButton({m.control("stop")}) {Text("Stop",color=Rose)}
        }
    }
}

@Composable
private fun PageViewButton(m: PhoneModel) {
    val close = m.state.optBoolean("looking") || m.state.optBoolean("focused")
    Action(if (close) "Show full page" else "Focus player", full) {
        m.control("focus", if (close) "page" else "player")
    }
}

@Composable
private fun Speed(m: PhoneModel, id: String) {
    MenuChoice("Speed",m.state.optDouble("speed",1.0).toString(),
        listOf("0.5","0.75","1.0","1.25","1.5","1.75","2.0").associateWith { "$it×" }) {
        m.control("speed",it,id)
    }
}

internal fun playbackChoices(direct: Boolean, relay: Boolean, page: Boolean, mpv: Boolean) = buildMap {
    if (direct) {
        put("auto","Automatic")
        put("direct/exo","Direct · ExoPlayer")
        if (mpv) put("direct/mpv","Direct · mpv")
    }
    if (relay) {
        put("phone/exo","Through phone · ExoPlayer")
        if (mpv) put("phone/mpv","Through phone · mpv")
    }
    if (page) put("embedded","Embedded player")
}

@Composable
internal fun MethodPicker(m: PhoneModel) {
    val s = m.state
    val id = remember { m.current }
    if (!m.connected || id != m.current || !s.optBoolean("sourcePhone")) {
        Hint("Playback changed. Close this menu and check the remote.")
        return
    }
    val relay = s.optBoolean("supportsRelay") && RelayService.owns(id)
    val page = s.optBoolean("supportsEmbedded")
    val route = s.optString("route")
    val current = if (route == "embedded") route else route + "/" + s.optString("player")
    val choices = playbackChoices(s.optBoolean("supportsDirect"),relay,page,s.optBoolean("supportsMpv"))
    Hint("Switch this video only. The queue and your defaults stay the same.")
    if ("auto" in choices) Hint(listOfNotNull("Direct", "through phone".takeIf { relay },
        "phone cache".takeIf { relay && s.optBoolean("supportsCache") },
        "embedded player".takeIf { page }).joinToString(" → ", prefix = "Automatic uses "))
    choices.forEach { (key,label) ->
        Action(if (current == key) "$label · Retry" else label, full) {
            if (key.startsWith("phone/") || key == "auto" && relay) RelayService.approve(id)
            m.control("method",key,id)
            m.sheet = null
        }
    }
    if (page) Hint("Embedded opens the original page on TV. Playback may start from the beginning.")
    if (!s.optBoolean("supportsMpv")) Hint("Adaptive video and external subtitles require ExoPlayer for native playback.")
}

@Composable
internal fun Tracks(m: PhoneModel, sheet: Sheet) {
    val s=m.state
    val id = m.current
    if (!m.connected || !m.busy) { Hint("No active TV playback."); return }
    val types=if(sheet==Sheet.Tracks) listOf("audio","captions") else listOf("quality")
    types.forEach { type ->
        Heading(type.replaceFirstChar { it.uppercase() },18)
        val tracks = s.rows("tracks").filter {it.optString("type")==type}
        if(tracks.isEmpty()) Hint("No choices available.")
        tracks.forEach { track ->
            Row(full.clickable { m.control("track",track.getString("id"),id) }.padding(vertical=8.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=stack) {
                RadioButton(track.optBoolean("selected"),null)
                Text(track.optString("label"))
            }
        }
    }
    if(sheet==Sheet.Options) {
        Speed(m,id)
        if (s.optBoolean("sourcePhone") && (s.optBoolean("supportsDirect") ||
                s.optBoolean("supportsRelay") && RelayService.owns(id))) {
            Action("Try another player", full) { m.sheet=Sheet.Methods }
            return
        }
        MenuChoice("Player",s.optString("player"), players) { m.control("player",it,id) }
        val options = buildMap {
            if (s.optBoolean("supportsDirect")) put("direct","Direct")
            if (s.optBoolean("supportsRelay") && RelayService.owns(id)) put("phone","Through phone")
        }
        if (options.size>1) MenuChoice("Route",s.optString("route"),options) {
            if (it=="phone") RelayService.approve(id)
            m.control("route",it,id)
        }
    }
}

@Composable
internal fun QueueScreen(m: PhoneModel) {
    var clear by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf("") }
    val rows=m.queue
    val rev=m.state.optLong("revision")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),verticalArrangement=stack) {
        Heading("Queue")
        if(!m.connected) {
            Action("Choose TV",full,primary=true){m.sheet=Sheet.Devices}
            return@Column
        }
        if(m.current.isNotEmpty()) {
            Column(full.clip(RoundedCornerShape(18.dp)).background(Tile)
                .clickable { m.tab=Tab.Remote }.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Hint(if (m.busy) "Now playing" else "Resume", color=Mint)
                ActiveTitle(m)
            }
        }
        Row(full,horizontalArrangement=Arrangement.SpaceBetween, verticalAlignment=Alignment.CenterVertically) {
            Heading("Up next",22)
            if(rows.isNotEmpty()) TextButton({clear=true}) {Text("Clear upcoming")}
        }
        if(rows.isEmpty()) Hint("Nothing queued")
        if(m.undo.isNotEmpty()) {
            val undoId = m.undo
            TextButton({m.control("undo",id=undoId,revision=rev)}) {Text("Removed · Undo")}
        }
        rows.forEachIndexed { i,row ->
            val id=row.optString("id")
            key(id) {
                var offset by remember(rev) { mutableFloatStateOf(0f) }
                fun edit(command: String) {
                    m.control(command,id=id,revision=rev)
                    chosen=""
                }
                Column(full.clip(RoundedCornerShape(15.dp)).background(Tile).padding(6.dp)) {
                    Row(full,verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp).pointerInput(id,rev) {
                            detectVerticalDragGestures(
                                onDragStart={ offset=0f },
                                onDragCancel={offset=0f},
                                onDragEnd={
                                    if (offset < -20.dp.toPx() && i>0) edit("up")
                                    if (offset > 20.dp.toPx() && i<rows.lastIndex) edit("down")
                                    offset=0f
                                }
                            ) { change, dy -> change.consume(); offset+=dy }
                        },contentAlignment=Alignment.Center) {
                            Icon(if (offset==0f) Icons.Default.Menu else if(offset<0) Icons.Default.KeyboardArrowUp
                                else Icons.Default.KeyboardArrowDown,"Drag to move one place",tint=Dim)
                        }
                        Row(Modifier.weight(1f).clickable { chosen=if(chosen==id) "" else id }.padding(9.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(row.optString("title"),fontWeight=FontWeight.SemiBold, maxLines=2,overflow=TextOverflow.Ellipsis)
                                if(row.optBoolean("needsPhone")) Hint("Needs phone",color=Rose)
                            }
                            Icon(Icons.Default.MoreVert,"Queue actions",tint=Mint)
                        }
                    }
                    if(chosen==id) {
                        Row(full,horizontalArrangement=Arrangement.SpaceAround) {
                            TextButton({edit("start")}) {Text("Play now")}
                            TextButton({edit("first")}, enabled=i>0) {Text("Play next")}
                        }
                        Row(full,horizontalArrangement=Arrangement.SpaceAround) {
                            IconAction("Move up", Icons.Default.KeyboardArrowUp,i>0) {edit("up")}
                            IconAction("Move down", Icons.Default.KeyboardArrowDown,i<rows.lastIndex) {edit("down")}
                            TextButton({edit("remove")}) {Text("Remove",color=Rose)}
                        }
                    }
                }
            }
        }
        if(clear) {
            val initial = remember { rev }
            AlertDialog(onDismissRequest={clear=false},title={Text("Clear upcoming videos?")},
                text={Text("The current video and files in Inbox will stay available.")},
                confirmButton={TextButton({ m.control("clear",revision=initial); clear=false }){Text("Clear")}},
                dismissButton={TextButton({clear=false}){Text("Cancel")}})
        }
    }
}
