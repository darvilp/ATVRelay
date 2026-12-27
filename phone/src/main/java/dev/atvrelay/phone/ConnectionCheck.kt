package dev.atvrelay.phone

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.atvrelay.protocol.canUseLan
import dev.atvrelay.protocol.isLan
import dev.atvrelay.protocol.pinnedClient
import dev.atvrelay.protocol.probePin
import kotlinx.coroutines.*
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.InterruptedIOException
import java.net.*
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

internal enum class Transport(val label: String) {
    WIFI("Wi-Fi"), ETHERNET("Ethernet"), CELLULAR("Mobile"), VPN("VPN"), NONE("No default network"), OTHER("Other")
}
internal enum class Subnet(val label: String) {
    SAME("Same subnet"), DIFFERENT("Different subnet"), SELF("This phone's address"),
    NO_LAN("No private Wi-Fi or Ethernet IPv4"), UNKNOWN("Subnet unknown")
}

// Only fixed labels and timings go into a shareable report.
internal data class NetworkState(
    val allowed: Boolean,
    val transport: Transport,
    val subnet: Subnet,
    val discovered: Boolean
) {
    fun report() = "LAN permission · " + (if (allowed) "Allowed" else "Blocked") +
        "\nDefault network · ${transport.label}\n${subnet.label}" +
        "\nTV discovery · " + (if (discovered) "Seen" else "Not seen")
}

internal fun subnetOf(host: String, addresses: List<Pair<String, Int>>): Subnet {
    if (addresses.isEmpty()) return Subnet.NO_LAN
    if (addresses.any { it.first == host }) return Subnet.SELF
    if (!isLan(host)) return Subnet.UNKNOWN
    fun bits(ip: String) = ip.split('.').fold(0) { n, part -> (n shl 8) or part.toInt() }
    val target = bits(host)
    return if (addresses.any { (ip, prefix) ->
        prefix in 1..32 && (bits(ip) xor target) ushr (32 - prefix) == 0
    }) Subnet.SAME else Subnet.DIFFERENT
}

@Suppress("DEPRECATION")
internal fun networkState(context: Context, host: String, discovered: Boolean): NetworkState {
    val allowed = context.canUseLan()
    val cm = context.getSystemService(ConnectivityManager::class.java)
    fun transport(c: NetworkCapabilities?) = when {
        c == null -> Transport.NONE
        c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> Transport.VPN
        c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Transport.WIFI
        c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Transport.ETHERNET
        c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Transport.CELLULAR
        else -> Transport.OTHER
    }
    return try {
        val active = transport(cm.getNetworkCapabilities(cm.activeNetwork))
        val addresses = cm.allNetworks.filter {
            transport(cm.getNetworkCapabilities(it)) in listOf(Transport.WIFI, Transport.ETHERNET)
        }.flatMap { cm.getLinkProperties(it)?.linkAddresses.orEmpty() }.mapNotNull { link ->
            link.address.hostAddress?.takeIf(::isLan)?.let { it to link.prefixLength }
        }
        NetworkState(allowed, active, subnetOf(host, addresses), discovered)
    } catch (_: SecurityException) {
        NetworkState(allowed, Transport.OTHER, Subnet.UNKNOWN, discovered)
    }
}

internal enum class Outcome(val label: String) {
    OK("OK"), TIMEOUT("Timed out"), REFUSED("Refused"), UNREACHABLE("Unreachable"),
    BLOCKED("Access denied"), CLOCK("Certificate date error"), TLS("TLS failed"),
    DIFFERENT("Different TV identity"), INVALID("Unexpected response"), ERROR("Failed")
}

internal fun networkError(error: Throwable): Outcome {
    val causes = generateSequence(error) { it.cause }.take(8).toList()
    // Android often wraps the socket errno in a ConnectException. Never retain the message.
    fun errno(code: String) = causes.any { it.message?.contains(code, ignoreCase = true) == true }
    return when {
        causes.any { it is CertificateExpiredException || it is CertificateNotYetValidException } -> Outcome.CLOCK
        causes.any { it is SecurityException } || errno("EACCES") || errno("EPERM") -> Outcome.BLOCKED
        causes.any { it is SocketTimeoutException || (it is InterruptedIOException && it.message == "timeout") } ||
            errno("ETIMEDOUT") -> Outcome.TIMEOUT
        errno("ECONNREFUSED") || errno("connection refused") -> Outcome.REFUSED
        causes.any { it is NoRouteToHostException || it is ConnectException } ||
            errno("EHOSTUNREACH") || errno("ENETUNREACH") -> Outcome.UNREACHABLE
        causes.any { it is SSLException } -> Outcome.TLS
        else -> Outcome.ERROR
    }
}

internal data class CheckStep(val outcome: Outcome, val ms: Long) {
    override fun toString() = "${outcome.label} · $ms ms"
}

