package kr.smartdialer.app

import android.Manifest
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

object AppSetup {
    const val PREFS = "initial_setup"
    fun permissions(sdk: Int = Build.VERSION.SDK_INT): List<Pair<String, String>> = buildList {
        add(Manifest.permission.CALL_PHONE to "전화 발신")
        add(Manifest.permission.READ_PHONE_STATE to "전화 상태 · SIM")
        add(Manifest.permission.READ_CALL_LOG to "통화기록")
        add(Manifest.permission.READ_CONTACTS to "연락처")
        add(Manifest.permission.RECORD_AUDIO to "마이크 · 녹음")
        add(Manifest.permission.CAMERA to "카메라 · 영상통화")
        if(sdk >= 33) add(Manifest.permission.POST_NOTIFICATIONS to "통화 알림")
    }
    fun missing(context: Context) = permissions().map { it.first }.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
    fun isDefault(context: Context) = context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_DIALER) == true
    fun roleIntent(context: Context): Intent {
        val roles = context.getSystemService(RoleManager::class.java)
        return if(roles != null && roles.isRoleAvailable(RoleManager.ROLE_DIALER)) roles.createRequestRoleIntent(RoleManager.ROLE_DIALER)
        else Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
    }
    fun fullScreenAllowed(context: Context): Boolean = Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
    fun shouldStart(context: Context, intent: Intent): Boolean = intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER) && intent.data == null &&
        !context.getSharedPreferences(PREFS, 0).getBoolean("seen", false)
}
