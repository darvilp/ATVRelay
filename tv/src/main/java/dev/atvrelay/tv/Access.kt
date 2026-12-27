package dev.atvrelay.tv

import dev.atvrelay.protocol.Event
import dev.atvrelay.protocol.record
import dev.atvrelay.protocol.pairCode
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

internal fun obj(vararg fields: Pair<String,Any?>) = JSONObject().apply {
    fields.forEach { (k,v) -> if (v != null) put(k,v) }
}
internal fun String.titleText() = replace(Regex("[\\p{Cntrl}\\p{Cf}]")," ").trim().take(150)
internal fun String.digest() = Base64.getUrlEncoder().withoutPadding().encodeToString(
    java.security.MessageDigest.getInstance("SHA-256").digest(toByteArray()))
private val random = SecureRandom()
internal fun secret() = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24).also(random::nextBytes))
internal fun uuid() = UUID.randomUUID().toString()
internal class Problem(val status:Int,override val message:String) : RuntimeException(message)
internal fun fail(status:Int,message:String):Nothing = throw Problem(status,message)

internal data class Client(val id:String, val name:String, val trusted:Boolean, var last:Long)
internal data class Join(val id:String, val name:String, val native:Boolean, val code:String, val source:String,
    val expires:Long, val op:String, val poll:String=secret(), var grant:String?=null, var rejected:Boolean=false)

// Mutated only on the receiver dispatcher. The approval ID, poll credential and
// credentials used after approval are distinct. Guests never reach disk.
internal class Access(
    initial:Map<String,String>, private val save:(Map<String,String>)->Unit,
    private val clock:()->Long = { System.nanoTime()/1000000 }
) {
    val clients = initial.mapValuesTo(mutableMapOf()) { Client(it.key,it.value,true,0) }
    private val joins = mutableListOf<Join>()
    val pending get() = joins.filter { it.grant == null && !it.rejected }
    var invite = secret()
        private set
    private var inviteUntil = clock()+120000
    private var window = 0L
    val seconds get() = ((window-clock()+999)/1000).coerceAtLeast(0).toInt()
    fun rotate() { invite=secret(); inviteUntil=clock()+120000 }
    fun allow(value:Boolean) { window = if (value) clock()+120000 else 0 }
    private fun persist() = save(clients.filterValues { it.trusted }.mapValues { it.value.name })
    fun expire() {
        if (clock() >= inviteUntil) rotate()
        joins.removeAll { it.expires <= clock() }
        clients.values.removeAll { !it.trusted && clock()-it.last >= 7200000 }
    }
    fun end() {
        joins.clear()
        clients.values.removeAll { !it.trusted }
        allow(false)
        rotate()
    }
    fun forget(id:String) {
        val removed = clients.remove(id) ?: return
        joins.removeAll { it.grant?.digest() == id }
        if (removed.trusted) persist()
    }
    fun decide(id:String, accept:Boolean, tv:Boolean) {
        expire()
        val request = pending.find { it.id==id } ?: fail(409,"Request already resolved")
        if (!tv && request.native) fail(403,"Only the TV can pair a phone")
        if (!accept) {
            if (request.native) record(Event.PAIR_DECLINED)
            request.rejected=true
            return
        }
        if (clients.size >= 48) fail(429,"Disconnect a device first")
        val token = secret()
        val key = token.digest()
        clients[key]=Client(key,request.name,request.native,clock())
        request.grant=token
        if (request.native) { persist(); record(Event.PAIR_APPROVED) }
    }
    fun join(body:JSONObject, native:Boolean, source:String, pin:String):JSONObject {
        expire()
        val op = body.optString("operationId")
        require(op.length in 8..100)
        joins.firstOrNull { it.op==op && it.source==source && it.native==native }?.let { return answer(it) }
        if (joins.size>=40 || pending.size>=10) fail(429,"Too many requests. Try again shortly.")
        val invitation = body.optString("invite")
        if (invitation.isNotEmpty() && invitation != invite) fail(403,"QR expired. Scan the current code.")
        val code = if (native) pairCode(pin,op) else generateSequence {
            (1000+random.nextInt(9000)).toString()
        }.first { candidate -> joins.none { it.code==candidate } }
        val name = body.optString("name").titleText().take(35).ifEmpty { if(native) "Phone" else "Browser" }
        val request = Join(uuid(),if(native) name else "$name · $code",native,code,source,clock()+120000,op)
        joins.add(request)
        if (native) record(Event.PAIR_PENDING)
        if (!native && (invitation.isNotEmpty() || seconds>0)) {
            if (invitation.isNotEmpty()) rotate() else allow(false)
            decide(request.id,true,true)
        }
        return answer(request)
    }
    private fun answer(r:Join):JSONObject {
        if (r.rejected) fail(403,"Connection declined")
        if (r.grant!=null) return obj("token" to r.grant,"code" to r.code)
        return obj("pending" to r.poll,"code" to r.code)
    }
    fun poll(key:String, native:Boolean, source:String):JSONObject {
        expire()
        return answer(joins.find { it.poll==key && it.native==native && it.source==source }
            ?: fail(403,"Request expired. Connect again."))
    }
    fun auth(token:String,native:Boolean,touch:Boolean):Client {
        expire()
        val user=clients[token.digest()]?.takeIf { it.trusted==native } ?: fail(401,"Connect again")
        if (touch) user.last=clock()
        return user
    }
    fun state(state:JSONObject, client:Client):JSONObject {
        if (client.trusted) {
            state.put("sitePlayer",true).put("embeddedPlayer",true).put("dpad",true).put("requests",JSONArray(pending.filter { !it.native }.map { obj("id" to it.id,"name" to it.name,"code" to it.code) }))
                .put("allowNext",seconds>0).put("allowSeconds",seconds)
        }
        return state
    }
}