internal data class ConnectionResult(
    val network: NetworkState,
    val browser: CheckStep? = null,
    val pairing: CheckStep? = null,
    val tls: CheckStep? = null,
    val info: CheckStep? = null,
    val saved: Boolean = false
) {
    fun report() = buildString {
        append(network.report())
        browser?.let { append("\nBrowser TCP 8844 · $it") }
        pairing?.let { append("\nPairing TCP 8845 · $it") }
        tls?.let { append("\nTLS · $it") }
        if (tls?.outcome == Outcome.OK) append(if (saved) "\nSaved identity matched" else "\nNo saved identity checked")
        info?.let { append("\nATVRelay API · $it") }
    }

    fun advice(): String = when {
        !network.allowed -> "Allow Nearby devices for ATVRelay in Android settings, then run the check again."
        network.subnet == Subnet.SELF -> "That address belongs to this phone. Enter the address on the TV."
        network.subnet == Subnet.NO_LAN -> "Connect to Wi-Fi or Ethernet with a private IPv4 address, then check again."
        tls?.outcome == Outcome.DIFFERENT -> "The TV identity changed. Verify the address and Pair phone QR on the TV before trusting it."
        tls?.outcome == Outcome.CLOCK -> "Check the date and time on both devices. The TV certificate is outside its valid dates."
        info?.outcome == Outcome.OK -> when {
            browser?.outcome != Outcome.OK -> "The secure TV service works. Only the browser port failed. Retry in the phone app."
            saved -> "The saved TV answered securely. Retry the saved TV. This check did not test your pairing token."
            else -> "ATVRelay answered. Use Pair phone on the TV and compare the approval codes."
        }
        listOf(pairing, tls, info).any { it?.outcome == Outcome.BLOCKED } ->
            "Android blocked a connection. Check Nearby devices and any VPN or firewall rules."
        info != null -> "TLS worked but ATVRelay did not return the expected info. Check the TV address and reopen ATVRelay."
        tls != null -> "Port 8845 opened but the secure handshake failed. Check both clocks and reopen ATVRelay on the TV."
        browser?.outcome == Outcome.OK -> "Port 8844 opened, but pairing port 8845 did not. Reopen ATVRelay on the TV and check filtering on 8845."
        network.transport == Transport.VPN -> "Both ports failed with a VPN active. Check whether the VPN allows local traffic."
        network.transport == Transport.CELLULAR -> "Both ports failed with mobile data as the default. Check Wi-Fi and try again with mobile data off."
        network.subnet == Subnet.DIFFERENT -> "Both ports failed across different subnets. Check the TV address, guest Wi-Fi and routing between networks."
        pairing?.outcome == Outcome.REFUSED -> "The pairing connection was refused. Verify the address and wait for Ready on the TV."
        else -> "Neither port opened. Check the TV address and Ready status. Try the browser address on a second device and check Wi-Fi client isolation."
    }
}

private fun browserPort(host: String) {
    Socket(Proxy.NO_PROXY).use { it.connect(InetSocketAddress(host, 8844), 5000) }
}

private fun receiverInfo(host: String, pin: String): Boolean {
    val client = pinnedClient(pin).newBuilder().callTimeout(6, TimeUnit.SECONDS).build()
    val request = Request.Builder().url("https://$host:8845/v1/info").header("Connection", "close").build()
    return client.newCall(request).execute().use { response ->
        if (response.code != 200) return false
        val body = response.body?.source() ?: return false
        if (body.request(4097)) return false
        val text = body.readUtf8()
        val info = try { JSONObject(text) } catch (_: JSONException) { return false }
        info.optInt("version") == 1 && info.optString("pin") == pin
    }
}

internal suspend fun checkConnection(
    host: String, expectedPin: String?, network: NetworkState,
    connectBrowser: (String) -> Unit = ::browserPort,
    handshake: (String, Int, () -> Unit) -> String = ::probePin,
    readInfo: (String, String) -> Boolean = ::receiverInfo
): ConnectionResult = withContext(Dispatchers.IO) {
    require(isLan(host))
    if (!network.allowed || network.subnet in listOf(Subnet.NO_LAN, Subnet.SELF))
        return@withContext ConnectionResult(network)

    fun elapsed(start: Long, result: Outcome) = CheckStep(result, (System.nanoTime() - start) / 1_000_000L)
    val browser = async {
        val start = System.nanoTime()
        try {
            connectBrowser(host)
            elapsed(start, Outcome.OK)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { elapsed(start, networkError(e)) }
    }
    var tcp: CheckStep? = null
    var tls: CheckStep? = null
    var info: CheckStep? = null
    var start = System.nanoTime()
    try {
        val pin = handshake(host, 8845) {
            tcp = elapsed(start, Outcome.OK)
            start = System.nanoTime()
        }
        val changed = expectedPin != null && pin != expectedPin
        tls = elapsed(start, if (changed) Outcome.DIFFERENT else Outcome.OK)
        if (!changed) {
            ensureActive()
            start = System.nanoTime()
            info = elapsed(start, if (readInfo(host, pin)) Outcome.OK else Outcome.INVALID)
        }
    } catch (e: CancellationException) { throw e }
    catch (e: Exception) {
        val failure = elapsed(start, networkError(e))
        if (tcp == null) tcp = failure else if (tls == null) tls = failure else info = failure
    }
    ConnectionResult(network, browser.await(), tcp, tls, info, expectedPin != null)
}

internal fun tvAddress(input: String): String? {
    val value = input.trim().removePrefix("https://").removePrefix("http://").removeSuffix("/")
    val host = value.substringBefore(':')
    return host.takeIf { isLan(it) && value in listOf(it, "$it:8844", "$it:8845") }
}

internal class ConnectionIssue(
    val host: String, private val outcome: Outcome, private val network: NetworkState,
    private val captured: Long = System.nanoTime()
) {
    fun report(): String {
        val age = (System.nanoTime() - captured) / 1_000_000_000L
        return "Last failure · ${outcome.label} · ${age}s ago\n" + network.report()
    }
}
