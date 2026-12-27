package dev.atvrelay.protocol

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.content.PermissionChecker
import okhttp3.*
import java.io.IOException
import java.net.*
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.*

// Target 36 inherits LAN access from INTERNET. On Android 17 users can still
// revoke it. PermissionChecker checks the app-op even for a legacy grant.
internal inline fun lanAllowed(api: Int, check: () -> Int): Boolean =
    api < 37 || check() == PermissionChecker.PERMISSION_GRANTED

fun Context.canUseLan() = lanAllowed(Build.VERSION.SDK_INT) {
    PermissionChecker.checkSelfPermission(this, "android.permission.ACCESS_LOCAL_NETWORK")
}

fun lanIp(context: Context): String {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    @Suppress("DEPRECATION")
    return cm.allNetworks.firstNotNullOfOrNull { n ->
        val c = cm.getNetworkCapabilities(n) ?: return@firstNotNullOfOrNull null
        if (!c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return@firstNotNullOfOrNull null
        cm.getLinkProperties(n)?.linkAddresses?.map { it.address }?.firstOrNull {
            it is Inet4Address && it.isSiteLocalAddress
        }?.hostAddress
    }.orEmpty()
}

fun isLan(host: String): Boolean {
    val parts = host.split('.')
    if (parts.size != 4 || parts.any { it.toIntOrNull() !in 0..255 || it.toIntOrNull().toString() != it }) return false
    return parts[0] == "10" || parts[0] == "192" && parts[1] == "168" ||
        parts[0] == "172" && parts[1].toInt() in 16..31
}

internal fun publicAddress(a: InetAddress): Boolean {
    if (a.isAnyLocalAddress || a.isSiteLocalAddress || a.isLinkLocalAddress ||
        a.isLoopbackAddress || a.isMulticastAddress) return false
    val b = a.address.map { it.toInt() and 255 }
    if (a is Inet6Address) {
        // Global unicast only. Exclude tunnels, transition and documentation ranges.
        return b[0] in 0x20..0x3f && !(b[0] == 32 && (b[1] == 2 ||
            b[1] == 1 && (b[2] < 2 || b[2] == 13 && b[3] == 184)))
    }
    return b[0] in 1..223 && !(b[0] == 100 && b[1] in 64..127 ||
        b[0] == 192 && (b[1] == 0 || b[1] == 88 && b[2] == 99) ||
        b[0] == 198 && (b[1] in 18..19 || b[1] == 51 && b[2] == 100) ||
        b[0] == 203 && b[1] == 0 && b[2] == 113)
}

private fun baseClient() = OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
    .connectTimeout(8, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
    .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)

private val outbound by lazy {
    baseClient().addInterceptor { chain ->
        val u = chain.request().url
        if (u.host.contains(':') || u.host.all { it.isDigit() || it == '.' }) {
            if (!publicAddress(InetAddress.getByName(u.host))) throw IOException("Non-public address")
        }
        if (!u.isHttps || u.username.isNotEmpty() || u.password.isNotEmpty() ||
            u.host.endsWith(".local") || u.host == "localhost") throw IOException("Public HTTPS required")
        chain.proceed(chain.request())
    }.dns(object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = Dns.SYSTEM.lookup(hostname)
            if (addresses.isEmpty() || !addresses.all(::publicAddress)) throw UnknownHostException("Non-public address")
            return addresses
        }
    }).build()
}

fun publicClient(): OkHttpClient = outbound

fun safeGet(request: Request, onCall: (Call) -> Unit = {}): Response {
    require(request.method in setOf("GET","HEAD"))
    var next = request
    repeat(6) {
        val r = outbound.newCall(next).also(onCall).execute()
        if (!r.isRedirect) return r
        r.use {
            val u = it.header("Location")?.let(next.url::resolve) ?: throw IOException("Invalid redirect")
            next = if (u.host == next.url.host && u.port == next.url.port)
                next.newBuilder().url(u).build()
            else Request.Builder().url(u).method(next.method, null).apply {
                next.header("Range")?.let { v -> header("Range", v) }
            }.build()
        }
    }
    throw IOException("Redirect limit reached")
}

private class PeerTrust(val expected: String?) : X509TrustManager {
    var observed: String? = null
    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
        val cert = chain.firstOrNull() ?: throw CertificateException("Missing identity")
        cert.checkValidity()
        observed = CertificatePinner.pin(cert)
        if (expected != null && observed != expected) throw CertificateException("Peer identity changed. Pair again.")
    }
    override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String): Unit =
        throw CertificateException("Unsupported")
}

private fun tls(trust: PeerTrust) = SSLContext.getInstance("TLS").apply { init(null,arrayOf(trust),null) }.socketFactory

// Probe only a public key. No HTTP, credentials or user data until verified pairing.
fun probePin(host: String, port: Int, onConnected: () -> Unit = {}): String {
    require(isLan(host) && port == 8845)
    val trust = PeerTrust(null)
    (tls(trust).createSocket() as SSLSocket).use {
        // A cold TV can take as long to negotiate TLS as the first pinned request.
        it.soTimeout = 12000
        it.connect(InetSocketAddress(host,port), 5000)
        onConnected()
        it.startHandshake()
    }
    return requireNotNull(trust.observed)
}

fun pinnedClient(pin: String): OkHttpClient {
    require(pin.startsWith("sha256/") && pin.length == 51)
    val trust = PeerTrust(pin)
    return baseClient().sslSocketFactory(tls(trust),trust).hostnameVerifier { host, session ->
        isLan(host) && CertificatePinner.pin(session.peerCertificates.first()) == pin
    }.addInterceptor { chain ->
        val u = chain.request().url
        if (!u.isHttps || !isLan(u.host) || u.port !in 8845..8846) throw IOException("Invalid peer address")
        chain.proceed(chain.request())
    }.build()
}

fun pairCode(pin:String, operationId:String):String {
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest("$pin:$operationId".toByteArray())
    return ((java.nio.ByteBuffer.wrap(digest).int.toLong() and 0xffffffffL) % 1_000_000L)
        .toString().padStart(6, '0')
}
