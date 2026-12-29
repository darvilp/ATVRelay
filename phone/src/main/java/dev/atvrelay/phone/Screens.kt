package dev.atvrelay.phone

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.atvrelay.protocol.showUpdates
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal val full = Modifier.fillMaxWidth()
internal val stack = Arrangement.spacedBy(12.dp)

@Composable
internal fun BrowseScreen(m: PhoneModel, b: Browser) {
    Column(Modifier.fillMaxSize().let { if (!b.visible) it.verticalScroll(rememberScrollState()) else it }) {
        if (!b.visible) Box(Modifier.padding(horizontal=18.dp,vertical=18.dp)) { Heading("Browse",33) }
        val focus = LocalFocusManager.current
        fun go() { focus.clearFocus(); b.browse(b.address) }
        val saved = b.favorites.find { it.url == b.address }
        OutlinedTextField(b.address, { b.address = it }, modifier=full.padding(horizontal=14.dp,vertical=8.dp),
            shape=CircleShape, placeholder={Text("Enter or paste a URL",color=Dim,maxLines=1)},
            singleLine=true, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Uri, imeAction=ImeAction.Go),
            keyboardActions=KeyboardActions(onGo = { go() }),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor=Night, focusedContainerColor=Night),
            leadingIcon={ Icon(Icons.Default.Search,null,tint=Dim) },
            trailingIcon={
                if (b.visible && b.address == b.view.url)
                    IconAction("Favorite",Icons.Default.Star, color=if(saved==null) Dim else Mint) { b.editSite(saved) }
                else IconAction("Go",Icons.AutoMirrored.Filled.ArrowForward, b.address.isNotBlank()) { go() }
            })
        if (!b.visible) {
            var editing by remember { mutableStateOf(false) }
            Row(full.padding(horizontal=18.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                Heading("Favorite sites",20)
                Spacer(Modifier.weight(1f))
                if (b.favorites.isNotEmpty()) TextButton({editing = !editing}) { Text(if(editing) "Done" else "Edit") }
            }
            Column(full.padding(horizontal=16.dp),verticalArrangement=stack) {
                val entries: List<Favorite?> = b.favorites + listOf(null)
                entries.chunked(2).forEachIndexed { index, pair ->
                    Row(full,horizontalArrangement=stack) {
                        pair.forEachIndexed { col, fav ->
                            val tone = listOf(Mint,Color(0xffffca9e),Color(0xffb4c8fe))[(index * 2 + col) % 3]
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(Tile)
                                .clickable { if (editing || fav==null) b.editSite(fav) else b.browse(fav.url) }
                                .padding(horizontal=9.dp,vertical=18.dp),
                                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=stack) {
                                Box(Modifier.size(54.dp).background(tone.copy(alpha=0.15f),CircleShape),
                                    contentAlignment=Alignment.Center) {
                                    when {
                                        fav==null -> Icon(Icons.Default.Add,null, tint=Mint, modifier=Modifier.size(30.dp))
                                        editing -> Icon(Icons.Default.Edit,null, tint=tone)
                                        else -> Text(fav.label.take(1).uppercase(), color=tone,fontSize=24.sp,fontWeight=FontWeight.Bold)
                                    }
                                }
                                Text(fav?.label ?: "Add site",fontWeight=FontWeight.Bold,maxLines=1,
                                    color=if(fav==null) Mint else White,overflow=TextOverflow.Ellipsis)
                            }
                        }
                        if(pair.size==1) Spacer(Modifier.weight(1f))
                    }
                }
                if (b.favorites.isEmpty()) Hint("Save a site with the star. Browse to a video, then tap Videos to play it on TV.")
                if (b.recent.isNotEmpty()) RecentPages(b)
                Spacer(Modifier.height(12.dp))
            }
        } else {
            if (b.progress < 100) LinearProgressIndicator(progress = { b.progress / 100f },modifier=full)
            if (b.error.isNotEmpty()) {
                Row(full.padding(horizontal=15.dp),verticalAlignment=Alignment.CenterVertically) {
                    Hint(b.error, Modifier.weight(1f))
                    TextButton({ b.external() }) { Text("Open browser") }
                }
            }
            AndroidView(factory = {
                b.view.also { v -> (v.parent as? ViewGroup)?.removeView(v) }
            }, modifier = full.weight(1f))
            Row(full.background(Panel).padding(horizontal=5.dp,vertical=4.dp),
                horizontalArrangement=Arrangement.SpaceEvenly, verticalAlignment=Alignment.CenterVertically) {
                IconAction("Back", Icons.AutoMirrored.Filled.ArrowBack, b.canBack) { b.back() }
                IconAction("Forward", Icons.AutoMirrored.Filled.ArrowForward, b.canForward) { b.view.goForward() }
                IconAction("Refresh", Icons.Default.Refresh) { b.view.reload() }
                IconAction("Home", Icons.Default.Home) { b.home() }
                Action("Videos · ${m.videos.size}", primary=true) { b.picker() }
            }
        }
    }
}

