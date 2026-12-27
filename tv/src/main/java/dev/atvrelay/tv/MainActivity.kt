package dev.atvrelay.tv

import android.content.*
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Bundle
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import dev.atvrelay.protocol.*
import dev.atvrelay.tv.player.Playback
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.io.File
import java.net.InetAddress

class MainActivity : ComponentActivity() {
    private lateinit var receiver:Tv
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        receiver=Tv(this)
        setContent { Television(receiver) }
    }
    override fun onStart() { super.onStart(); receiver.start() }
    override fun onResume() { super.onResume(); receiver.installer.resume() }
    override fun onStop() { receiver.stop(); super.onStop() }
    override fun onDestroy() { receiver.release(); super.onDestroy() }
}

internal class Tv(val activity:MainActivity) : Receiver {
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    override val dispatcher=Dispatchers.Main.immediate
    private val prefs=activity.getSharedPreferences("television",0)
    override var name by mutableStateOf(prefs.getString("name",null) ?: Build.MODEL.ifBlank { "Android TV" })
    var engine by mutableStateOf(prefs.getString("player","auto")!!)
    var busy by mutableStateOf(prefs.getString("busy","queue")!!)
    var external by mutableStateOf(prefs.getString("external","")!!)
    val navigation=TvNavigation(activity)
    val playback=Playback(activity)
    var site by mutableStateOf<okhttp3.HttpUrl?>(null)
        private set
    fun closeSite() { site=null }
    override fun openSite(url:okhttp3.HttpUrl) {
        if (installerBusy || !activity.hasWindowFocus() || !active)
            fail(409,"Return to ATVRelay on the TV and try again.")
        if (site==url) return
        playback.background()
        site=url
        changed()
    }
    override val inbox=Inbox(activity.filesDir)
    val installer=Installer(this)
    override val access=Access(prefs.all.filterKeys { it.startsWith("trust.") }.mapKeys { it.key.drop(6) }.mapValues { it.value.toString() },
        { pairs ->
            val edit=prefs.edit()
            prefs.all.keys.filter { it.startsWith("trust.") }.forEach(edit::remove)
            pairs.forEach { (id,label) -> edit.putString("trust.$id",label) }
            edit.apply()
        })
    @Volatile override var active=false
    private val lock=Mutex()
    private var runner:Job?=null
    private val nsd=activity.getSystemService(NsdManager::class.java)
    private var registration:NsdManager.RegistrationListener?=null
    var ip by mutableStateOf("")
    var pin by mutableStateOf("")
    var status by mutableStateOf("Connecting…")
    var tick by mutableIntStateOf(0)
    var screen by mutableStateOf("Home")
    var selected by mutableStateOf("")
    var notice by mutableStateOf("")
    private var noticeJob:Job?=null
    var installerBusy by mutableStateOf(false)
    val list get()=inbox.entries.values.filter { it.visible || it.busy }.sortedByDescending { it.data.optLong("created") }
    fun announce(text:String) {
        notice=text
        noticeJob?.cancel()
        noticeJob=scope.launch { delay(4200); notice="" }
    }
    fun safe(action:()->Unit) { try { action() } catch (e:Exception) { announce((e as? Problem)?.message ?: "Action unavailable. Try again.") } }
    fun settings() {
        prefs.edit().putString("name",name).putString("player",engine).putString("busy",busy).putString("external",external).apply()
        if (active) advertise()
    }
    private fun unpublish() {
        registration?.let { runCatching { nsd.unregisterService(it) } }
        registration=null
    }
    private fun advertise() {
        unpublish()
        val listener=object:NsdManager.RegistrationListener {
            override fun onRegistrationFailed(s:NsdServiceInfo,code:Int) {}
            override fun onUnregistrationFailed(s:NsdServiceInfo,code:Int) {}
            override fun onServiceRegistered(s:NsdServiceInfo) {}
            override fun onServiceUnregistered(s:NsdServiceInfo) {}
        }
        runCatching {
            nsd.registerService(NsdServiceInfo().apply {
                serviceName=name
                serviceType="_atvrelay._tcp."
                port=8845
                setAttribute("v","1")
            },NsdManager.PROTOCOL_DNS_SD,listener)
            registration=listener
        }
    }
    fun start() {
        if (runner?.isActive==true) return
        if (!activity.canUseLan()) {
            record(Event.PERMISSION_DENIED)
            status="Allow Nearby devices in app settings"
            return
        }
        status="Starting receiver…"
        runner=scope.launch {
            lock.withLock {
                while(isActive) {
                    val addr=runCatching { lanIp(activity) }.getOrDefault("")
                    if (addr.isBlank()) {
                        if (status != "Connect the TV to Wi-Fi or Ethernet") record(Event.LAN_UNAVAILABLE)
                        status="Connect the TV to Wi-Fi or Ethernet"
                        delay(2200)
                        continue
                    }
                    status="Starting receiver…"
                    try {
                        val identity=withContext(Dispatchers.IO) { Identity.load(activity) }
                        val api=Api(this@Tv,addr,identity.pin)
                        val server=localServer(addr,8845,identity,true) { api.install(this) }
                        try {
                            withContext(Dispatchers.IO) { server.start(wait=false) }
                            record(Event.RECEIVER_READY)
                            active=true
                            pin=identity.pin
                            ip=addr
                            status="Ready"
                            advertise()
                            while(isActive && addr==lanIp(activity)) {
                                access.expire()
                                changed()
                                delay(1000)
                            }
                        } finally {
                            if (active) record(Event.RECEIVER_STOPPED)
                            active=false
                            if (isActive) status="Starting receiver…"
                            ip=""
                            unpublish()
                            access.end()
                            withContext(NonCancellable+Dispatchers.IO) { runCatching { server.stop(350,2500) } }
                        }
                    } catch (cancel:CancellationException) { throw cancel }
                    catch (e:Throwable) {
                        record(Event.RECEIVER_FAILED)
                        recordFailure(e)
                        status="Receiver unavailable · retrying"
                        delay(4000)
                    }
                }
            }
        }
    }
    fun stop() {
        if (active) record(Event.RECEIVER_STOPPED)
        active=false
        status="Receiver paused"
        ip=""
        runner?.cancel()
        runner=null
        access.end()
        unpublish()
        closeSite()
        playback.background()
    }
    fun release() { installer.detach(); playback.release(); scope.cancel() }
    override fun changed() { tick++ }
    override fun asset(name:String)=activity.assets.open(name).use { it.readBytes() }
    override fun snapshot()=playback.state().put("busyDefault",busy).put("playerDefault",engine).apply {
        if (site!=null) {
            // Never advertise the watch URL, site session or a native player left on pause.
            put("current","").put("title","Site player").put("player","site").put("route","direct")
            put("busy",true).put("playing",false).put("volume",-1).put("message","")
            put("position",0).put("duration",0).put("seekable",false)
            put("supportsDirect",false).put("supportsRelay",false).put("needsPhone",false)
        }
    }
    override fun navigate(key:DpadKey) {
        if (installerBusy || (site==null && !playback.visible && access.pending.isNotEmpty()))
            fail(409,"Use the TV remote for this prompt.")
        navigation.press(key)
    }
    override fun control(command:JSONObject) {
        if (site!=null && command.optString("command") !in setOf("up","down","first","remove","clear","undo","start"))
            fail(409,"Use the D-pad for the site player.")
        playback.command(command)
        if (playback.visible) closeSite()
        changed()
    }
    override fun dispatch(e:Entry,item:JSONObject) {
        when(val action=item.optString("action")) {
            in plays -> {
                if (!active || installerBusy) fail(409,"TV is busy")
                if (item.optBoolean("ifIdle") && snapshot().optBoolean("busy")) fail(409,"TV already playing. Choose Play now or Add to queue.")
                submit(item)
                if (action!="play") inbox.update(e,"queued")
                else {
                    inbox.update(e,"starting","Play requested")
                    scope.launch {
                        repeat(90) {
                            delay(500)
                            val current=playback.state()
                            when {
                                current.optString("current")!=e.id -> inbox.update(e,"stopped","Playback changed")
                                current.optBoolean("outputActive") -> inbox.update(e,"playing")
                                current.optString("player")=="embedded" && !current.optBoolean("canControl") ->
                                    inbox.update(e,"opened","Opened embedded player. Use Remote on your phone.")
                                current.optString("player")=="external" -> inbox.update(e,"opened","Sent to external player")
                                current.optString("player").isEmpty() && current.optString("message").isNotBlank() ->
                                    if (e.data.optString("message")!=current.optString("message"))
                                        inbox.update(e,"waiting",current.optString("message"))
                                !playback.visible -> inbox.update(e,"stopped","Playback stopped")
                                else -> return@repeat
                            }
                            if(e.status!="waiting") return@launch
                        }
                        inbox.update(e,"stopped","Check playback on the TV")
                    }
                }
            }
            "download","install" -> {
                inbox.begin(e,false)
                scope.launch {
                    val err=runCatching { withContext(Dispatchers.IO) { inbox.download(e) } }.exceptionOrNull()
                    inbox.complete(e,err)
                    if(err==null) uploaded(e) else announce("Download failed · check link and storage")
                    changed()
                }
            }
            "open" -> open(e,true)
        }
    }
    fun submit(item:JSONObject) {
        val useDefault=item.optString("player").isEmpty()
        if (useDefault) {
            item.put("player",engine)
            if (engine=="external") item.put("externalPackage",external)
        }
        playback.submit(item)
        if (playback.visible) closeSite()
    }
    override fun uploaded(e:Entry) {
        announce("Received · "+e.title)
        if(e.action=="install" && e.apk) {
            if (active && site==null && !playback.visible && !installerBusy && activity.hasWindowFocus()) installer.start(e)
            else inbox.update(e,"waiting","Open Inbox on TV to install")
        }
        changed()
    }
    fun localPlay(e:Entry,action:String) {
        val item=obj("title" to e.title,"action" to action,"kind" to e.kind,"mime" to mime(e),
            "id" to uuid(),"url" to e.data.optString("url"),"path" to e.file?.absolutePath)
        submit(item)
        if(action!="play") announce("Added to queue")
    }
    fun mime(e:Entry):String = MimeTypeMap.getSingleton().getMimeTypeFromExtension(e.file?.extension)
        ?: e.data.optString("mime").ifEmpty { "application/octet-stream" }
    fun download(e:Entry) {
        val c=Client("local","TV",false,0)
        inbox.submit(c,obj("kind" to "url","url" to e.data.getString("url"),"title" to e.title,
            "operationId" to uuid(),"action" to "download"),"",::dispatch)
        announce("Downloading…")
    }
    fun open(e:Entry,requested:Boolean=false) {
        if (requested && (site!=null || playback.visible || installerBusy)) {
            inbox.update(e,"waiting","Open from Inbox on TV")
            return
        }
        scope.launch {
            try {
                val intent=Intent(Intent.ACTION_VIEW)
                val file=e.file
                if (file!=null) {
                    require(!e.apk && !mime(e).contains("package-archive"))
                    intent.setDataAndType(FileProvider.getUriForFile(activity,"dev.atvrelay.tv.files",file),mime(e))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } else {
                    val url=e.data.getString("url").toHttpUrl()
                    require(url.username.isBlank() && url.password.isBlank())
                    withContext(Dispatchers.IO) { publicClient().dns.lookup(url.host) }
                    intent.data=Uri.parse(url.toString())
                    intent.addCategory(Intent.CATEGORY_BROWSABLE)
                }
                require(active && !installerBusy)
                activity.startActivity(Intent.createChooser(intent,"Open with"))
                inbox.update(e,"opened","Sent to Android")
            } catch (_:Exception) {
                inbox.update(e,"failed","Could not open on TV")
                announce("Could not open. Check the address or installed apps.")
            }
        }
    }
    fun canDelete(e:Entry)=!e.busy && e.visible && !installer.uses(e) && e.file?.let { !playback.uses(it.absolutePath) }!=false
    fun delete(ids:List<String>) {
        val count=ids.mapNotNull { inbox.entries[it] }.count { canDelete(it) && inbox.delete(it) }
        announce(if (count==ids.size) "Removed $count" else "Removed $count · skipped "+(ids.size-count))
        changed()
    }
}
