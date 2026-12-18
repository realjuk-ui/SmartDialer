package kr.smartdialer.app

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import kotlinx.coroutines.runBlocking
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.FavoriteNumber
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RequestedUiChangesTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val device get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val graph get() = (context.applicationContext as DialerApplication).graph

    @Test fun favoritesHideNumbersAndKeepManagementInEdit() = runBlocking<Unit> {
        val number = "+12025550996"
        val original = graph.favorites.list().firstOrNull { it.normalizedNumber == number }
        try {
            graph.favorites.save(FavoriteNumber(null, "즐겨찾기 테스트", number))
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).putExtra("tab", 0)).use {
                assertNotNull(device.wait(Until.findObject(By.text("즐겨찾기 테스트")), 5000))
                assertFalse(device.hasObject(By.text(number)))
                assertFalse(device.hasObject(By.text("해제")))
                assertFalse(device.hasObject(By.text("즐겨찾기 추가")))
                device.findObject(By.text("편집")).click()
                assertNotNull(device.wait(Until.findObject(By.text("즐겨찾기 추가")), 5000))
                assertTrue(device.hasObject(By.text("해제")))
                device.findObject(By.text("완료")).click()
                assertNotNull(device.wait(Until.findObject(By.text("편집")), 5000))
                assertFalse(device.hasObject(By.text("해제")))
            }
        } finally { if(original == null) graph.favorites.remove(number) else graph.favorites.save(original) }
    }
    @Test fun transcriptionDefaultPersistsWithoutStartingDownload() {
        val original = graph.preferredSpeechEngine()
        try {
            ActivityScenario.launch<FeaturesActivity>(Intent(context, FeaturesActivity::class.java).putExtra("section", "transcription")).use {
                assertNotNull(device.wait(Until.findObject(By.text("기본 음성 전사")), 5000))
                device.findObject(By.text("Google Basic")).click()
                assertNotNull(device.wait(Until.findObject(By.text("선택됨: Google Basic")), 5000))
                assertEquals(SpeechEngine.MLKIT_BASIC, graph.preferredSpeechEngine())
            }
            assertEquals(SpeechEngine.MLKIT_BASIC, AppGraph(context).preferredSpeechEngine())
        } finally { graph.selectSpeechEngine(original) }
    }
}