@Composable
private fun RecentPages(b: Browser) {
    var expanded by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    Column(full) {
        Row(full, verticalAlignment = Alignment.CenterVertically) {
            Heading("Recent pages", 20)
            Spacer(Modifier.weight(1f))
            TextButton({ clear = true }) { Text("Clear") }
        }
        for (entry in if (expanded) b.recent else b.recent.take(4)) {
            Row(full, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { b.browse(entry.url) }.padding(vertical = 10.dp)) {
                    Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    Text(entry.url.removePrefix("https://"), color = Dim, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconAction("Remove ${entry.title} from history", Icons.Default.Close, color = Dim) {
                    b.removeRecent(entry)
                }
            }
        }
        if (b.recent.size > 4) TextButton({ expanded = !expanded }) {
            Text(if (expanded) "Show less" else "Show all (${b.recent.size})")
        }
    }
    if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text("Clear recent pages?") },
        text = { Text("Your favorites and website sign-ins stay saved.") },
        confirmButton = { TextButton({ clear = false; b.clearRecent() }) { Text("Clear") } },
        dismissButton = { TextButton({ clear = false }) { Text("Cancel") } })
}

@Composable
internal fun FavoriteSheet(b: Browser) {
    var label by remember { mutableStateOf(b.edit?.label ?: if (b.visible) b.title else "") }
    var address by remember { mutableStateOf(b.edit?.url ?: b.address.substringBefore('?').substringBefore('#')) }
    OutlinedTextField(label, { label = it.take(48) }, full, label={Text("Name")}, singleLine=true)
    OutlinedTextField(address, { address=it }, full, label={Text("Website")}, singleLine=true)
    Hint("Save a normal website address. Keep signed links and private tokens out of favorites.")
    Row(full,horizontalArrangement=stack) {
        if (b.edit!=null) Action("Remove", Modifier.weight(1f), danger=true) { b.deleteFavorite() }
        Action("Save", Modifier.weight(1f),primary=true) { b.saveFavorite(label,address) }
    }
}

