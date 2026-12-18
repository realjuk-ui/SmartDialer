package kr.smartdialer.app

import android.content.Intent
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import kr.smartdialer.core.recording.RecordingEncoding
import kr.smartdialer.platform.recording.RecordingEncodingPreferences
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Does not record a call or import/move user files. Temporary preferences are restored. */
class RecordingSettingsDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val device get() = UiDevice.getInstance(instrumentation)
    private fun text(value: String) = checkNotNull(device.wait(Until.findObject(By.text(value)), 8000)) { "Missing $value" }
    private fun capture(name: String) {
        val folder = File(context.getExternalFilesDir(null), "recording-settings-qa").apply { mkdirs() }
        device.takeScreenshot(File(folder, "$name.png"))
    }

    @Test fun presetsPersistAndAacEncoderAcceptsEveryRequestedConfiguration() {
        val preferences = RecordingEncodingPreferences(context)
        val before = preferences.selected()
        try {
            RecordingEncoding.entries.forEach { encoding ->
                preferences.select(encoding)
                assertEquals(encoding, RecordingEncodingPreferences(context).selected())
                val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, encoding.sampleRate, 1).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, encoding.bitRate)
                }
                val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                try { codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) } finally { codec.release() }
            }
        } finally { preferences.select(before) }
    }

    @Test fun childPagesShowInBothThemesAndDirectBackReturnsToParent() {
        val appearance = context.getSharedPreferences("appearance", 0)
        val hadDark = appearance.contains("dark_mode")
        val before = appearance.getBoolean("dark_mode", false)
        try {
            for (dark in listOf(false, true)) {
                appearance.edit().putBoolean("dark_mode", dark).commit()
                val mode = if (dark) "dark" else "light"
                ActivityScenario.launch<FeaturesActivity>(Intent(context, FeaturesActivity::class.java).putExtra("section", "record")).use { scenario ->
                    scenario.onActivity { activity ->
                        activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        activity.setTurnScreenOn(true)
                    }
                    val deadline = android.os.SystemClock.uptimeMillis() + 120000
                    while (context.getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked && android.os.SystemClock.uptimeMillis() < deadline) android.os.SystemClock.sleep(500)
                    text("녹음 설정")
                    UiScrollable(UiSelector().scrollable(true)).scrollIntoView(UiSelector().text("녹음 음질"))
                    text("녹음 음질"); capture("$mode-quality")
                }
                for ((page, title) in listOf("settings" to "녹음 파일 및 폴더", "rules" to "파일명 규칙", "organize" to "녹음 가져오기·정리")) {
                    ActivityScenario.launch<RecordingFilesActivity>(Intent(context, RecordingFilesActivity::class.java).putExtra("page", page)).use { scenario ->
                        text(title); capture("$mode-$page")
                        device.pressBack()
                        device.waitForIdle()
                        assertEquals(androidx.lifecycle.Lifecycle.State.DESTROYED, scenario.state)
                    }
                }
            }
        } finally {
            appearance.edit().apply { if (hadDark) putBoolean("dark_mode", before) else remove("dark_mode") }.commit()
        }
    }
}
