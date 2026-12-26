package dev.atvrelay.phone

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dev.atvrelay.protocol.*
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.Inet4Address
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.security.KeyStore
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject

internal fun json(vararg fields: Pair<String, Any?>): JSONObject =
    JSONObject().apply { fields.forEach { (k, v) -> put(k, v) } }
internal fun JSONObject.rows(key: String): List<JSONObject> = optJSONArray(key).objects()
internal fun JSONArray?.objects() = if (this == null) emptyList()
    else (0 until length()).mapNotNull { optJSONObject(it) }
internal fun operation() = UUID.randomUUID().toString()

internal class Revoked : IOException("Pair this phone again on the TV.")
internal class ApiError(message: String) : IOException(message)

// Only the pin probe and repeatable pair/poll requests use this. Keep the
// operation ID and pending credential outside the retry so approval is unique.
internal suspend fun <T> pairingRequest(send: () -> T): T = withContext(Dispatchers.IO) {
    try {
        send()
    } catch (e: IOException) {
        if (e is SSLException || (e !is SocketTimeoutException && e !is SocketException &&
                e !is EOFException && e.cause !is EOFException)) throw e
        recordFailure(e)
        record(Event.PAIR_RETRY)
        delay(400)
        send()
    }
}

internal fun pairingFailure(error: Exception, host: String, waiting: Boolean): String {
    if (error is ApiError || error is BadSource || error is Revoked) return error.message.orEmpty()
    val endpoint = "$host:8845"
    val causes = generateSequence<Throwable>(error) { it.cause }.take(8)
    return when {
        causes.any { it is CertificateNotYetValidException || it is CertificateExpiredException } ->
            "Check the date and time on both devices. The TV certificate is outside its valid dates."
        error is SecurityException -> "Allow local network access for ATVRelay in Android settings."
        error is ConnectException || error is NoRouteToHostException ->
            "Can't connect to $endpoint. Check the address and try the TV’s Browser access page on this phone."
        error is SocketTimeoutException -> "Timed out waiting for $endpoint. Try the TV’s Browser access page on this phone to check Wi-Fi."
        error is SSLException -> "Couldn't verify the secure connection to $endpoint. Scan Pair phone on the TV again."
        waiting -> "Lost contact with $endpoint while waiting for approval. Try pairing again."
        else -> "Pairing failed at $endpoint (${error.javaClass.simpleName}). Try again."
    }
}

internal data class Peer(val host: String, val pin: String, val name: String, val token: String = "") {
    private val web by lazy {
        pinnedClient(pin).newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    fun request(
        endpoint: String, payload: JSONObject? = null, content: RequestBody? = null,
        onCall: (Call) -> Unit = {}
    ): JSONObject {
        require(isLan(host))
        val b = Request.Builder().url("https://$host:8845/v1/$endpoint").header("X-ATVRelay", "1")
        if (token.isNotEmpty()) b.header("Authorization", "Bearer $token")
        if (content != null) b.put(content)
        else if (payload != null) b.post(payload.toString().toRequestBody("application/json".toMediaType()))
        val call = web.newCall(b.build())
        onCall(call)
        call.execute().use { reply ->
            if (reply.code == 408) throw SocketTimeoutException()
            if (reply.code == 401 && token.isNotBlank()) throw Revoked()
            val source = reply.body?.source() ?: throw IOException()
            if (source.request(1024 * 1024L)) throw IOException()
            val response = JSONObject(source.readUtf8())
            if (!reply.isSuccessful) throw ApiError(response.optString("error", "TV could not complete this request."))
            return response
        }
    }
}

internal fun uploadBody(ctx: Context, file: ChosenFile, progress: (Long) -> Unit) = object : RequestBody() {
    override fun contentType() = "application/octet-stream".toMediaType()
    override fun contentLength() = file.length
    override fun isOneShot() = true
    override fun writeTo(sink: BufferedSink) {
        val buffer = ByteArray(65536)
        var total = 0L
        val input = ctx.contentResolver.openInputStream(file.uri) ?: throw BadSource("Choose this file again.")
        input.use {
            while (true) {
                val n = it.read(buffer)
                if (n < 0) break
                total += n
                if (total > file.length) throw BadSource("The file changed. Select it again.")
                sink.write(buffer, 0, n)
                progress(total)
            }
        }
        if (total != file.length) throw BadSource("Incomplete file. Select it again.")
    }
}

internal class PairStore(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("paired", Context.MODE_PRIVATE)
    private val key by lazy {
        val alias = "atvrelay.paired.v1"
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun cipher() = Cipher.getInstance("AES/GCM/NoPadding")

    fun read(): List<Peer> {
        val encoded = prefs.getString("devices", null) ?: return emptyList()
        val data = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = cipher()
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data.copyOfRange(0, 12)))
        return JSONArray(cipher.doFinal(data, 12, data.size - 12).decodeToString()).objects().map {
            Peer(it.getString("host"), it.getString("pin"), it.getString("name"), it.getString("token"))
        }
    }