@Composable
internal fun Devices(m: PhoneModel) {
    var host by remember { mutableStateOf("") }
    val activity = requireNotNull(LocalActivity.current)
    if (!m.lanAvailable) {
        Heading("Allow Nearby devices", 20)
        Action("Diagnostics", full) { m.diagnostics() }
        Hint("To find and pair with your TV, open Permissions → Nearby devices and choose Allow. Then return here.")
        Action("Open app settings",full,primary=true) { activity.startActivity(android.content.Intent(
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:" + activity.packageName))) }
        return
    }
    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { m.connect(it,true) }
    }
    if (m.pairing) {
        Heading(m.pairCode.ifBlank { "Connecting…" },32)
        Hint("Check that the same number is on the TV, then approve this phone with the TV remote.")
        Action("Cancel",full) { m.stopPairing() }
        return
    }
    if (m.connected) {
        Heading(m.state.optString("name","Connected TV"),19)
        val allow = m.state.optBoolean("allowNext")
        Action(if(allow) "Cancel · ${m.state.optInt("allowSeconds")}s" else "Allow next connection",
            full,primary=!allow) { m.access(if(allow) "close" else "allowNext") }
        Hint("Let one browser connect in the next two minutes. Use this only on a trusted network.")
        m.state.rows("requests").forEach { entry ->
            Text("Browser request · ${entry.optString("name")}")
            Row(full,horizontalArrangement=stack) {
                Action("Allow once",Modifier.weight(1f), primary=true) { m.access("approve",entry.getString("id")) }
                Action("Deny",Modifier.weight(1f)) { m.access("deny",entry.getString("id")) }
            }
        }
    } else if (m.problem.isNotEmpty()) Hint(m.problem,color=Rose)
    val showCheck = m.problem.isNotEmpty() || m.lastIssue != null
    if (showCheck) Action("Connection diagnostics", full) { m.diagnostics(host) }
    if (m.remembered.isNotEmpty()) {
        Heading("Paired",18)
        m.remembered.forEach { peer ->
            var forget by remember(peer.pin) { mutableStateOf(false) }
            Row(full,verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { m.select(peer); m.sheet = null }.padding(vertical=6.dp)) {
                    Text(peer.name, color=if (peer.pin == m.peer?.pin) Mint else White)
                    Hint(peer.host)
                }
                if (peer.pin == m.peer?.pin && !m.connected && m.problem.isNotEmpty()) {
                    TextButton({ m.select(peer) }) { Text("Retry") }
                }
                TextButton({forget=true},enabled=!m.uploading) {Text("Forget")}
            }
            if(forget) AlertDialog(onDismissRequest={forget=false}, title={ Text("Forget ${peer.name}?") },
                text={ Text("Any video streaming through this phone will stop.") },
                confirmButton={TextButton({forget=false;m.forget(peer)}) {Text("Forget")}},
                dismissButton={TextButton({forget=false}) {Text("Cancel")}})
        }
    }
    HorizontalDivider(color=Border)
    Heading("Pair a TV",19)
    Hint("Open Devices → Pair phone on your TV. Scan the pairing code or select a TV below.")
    Action("Scan pairing QR",full,primary=true,enabled=!m.uploading) {
        scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            .setOrientationLocked(false).setBeepEnabled(false).setPrompt("Scan Pair phone on the TV"))
    }
    m.nearby.forEach { (ip,name) ->
        if (m.remembered.none { it.host == ip })
            Action("$name · $ip",full) { m.connect(ip) }
    }
    OutlinedTextField(host, {host=it}, full, label={Text("TV address")}, placeholder={Text("192.168.1.20")},
        singleLine=true, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Uri, imeAction=ImeAction.Go),
        keyboardActions=KeyboardActions(onGo={m.connect(host)}))
    Action("Connect",full,enabled=host.isNotBlank() && !m.uploading) { m.connect(host) }
    if (!showCheck) Action("Connection diagnostics", full) { m.diagnostics(host) }
}

