package kr.smartdialer.app

import android.content.*
import android.content.pm.PackageManager
import android.appwidget.AppWidgetManager
import android.content.pm.ShortcutManager
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import org.junit.Assert.*
import org.junit.Test

class ConfirmedSettingsTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val device get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    @Test fun legacyLauncherComponentsAndSavedTargetsAreRemoved() {
        for (name in listOf(".ShortcutActivity", ".widget.WidgetConfigureActivity", ".widget.WidgetLaunchActivity")) {
            try { context.packageManager.getActivityInfo(ComponentName(context.packageName, context.packageName + name), 0); fail("Legacy activity still registered") }
            catch (_: PackageManager.NameNotFoundException) { }
        }
        try { context.packageManager.getReceiverInfo(ComponentName(context.packageName, "${context.packageName}.widget.DebugWidget"), 0); fail("Legacy widget still registered") }
        catch (_: PackageManager.NameNotFoundException) { }
        assertTrue(context.getSharedPreferences("launch_shortcuts", 0).all.isEmpty())
        assertTrue(context.getSharedPreferences("widget_apps", 0).all.isEmpty())
        assertFalse(context.getSystemService(ShortcutManager::class.java).dynamicShortcuts.any { it.id == "qa-legacy-launch" })
        val oldId = context.getSharedPreferences("legacy_qa", 0).getInt("widget_id", -1)
        if (oldId >= 0) assertNull(context.getSystemService(AppWidgetManager::class.java).getAppWidgetInfo(oldId))
    }
    @Test fun imsEditingRequiresQueryAndSimSelection() {
        ActivityScenario.launch<ImsSettingsActivity>(Intent(context, ImsSettingsActivity::class.java)).use {
            val query = device.wait(Until.findObject(By.text("현재 설정 조회")), 8000)
            assertNotNull(query)
            query.click()
            assertFalse(device.wait(Until.gone(By.text("SIM을 선택하고 현재 설정을 조회하세요")), 2500))
            assertTrue(device.hasObject(By.text("VOLTE")))
        }
    }
}
