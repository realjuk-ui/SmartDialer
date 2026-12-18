package kr.smartdialer.app

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import kr.smartdialer.app.calling.*
import kr.smartdialer.platform.history.RecentCallerHistory
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class IncomingHistorySettingsTest {
    @Test fun historyCheckboxesControlRowsAndBodyAndSkipDisabledHistory() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val prefs = context.getSharedPreferences("features", 0)
        val keys = listOf(INCOMING_RECENT_CALL, INCOMING_RECENT_MESSAGE, INCOMING_MESSAGE_BODY)
        val previous = keys.associateWith { if (prefs.contains(it)) prefs.getBoolean(it, true) else null }
        val graph = (context.applicationContext as DialerApplication).graph
        val reads = java.util.concurrent.atomic.AtomicInteger()
        graph.diagnosticsOnly = true
        try {
            prefs.edit().also { editor -> keys.forEach { editor.remove(it) } }.commit()
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).putExtra("tab", 4)).use { screen ->
                screen.onActivity { activity -> activity.setContent { SmartDialerTheme(darkBackground = true) {
                    val options = incomingHistoryOptions()
                    val history = incomingCallerHistory("history-settings-test", "01012345678", true, 3000, options) { _, _ ->
                        reads.incrementAndGet()
                        RecentCallerHistory(callAtMs = 1000, messageAtMs = 2000, messageBody = "private_test_message")
                    }
                    CallScreen(CallScreenState("설정 테스트 연락처", "01012345678", "수신 중", incoming = true,
                        recentCall = history?.call, recentMessage = history?.message), {}, {})
                } } }
                assertNotNull(device.wait(Until.findObject(By.textContains("private_test_message")), 8000))
                assertTrue(device.hasObject(By.textStartsWith("최근 통화 · ")))
                inst.runOnMainSync { prefs.edit().putBoolean(INCOMING_MESSAGE_BODY, false).commit() }
                assertTrue(device.wait(Until.gone(By.textContains("private_test_message")), 5000))
                assertNotNull(device.wait(Until.findObject(By.textStartsWith("최근 문자 · ")), 5000))
                inst.runOnMainSync { prefs.edit().putBoolean(INCOMING_RECENT_CALL, false).commit() }
                assertTrue(device.wait(Until.gone(By.textStartsWith("최근 통화 · ")), 5000))
                device.waitForIdle()
                val beforeDisabled = reads.get()
                inst.runOnMainSync { prefs.edit().putBoolean(INCOMING_RECENT_MESSAGE, false).commit() }
                assertTrue(device.wait(Until.gone(By.textStartsWith("최근 문자 · ")), 5000))
                inst.waitForIdleSync()
                assertEquals(beforeDisabled, reads.get())
                inst.runOnMainSync { prefs.edit().putBoolean(INCOMING_RECENT_CALL, true).commit() }
                assertNotNull(device.wait(Until.findObject(By.textStartsWith("최근 통화 · ")), 5000))
                assertFalse(device.hasObject(By.textStartsWith("최근 문자 · ")))
                assertFalse(device.hasObject(By.textContains("private_test_message")))
            }
            ActivityScenario.launch<FeaturesActivity>(Intent(context, FeaturesActivity::class.java).putExtra("section", "call_alerts")).use {
                fun click(label: String) {
                    val node = device.wait(Until.findObject(By.text(label)), 5000)
                    assertNotNull(node); node!!.click(); inst.waitForIdleSync()
                }
                click("문자 내용 표시")
                assertFalse("Body option must stay disabled while message row is off", prefs.getBoolean(INCOMING_MESSAGE_BODY, true))
                click("최근 문자 1건 표시")
                assertTrue(prefs.getBoolean(INCOMING_RECENT_MESSAGE, false))
                click("문자 내용 표시")
                assertTrue(prefs.getBoolean(INCOMING_MESSAGE_BODY, false))
                click("최근 통화 1건 표시")
                assertFalse(prefs.getBoolean(INCOMING_RECENT_CALL, true))
                val folder = java.io.File(context.getExternalFilesDir(null), "verification").apply { mkdirs() }
                device.takeScreenshot(java.io.File(folder, "incoming-settings-0.11.36.png"))
            }
        } finally {
            graph.diagnosticsOnly = false
            prefs.edit().also { editor -> previous.forEach { (key, value) -> if (value == null) editor.remove(key) else editor.putBoolean(key, value) } }.commit()
        }
    }
}