@Composable
private fun CacheLimitSetting(m: PhoneModel) {
    val gb = m.cacheLimit.gb
    var editing by remember { mutableStateOf(false) }
    Row(full.clickable { editing = true }.heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Video cache limit", Modifier.weight(1f))
        Hint("$gb GB", color = Mint)
        Icon(Icons.Default.Edit, "Edit video cache limit", Modifier.padding(start = 8.dp).size(20.dp), tint = Mint)
    }
    if (!editing) return

    var input by remember { mutableStateOf(TextFieldValue(gb, TextRange(0, gb.length))) }
    val limit = CacheLimit.parse(input.text)
    val focus = remember { FocusRequester() }
    fun save() {
        m.saveCacheLimit(limit ?: return)
        editing = false
    }
    AlertDialog(
        onDismissRequest = { editing = false },
        title = { Text("Video cache limit") },
        text = {
            Column(verticalArrangement = stack) {
                Hint("Shared across videos cached on this phone. A new limit applies to future downloads. Active streams keep playing.")
                OutlinedTextField(input, { input = it }, full.focusRequester(focus),
                    label = { Text("Cache size") }, suffix = { Text("GB") },
                    singleLine = true, isError = limit == null,
                    supportingText = { if (limit == null) Text("Enter a positive number with up to two decimal places.") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }))
                LaunchedEffect(Unit) { focus.requestFocus() }
            }
        },
        confirmButton = { TextButton(onClick = ::save, enabled = limit != null) { Text("Save") } },
        dismissButton = { TextButton({ editing = false }) { Text("Cancel") } }
    )
}

@Composable
private fun WaitForDownload(wait: Boolean, change: (Boolean) -> Unit) {
    Row(full.toggleable(wait, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Wait for complete download")
            Hint("For the manual Cache on phone route. Turn on for unreliable connections. Otherwise playback starts when buffered, or waits if the file requires it.")
        }
        Switch(checked = wait, onCheckedChange = null)
    }
}

@Composable
internal fun Settings(m: PhoneModel, b: Browser) {
    val activity = requireNotNull(LocalActivity.current)
    var confirm by remember { mutableStateOf(false) }
    MenuChoice("Playback route",m.defaultRoute,routes) {
        m.defaultRoute=it
        m.prefs.edit().putString("route",it).apply()
    }
    Hint("Automatic tries the TV first. Through phone needs this phone to stay reachable and may use mobile data.")
    Row(full.toggleable(m.automaticPage, role = Role.Switch, onValueChange = {
        m.automaticPage = it
        m.prefs.edit().putBoolean("automaticPage",it).apply()
    }), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Allow embedded player in Automatic")
            Hint("Share the original page URL with your paired TV so it can open the site if native playback fails. No phone cookies are sent to the TV.")
        }
        Switch(checked = m.automaticPage, onCheckedChange = null)
    }
    Row(full.toggleable(m.automaticCache, role = Role.Switch, onValueChange = {
        m.automaticCache = it
        m.prefs.edit().putBoolean("automaticCache", it).apply()
    }), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Allow caching in Automatic")
            Hint("After streaming fails, the phone may download the whole video within the cache limit. This can use mobile data.")
        }
        Switch(checked = m.automaticCache, onCheckedChange = null)
    }
    CacheLimitSetting(m)
    WaitForDownload(m.waitForComplete, m::saveWaitForComplete)
    Action("Stop phone streaming",full) { RelayService.stopAll(activity);m.alert("Phone streaming stopped.") }
    HorizontalDivider(color=Border)
    Row(full.toggleable(b.rememberPages, role = Role.Switch, onValueChange = b::rememberVisits),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Remember recent pages")
            Hint("Save up to $HISTORY_LIMIT pages on this phone. Turning this off clears the list.")
        }
        Switch(checked = b.rememberPages, onCheckedChange = null)
    }
    Action("Clear website data",full) { confirm=true }
    if(confirm) AlertDialog(onDismissRequest={confirm=false}, title={Text("Clear website data?")},
        text={Text("This clears recent pages, signs you out of websites and may interrupt streaming. Your favorites and TVs stay saved.")},
        confirmButton={TextButton({confirm=false;b.clear()}) {Text("Clear")}},
        dismissButton={TextButton({confirm=false}) {Text("Cancel")}})
    Heading("About & diagnostics",18)
    Hint(if(m.lanAvailable) "Local network access available" else "Nearby devices permission required")
    Hint(if(m.connected) "Connected to ${m.peer?.name} · ${m.peer?.host}" else "No TV connected")
    Action("Diagnostics",full) { m.diagnostics() }
    Action("Version & updates",full) { showUpdates(activity) { !m.uploading && !RelayService.inUse() } }
}

