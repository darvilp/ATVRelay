package dev.atvrelay.tv

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Dialog
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import dev.atvrelay.protocol.showDiagnostics
import dev.atvrelay.protocol.showUpdates
import kotlinx.coroutines.*

private val mint=Color(0xff75f0d1)
private val slate=Color(0xff1b303f)
private val muted=Color(0xffb0c6d3)
private val ink=Color(0xff071a24)
private val curve=RoundedCornerShape(13.dp)

@Composable private fun Tile(title:String, mod:Modifier=Modifier, initial:Boolean=false,
    selected:Boolean=false, focus:()->Unit={}, action:()->Unit) {
    var hot by remember { mutableStateOf(false) }
    val request=remember { FocusRequester() }
    Box(mod.defaultMinSize(minHeight=43.dp).focusRequester(request)
        .onFocusChanged { hot=it.isFocused; if(hot) focus() }
        .clip(curve).background(if(hot) mint else if(selected) Color(0xff204d52) else slate)
        .border(if(hot) 2.dp else 1.dp,if(hot) Color.White else Color(0xff365363),curve)
        .clickable(onClick=action).padding(horizontal=15.dp,vertical=9.dp),contentAlignment=Alignment.CenterStart) {
        Text(title,color=if(hot) ink else Color.White,fontWeight=FontWeight.SemiBold,
            fontSize=17.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
    }
    if(initial) LaunchedEffect(Unit) { request.requestFocus() }
}

@Composable private fun DialogBox(title:String,text:String,onClose:()->Unit,
    navigation:TvNavigation?=null, buttons:@Composable ColumnScope.()->Unit) {
    Dialog(onDismissRequest=onClose) {
        if (navigation!=null) {
            val window=(LocalView.current.parent as? DialogWindowProvider)?.window
            val close by rememberUpdatedState(onClose)
            if (window!=null) DisposableEffect(window,navigation) {
                val panel=TvNavigation.Panel(window) { close() }
                navigation.panel=panel
                onDispose { if(navigation.panel===panel) navigation.panel=null }
            }
        }
        Column(Modifier.widthIn(max=480.dp).clip(curve).background(ink).padding(24.dp)
            .verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(title,fontSize=25.sp,fontWeight=FontWeight.Bold)
            Text(text,fontSize=17.sp,color=muted)
            buttons()
        }
    }
}

@Composable private fun TvTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme=darkColorScheme(primary=mint,background=ink,surface=slate,onBackground=Color.White)) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground, content=content)
    }
}

@Composable internal fun Television(tv:Tv) {
    TvTheme {
        val tick=tv.tick
        val pending=remember(tick) { tv.access.pending.firstOrNull() }
        val cleanup=remember(tick) { tv.list.firstOrNull { it.data.optBoolean("cleanup") } }
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xff102d37),Color(0xff0a1928),Color(0xff08141e))))) {
            val site=tv.site
            if (site!=null) key(site) { SiteScreen(site,tv) }
            else if (tv.playback.visible) tv.playback.Screen()
            else {
                var last by remember { mutableStateOf("Inbox") }
                BackHandler(tv.screen!="Home") { tv.screen="Home" }
                Column(Modifier.fillMaxSize().padding(horizontal=46.dp,vertical=25.dp)) {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Image(androidx.compose.ui.res.painterResource(dev.atvrelay.protocol.R.drawable.mark),null,Modifier.size(42.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if(tv.screen=="Home") "ATVRelay" else "ATVRelay   /   "+tv.screen,fontWeight=FontWeight.Bold,fontSize=23.sp)
                        Spacer(Modifier.weight(1f))
                        Text("●  "+tv.status,fontSize=16.sp,color=if(tv.ip.isNotEmpty()) mint else muted)
                    }
                    Spacer(Modifier.height(16.dp))
                    when(tv.screen) {
                        "Home","Pair phone" -> Home(tv,last) { last=it }
                        "Inbox" -> InboxView(tv)
                        "Devices" -> Devices(tv)
                        "Settings" -> Settings(tv)
                    }
                }
                if (cleanup!=null && !tv.installerBusy) key(cleanup.id) {
                    val done={ delete:Boolean ->
                        cleanup.data.remove("cleanup")
                        tv.inbox.save(cleanup)
                        if(delete) tv.delete(listOf(cleanup.id))
                        tv.changed()
                    }
                    DialogBox("Delete the downloaded APK?",cleanup.title+" · "+size(cleanup.bytes)+"\nThe installed app stays on the TV.",{ done(false) }) {
                        Tile("Keep",Modifier.fillMaxWidth(),true) { done(false) }
                        Tile("Delete file",Modifier.fillMaxWidth()) { done(true) }
                    }
                } else if (pending!=null && !tv.installerBusy) key(pending.id) {
                    val decide={ yes:Boolean -> tv.safe { tv.access.decide(pending.id,yes,true) }; tv.changed() }
                    DialogBox(if(pending.native) "Trust this phone?" else "Allow this browser once?",
                        if(pending.native) pending.name+" · "+pending.code+"\nConfirm that both numbers match. This phone stays paired until forgotten."
                        else pending.name+"\nThis visit can send items and control playback.",{ decide(false) }) {
                        Tile("Deny",Modifier.fillMaxWidth(),true) { decide(false) }
                        Tile(if(pending.native) "Trust phone" else "Allow once",Modifier.fillMaxWidth()) { decide(true) }
                    }
                }
            }
            val info=if((tv.playback.visible || site!=null) && pending!=null) "Connection pending · "+pending.name else tv.notice
            if(info.isNotEmpty()) Text(info,color=Color.White,fontSize=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis,
                modifier=Modifier.align(Alignment.TopCenter).padding(top=18.dp).background(ink,curve).padding(10.dp))
        }
    }
}

