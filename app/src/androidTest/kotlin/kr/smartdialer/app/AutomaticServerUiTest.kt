package kr.smartdialer.app

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import androidx.work.WorkManager
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** No real server/setting writes: the dedicated emulator has no automation key. */
class AutomaticServerUiTest {
    @Test fun settingsTabAndChildHoldTheServerButOtherTabsAllowIdleShutdown() = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val graph = (context.applicationContext as DialerApplication).graph
        assumeTrue(!graph.automation.hasKey)
        val prefs = context.getSharedPreferences("shizuku_automation", 0)
        val before = prefs.getBoolean("enabled", false)
        prefs.edit().putBoolean("enabled", true).commit()
        try {
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).putExtra("tab", 4)).use { main ->
                assertNotNull(device.wait(Until.findObject(By.text("IMS 등록 상태")), 8000))
                main.onActivity { assertFalse(graph.automaticStopAllowed()) }
                device.wait(Until.findObject(By.text("다이얼러")), 5000)!!.click()
                device.waitForIdle()
                withTimeout(5000) { while (!graph.automaticStopAllowed()) delay(50) }
                assertTrue(graph.automaticStopRequested())
                main.onActivity {
                    val operation = graph.holdSettingsServer()
                    assertFalse(graph.automaticStopAllowed())
                    operation.close()
                }
                withTimeout(5000) { while (!graph.automaticStopAllowed()) delay(50) }
                ActivityScenario.launch<FeaturesActivity>(Intent(context, FeaturesActivity::class.java).putExtra("section", "automation")).use { child ->
                    if (!device.hasObject(By.text("설정·통화에 맞춰 Shizuku 자동 관리")))
                        UiScrollable(UiSelector().scrollable(true)).scrollIntoView(UiSelector().text("설정·통화에 맞춰 Shizuku 자동 관리"))
                    assertNotNull(device.wait(Until.findObject(By.text("설정·통화에 맞춰 Shizuku 자동 관리")), 8000))
                    child.onActivity { assertFalse(graph.automaticStopAllowed()) }
                }
                device.waitForIdle()
                withTimeout(5000) { while (!graph.automaticStopAllowed()) delay(50) }
            }
        } finally {
            prefs.edit().putBoolean("enabled", before).commit()
            WorkManager.getInstance(context).cancelUniqueWork("shizuku-auto-stop").result.get()
        }
    }

    @Test fun automaticManagementCopyExplainsPreparationAndSafeShutdown() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        ActivityScenario.launch<FeaturesActivity>(Intent(context, FeaturesActivity::class.java).putExtra("section", "automation")).use {
            val label = device.wait(Until.findObject(By.text("설정·통화에 맞춰 Shizuku 자동 관리")), 8000)
            if (label == null) UiScrollable(UiSelector().scrollable(true)).scrollIntoView(UiSelector().text("설정·통화에 맞춰 Shizuku 자동 관리"))
            assertNotNull(device.wait(Until.findObject(By.text("설정·통화에 맞춰 Shizuku 자동 관리")), 5000))
            assertTrue(device.hasObject(By.text("설정·수신·발신 때 준비 · 다른 탭에서는 통화·녹음 저장 후 종료")))
            assertFalse(device.hasObject(By.text("녹음 시 자동 시작 · 통화 후 자동 종료")))
            val folder = java.io.File(context.getExternalFilesDir(null), "verification").apply { mkdirs() }
            device.takeScreenshot(java.io.File(folder, "automation-0.11.33-settings.png"))
        }
    }
}