@Composable
private fun PlaybackActions(m: PhoneModel, source: Choice? = null, file: ChosenFile? = null) {
    if (!m.connected) {
        Action("Choose TV", full, primary=true) { m.sheet = Sheet.Devices }
        return
    }
    val activity = requireNotNull(LocalActivity.current)
    val alerts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun requestStopControl() {
        if ((file != null || source?.route in setOf("phone","ask","cache") ||
            (source?.route == "auto" && (source.video.page.isNotBlank() ||
                source.offerCache(m.state.optBoolean("cacheRecovery"), m.automaticCache)))) &&
            android.os.Build.VERSION.SDK_INT >= 33 &&
            activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
            !m.prefs.getBoolean("askedNotifications",false)) {
            m.prefs.edit().putBoolean("askedNotifications",true).apply()
            alerts.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val busy = m.busy
    val preference = m.state.optString("busyDefault","queue")
    val playFirst = !busy || preference == "play"
    val ask = busy && preference == "ask"
    Row(full,horizontalArrangement=stack) {
        val options = if (playFirst) listOf("play","queue") else listOf("queue","play")
        options.forEachIndexed { i, action ->
            val title = if(action=="queue") "Add to queue" else if(file!=null) "Stream from phone" else "Play now"
            Action(title,Modifier.weight(1f),primary=i==0&&!ask, enabled=m.able) {
                m.send(action, source, file, onlyIdle=action=="play"&&!busy)
                requestStopControl()
            }
        }
    }
    if (busy) TextButton({ m.send("next",source,file); requestStopControl() },enabled=m.able) { Text("Play next") }
}

@Composable
private fun Options(m: PhoneModel, choice: Choice, change: (Choice)->Unit) {
    val supportsPage = m.connected && m.state.optBoolean("embeddedPlayer")
    val page = choice.watchPage()
    val methods = buildMap {
        putAll(routes)
        if (supportsPage && page != null) put("embedded", "Embedded player")
        if (canCacheVideo(choice.video)) put("cache", "Cache on phone")
    }
    MenuChoice("Playback route", choice.route, methods) {
        change(choice.switchRoute(it))
    }
    if (choice.route == "embedded") {
        Hint("Open ${page?.host.orEmpty()} on TV and focus its player. Use the site's own quality and subtitle controls. Sends the page URL without phone cookies.")
        return
    }
    if (choice.route == "cache") {
        WaitForDownload(choice.waitForComplete ?: m.waitForComplete) { change(choice.copy(waitForComplete = it)) }
        if (choice.video.kind == "HLS")
            Hint("Caches one quality of a finite, unencrypted MPEG-TS playlist. Live streams and separate audio playlists need Through phone.")
        Hint("Keep this app open until sent and the phone connected during playback. Shared cache limit ${m.cacheLimit.gb} GB. Downloads may use mobile data.")
    }
    val available = choice.availablePlayers()
    MenuChoice("Player",choice.player,available + ("ask" to "Ask on TV")) { change(choice.copy(player=it)) }
    val autoCache = choice.offerCache(m.state.optBoolean("cacheRecovery"), m.automaticCache)
    val autoPage = choice.pageForTv(supportsPage, m.automaticPage) != null
    if (autoCache || autoPage) {
        Hint(buildString {
            append("Direct → through phone")
            if (autoCache) append(" → buffer on phone → wait for download")
            if (autoPage) append(" → embedded player")
            append(".")
        })
        if (autoCache) Hint("May download up to the shared ${m.cacheLimit.gb} GB limit, including over mobile data.")
        if (autoPage) Hint("Shares the page URL with this TV, without phone cookies.")
    }

    var expanded by remember { mutableStateOf(false) }
    Row(full.clickable { expanded=!expanded }.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
        Text("Quality & tracks", Modifier.weight(1f))
        Hint(choice.quality.ifBlank { "Auto" })
        Icon(if(expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,null,tint=Mint)
    }
    if(expanded) {
        MenuChoice("Maximum quality",choice.quality,linkedMapOf("" to "Auto","2160" to "2160p","1080" to "1080p","720" to "720p","480" to "480p")) {
            change(choice.copy(quality=it))
        }
        Row(full,horizontalArrangement=stack) {
            OutlinedTextField(choice.audio,{change(choice.copy(audio=it.take(12)))}, Modifier.weight(1f),
                label={Text("Audio")},placeholder={Text("en")},singleLine=true)
            OutlinedTextField(choice.captions,{change(choice.copy(captions=it.take(12)))},Modifier.weight(1f),
                label={Text("Captions")},placeholder={Text("es")},singleLine=true)
        }
        OutlinedTextField(choice.subtitle, { change(choice.copy(subtitle=it)) },full,label={Text("Public subtitle URL")},singleLine=true)
        Hint("Use language codes for embedded tracks, or add a public HTTPS subtitle link.")
    }
    if(choice.video.kind=="DASH") Hint("Live DASH requires Direct. Through phone supports clear, static presentations.")
}

@Composable
private fun SiteAction(m: PhoneModel, b: Browser, source: Video?) {
    val page = b.watchPage ?: return
    if (!b.visible || source != null && source.page != page.toString()) return
    if (!m.connected) {
        if (source == null) Action("Choose TV", full) { m.sheet = Sheet.Devices }
        return
    }
    if (!m.state.optBoolean("sitePlayer")) {
        Hint("Update ATVRelay on the TV to play the original page.")
        return
    }
    if (source == null && m.state.optBoolean("embeddedPlayer")) {
        val item = Video(page.toString(), page.host, "Page", page.toString())
        Heading("Embedded player", 18)
        Hint("Let ${page.host} play on the TV. Use the phone remote for controls or the D-pad.")
        PlaybackActions(m, Choice(item, "auto", "embedded"))
    }
    Action("Play page on TV", full, enabled = m.able) {
        if (page == b.watchPage && b.visible) m.control("site", page.toString(), id = "")
    }
    Hint("Open ${page.host} directly on TV and use the D-pad. Sends the page URL without phone cookies." +
        if (m.busy) " Replaces current playback." else "")
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun VideoSheet(m: PhoneModel,b: Browser) {
    if (m.videos.isEmpty()) {
        Hint("Tap Play on the page to find videos. Some sites, protected players and blob-only streams are unsupported.")
        SiteAction(m,b,null)
        Action("Open in browser",full) { b.external() }
        return
    }
    val context = LocalContext.current
    val selected = m.choice?.refreshed(m.videos) ?: m.choose(m.videos.first())
    Hint(if (m.connected) m.state.optString("name") + if(m.busy) " · Playing" else " · Ready"
        else "Select a TV to play")
    Column(full.heightIn(max=230.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        for (v in m.videos) key(v.url) {
            val chosen = v.url == selected.video.url
            Row(full.clip(RoundedCornerShape(16.dp)).background(if(chosen) Color(0xff1b3b45) else Panel)
                .combinedClickable(
                    onClick = { m.choice = m.choose(v) },
                    onLongClickLabel = "Copy video URL",
                    onLongClick = {
                        val clip = ClipData.newPlainText("Video URL", v.url)
                        // Stream URLs can contain temporary access tokens.
                        if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply {
                            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                        }
                        try {
                            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                            if (Build.VERSION.SDK_INT < 33) m.alert("Video URL copied")
                        } catch (_: SecurityException) {
                            m.alert("Clipboard access denied")
                        }
                    }
                ).padding(10.dp),
                verticalAlignment=Alignment.CenterVertically) {
                RadioButton(chosen, onClick=null)
                Column(Modifier.weight(1f).padding(start=12.dp)) {
                    Text(v.title,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Hint(v.details)
                }
            }
        }
    }
    Options(m,selected) { m.choice=it }
    PlaybackActions(m,selected)
    SiteAction(m,b,selected.video)
    if (m.uploading) {
        if (m.preparingCache) {
            Hint(m.progressLabel)
            Action("Cancel download",full) { m.cancel() }
        }
        if (m.cacheSize > 0) LinearProgressIndicator(
            progress = { (m.transferred / m.cacheSize.coerceAtLeast(1).toFloat()).coerceIn(0f,1f) }, modifier = full)
        else LinearProgressIndicator(modifier=full)
    }
}

@Composable
internal fun SendScreen(m: PhoneModel, b: Browser) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> m.pick(uri) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement=stack) {
        Heading("Send",32)
        if(!m.connected) Action("Choose TV", full, primary=true) { m.sheet=Sheet.Devices }
        val file = m.file
        if (file!=null) {
            Row(full.background(Tile,RoundedCornerShape(16.dp)).padding(15.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(file.name,fontWeight=FontWeight.Bold)
                    Hint(sizeLabel(file.length))
                }
                IconAction("Remove file",Icons.Default.Close,!m.uploading) { m.file=null }
            }
            if(file.playable) {
                Hint("Streaming or queuing needs your phone. Copy saves the file in the TV Inbox.")
                PlaybackActions(m,file=file)
            }
            Action(if(file.playable) "Copy to TV" else "Send to Inbox", full,primary=!file.playable,enabled=m.able) {
                m.send("send",local=file)
            }
            if(file.isApk) {
                Action("Install on TV",full,enabled=m.able) { m.send("install",local=file) }
                Hint("Android asks for confirmation on the TV. Only standalone APKs are supported.")
            }
        } else {
            OutlinedTextField(m.sendText, {m.sendText=it.take(16000)},full,enabled=!m.uploading,
                placeholder={Text("Paste a link or text")},minLines=3,maxLines=6,shape=RoundedCornerShape(18.dp))
            val raw = m.sendText.trim()
            val url = raw.toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty()
                && raw.none { c -> c.isWhitespace() } }
            if (url!=null && url.isHttps) {
                val media = url.mediaKind()
                var more by remember(raw) { mutableStateOf(false) }
                if(media==null) {
                    Action("Browse to find videos",full,primary=true) {b.browse(raw)}
                    TextButton({more=!more}) {Text(if (more) "Hide playback" else "Play as a direct video link")}
                }
                if(media!=null || more) {
                    var choice by remember(raw) {
                        mutableStateOf(m.choose(Video(raw,url.pathSegments.last().ifBlank { url.host }, media ?: "Video")))
                    }
                    PlaybackActions(m,choice)
                    Options(m,choice) { choice=it }
                }
            }
            if(raw.isNotBlank()) {
                Action("Send to Inbox",full,primary=url==null,enabled=m.able) { m.send("send",input=raw) }
                if(url!=null) Row(full,horizontalArrangement=stack) {
                    Action("Open on TV",Modifier.weight(1f),enabled=m.able) { m.send("open",input=raw) }
                    if(url.isHttps) Action("Download to TV",Modifier.weight(1f),enabled=m.able) { m.send("download",input=raw) }
                }
            }
            HorizontalDivider(color=Border)
            Action("Choose a file", full, primary=raw.isBlank(), enabled=!m.uploading) { pick.launch(arrayOf("*/*")) }
            Hint("You can also use Android Share from your browser or Files app.")
        }
        m.receipt?.let { receipt ->
            HorizontalDivider(color=Border)
            Hint("Latest transfer")
            Text(receipt.optString("title"),maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold)
            Hint(receiptText(receipt),color=if(receipt.optString("status")=="failed") Rose else Mint)
            if (receipt.optString("status") in listOf("receiving","downloading")) {
                Hint("${sizeLabel(receipt.optLong("bytes"))} of ${sizeLabel(receipt.optLong("size"))}")
                TextButton(m::cancelDownload) { Text("Cancel transfer") }
            }
        }
    }
}
