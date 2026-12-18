package kr.smartdialer.app

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.SpeechCapability
import org.junit.*
import org.junit.Assert.*
import java.util.concurrent.atomic.AtomicReference

class TranscriptionPickerTest {
    @Test fun choosingModuleIsRequiredAndUnsupportedChoiceDoesNotEnqueue() {
        val inst = InstrumentationRegistry.getInstrumentation(); val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        Assume.assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val selected = AtomicReference<SpeechEngine?>()
        val capabilities = listOf(
            SpeechCapability(SpeechEngine.WHISPER_SMALL, Capability(Availability.READY, "Whisper prepared"), setOf("ko-KR"), true),
            SpeechCapability(SpeechEngine.MLKIT_BASIC, Capability(Availability.READY, "Basic prepared"), setOf("ko-KR"), true),
            SpeechCapability(SpeechEngine.MLKIT_ADVANCED, Capability(Availability.UNSUPPORTED, "Advanced unavailable"), emptySet(), false))
        ActivityScenario.launch<MainActivity>(Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:"), context, MainActivity::class.java)).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { SmartDialerTheme {
                TranscriptionEnginePicker({ capabilities }, false, "", { selected.set(it) }, {}, {})
            } } }
            fun label(value: String) = checkNotNull(device.wait(Until.findObject(By.text(value)), 8000))
            label("Basic prepared")
            label("선택한 모듈로 전사").click(); assertNull(selected.get())
            label("Google Advanced").click(); label("선택한 모듈로 전사").click(); assertNull(selected.get())
            label("Google Basic").click(); label("선택한 모듈로 전사").click()
            assertEquals(SpeechEngine.MLKIT_BASIC, selected.get())
        }
    }
}
