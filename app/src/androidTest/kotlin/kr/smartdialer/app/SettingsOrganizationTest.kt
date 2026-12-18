package kr.smartdialer.app

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import kr.smartdialer.platform.shizuku.ShizukuDebugPort
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsOrganizationTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val device get() = UiDevice.getInstance(instrumentation)
    private val graph get() = (context.applicationContext as DialerApplication).graph
    private fun capture(name: String) {
        val temp = java.io.File(context.cacheDir, "$name.png")
        assertTrue(device.takeScreenshot(temp))
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "settings-$name.png")
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SmartDialerQA")
        }
        val uri = context.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        context.contentResolver.openOutputStream(uri)!!.use { output -> temp.inputStream().use { it.copyTo(output) } }
    }

    @Test fun polishedScreensKeepNavigationAndEntryPointsVisible() {
        val pages = listOf(
            Triple(FeaturesActivity::class.java, "record", "연결된 통화 자동 녹음"),
            Triple(FeaturesActivity::class.java, "ai", "음성 전사 설정"),
            Triple(ImsSettingsActivity::class.java, "ims", "현재 설정 조회"),
            Triple(DeviceControlActivity::class.java, "debug", "디버깅 상태 새로고침"),
            Triple(RecordingFilesActivity::class.java, "files", "새 저장 폴더 지정")
        )
        for((type, section, label) in pages) {
            ActivityScenario.launch<androidx.activity.ComponentActivity>(Intent(context, type).putExtra("section", section)).use {
                assertNotNull(device.wait(Until.findObject(By.text(label)), 5000))
                assertNotNull(device.findObject(By.desc("이전 화면")))
                capture(section)
                if(section == "record") {
                    device.findObject(By.text("녹음 파일 및 폴더 관리")).click()
                    assertNotNull(device.wait(Until.findObject(By.text("새 저장 폴더 지정")), 5000))
                    device.findObject(By.desc("이전 화면")).click()
                    assertNotNull(device.wait(Until.findObject(By.text("연결된 통화 자동 녹음")), 5000))
                }
            }
        }
    }

    @Test fun onlyExternalAutomationRemains() {
        assertEquals("external", ShizukuDebugPort(context).module)
        assertNull(context.packageManager.resolveContentProvider("${context.packageName}.embedded", 0))
        ActivityScenario.launch<FeaturesActivity>(Intent(context, FeaturesActivity::class.java).putExtra("section", "automation")).use {
            assertNotNull(device.wait(Until.findObject(By.text("자동화 설정")), 5000))
            assertTrue(device.hasObject(By.text("Shizuku 권한 연결")))
            assertFalse(device.hasObject(By.text("사용자 승인으로 페어링")))
            assertFalse(device.hasObject(By.text("내장모듈")))
        }
    }
    @Test fun aiHasDedicatedChildrenAndDebugHasNoAiOrConnectionControls() {
        ActivityScenario.launch<FeaturesActivity>(Intent(context, FeaturesActivity::class.java).putExtra("section", "ai")).use {
            assertNotNull(device.wait(Until.findObject(By.text("음성 전사 설정")), 5000))
            assertTrue(device.hasObject(By.text("AI 요약 설정")))
            assertTrue(device.hasObject(By.text("AI 작업 대기열")))
            assertFalse(device.hasObject(By.text("내장 서버 시작")))
        }
        ActivityScenario.launch<DeviceControlActivity>(Intent(context, DeviceControlActivity::class.java)).use {
            assertNotNull(device.wait(Until.findObject(By.text("디버깅 상태 새로고침")), 5000))
            assertFalse(device.hasObject(By.text("Shizuku 권한 연결")))
            assertFalse(device.hasObject(By.text("Shizuku Next 열기")))
            assertFalse(device.hasObject(By.text("내장 서버 · 녹음 · AI · 백업")))
        }
    }
    @Test fun settingsStatusShowsImsRegistrationSeparatelyFromConfiguration() {
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).putExtra("tab", 4)).use {
            assertNotNull(device.wait(Until.findObject(By.text("IMS 등록 상태")), 8000))
            assertTrue(device.hasObject(By.text("상태")))
            assertTrue(device.hasObject(By.text("설정 활성화와 실제 IMS 등록은 별개입니다.")))
            assertFalse(device.hasObject(By.text("저장소 및 백업")))
        }
    }
}

