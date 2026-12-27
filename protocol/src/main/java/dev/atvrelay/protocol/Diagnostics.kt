package dev.atvrelay.protocol

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.widget.ImageView
import android.widget.Toast
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import javax.net.ssl.SSLException

// Reports accept only fixed events. Never retain raw logs, request data or throwables.
enum class Event {
    RECEIVER_READY, RECEIVER_STOPPED, RECEIVER_FAILED, LAN_UNAVAILABLE,
    PAIR_QR, PAIR_PROBE, PAIR_REQUEST, PAIR_RETRY, PAIR_PENDING, PAIR_APPROVED,
    PAIR_DECLINED, PAIR_SAVED, PAIR_RESTORED, SAVE_FAILED, CONNECTION_LOST, RECONNECTED,
    PERMISSION_DENIED, UNREACHABLE, TIMEOUT, TLS_FAILED, CHECK_CLOCK, REQUEST_FAILED,
    PHONE_FILE, PHONE_WEB, RELAY_READ_FAILED, RELAY_HTML, RELAY_ACCESS_DENIED,
    MANIFEST_INVALID, MANIFEST_REJECTED, DIRECT, RELAY, LOCAL, EXO, MPV, EMBEDDED,
    SEEK, TRACK_SELECTED, PLAYBACK_FAILED, DECODER_FAILED, SOURCE_FAILED, ACCESS_FAILED,
    NETWORK_FAILED, UNSUPPORTED, UPDATE_AVAILABLE, UP_TO_DATE, CHECK_FAILED,
    UPDATE_VERIFIED, UPDATE_FAILED
}

internal class EventHistory(private val seconds: () -> Long = { System.nanoTime() / 1_000_000_000 }) {
    private val entries = ArrayDeque<Pair<Long, Event>>()
    @Synchronized fun add(event: Event) {
        if (entries.size == 16) entries.removeFirst()
        entries.addLast(seconds() to event)
    }
    @Synchronized fun clear() = entries.clear()
    @Synchronized fun report(): String {
        val start = entries.firstOrNull()?.first ?: return "No events yet"
        return entries.joinToString("\n") { (time, event) -> "+${time - start}s ${event.name}" }
    }
}

internal fun failureEvent(error: Throwable): Event {
    val causes = generateSequence(error) { it.cause }.take(8).toList()
    return when {
        causes.any { it is CertificateExpiredException || it is CertificateNotYetValidException } -> Event.CHECK_CLOCK
        causes.any { it is SecurityException } -> Event.PERMISSION_DENIED
        causes.any { it is SocketTimeoutException } -> Event.TIMEOUT
        causes.any { it is ConnectException || it is NoRouteToHostException } -> Event.UNREACHABLE
        causes.any { it is SSLException } -> Event.TLS_FAILED
        else -> Event.REQUEST_FAILED
    }
}

private val history = EventHistory()
fun record(event: Event) = history.add(event)
fun recordFailure(error: Throwable) = record(failureEvent(error))

fun clearDiagnostics() = history.clear()
fun diagnosticReport(activity: Activity, tv: Boolean) = with(activity) {
    val version = packageManager.getPackageInfo(packageName, 0).versionName
    val role = if (tv) "TV" else "Phone"
    "ATVRelay $role $version (API ${Build.VERSION.SDK_INT})\n" + history.report()
}

fun showDiagnostics(activity: Activity, tv: Boolean) = with(activity) {
    val report = diagnosticReport(this, tv)
    AlertDialog.Builder(this)
        .setTitle("Diagnostics")
        .setMessage("Recent events in memory. Review before sharing. Nothing is sent automatically.\n\n$report")
        .setNegativeButton("Close", null)
        .setNeutralButton("Clear") { _, _ -> history.clear() }
        .setPositiveButton(if (tv) "Show QR" else "Share") { _, _ ->
            if (tv) {
                val bits = QRCodeWriter().encode(report, BarcodeFormat.QR_CODE, 640, 640)
                val bitmap = Bitmap.createBitmap(IntArray(640 * 640) { i ->
                    if (bits[i % 640, i / 640]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                }, 640, 640, Bitmap.Config.ARGB_8888)
                val image = ImageView(this).apply {
                    setImageBitmap(bitmap)
                    adjustViewBounds = true
                    maxHeight = resources.displayMetrics.heightPixels * 2 / 3
                    contentDescription = "Text of diagnostic report"
                }
                AlertDialog.Builder(this).setView(image).setNegativeButton("Close", null).show()
            } else {
                shareDiagnostics(this, report)
            }
        }.show()
    Unit
}

fun shareDiagnostics(activity: Activity, report: String) = with(activity) {
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
    try { startActivity(Intent.createChooser(intent, "Share diagnostics")) }
    catch (_: ActivityNotFoundException) {
        Toast.makeText(this, "No sharing app available", Toast.LENGTH_SHORT).show()
    }
}
