package kr.smartdialer.app

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatGptSettingsUiTest {
    @Test fun accountLoginIsVisibleInSummarySettings() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(Intent(context, FeaturesActivity::class.java)
            .putExtra("section", "summary").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            val device = UiDevice.getInstance(instrumentation)
            assertTrue(device.wait(Until.hasObject(By.text("Continue with ChatGPT")), 10000))
            assertTrue(device.hasObject(By.text("ChatGPT 계정 · 통화 요약")))
            assertFalse(device.hasObject(By.textStartsWith("ChatGPT 연결 완료")))
            assertTrue(device.takeScreenshot(File(context.getExternalFilesDir(null), "chatgpt-summary-settings.png")))
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }
}
