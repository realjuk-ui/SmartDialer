package kr.smartdialer.app

import android.Manifest
import android.appwidget.*
import android.content.*
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.*
import org.junit.Assert.*

/** Runs against the signed 0.9.3 baseline before installing 0.9.4, using platform APIs only. */
class LegacyLauncherSetupTest {
    @Test fun prepareLegacyWidgetAndDynamicShortcutForUpdate() {
        val inst = InstrumentationRegistry.getInstrumentation(); val context = inst.targetContext
        Assume.assumeTrue(UiDevice.getInstance(inst).executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        Assume.assumeTrue(context.packageManager.getPackageInfo(context.packageName, 0).versionName == "0.9.3")
        val oldActivity = ComponentName(context.packageName, "${context.packageName}.ShortcutActivity")
        context.getSharedPreferences("launch_shortcuts", 0).edit().putString("target_qa-legacy-launch", "${context.packageName}/.MainActivity").commit()
        context.getSharedPreferences("widget_apps", 0).edit().putString("app_999", "${context.packageName}/.MainActivity").commit()
        val shortcut = ShortcutInfo.Builder(context, "qa-legacy-launch").setShortLabel("Legacy QA")
            .setIntent(Intent(Intent.ACTION_VIEW).setComponent(oldActivity).putExtra("shortcut_id", "qa-legacy-launch")).build()
        assertTrue(context.getSystemService(ShortcutManager::class.java).addDynamicShortcuts(listOf(shortcut)))
        val host = AppWidgetHost(context, 982); val id = host.allocateAppWidgetId()
        try {
            inst.uiAutomation.adoptShellPermissionIdentity(Manifest.permission.BIND_APPWIDGET)
            assertTrue(context.getSystemService(AppWidgetManager::class.java).bindAppWidgetIdIfAllowed(id, ComponentName(context.packageName, "${context.packageName}.widget.DebugWidget")))
            context.getSharedPreferences("legacy_qa", 0).edit().putInt("widget_id", id).commit()
        } finally { inst.uiAutomation.dropShellPermissionIdentity() }
    }
}