@Composable private fun Home(tv:Tv,last:String,select:(String)->Unit) {
    val pairing=tv.screen=="Pair phone"
    val url="http://"+tv.ip+":8844"
    val counter=tv.tick
    val sec=remember(counter) { tv.access.seconds }
    Row(Modifier.fillMaxWidth().fillMaxHeight(.76f),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if(pairing) "Pair a phone" else tv.name,color=Color.White,fontSize=42.sp,fontWeight=FontWeight.Bold,
                maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(if(pairing) "Scan in ATVRelay Phone and compare the numbers." else "Scan to send files, share links or control playback.",
                color=Color(0xffd7e3ec),fontSize=18.sp)
            Spacer(Modifier.height(25.dp))
            Text(if(pairing) "Or enter this TV address in Devices" else "Or open this address on your local network",fontSize=16.sp,color=muted)
            Text(if(tv.ip.isEmpty()) "Waiting for network…" else if(pairing) tv.ip else url,color=mint,fontSize=26.sp)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                if(pairing) Tile("Done",initial=true) { tv.access.rotate(); tv.screen="Home" }
                else {
                    Tile(if(sec>0) "Cancel · "+sec+"s" else "Allow next connection") {
                        tv.access.allow(sec==0); tv.changed()
                    }
                    Tile("Pair phone") { tv.screen="Pair phone" }
                }
            }
        }
        if(tv.ip.isNotEmpty()) {
            val content=if(pairing) "atvrelay://"+tv.ip+":8845?pin="+Uri.encode(tv.pin)
                else url+"/#"+tv.access.invite
            val qr=remember(content) {
                val bits=QRCodeWriter().encode(content,BarcodeFormat.QR_CODE,490,490)
                Bitmap.createBitmap(IntArray(490*490) { i ->
                    if(bits[i%490,i/490]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                },490,490,Bitmap.Config.ARGB_8888).asImageBitmap()
            }
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Image(qr,"Connection code",Modifier.size(238.dp).clip(curve))
                Spacer(Modifier.height(8.dp))
                Text(if(pairing) "Native app · Pair once" else "Browser access · One visit",color=muted,fontSize=16.sp)
            }
        }
    }
    if (!pairing) {
        Spacer(Modifier.height(18.dp))
        val arrived=tv.list.count { it.visible }
        val queue=tv.snapshot().optJSONArray("queue")?.length() ?: 0
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            listOf("Inbox","Queue","Devices","Settings").forEach { label ->
                val badge=when(label) { "Inbox" -> arrived; "Queue" -> queue; else -> 0 }
                Tile(label+if(badge>0) "   $badge" else "",Modifier.weight(1f).height(68.dp),
                    initial=last==label) {
                    select(label)
                    if(label=="Queue") tv.playback.openQueue() else { tv.selected=""; tv.screen=label }
                }
            }
        }
    } else Text("Use Back to return to temporary guest access.",fontSize=16.sp,color=muted)
}

private fun size(n:Long)=when {
    n<0 -> "Unknown size"
    n<1024 -> "$n B"
    n<1048576 -> (n/1024).toString()+" KB"
    else -> "%.1f MB".format(n/1048576.0)
}

