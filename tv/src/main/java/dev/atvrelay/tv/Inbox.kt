package dev.atvrelay.tv

import dev.atvrelay.protocol.safeGet
import dev.atvrelay.protocol.sitePage
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONObject
import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption


internal const val MAX_BYTES = 8L*1024*1024*1024
private const val RESERVE = 100L*1024*1024
internal val plays = setOf("play","queue","next")

internal class Entry(val data:JSONObject) {
    val id = data.getString("id")
    val title get()=data.optString("title")
    val kind get()=data.optString("kind")
    val owner get()=data.optString("owner")
    val action get()=data.optString("action")
    val file get()=data.optString("path").takeIf(String::isNotEmpty)?.let(::File)
    val apk get()=file?.extension=="apk"
    val busy get()=status in listOf("receiving","downloading")
    val status get()=data.getString("status")
    val visible get()=data.optBoolean("visible")
    @Volatile var bytes=data.optLong("bytes")
    @Volatile var expected=data.optLong("size")
    @Volatile var cancelled=false
    @Volatile var stream:InputStream?=null
    fun receipt()=obj("id" to id,"title" to title,"status" to status,"bytes" to bytes,"size" to expected,
        "message" to data.optString("message"))
}

// Persist the receipt before dispatching any side effect. The record never contains
// a relay credential, installer intent or network source from a play command.
internal class Inbox(val root:File) {
    private val records=File(root,"records").apply { mkdirs() }
    private val files=File(root,"inbox").apply { mkdirs() }
    private val staging=File(root,"staging").apply { mkdirs() }
    val entries = linkedMapOf<String,Entry>()
    private val operations=mutableMapOf<String,Entry>()
    init {
        staging.listFiles()?.forEach { it.delete() }
        records.listFiles()?.filter { it.extension=="json" }?.sortedBy { it.lastModified() }?.forEach { f ->
            runCatching {
                val e=Entry(JSONObject(f.readText()))
                track(e)
                if (e.busy || e.status=="dispatching") {
                    val complete=e.file?.exists()==true
                    e.data.put("visible",complete)
                    update(e,if (complete) "received" else "failed","Interrupted. Check TV before retrying.")
                }
            }
        }
    }
    private fun track(e:Entry) {
        entries[e.id]=e
        operations[e.data.getString("op")]=e
    }
    fun save(e:Entry) {
        val f=File(records,e.id+".tmp")
        f.writeText(e.data.toString())
        Files.move(f.toPath(),File(records,e.id+".json").toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
    }
    fun update(e:Entry,status:String,message:String="") {
        e.data.put("status",status).put("message",message).put("bytes",e.bytes).put("size",e.expected)
        save(e)
    }
    fun owned(id:String,client:Client):Entry =
        entries[id]?.takeIf { it.owner==client.id } ?: fail(404,"No matching receipt")

    fun submit(client:Client,body:JSONObject,peer:String, dispatch:(Entry,JSONObject)->Unit):Entry {
        val op=body.optString("operationId")
        require(op.length in 8..100)
        val key=(client.id+":"+op).digest()
        val fingerprint=body.toString().digest()
        operations[key]?.let {
            if (it.data.optString("fingerprint")!=fingerprint) fail(409,"Operation already used for a different request")
            return it
        }
        val kind=body.getString("kind")
        val action=body.getString("action")
        val url=body.optString("url")
        val address=url.toHttpUrlOrNull()
        val route=body.optString("route","auto")
        val page=if (body.has("page")) {
            if (!client.trusted || action !in plays || kind !in setOf("page","url"))
                fail(403,"Pair a phone to open a page")
            require(route=="auto" && kind=="url" || route=="embedded" && kind=="page")
            sitePage(body.opt("page") as? String ?: "") ?: fail(400,"Choose a public HTTPS page.")
        } else null
        require(route in setOf("auto","direct","phone","ask") || route=="embedded" && page!=null)
        val downloadName=address?.pathSegments?.lastOrNull()?.substringAfterLast('/')?.titleText().orEmpty()
        val title=if (kind=="page") requireNotNull(page).host
            else if (kind=="url" && action in setOf("install","download") && downloadName.isNotEmpty()) downloadName
            else body.optString("title").titleText().ifEmpty { address?.host ?: "Received item" }
        val mime=body.optString("mime").take(128).takeIf { Regex("[A-Za-z0-9.+_-]+/[A-Za-z0-9.+_-]+").matches(it) }.orEmpty()
        val apk=title.endsWith(".apk",true)
        val size=body.optLong("size")
        when(kind) {
            "file" -> {
                require(action=="send" || action=="install" && apk)
                require(size in 0..MAX_BYTES)
                capacity(size)
            }
            "text" -> require(action=="send" && body.getString("text").length in 1..16000)
            "url" -> {
                require(action in plays || action in listOf("send","open","download") || (action=="install" && apk))
                require(address!=null && address.username.isEmpty() && address.password.isEmpty())
                if (!address.isHttps && action !in listOf("send","open")) fail(400,"Use a public HTTPS link")
            }
            "page" -> require(url.isEmpty() && !body.has("relay") && !body.has("subtitle") &&
                body.optString("player")=="auto")
            "stream" -> require(action in plays && body.has("relay") && client.trusted)
            else -> fail(400,"Unsupported item")
        }
        if (body.has("relay")) {
            if (!client.trusted || action !in plays) fail(403,"Relay requires a paired phone")
            val relay=body.getJSONObject("relay")
            val u=relay.getString("url").toHttpUrlOrNull()
            require(u!=null && u.host==peer && u.isHttps && u.port==8846 && u.username.isEmpty() && u.password.isEmpty())
            require(relay.getString("token").length in 16..200 && relay.getString("pin").startsWith("sha256/"))
        }
        val player=body.optString("player","auto")
        require(player in listOf("auto","exo","mpv","external","ask",""))
        val id=uuid()
        val record=obj("id" to id,"owner" to client.id,"op" to key,"fingerprint" to fingerprint,
            "title" to title,"kind" to kind,"action" to action,"status" to "dispatching","mime" to mime,
            "created" to System.currentTimeMillis(),"size" to if(kind=="file") size else 0)
        if (kind=="text") record.put("text",body.getString("text"))
        if (kind=="url" && action !in plays) record.put("url",url)
        val e=Entry(record)
        if (entries.size>=1024) {
            val obsolete = entries.values.filter { !it.visible && !it.busy && it.status!="waiting" &&
                it.data.optLong("created") < System.currentTimeMillis()-7L*86400000 }.take(256)
            obsolete.forEach {
                operations.remove(it.data.getString("op"))
                entries.remove(it.id)
                File(records,it.id+".json").delete()
            }
        }
        if (entries.values.count { it.visible }>=4000) fail(507,"Inbox full. Clear completed items.")
        if (entries.size>=12000) fail(429,"Receipt limit reached. Try later.")
        if (kind=="file" && entries.values.count { it.status=="upload" && it.owner==client.id }>=12)
            fail(429,"Finish pending files before adding more.")
        save(e)
        track(e)
        runCatching {
            when {
                kind=="file" -> update(e,"upload")
                action=="download" || action=="install" -> dispatch(e,record)
                action in plays -> {
                    // Pass only the curated fields. In particular, a caller cannot select
                    // an arbitrary local path or an external application package.
                    val item=obj("id" to id,"kind" to kind,"title" to title,"mime" to mime,"action" to action)
                    for (k in listOf("url","relay","player","route","subtitle","quality","audio","captions","ifIdle"))
                        if (body.has(k)) item.put(k,body.get(k))
                    if (page!=null) item.put("page",page.toString())
                    dispatch(e,item)
                }
                else -> {
                    record.put("visible",true)
                    update(e,"received")
                    if (action=="open") dispatch(e,record)
                }
            }
        }.onFailure { update(e,"failed",(it as? Problem)?.message ?: "Action unavailable. Check TV.") }
        return e
    }
    private fun capacity(size:Long) {
        val active=entries.values.filter { it.busy }
        if (active.size>=3) fail(429,"Three transfers already active")
        if (files.usableSpace-RESERVE-active.sumOf { (it.expected-it.bytes).coerceAtLeast(0) } < size)
            fail(507,"Not enough TV storage")
    }
    fun begin(e:Entry,upload:Boolean) {
        check(!e.busy && !e.visible)
        capacity(e.expected)
        e.cancelled=false
        e.bytes=0
        val ext = e.title.substringAfterLast('.', "").lowercase().takeIf { it.matches(Regex("[a-z0-9]{1,10}")) } ?: "bin"
        e.data.put("path",File(files,e.id+"."+ext).absolutePath)
        update(e, if(upload) "receiving" else "downloading")
    }
    // Runs on the IO dispatcher. Finalization and deciding what to do next
    // happen back on the receiver dispatcher.
    fun copy(e:Entry, input:InputStream, expected:Long) {
        val part=File(staging,e.id+".part")
        try {
            require(expected in -1..MAX_BYTES)
            if (expected>files.usableSpace-RESERVE) throw IOException("Insufficient space")
            e.expected=expected
            e.stream=input
            FileOutputStream(part).use { out ->
                val buf=ByteArray(65536)
                var checkAt=0L
                while (true) {
                    if (e.cancelled) throw IOException("Cancelled")
                    val n=input.read(buf)
                    if (n<0) break
                    if (e.bytes>=checkAt) {
                        if (files.usableSpace<=RESERVE) throw IOException("Insufficient space")
                        checkAt=e.bytes+4194304
                    }
                    if (e.bytes+n>MAX_BYTES || expected>=0 && e.bytes+n>expected) throw IOException("Length mismatch")
                    out.write(buf,0,n)
                    e.bytes+=n
                }
                if (expected>=0 && e.bytes!=expected) throw EOFException()
                out.fd.sync()
            }
            if (e.cancelled) throw IOException()
            Files.move(part.toPath(),requireNotNull(e.file).toPath(),StandardCopyOption.ATOMIC_MOVE)
        } finally { e.stream=null; part.delete() }
    }
    fun download(e:Entry) {
        safeGet(Request.Builder().url(e.data.getString("url")).build()).use { r ->
            if (r.code!=200) throw IOException("HTTP "+r.code)
            val body=requireNotNull(r.body)
            copy(e,body.byteStream(),body.contentLength())
        }
    }
    fun complete(e:Entry,error:Throwable?) {
        if (error!=null) {
            update(e,if(e.cancelled) "cancelled" else "failed",
                if(e.cancelled) "Cancelled" else "Transfer interrupted or unavailable. Check link and free space.")
        } else {
            e.data.put("visible",true)
            e.data.remove("url")
            update(e,"received")
        }
    }
    fun cancel(e:Entry) {
        if (e.busy) {
            e.cancelled=true
            val stream=e.stream
            if (stream!=null) Thread { runCatching { stream.close() } }.start()
        } else if (e.status=="upload") update(e,"cancelled","Cancelled")
    }
    fun delete(e:Entry):Boolean {
        if (!e.visible || e.busy) return false
        if (e.file?.let { it.exists() && !it.delete() }==true) return false
        listOf("path","text","url","title","cleanup").forEach(e.data::remove)
        e.data.put("visible",false)
        update(e,"removed","Removed on TV")
        return true
    }
}
