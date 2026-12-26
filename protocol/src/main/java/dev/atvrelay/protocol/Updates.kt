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
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

@Suppress("DEPRECATION")
private fun PackageInfo.code() = if (Build.VERSION.SDK_INT>=28) longVersionCode else versionCode.toLong()
@Suppress("DEPRECATION")
private fun PackageInfo.signers() = signatures?.map { it.toCharsString() }?.toSet().orEmpty()

internal fun newerAsset(release:JSONObject, tv:Boolean):JSONObject {
    require(!release.optBoolean("draft") && !release.optBoolean("prerelease"))
    val assets=release.getJSONArray("assets")
    val expected="ATVRelay-"+(if(tv) "TV" else "Phone")+".apk"
    val asset=(0 until assets.length()).map { assets.getJSONObject(it) }.single { it.getString("name")==expected }
    require(asset.getString("browser_download_url").startsWith("https://github.com/darvilp/ATVRelay/releases/download/"))
    return asset
}

// Manual until public distribution. No access token and no private-repo login.
@Suppress("DEPRECATION")
fun showUpdates(activity: Activity, allowed: () -> Boolean = { true }) = with(activity) {
    if (!allowed()) { android.widget.Toast.makeText(activity,"Finish active transfers and playback first",android.widget.Toast.LENGTH_LONG).show(); return@with }
    val installed=packageManager.getPackageInfo(packageName,PackageManager.GET_SIGNATURES)
    val tv=packageName.endsWith(".tv")
    val context=this
    val job=SupervisorJob()
    val scope=CoroutineScope(job+Dispatchers.Main)
    val dialog=AlertDialog.Builder(this).setTitle("ATVRelay · "+installed.versionName)
        .setMessage("Private builds update manually. Check for a public stable release from darvilp/ATVRelay on GitHub.")
        .setNegativeButton("Close",null).setPositiveButton("Check now",null).create()
    dialog.setOnDismissListener { job.cancel() }
    dialog.show()
    val button=dialog.getButton(AlertDialog.BUTTON_POSITIVE)
    button.setOnClickListener {
        button.isEnabled=false
        dialog.setMessage("Checking GitHub…")
        scope.launch {
            try {
                val release=withContext(Dispatchers.IO) {
                    safeGet(Request.Builder().url("https://api.github.com/repos/darvilp/ATVRelay/releases/latest")
                        .header("User-Agent","ATVRelay").build()).use { response ->
                        require(response.isSuccessful)
                        val src=response.body!!.source()
                        require(!src.request(1048576))
                        JSONObject(src.readUtf8())
                    }
                }
                val asset=newerAsset(release,tv)
                val version=release.getString("tag_name").removePrefix("v")
                if (version==installed.versionName) {
                    dialog.setMessage("You have the current version.")
                    return@launch
                }
                dialog.setMessage("Stable release · $version\n\n"+release.optString("body").take(300))
                button.text="Download"
                button.isEnabled=true
                button.setOnClickListener {
                    if (!packageManager.canRequestPackageInstalls()) {
                        dialog.setMessage("Allow updates from ATVRelay in Android settings, then choose Download again.")
                        runCatching { startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:$packageName"))) }
                        return@setOnClickListener
                    }
                    button.isEnabled=false
                    scope.launch {
                        val file=File(cacheDir,"updates/update.apk")
                        try {
                            withContext(Dispatchers.IO) {
                                file.parentFile!!.mkdirs()
                                val expected=asset.getLong("size")
                                require(expected in 1..300000000)
                                val hash=MessageDigest.getInstance("SHA-256")
                                safeGet(Request.Builder().url(asset.getString("browser_download_url")).build()).use { r ->
                                    require(r.code==200)
                                    val input=r.body!!.byteStream()
                                    file.outputStream().use { out ->
                                        var bytes=0L
                                        var last=-1L
                                        val buf=ByteArray(65536)
                                        while(true) {
                                            ensureActive()
                                            val n=input.read(buf)
                                            if(n<0) break
                                            bytes+=n
                                            require(bytes<=expected)
                                            hash.update(buf,0,n)
                                            out.write(buf,0,n)
                                            val percent=bytes*100/expected
                                            if (last!=percent) withContext(Dispatchers.Main) {
                                                dialog.setMessage("Downloading · $percent%")
                                                last=percent
                                            }
                                        }
                                        require(bytes==expected)
                                    }
                                }
                                val digest=asset.optString("digest")
                                if (digest.startsWith("sha256:")) require(digest=="sha256:"+hash.digest().joinToString("") { "%02x".format(it) })
                                val apk=packageManager.getPackageArchiveInfo(file.path,PackageManager.GET_SIGNATURES)!!
                                require(apk.packageName==packageName && apk.code()>installed.code() &&
                                    apk.signers().isNotEmpty() && apk.signers()==installed.signers())
                            }
                            if(isFinishing || isDestroyed || !dialog.isShowing || dialog.window?.decorView?.hasWindowFocus()!=true || !allowed()) return@launch
                            val uri=FileProvider.getUriForFile(context,"$packageName.updates",file)
                            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                            dialog.dismiss()
                        } catch (_:Exception) {
                            file.delete()
                            dialog.setMessage("Could not verify a newer matching APK. Check your connection, version and signing key.")
                            button.isEnabled=true
                        }
                    }
                }
            } catch (_:Exception) {
                dialog.setMessage("No public update available or GitHub unreachable. Private builds update manually.")
                button.isEnabled=true
            }
        }
    }
}

class UpdateFiles : FileProvider()