@Composable private fun InboxView(tv:Tv) {
    val list=tv.list
    val selected=list.find { it.id==tv.selected } ?: list.firstOrNull()
    var confirm by remember { mutableStateOf<List<String>?>(null) }
    var reading by remember { mutableStateOf(false) }
    if(selected==null) {
        Text("Your inbox is empty. Send a link or file from Home.",color=muted,fontSize=20.sp)
        Spacer(Modifier.height(18.dp))
        Tile("Back to Home",initial=true) { tv.screen="Home" }
        return
    }
    val first=remember { FocusRequester() }
    val right=remember { FocusRequester() }
    val left=remember { FocusRequester() }
    var actions by remember { mutableStateOf(false) }
    BackHandler(actions) { runCatching { left.requestFocus() }; actions=false }
    Row(horizontalArrangement=Arrangement.spacedBy(20.dp)) {
        Column(Modifier.weight(1f)) {
            Tile("Clear Inbox",Modifier.fillMaxWidth()) {
                confirm=list.filter(tv::canDelete).map { it.id }
            }
            Spacer(Modifier.height(10.dp))
            LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                items(list,key={it.id}) { e ->
                    val current=e.id==selected.id
                    Tile(e.title+"\n"+if(e.busy) size(e.bytes)+" / "+size(e.expected) else if(e.apk) "APK" else e.kind,
                        Modifier.fillMaxWidth().then(if(current) Modifier.focusRequester(left) else Modifier)
                            .then(if(e.id==list.first().id) Modifier.focusRequester(first) else Modifier)
                            .onPreviewKeyEvent {
                                if(it.type==KeyEventType.KeyDown && it.key==Key.DirectionRight) { right.requestFocus(); true } else false
                            },selected=current,focus={ tv.selected=e.id; actions=false }) { right.requestFocus() }
                }
            }
        }
        LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } }
        val e=selected
        val details by produceState("",e.id,e.visible) {
            if(e.visible && e.apk) value=withContext(Dispatchers.IO) {
                runCatching { packageDescription(tv.activity.packageManager,e.file!!) }.getOrNull() ?: "Invalid or unsupported package"
            }
        }
        Column(Modifier.weight(1.1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(e.title,fontSize=22.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
            val description=when {
                e.busy -> size(e.bytes)+" of "+size(e.expected)
                e.apk -> details+" · "+size(e.bytes)
                e.file!=null -> tv.mime(e)+" · "+size(e.bytes)
                e.kind=="text" -> e.data.optString("text")
                else -> Uri.parse(e.data.optString("url")).host.orEmpty()
            }
            Text(description,fontSize=16.sp,color=muted,maxLines=3,overflow=TextOverflow.Ellipsis)
            if (e.data.optString("message").isNotEmpty()) Text(e.data.optString("message"),color=mint)
            val options=linkedMapOf<String,()->Unit>()
            if(e.busy) options["Cancel transfer"]={ tv.inbox.cancel(e) }
            else {
                val link=e.file==null && e.kind=="url"
                val media=tv.mime(e).substringBefore('/') in listOf("audio","video")
                if(e.apk) options["Install"]={ tv.installer.start(e) }
                else if(e.kind=="text") options["Read full text"]={ reading=true }
                else {
                    if(media || link) {
                        options["Play now"]={ tv.localPlay(e,"play") }
                        options["Add to queue"]={ tv.localPlay(e,"queue") }
                        options["Play next"]={ tv.localPlay(e,"next") }
                    }
                    options[if(link) "Open link" else "Open with"]={ tv.open(e) }
                    if(link) options["Download to TV"]={ tv.download(e) }
                }
                options[if(e.file==null) "Remove" else "Delete file"]={ confirm=listOf(e.id) }
            }
            options.entries.forEachIndexed { i,o -> key(e.id,o.key) {
                Tile(o.key,Modifier.fillMaxWidth().then(if(i==0) Modifier.focusRequester(right) else Modifier)
                    .onPreviewKeyEvent {
                        if(it.key==Key.DirectionLeft && it.type==KeyEventType.KeyDown) {
                            runCatching { left.requestFocus() }; true
                        } else false
                    },focus={ actions=true }) { tv.safe(o.value) }
            } }
        }
    }
    if(reading) DialogBox("Text",selected.data.optString("text"),{ reading=false },tv.navigation) {
        Tile("Close",initial=true) { reading=false }
    }
    confirm?.let { ids ->
        DialogBox("Remove from Inbox?",if(ids.size==1) tv.inbox.entries[ids.first()]?.title.orEmpty() else
            "Remove ${ids.size} completed items. New and in-use files are kept.",{ confirm=null }) {
            Tile("Cancel",Modifier.fillMaxWidth(),true) { confirm=null }
            Tile("Remove",Modifier.fillMaxWidth()) {
                tv.delete(ids); confirm=null; tv.selected=""; actions=false
                tv.scope.launch { delay(150); runCatching { first.requestFocus() } }
            }
        }
    }
}

