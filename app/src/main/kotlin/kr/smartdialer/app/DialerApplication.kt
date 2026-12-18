package kr.smartdialer.app

import android.app.Application

class DialerApplication : Application() {
    val graph by lazy { AppGraph(this) }
    override fun onCreate() {
        super.onCreate()
        runCatching {
            getSharedPreferences("call_diagnostics", MODE_PRIVATE).edit().clear().apply()
            android.util.AtomicFile(java.io.File(noBackupFilesDir, "recent-call-log.txt")).delete()
        }
        androidx.work.WorkManager.getInstance(this).cancelUniqueWork("qwen-4b-download")
        val legacy=getSharedPreferences("qwen_model",MODE_PRIVATE)
        val oldDownload=legacy.getLong("download",-1)
        if(oldDownload>=0) { runCatching { getSystemService(android.app.DownloadManager::class.java).remove(oldDownload) }; legacy.edit().remove("download").apply() }
        RemovedLaunchers.clean(this)
        kr.smartdialer.app.ims.RemovedImsIndicator.clean(this)
        ContactsShortcut.publish(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private val resumed = mutableSetOf<android.app.Activity>()
            private fun update() { graph.onForeground(resumed.isNotEmpty(), resumed.any { it is MainActivity },
                resumed.any { it is FeaturesActivity || it is ImsSettingsActivity || it is DeviceControlActivity || it is SetupActivity }) }
            override fun onActivityResumed(activity: android.app.Activity) { resumed.add(activity); update() }
            override fun onActivityPaused(activity: android.app.Activity) { resumed.remove(activity); update() }
            override fun onActivityCreated(activity: android.app.Activity, state: android.os.Bundle?) { }
            override fun onActivityStarted(activity: android.app.Activity) { }
            override fun onActivityStopped(activity: android.app.Activity) { }
            override fun onActivitySaveInstanceState(activity: android.app.Activity, state: android.os.Bundle) { }
            override fun onActivityDestroyed(activity: android.app.Activity) { }
        })
    }
}
