package kr.smartdialer.app

import android.content.*
import android.appwidget.*
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import androidx.work.*
import kotlinx.coroutines.*
import kr.smartdialer.app.widget.*
import kr.smartdialer.core.model.*
import org.junit.*
import org.junit.Assert.*
import rikka.shizuku.Shizuku

/** Real Shizuku Next protocol, with a public fixture token seeded ONLY on the disposable emulator. */
class AutomationIntegrationTest {
    @Test fun encryptedKeyEntryAndRejectedAuthentication() = runBlocking<Unit> {
        val inst = InstrumentationRegistry.getInstrumentation(); val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        Assume.assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val graph = (context.applicationContext as DialerApplication).graph
        val token = "SmartDialer-QA-only-auth-token"
        var localOn: String? = null; var localOff: String? = null
        fun capture() { device.dumpWindowHierarchy(java.io.File(context.getExternalFilesDir(null), "qa-auto-failure.xml")) }
        fun text(value: String) = device.wait(Until.findObject(By.text(value)), 12000) ?: run { capture(); error("Required QA control missing") }
        fun scroll(value: String) { if (!device.hasObject(By.text(value))) UiScrollable(UiSelector().scrollable(true)).scrollIntoView(UiSelector().text(value)) }
        fun global(name: String) = device.executeShellCommand("settings get global $name").trim()
        withTimeout(10000) { while (!Shizuku.pingBinder()) delay(100) }
        graph.debug.selectModule("external"); graph.debug.enableConnection()
        try {
            ActivityScenario.launch<FeaturesActivity>(Intent(context, FeaturesActivity::class.java).putExtra("section", "shizuku")).use {
                text("외장모듈 권한 연결").click()
                if (Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    val allow = device.wait(Until.findObject(By.text(java.util.regex.Pattern.compile("(?i)(Allow all the time|Allow|항상 허용|허용)"))), 10000)
                        ?: device.findObject(By.res("android:id/button1"))
                    checkNotNull(allow) { "Shizuku approval dialog missing" }.click()
                }
                withTimeout(10000) { while (graph.debug.service() == null) delay(100) }
                assertTrue("Permission preparation through approved UserService failed", graph.debug.prepareAutomationPermission() is Outcome.Ok)
                if (!device.hasObject(By.desc("자동화 인증키 입력"))) UiScrollable(UiSelector().scrollable(true)).scrollIntoView(UiSelector().description("자동화 인증키 입력"))
                val input = checkNotNull(device.wait(Until.findObject(By.desc("자동화 인증키 입력")), 8000))
                // Compose exposes the description as a child of the editable node.
                var editable = input
                while (editable.className != "android.widget.EditText") editable = checkNotNull(editable.parent)
                editable.text = token
                device.waitForIdle()
                it.onActivity { activity -> activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(activity.window.decorView.windowToken, 0) }
                scroll("자동화 인증키 저장"); text("자동화 인증키 저장").click()
                try { withTimeout(5000) { while (!graph.automation.hasKey) delay(100) } }
                catch (e: TimeoutCancellationException) { capture(); throw AssertionError("Credential entry through the settings UI failed", e) }
                scroll("인증키 저장됨 · 암호화 보관")
                text("인증키 저장됨 · 암호화 보관")
                assertFalse(device.hasObject(By.text(token)))
                assertTrue(graph.automation.hasKey)
                assertFalse(context.getSharedPreferences("automation_secret", 0).all.values.any { it.toString().contains(token) })
            }
            graph.automation.save("moe.shizuku.privileged.api", "SmartDialer-QA-wrong-auth-token")
            assertTrue("Wrong key must not stop server", graph.automation.stop(manual = true) is Outcome.Err)
            assertTrue(Shizuku.pingBinder()); assertEquals("1", global("adb_enabled"))
            graph.automation.save("moe.shizuku.privileged.api", token)
        } finally {
            graph.automation.save("moe.shizuku.privileged.api", token)
            graph.automation.clearKey()
        }
    }
}