@Composable private fun Devices(tv:Tv) {
    val tick=tv.tick
    val clients=remember(tick) { tv.access.clients.values.toList() }
    var ask by remember { mutableStateOf<Client?>(null) }
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Tile("Pair phone",initial=true) { tv.screen="Pair phone" }
            val remaining=tv.access.seconds
            Tile(if(remaining>0) "Cancel · "+remaining+"s" else "Allow next connection") {
                tv.access.allow(remaining==0); tv.changed()
            }
        }
        listOf(true,false).forEach { trusted ->
            Text(if(trusted) "Trusted phones" else "Browser visits",color=mint,fontSize=18.sp)
            val rows=clients.filter { it.trusted==trusted }
            if(rows.isEmpty()) Text(if(trusted) "No paired phones" else "No active visits",color=muted)
            rows.forEach { user ->
                key(user.id) {
                    Tile(user.name+"   ·   "+if(trusted) "Forget" else "Disconnect",Modifier.fillMaxWidth()) {
                        ask=user
                    }
                }
            }
        }
    }
    ask?.let { client ->
        val verb=if(client.trusted) "Forget" else "Disconnect"
        DialogBox("$verb "+client.name+"?",if(client.trusted) "This phone will need to pair again." else "This ends the browser visit.",{ ask=null }) {
            Tile("Cancel",initial=true) { ask=null }
            Tile(verb) { tv.disconnect(client.id); tv.changed(); ask=null }
        }
    }
}

@Composable private fun Settings(tv:Tv) {
    val players=linkedMapOf("auto" to "Automatic","exo" to "ExoPlayer","mpv" to "mpv","ask" to "Ask each time")
    val choices=mapOf("queue" to "Add to queue","play" to "Play now","ask" to "Ask each time")
    val apps=remember { tv.playback.externalPlayers() }
    var page by remember { mutableStateOf("") }
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Tile("Default player     ·     "+(players[tv.engine] ?: apps[tv.external] ?: "External"),Modifier.fillMaxWidth(),true) { page="Player" }
        Tile("When already playing     ·     "+choices[tv.busy],Modifier.fillMaxWidth()) { page="Busy" }
        Tile("TV name     ·     "+tv.name,Modifier.fillMaxWidth()) { page="Name" }
        Tile("Diagnostics",Modifier.fillMaxWidth()) { showDiagnostics(tv.activity, tv = true) }
        Tile("About & updates     ·     "+tv.activity.packageManager.getPackageInfo(tv.activity.packageName,0).versionName,Modifier.fillMaxWidth()) {
            showUpdates(tv.activity) { !tv.playback.visible && !tv.installerBusy && tv.list.none { it.busy } }
        }
        Text("Guests use unencrypted HTTP. Use this on a trusted network. Pair your phone for encrypted transfers.",color=muted,fontSize=16.sp)
    }
    when(page) {
        "Player","Busy" -> {
            val player=page=="Player"
            val selected=if(player) tv.engine else tv.busy
            DialogBox(if(player) "Default player" else "When already playing","Applies to new requests.",{ page="" },tv.navigation) {
                (if(player) players else choices).forEach { (key,label) ->
                    Tile(label,Modifier.fillMaxWidth(),selected==key) {
                        if(player) tv.engine=key else tv.busy=key
                        tv.settings(); page=""
                    }
                }
                if(player) apps.forEach { (pkg,label) ->
                    Tile("$label · launch only",Modifier.fillMaxWidth(),selected=="external" && pkg==tv.external) {
                        tv.engine="external"; tv.external=pkg; tv.settings(); page=""
                    }
                }
                Tile("Cancel",initial=player && selected=="external" && !apps.containsKey(tv.external)) { page="" }
            }
        }
        "Name" -> {
            var input by remember { mutableStateOf(tv.name) }
            DialogBox("TV name","Shown to devices on this network.",{ page="" }) {
                OutlinedTextField(input,{ input=it.take(28) },singleLine=true)
                Tile("Save",initial=true) {
                    input.titleText().takeIf { it.isNotBlank() }?.let { tv.name=it; tv.settings() }
                    page=""
                }
            }
        }
    }
}
