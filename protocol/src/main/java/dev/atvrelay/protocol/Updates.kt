package dev.atvrelay.protocol

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

@Suppress("DEPRECATION")
private fun PackageInfo.code() = if (Build.VERSION.SDK_INT>=28) longVersionCode else versionCode.toLong()
@Suppress("DEPRECATION")
private fun PackageInfo.signers() = signatures?.map { it.toCharsString() }?.toSet().orEmpty()

private fun checkGitHub(channel: Channel, tv: Boolean, installed: Long): Update? {
    val request = Request.Builder().url(channel.url).header("User-Agent", "ATVRelay").build()
    return safeGet(request).use { response ->
        if (channel == Channel.STABLE && response.code == 404) return null
        require(response.isSuccessful)
        val src = response.body!!.source()
        require(!src.request(1_048_576))
        val text = src.readUtf8()
        val releases = if (channel == Channel.STABLE) JSONArray().put(JSONObject(text)) else JSONArray(text)
        selectUpdate(releases, channel, tv, installed)
    }
}

@Suppress("DEPRECATION")
private suspend fun Activity.download(update: Update, installed: PackageInfo, file: File, progress: (Long) -> Unit) =
    withContext(Dispatchers.IO) {
        file.parentFile!!.mkdirs()
        val hash = MessageDigest.getInstance("SHA-256")
        safeGet(Request.Builder().url(update.url).build()).use { response ->
            require(response.code == 200)
            val input = response.body!!.byteStream()
            file.outputStream().use { out ->
                var bytes = 0L
                var last = -1L
                val buf = ByteArray(65536)
                while (true) {
                    ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    bytes += n
                    require(bytes <= update.size)
                    hash.update(buf, 0, n)
                    out.write(buf, 0, n)
                    val percent = bytes * 100 / update.size
                    if (last != percent) {
                        withContext(Dispatchers.Main) { progress(percent) }
                        last = percent
                    }
                }
                require(bytes == update.size)
            }
        }
        require(update.digest == "sha256:" + hash.digest().joinToString("") { "%02x".format(it) })
        val apk = packageManager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNATURES)!!
        require(apk.packageName == packageName && apk.versionName == update.version &&
            apk.code() == update.code && apk.code() > installed.code() &&
            apk.signers().isNotEmpty() && apk.signers() == installed.signers())
    }

@Suppress("DEPRECATION")
fun showUpdates(activity: Activity, allowed: () -> Boolean = { true }) = with(activity) {
    val busy = "Finish active transfers and playback first."
    if (!allowed()) {
        android.widget.Toast.makeText(activity, busy, android.widget.Toast.LENGTH_LONG).show()
        return@with
    }
    val installed = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
    val prefs = getSharedPreferences("updates", Activity.MODE_PRIVATE)
    var channel = Channel.selected(prefs.getString("channel", null), installed.versionName)
    val tv = packageName.endsWith(".tv")
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val dialog = AlertDialog.Builder(this).setTitle("ATVRelay · " + installed.versionName)
        .setMessage("").setNeutralButton("Channel", null)
        .setNegativeButton("Close", null).setPositiveButton("Check now", null).create()
    dialog.setOnDismissListener { scope.cancel() }
    dialog.show()
    val button = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
    val channelButton = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
    var offer: Update? = null
    fun ready(message: String) {
        button.text = if (offer == null) "Check now" else "Download"
        button.isEnabled = true
        channelButton.isEnabled = true
        dialog.setMessage("${channel.label} channel\n\n$message")
    }
    fun reset() {
        offer = null
        ready(if (channel == Channel.DEVELOPMENT) "Check GitHub for development and stable releases."
            else "Check GitHub for stable releases only.")
    }
    reset()
    channelButton.setOnClickListener {
        AlertDialog.Builder(activity).setTitle("Update channel")
            .setSingleChoiceItems(Channel.entries.map { it.label }.toTypedArray(), channel.ordinal) { picker, index ->
                channel = Channel.entries[index]
                prefs.edit().putString("channel", channel.name).apply()
                reset()
                picker.dismiss()
            }.setNegativeButton("Cancel", null).show()
    }
    button.setOnClickListener {
        if (!allowed()) { ready(busy); return@setOnClickListener }
        val selected = offer
        if (selected != null && !packageManager.canRequestPackageInstalls()) {
            ready("Allow updates from ATVRelay in Android settings, then choose Download again.")
            runCatching { startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) }
                .onFailure { ready("Open Android settings and allow installs from ATVRelay.") }
            return@setOnClickListener
        }
        button.isEnabled = false
        channelButton.isEnabled = false
        if (selected == null) {
            dialog.setMessage("Checking GitHub…")
            scope.launch {
                try {
                    val update = withContext(Dispatchers.IO) { checkGitHub(channel, tv, installed.code()) }
                    record(if (update == null) Event.UP_TO_DATE else Event.UPDATE_AVAILABLE)
                    offer = update
                    if (update == null) ready("No newer release found on this channel.")
                    else ready((if (update.preview) "Prerelease" else "Stable release") +
                        " · ${update.version}\n\n${update.notes}")
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { record(Event.CHECK_FAILED); ready("Could not check GitHub or verify release details. Try again later.") }
            }
        } else {
            scope.launch {
                val file = File(cacheDir, "updates/update.apk")
                try {
                    download(selected, installed, file) { dialog.setMessage("Downloading · $it%") }
                    record(Event.UPDATE_VERIFIED)
                    if (isFinishing || isDestroyed || !dialog.isShowing ||
                        dialog.window?.decorView?.hasWindowFocus() != true || !allowed()) {
                        file.delete()
                        ready("Return to ATVRelay and finish active tasks before updating.")
                        return@launch
                    }
                    val uri = FileProvider.getUriForFile(activity, "$packageName.updates", file)
                    startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    dialog.dismiss()
                } catch (e: CancellationException) { file.delete(); throw e }
                catch (_: Exception) {
                    file.delete()
                    record(Event.UPDATE_FAILED)
                    ready("Could not download, verify or open the update. Check your connection and free space.")
                }
            }
        }
    }
}

class UpdateFiles : FileProvider()
