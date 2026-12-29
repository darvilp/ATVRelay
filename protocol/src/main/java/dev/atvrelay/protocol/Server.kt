package dev.atvrelay.protocol

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.Netty
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CertificatePinner
import okhttp3.tls.HeldCertificate
import java.io.InputStream
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Netty copies its key into a temporary key store. Wrap the persistent identity
// with a non-exportable Android key and only load the clear key in memory.
class Identity private constructor(cert: HeldCertificate) {
    val pin: String = CertificatePinner.pin(cert.certificate)
    internal val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
        load(null,null)
        setKeyEntry("relay", cert.keyPair.private, CharArray(0), arrayOf(cert.certificate))
    }

    companion object {
        private fun create(): HeldCertificate {
            // Pairing can begin seconds after first launch, before both clocks sync.
            // Leave existing identities and the client's certificate checks intact.
            val now = System.currentTimeMillis()
            return HeldCertificate.Builder().commonName("ATVRelay")
                .validityInterval(now - TimeUnit.MINUTES.toMillis(5), now + TimeUnit.DAYS.toMillis(3650))
                .ecdsa256().build()
        }

        fun temporary() = Identity(create())

        @Synchronized fun load(context: Context): Identity {
            val prefs = context.getSharedPreferences("identity",0)
            val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val alias = "atvrelay.wrap"
            val key = keys.getKey(alias,null) as? SecretKey ?:
                KeyGenerator.getInstance("AES","AndroidKeyStore").apply {
                    init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
                }.generateKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val stored = prefs.getString("wrapped",null)
            if (stored != null) {
                val bytes = Base64.getDecoder().decode(stored)
                cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes,0,12))
                return Identity(HeldCertificate.decode(String(cipher.doFinal(bytes,12,bytes.size-12))))
            }
            val cert = create()
            cipher.init(Cipher.ENCRYPT_MODE,key)
            val pem = (cert.certificatePem()+cert.privateKeyPkcs8Pem()).toByteArray()
            val bytes = cipher.iv + cipher.doFinal(pem)
            check(prefs.edit().putString("wrapped",Base64.getEncoder().encodeToString(bytes)).commit())
            return Identity(cert)
        }
    }
}

fun localServer(address: String, tlsPort: Int, identity: Identity, web: Boolean, module: suspend Application.() -> Unit) =
    embeddedServer(Netty, configure = {
        // Keep each connection's pipeline on one group while the foreground
        // listener closes. Blocking file and upstream work runs on Dispatchers.IO.
        shareWorkGroup = true
        connectionGroupSize = 1
        workerGroupSize = 2
        callGroupSize = 3
        requestReadTimeoutSeconds = 45
        responseWriteTimeoutSeconds = 60
        runningLimit = 8
        enableHttp2 = false
        if (web) connector { host = address; port = 8844 }
        sslConnector(identity.store,"relay",{ CharArray(0) },{ CharArray(0) }) {
            host = address
            port = tlsPort
        }
    }, module = module)

data class RelayRequest(val path:String, val method:String, val authorization:String, val range:String)
data class RelayResponse(
    val status:Int, val mime:String, val length:Long, val body:InputStream,
    val headers:Map<String,String> = emptyMap()
)

class RelayServer(context:Context, host:String, port:Int, handler:(RelayRequest)->RelayResponse) {
    private val identity = Identity.load(context)
    val pin = identity.pin
    private val permits = Semaphore(8)
    private val engine = localServer(host, port, identity, false) {
        routing {
            route("/{path...}") {
                handle {
                    val req = call.request
                    val cacheCommand = req.httpMethod == HttpMethod.Post && req.uri in cacheCommands &&
                        req.contentLength() == 0L && req.headers["Transfer-Encoding"] == null
                    if (req.local.remoteAddress.let { !isLan(it) } || req.headers["Host"] != "$host:$port" ||
                        req.headers["Origin"] != null || (!cacheCommand && req.httpMethod !in listOf(HttpMethod.Get,HttpMethod.Head))) {
                        call.respond(HttpStatusCode.Forbidden)
                        return@handle
                    }
                    if (!permits.tryAcquire()) {
                        call.respond(HttpStatusCode.TooManyRequests)
                        return@handle
                    }
                    try {
                        val result = withContext(Dispatchers.IO) {
                            handler(RelayRequest(req.uri.substringBefore('?'),req.httpMethod.value,
                                req.headers["Authorization"].orEmpty(),req.headers["Range"].orEmpty()))
                        }
                        result.body.use { input ->
                            result.headers.forEach { (k,v) ->
                                if (k.lowercase() in setOf("accept-ranges","content-range","last-modified","etag"))
                                    call.response.header(k,v)
                            }
                            call.response.header("Cache-Control","no-store")
                            val type = runCatching { ContentType.parse(result.mime) }.getOrDefault(ContentType.Application.OctetStream)
                            call.respondOutputStream(type,HttpStatusCode.fromValue(result.status),result.length.takeIf { it>=0 }) {
                                if (req.httpMethod == HttpMethod.Get) input.copyTo(this,65536)
                            }
                        }
                    } catch (e: Exception) {
                        if (!call.response.isCommitted) call.respond(HttpStatusCode.BadGateway)
                    } finally { permits.release() }
                }
            }
        }
    }
    fun start() { engine.start(wait = false) }
    fun stop() { engine.stop(100,1200) }
}