    fun save(list: List<Peer>) {
        val data = JSONArray(list.map { json("host" to it.host, "pin" to it.pin, "name" to it.name, "token" to it.token) })
        val cipher = cipher()
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val bytes = cipher.iv + cipher.doFinal(data.toString().toByteArray())
        check(prefs.edit().putString("devices", Base64.encodeToString(bytes, Base64.NO_WRAP)).commit())
        if (list.isNotEmpty()) record(Event.PAIR_SAVED)
    }
}

// NSD names and addresses are hints. Never move a saved token to another
// address unless the HTTPS probe identifies the same TV.
internal suspend fun Peer.rediscover(addresses: List<String>, pinAt: suspend (String) -> String?): Peer? {
    for (address in addresses.distinct()) {
        if (address == host || !isLan(address)) continue
        if (pinAt(address) == pin) return copy(host = address)
    }
    return null
}

@Suppress("DEPRECATION")
internal class Discovery(ctx: Context, private val lost: (String) -> Unit,
                         private val found: (String, String) -> Unit) : NsdManager.DiscoveryListener {
    private val nsd = ctx.getSystemService(NsdManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving: String? = null
    private var lostWhileResolving = false
    private var finished = false

    fun start() { runCatching { nsd.discoverServices("_atvrelay._tcp.", NsdManager.PROTOCOL_DNS_SD, this) } }
    fun stop() { finished = true; runCatching { nsd.stopServiceDiscovery(this) } }
    override fun onDiscoveryStarted(type: String) {}
    override fun onStartDiscoveryFailed(type: String, errorCode: Int) {}
    override fun onDiscoveryStopped(type: String) {}
    override fun onStopDiscoveryFailed(type: String, errorCode: Int) {}
    override fun onServiceLost(service: NsdServiceInfo) {
        handler.post {
            if (!finished) {
                if (resolving == service.serviceName) lostWhileResolving = true
                queue.removeAll { it.serviceName == service.serviceName }
                lost(service.serviceName)
            }
        }
    }
    override fun onServiceFound(service: NsdServiceInfo) {
        handler.post { if (!finished && queue.size < 16) { queue.add(service); next() } }
    }
    private fun next() {
        if (resolving != null || queue.isEmpty() || finished) return
        val service = queue.removeFirst()
        resolving = service.serviceName
        lostWhileResolving = false
        runCatching {
            nsd.resolveService(service, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, code: Int) {
                    handler.post { resolving = null; next() }
                }
                override fun onServiceResolved(info: NsdServiceInfo) {
                    handler.post {
                        resolving = null
                        if (!finished && !lostWhileResolving && info.port == 8845) {
                            val ip = if (android.os.Build.VERSION.SDK_INT >= 34)
                                info.hostAddresses.firstOrNull { it is Inet4Address }?.hostAddress
                                else info.host?.hostAddress
                            if (ip != null && isLan(ip)) found(ip, info.serviceName)
                        }
                        next()
                    }
                }
            })
        }.onFailure { resolving = null; next() }
    }
}
