package dev.atvrelay.tv

import dev.atvrelay.protocol.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*
import org.json.JSONObject
import org.json.JSONException
import java.util.concurrent.Semaphore

internal interface Receiver {
    val inbox:Inbox
    val access:Access
    val name:String
    val active:Boolean
    val dispatcher:CoroutineDispatcher
    fun snapshot():JSONObject
    fun control(command:JSONObject)
    fun navigate(key:DpadKey)
    fun openSite(url:okhttp3.HttpUrl)
    fun dispatch(e:Entry,item:JSONObject)
    fun changed()
    fun uploaded(e:Entry)
    fun asset(name:String):ByteArray
    fun disconnect(user:String) {
        access.forget(user)
        inbox.entries.values.filter { it.owner==user && it.busy }.forEach(inbox::cancel)
    }
}

internal class Api(private val tv:Receiver,private val address:String, private val pin:String) {
    private val commands=linkedMapOf<String,String>()
    private val slots=Semaphore(16)
    private val itemPath=Regex("/v1/items/([a-f0-9-]{36})(?:/(content|cancel))?")
    private val assets=mapOf("/" to "index.html","/app.js" to "app.js","/style.css" to "style.css")

    fun install(application:Application) = application.routing {
        route("/{path...}") {
            handle {
                if (!slots.tryAcquire()) {
                    call.respond(HttpStatusCode.TooManyRequests)
                    return@handle
                }
                try {
                    handleRequest(call)
                } catch (e:Exception) {
                    if (e is CancellationException) throw e
                    if (!call.response.isCommitted) {
                        val status=when(e) {
                            is Problem -> e.status
                            is IllegalArgumentException, is JSONException -> 400
                            else -> 500
                        }
                        val message=(e as? Problem)?.message ?: if(status==400) "Invalid request or unavailable action" else "Receiver error. Check TV."
                        call.respondText(obj("error" to message).toString(),ContentType.Application.Json,HttpStatusCode.fromValue(status))
                    }
                } finally { slots.release() }
            }
        }
    }
    private suspend fun handleRequest(call:ApplicationCall) {
        val req=call.request
        val path=req.uri.substringBefore('?')
        val method=req.httpMethod.value
        val port=req.local.localPort
        val secure=port==8845
        if (secure && path=="/v1/pair" && method=="POST") record(Event.PAIR_REQUEST)
        val host="$address:$port"
        val peer=req.local.remoteAddress
        if (!tv.active || !isLan(peer) && !(peer=="127.0.0.1" && address==peer) || req.headers["Host"]!=host)
            fail(403,"Unavailable")
        val origin=req.headers["Origin"]
        if (origin!=null && (secure || origin!="http://$host")) fail(403,"Wrong origin")
        call.response.header("Cache-Control","no-store")
        call.response.header("X-Content-Type-Options","nosniff")
        call.response.header("Content-Security-Policy","default-src 'self'; frame-ancestors 'none'; object-src 'none'; base-uri 'none'; form-action 'self'")
        call.response.header("Referrer-Policy","no-referrer")
        val asset=assets[path]
        if (asset!=null && method=="GET" && !secure) {
            val bytes=withContext(Dispatchers.IO) { tv.asset(asset) }
            val type=when(asset) { "app.js" -> "application/javascript"; "style.css" -> "text/css"; else -> "text/html" }
            call.respondBytes(bytes,ContentType.parse("$type; charset=utf-8"))
            return
        }
        if (path!="/v1/info" && req.headers["X-ATVRelay"]!="1") fail(403,"Missing request header")
        if (!secure && method!="GET" && origin!="http://$host") fail(403,"Missing origin")
        val body=if (method=="POST") {
            if (req.contentLength() !in 1L..65536L || req.headers["Transfer-Encoding"]!=null ||
                !req.contentType().match(ContentType.Application.Json)) fail(400,"Small JSON body required")
            withContext(Dispatchers.IO) {
                val length=req.contentLength()!!.toInt()
                val data=ByteArray(length)
                java.io.DataInputStream(call.receiveStream()).use { it.readFully(data) }
                JSONObject(String(data,Charsets.UTF_8))
            }
        } else JSONObject()
        val bearer=req.headers["Authorization"].orEmpty().takeIf { it.startsWith("Bearer ") }?.drop(7).orEmpty()
        val result = withContext(tv.dispatcher) {
            if (!tv.active) fail(503,"Reopen ATVRelay on TV")
            when {
                path=="/v1/info" && method=="GET" -> obj("name" to tv.name,"version" to 1,"pin" to pin)
                method=="POST" && path==(if (secure) "/v1/pair" else "/v1/visits") ->
                    tv.access.join(body,secure,peer,pin).put("name",tv.name).also { tv.changed() }
                method=="POST" && path=="/v1/poll" -> tv.access.poll(body.getString("pending"),secure,peer).put("name",tv.name)
                else -> {
                    val client=tv.access.auth(bearer,secure,method!="GET")
                    when {
                        path=="/v1/state" && method=="GET" -> state(client)
                        path=="/v1/leave" && method=="POST" && !secure -> { tv.disconnect(client.id); tv.changed(); obj("ok" to true) }
                        path=="/v1/control" && method=="POST" -> {
                            if (body.optString("command")=="focus" && !client.trusted)
                                fail(403,"Pair a phone to change the player view")
                            if (body.optString("command") in setOf("route","method") &&
                                (!secure || tv.inbox.entries[body.optString("id")]?.owner!=client.id))
                                fail(403,"Select this route on the source phone")
                            val op=body.getString("operationId")
                            require(op.length in 8..100)
                            val key=client.id+":"+op
                            val digest=body.toString().digest()
                            if (key in commands && commands[key]!=digest) fail(409,"Conflicting command")
                            if (key !in commands) {
                                if (body.optString("command")=="site") {
                                    if (!secure || !client.trusted) fail(403,"Pair a phone to open a site")
                                    val url=sitePage(body.opt("value") as? String ?: "")
                                        ?: fail(400,"Choose a public HTTPS page.")
                                    tv.openSite(url)
                                } else if (body.optString("command")=="dpad") {
                                    if (!secure || !client.trusted) fail(403,"Pair a phone to navigate")
                                    val button=DpadKey.entries.find { it.wire==body.opt("value") }
                                        ?: fail(400,"Unknown D-pad button")
                                    tv.navigate(button)
                                } else {
                                    try { tv.control(body) } catch (_:IllegalArgumentException) { fail(409,"Playback changed. Refresh and retry.") }
                                }
                                commands[key]=digest
                                if(commands.size>4096) commands.remove(commands.keys.first())
                            }
                            state(client)
                        }
                        path=="/v1/access" && method=="POST" && secure -> {
                            val cmd=body.getString("command")
                            when(cmd) {
                                "approve","deny" -> tv.access.decide(body.getString("id"),cmd=="approve",false)
                                "allowNext","close" -> tv.access.allow(cmd=="allowNext")
                                "forget" -> tv.disconnect(client.id)
                                else -> fail(400,"Invalid access request")
                            }
                            tv.changed()
                            if(cmd=="forget") obj("ok" to true) else state(client)
                        }
                        path=="/v1/items" && method=="POST" -> {
                            val entry=tv.inbox.submit(client,body,peer,tv::dispatch)
                            tv.changed()
                            entry.receipt()
                        }
                        else -> {
                            val (_,id,op)=itemPath.matchEntire(path)?.groupValues ?: fail(404,"Unknown request")
                            val e=tv.inbox.owned(id,client)
                            when {
                                method=="GET" && op=="" -> Unit
                                method=="POST" && op=="cancel" -> tv.inbox.cancel(e)
                                method=="PUT" && op=="content" -> {
                                    if (e.kind!="file" || req.contentLength()!=e.expected || req.headers["Transfer-Encoding"]!=null)
                                        fail(400,"Wrong upload size")
                                    if(e.status in listOf("upload","failed") && !e.visible) {
                                        tv.inbox.begin(e,true)
                                        tv.changed()
                                        val failure=runCatching {
                                            withContext(Dispatchers.IO) { call.receiveStream().use { tv.inbox.copy(e,it,e.expected) } }
                                        }.exceptionOrNull()
                                        tv.inbox.complete(e,failure)
                                        if (failure==null) tv.uploaded(e)
                                    }
                                }
                                else -> fail(405,"Method unavailable")
                            }
                            tv.changed()
                            e.receipt()
                        }
                    }
                }
            }.toString()
        }
        call.respondText(result,ContentType.Application.Json)
    }
    private fun state(c:Client)=tv.access.state(tv.snapshot().put("name",tv.name),c).apply {
        if (c.trusted) put("sourcePhone",tv.inbox.entries[optString("current")]?.owner==c.id)
    }
}
