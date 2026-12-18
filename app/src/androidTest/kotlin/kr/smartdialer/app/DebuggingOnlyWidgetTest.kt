package kr.smartdialer.app

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kr.smartdialer.app.widget.DebugWidgetActionWorker
import kr.smartdialer.app.widget.DebugToggleWidget
import kr.smartdialer.app.widget.DebugWidgetState
import kr.smartdialer.platform.shizuku.AutomationStatus
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class DebuggingOnlyWidgetTest {
    @Test fun automationOffWidgetCanEnableDebuggingWithoutAShizukuKeyAndPreservesAutomation() = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        assumeTrue(UiDevice.getInstance(inst).executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val graph = (context.applicationContext as DialerApplication).graph
        assertTrue("Grant WRITE_SECURE_SETTINGS to the dedicated emulator app before testing", graph.automation.settingsPermission)
        val prefs = context.getSharedPreferences("shizuku_automation", 0)
        val enabled = prefs.getBoolean("enabled", false)
        val managed = prefs.getBoolean("managed", false)
        val unverified = prefs.getBoolean("recording_unverified", false)
        prefs.edit().putBoolean("enabled", false).putBoolean("managed", false).putBoolean("recording_unverified", false).commit()
        try {
            val request = OneTimeWorkRequestBuilder<DebugWidgetActionWorker>().setInputData(workDataOf("on" to true)).build()
            val work = WorkManager.getInstance(context)
            work.enqueue(request)
            val result = withTimeout(15000) { work.getWorkInfoByIdFlow(request.id).first { it?.state?.isFinished == true }!! }
            assertEquals(result.outputData.getString("message"), WorkInfo.State.SUCCEEDED, result.state)
            assertFalse(prefs.getBoolean("enabled", true))
            assertFalse(prefs.getBoolean("managed", true))
            assertFalse(prefs.getBoolean("recording_unverified", true))
        } finally {
            WorkManager.getInstance(context).cancelUniqueWork("debug-widget-post-toggle-check").result.get()
            prefs.edit().putBoolean("enabled", enabled).putBoolean("managed", managed).putBoolean("recording_unverified", unverified).commit()
        }
    }

    @Test fun appliedOffStaysVisibleWhenReadIsRestrictedButAnObservedOnWins() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        assumeTrue(UiDevice.getInstance(inst).executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val cache = DebugWidgetState(context)
        cache.applied(false)
        inst.runOnMainSync {
            val on = AutomationStatus(false, false, true, false, true, false, false, "")
            val parent = android.widget.FrameLayout(context)
            val actualOn = DebugToggleWidget.views(context, 0, on).apply(context, parent)
                .findViewById<android.view.View>(R.id.widget_toggle).contentDescription.toString()
            assertTrue(actualOn, actualOn.startsWith("디버깅 ON"))
            val unknown = DebugToggleWidget.views(context, 0, on.copy(usb = null, wireless = null)).apply(context, parent)
                .findViewById<android.view.View>(R.id.widget_toggle).contentDescription.toString()
            assertTrue(unknown, unknown.startsWith("디버깅 OFF 적용"))
            assertTrue(unknown, unknown.contains("조회 불가"))
            val offView = DebugToggleWidget.views(context, 0, on.copy(usb = null, wireless = null)).apply(context, parent)
            assertEquals("OFF 적용", offView.findViewById<android.widget.TextView>(R.id.widget_state).text.toString())
            assertEquals("조회 불가", offView.findViewById<android.widget.TextView>(R.id.widget_note).text.toString())
            val busyView = DebugToggleWidget.views(context, 0, on, busy = true).apply(context, parent)
            assertEquals("변경 중", busyView.findViewById<android.widget.TextView>(R.id.widget_state).text.toString())
            cache.failed(false)
            val failure = DebugToggleWidget.views(context, 0, on).apply(context, parent)
            assertEquals("끄기 실패", failure.findViewById<android.widget.TextView>(R.id.widget_state).text.toString())
            assertEquals("현재 ON", failure.findViewById<android.widget.TextView>(R.id.widget_note).text.toString())
            cache.clearFailure()
            val density = context.resources.displayMetrics.density
            offView.measure(android.view.View.MeasureSpec.makeMeasureSpec((150 * density).toInt(), android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec((80 * density).toInt(), android.view.View.MeasureSpec.EXACTLY))
            offView.layout(0, 0, offView.measuredWidth, offView.measuredHeight)
            val bitmap = android.graphics.Bitmap.createBitmap(offView.width, offView.height, android.graphics.Bitmap.Config.ARGB_8888)
            offView.draw(android.graphics.Canvas(bitmap))
            java.io.File(context.getExternalFilesDir(null), "verification").apply { mkdirs() }.resolve("widget-0.11.34-off.png")
                .outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }

    @Test fun automationOnWithoutAKeyFailsBeforeEitherSettingOrServerAction() = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val graph = (context.applicationContext as DialerApplication).graph
        assumeTrue(!graph.automation.hasKey)
        val prefs = context.getSharedPreferences("shizuku_automation", 0)
        val before = listOf("enabled", "managed", "recording_unverified").associateWith { prefs.getBoolean(it, false) }
        prefs.edit().putBoolean("enabled", true).putBoolean("managed", false).putBoolean("recording_unverified", false).commit()
        val usb = device.executeShellCommand("settings get global adb_enabled").trim()
        try {
            for (on in listOf(false, true)) {
                val request = OneTimeWorkRequestBuilder<DebugWidgetActionWorker>().setInputData(workDataOf("on" to on)).build()
                val work = WorkManager.getInstance(context)
                work.enqueue(request)
                val result = withTimeout(15000) { work.getWorkInfoByIdFlow(request.id).first { it?.state?.isFinished == true }!! }
                assertEquals(result.outputData.getString("message"), WorkInfo.State.FAILED, result.state)
                assertTrue(result.outputData.getString("message").orEmpty().contains("인증키"))
                assertEquals(usb, device.executeShellCommand("settings get global adb_enabled").trim())
                assertTrue(prefs.getBoolean("enabled", false))
                assertFalse(prefs.getBoolean("managed", true))
            }
        } finally {
            prefs.edit().apply { before.forEach { (key, value) -> putBoolean(key, value) } }.commit()
        }
    }
}
