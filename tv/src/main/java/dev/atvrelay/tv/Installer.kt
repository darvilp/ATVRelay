package dev.atvrelay.tv

import android.app.PendingIntent
import android.content.*
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.*
import java.io.File
import java.lang.ref.WeakReference

internal fun packageDescription(pm:PackageManager,file:File):String? {
    @Suppress("DEPRECATION")
    val info=pm.getPackageArchiveInfo(file.path,0) ?: return null
    val app=info.applicationInfo ?: return null
    if (app.splitSourceDirs?.isNotEmpty()==true) return null
    app.sourceDir=file.path
    app.publicSourceDir=file.path
    return app.loadLabel(pm).toString().titleText()+" · "+info.versionName+"\n"+info.packageName
}

private var attached=WeakReference<Installer>(null)
class InstallResult : BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val state=context.getSharedPreferences("installation",0)
        val id=state.getString("active",null) ?: return
        if (intent.action!="dev.atvrelay.tv.INSTALL.$id" ||
            intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID,-1)!=state.getInt("session",-2)) return
        val result=intent.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE)
        if (result==PackageInstaller.STATUS_PENDING_USER_ACTION) {
            if (state.getBoolean("prompt",false)) return
            @Suppress("DEPRECATION")
            val prompt=intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            if (prompt!=null && attached.get()?.confirm(prompt)==true) {
                state.edit().putBoolean("prompt",true).apply()
                return
            }
            runCatching { context.packageManager.packageInstaller.abandonSession(state.getInt("session",-1)) }
        }
        state.edit().putBoolean("success",result==PackageInstaller.STATUS_SUCCESS).putBoolean("finished",true).commit()
        attached.get()?.finish()
    }
}

internal class Installer(val tv:Tv) {
    private val a=tv.activity
    private val pm=a.packageManager
    private val state=a.getSharedPreferences("installation",0)
    private var permission:String?=null
    private var staging=false
    private val active get()=state.getString("active",null)
    init { attached=WeakReference(this) }
    fun detach() { if(attached.get()===this) attached.clear() }
    fun uses(e:Entry)=e.id==active || permission==e.id
    fun confirm(prompt:Intent):Boolean {
        if (!a.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || tv.playback.visible) return false
        return runCatching { a.startActivity(prompt); true }.getOrDefault(false)
    }
    fun finish() {
        if (!state.getBoolean("finished",false)) return
        val success=state.getBoolean("success",false)
        tv.inbox.entries[active]?.let { e ->
            if (success) e.data.put("cleanup",true)
            tv.inbox.update(e,if (success) "installed" else "failed",
                if(success) "Installed" else "Not installed. Retry from Inbox.")
            tv.announce(if(success) "Installation complete" else "Installation cancelled or failed")
        }
        state.edit().clear().commit()
        tv.installerBusy=false
        tv.changed()
    }
    fun resume() {
        finish()
        permission?.let { id ->
            permission=null
            tv.installerBusy=false
            tv.inbox.entries[id]?.let {
                if (pm.canRequestPackageInstalls()) start(it)
                else tv.inbox.update(it,"failed","Install access denied. Retry from Inbox.")
            }
        }
        val id=active ?: return
        tv.installerBusy=true
        if (!staging) tv.scope.launch {
            delay(1600)
            if (active!=id || !a.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
            val session=state.getInt("session",-1)
            if (session<0 || pm.packageInstaller.getSessionInfo(session)==null ||
                !state.getBoolean("submitted",false)) {
                runCatching { pm.packageInstaller.abandonSession(session) }
                state.edit().putBoolean("finished",true).putBoolean("success",false).apply()
                finish()
                tv.announce("Install result unavailable. Check the TV before retrying.")
            }
        }
    }
    fun start(e:Entry) {
        val file=e.file ?: return
        if (tv.installerBusy || active!=null || !e.apk || !e.visible) return
        tv.installerBusy=true
        tv.inbox.update(e,"waiting","Confirm installation on TV")
        if (!pm.canRequestPackageInstalls()) {
            permission=e.id
            runCatching {
                a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.packageName)))
            }.onFailure {
                tv.installerBusy=false
                permission=null
                tv.inbox.update(e,"failed","Enable installation from ATVRelay in Settings")
                tv.announce("Allow ATVRelay in Install unknown apps")
            }
            return
        }
        staging=true
        state.edit().clear().putString("active",e.id).commit()
        tv.announce("Preparing installer…")
        tv.scope.launch {
            val pi=pm.packageInstaller
            var session=-1
            try {
                withContext(Dispatchers.IO) {
                    require(packageDescription(pm,file)!=null)
                    val params=PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                    if(Build.VERSION.SDK_INT>=31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
                    session=pi.createSession(params)
                    state.edit().putInt("session",session).commit()
                    pi.openSession(session).use { s ->
                        s.openWrite("base.apk",0,file.length()).use { out ->
                            file.inputStream().use { it.copyTo(out,65536) }
                            s.fsync(out)
                        }
                    }
                }
                require(a.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                val callback=Intent(a,InstallResult::class.java).setAction("dev.atvrelay.tv.INSTALL."+e.id)
                val flags=PendingIntent.FLAG_UPDATE_CURRENT or if(Build.VERSION.SDK_INT>=31) PendingIntent.FLAG_MUTABLE else 0
                val pending=PendingIntent.getBroadcast(a,session,callback,flags)
                pi.openSession(session).use { it.commit(pending.intentSender) }
                state.edit().putBoolean("submitted",true).apply()
            } catch (_:Exception) {
                runCatching { pi.abandonSession(session) }
                state.edit().putBoolean("finished",true).putBoolean("success",false).apply()
                finish()
            } finally { staging=false }
        }
    }
}
