package kr.smartdialer.app

import android.Manifest
import android.appwidget.*
import android.content.*
import android.graphics.*
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kr.smartdialer.app.widget.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

class DeviceFeaturesTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val device get() = UiDevice.getInstance(instrumentation)
    @Test fun controlScreenHasNoOldLauncherOrHidingOptions() {
        ActivityScenario.launch<DeviceControlActivity>(Intent(context, DeviceControlActivity::class.java)).use {
            assertNotNull(device.wait(Until.findObject(By.text("디버깅 상태 새로고침")), 8000))
            assertFalse(device.hasObject(By.text("디버깅 숨기기")))
            assertFalse(device.hasObject(By.text("개발자모드 숨기기")))
            assertFalse(device.hasObject(By.text("바탕화면 바로가기 만들기")))
        }
    }
    @Test fun twoByOneWidgetBindsRendersAndRefreshesWithoutAppPicker() = runBlocking<Unit> {
        Assume.assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val host = AppWidgetHost(context, 981)
        val id = host.allocateAppWidgetId()
        try {
            instrumentation.uiAutomation.adoptShellPermissionIdentity(Manifest.permission.BIND_APPWIDGET)
            val manager = AppWidgetManager.getInstance(context)
            assertTrue(manager.bindAppWidgetIdIfAllowed(id, ComponentName(context, DebugToggleWidget::class.java)))
            instrumentation.uiAutomation.dropShellPermissionIdentity()
            val info = manager.getAppWidgetInfo(id)
            assertEquals(2, info.targetCellWidth); assertEquals(1, info.targetCellHeight); assertNull(info.configure)
            val before = System.currentTimeMillis()
            context.sendBroadcast(Intent(context, DebugToggleWidget::class.java).setAction("${context.packageName}.DEBUG_WIDGET_REFRESH"))
            withTimeout(15000) { while (context.getSharedPreferences("debug_widget", 0).getLong("refreshed", 0) < before) delay(100) }
            val state = (context.applicationContext as DialerApplication).graph.automation.status()
            instrumentation.runOnMainSync {
                val view = host.createView(context, id, info)
                view.updateAppWidget(DebugToggleWidget.views(context, id, state))
                val density = context.resources.displayMetrics.density
                val width = (180 * density).toInt(); val height = (80 * density).toInt()
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)); view.layout(0, 0, width, height)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap)); File(context.getExternalFilesDir(null), "qa-widget.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
                assertEquals("DEBUG", view.findViewById<android.widget.TextView>(R.id.widget_status).text.toString())
                assertEquals(5, view.findViewById<android.widget.TextView>(R.id.widget_status).layout.getLineEnd(0))
                assertTrue(view.findViewById<View>(R.id.widget_toggle).contentDescription.toString().contains("ON/OFF 토글"))
                assertEquals("새로고침", view.findViewById<View>(R.id.widget_refresh).contentDescription.toString())
                assertTrue(view.findViewById<android.widget.TextView>(R.id.widget_updated).text.matches(Regex("[0-2][0-9]:[0-5][0-9]")))
            }
        } finally { instrumentation.uiAutomation.dropShellPermissionIdentity(); host.deleteAppWidgetId(id) }
    }
    @Test fun widgetOnlyShowsLastCheckedTimeDuringRenderBusyAndFailure() {
        Assume.assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val cache = DebugWidgetState(context)
        val state = kr.smartdialer.platform.shizuku.AutomationStatus(false, false, false, false, false, false, false, "")
        val checked = maxOf(System.currentTimeMillis(), cache.updatedAt)
        cache.observed(state, checked)
        val expected = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(checked))
        instrumentation.runOnMainSync {
            listOf(DebugToggleWidget.views(context, 0, state), DebugToggleWidget.views(context, 0, state, "request pending", true), DebugToggleWidget.views(context, 0, null, "query failed")).forEach { remote ->
                val view = remote.apply(context, android.widget.FrameLayout(context))
                assertEquals(expected, view.findViewById<android.widget.TextView>(R.id.widget_updated).text.toString())
            }
        }
        assertEquals(checked, cache.checkedAt)
        cache.applied(true)
        assertEquals("ON/OFF must not replace the last explicit refresh time", checked, cache.checkedAt)
    }
    @Test fun runningShizukuDoesNotTurnTheDebuggingWidgetOn() {
        Assume.assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val cache = DebugWidgetState(context)
        cache.applied(true)
        val serverAlive = kr.smartdialer.platform.shizuku.AutomationStatus(true, true, true, true, false, false, false, "")
        cache.observed(serverAlive)
        assertEquals(false, cache.lastApplied)
        cache.observed(serverAlive.copy(usb = null, wireless = null))
        assertEquals(false, cache.lastApplied)
    }
    @Test fun widgetClickEnqueuesBroadcastWorkWithoutOpeningApp() = runBlocking<Unit> {
        Assume.assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val host = AppWidgetHost(context, 984); val id = host.allocateAppWidgetId()
        try {
            instrumentation.uiAutomation.adoptShellPermissionIdentity(Manifest.permission.BIND_APPWIDGET)
            val manager = AppWidgetManager.getInstance(context)
            assertTrue(manager.bindAppWidgetIdIfAllowed(id, ComponentName(context, DebugToggleWidget::class.java)))
            instrumentation.uiAutomation.dropShellPermissionIdentity()
            val work = androidx.work.WorkManager.getInstance(context)
            val previous = work.getWorkInfosForUniqueWorkFlow("debug-widget-action").first().map { it.id }.toSet()
            device.pressHome(); val home = device.currentPackageName
            instrumentation.runOnMainSync {
                val view = DebugToggleWidget.views(context, id, null).apply(context, android.widget.FrameLayout(context))
                assertTrue(view.findViewById<View>(R.id.widget_toggle).performClick())
            }
            withTimeout(15000) {
                work.getWorkInfosForUniqueWorkFlow("debug-widget-action").first { list -> list.any { it.id !in previous && it.state.isFinished } }
            }
            assertEquals(home, device.currentPackageName)
            assertFalse(device.hasObject(By.text("디버깅 변경 중")))
        } finally { instrumentation.uiAutomation.dropShellPermissionIdentity(); host.deleteAppWidgetId(id) }
    }
}
