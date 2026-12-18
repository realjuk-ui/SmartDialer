package kr.smartdialer.app

import android.content.Intent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import android.telecom.Call
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import kr.smartdialer.app.calling.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
class CallScreenTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val device get() = UiDevice.getInstance(instrumentation)

    private fun assertAction(actions: List<CallAction>, expected: CallAction) {
        val deadline = android.os.SystemClock.uptimeMillis() + 3000
        while(actions.lastOrNull() != expected && android.os.SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync()
            android.os.SystemClock.sleep(20)
        }
        assertEquals("Expected callback: $expected", expected, actions.lastOrNull())
    }

    private fun render(content: @androidx.compose.runtime.Composable () -> Unit): ActivityScenario<MainActivity> =
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).apply {
            onActivity { activity ->
                activity.enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
                activity.setContent { SmartDialerTheme { content() } }
            }
        }

    private fun capture(name: String) {
        val file = java.io.File(context.cacheDir, "$name.png")
        device.waitForIdle()
        assertTrue(device.takeScreenshot(file))
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "call-$name.png")
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SmartDialerCallQA")
        }
        val uri = context.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        context.contentResolver.openOutputStream(uri)!!.use { output -> file.inputStream().use { it.copyTo(output) } }
    }

    @Test fun incomingShowsAnswerRejectAndDispatchesTheirDistinctActions() {
        val actions = CopyOnWriteArrayList<CallAction>()
        render { CallScreen(CallScreenState("김민서", "010-1234-5678", "수신 중", incoming = true, canMessage = true), { actions += it }, {}) }.use {
            assertNotNull(device.wait(Until.findObject(By.desc("응답")), 5000))
            assertNotNull(device.findObject(By.desc("거절")))
            assertFalse(device.hasObject(By.desc("녹음")))
            capture("incoming")
            val answer = device.findObject(By.desc("응답")).visibleBounds
            assertTrue(device.click(answer.centerX(), answer.centerY()))
            assertTrue(device.swipe(answer.centerX(), answer.centerY(), answer.centerX(), answer.centerY() - answer.height() / 4, 16))
            assertTrue(device.swipe(answer.centerX(), answer.centerY(), answer.centerX(), answer.centerY() + answer.height(), 24))
            instrumentation.waitForIdleSync()
            assertFalse(actions.contains(CallAction.ANSWER))
            assertTrue(device.swipe(answer.centerX(), answer.centerY(), answer.centerX(), answer.centerY() - answer.height(), 24))
            assertAction(actions, CallAction.ANSWER)
            assertEquals(1, actions.count { action -> action == CallAction.ANSWER })
            device.findObject(By.desc("거절")).click()
            assertAction(actions, CallAction.REJECT)
        }
    }

    @Test fun outgoingCannotRecordBeforeConnectionAndKeepsEndAvailable() {
        val actions = CopyOnWriteArrayList<CallAction>()
        render { CallScreen(CallScreenState("김민서", "010-1234-5678", "전화 거는 중…", audioAvailable = true), { actions += it }, {}) }.use {
            assertNotNull(device.wait(Until.findObject(By.desc("통화 종료")), 5000))
            val record = device.findObject(By.desc("녹음"))
            assertNotNull(record)
            assertFalse(record.isEnabled)
            assertFalse(device.findObject(By.desc("영상 전환")).isEnabled)
            assertFalse(device.findObject(By.desc("통화 합치기")).isEnabled)
            capture("outgoing")
            record.click()
            assertFalse(actions.contains(CallAction.RECORD))
            device.findObject(By.desc("통화 종료")).click()
            assertAction(actions, CallAction.END)
        }
    }

    @Test fun recordingFollowsReportedStateAndKeypadKeepsEndReachable() {
        val actions = CopyOnWriteArrayList<CallAction>()
        val digits = CopyOnWriteArrayList<Char>()
        val state = mutableStateOf(CallScreenState("김민서", "010-1234-5678", "통화 중 · 00:56", canRecord = true, canHold = true, audioAvailable = true))
        render { CallScreen(state.value, { actions += it }, { digits += it }) }.use {
            assertNotNull(device.wait(Until.findObject(By.desc("녹음")), 5000))
            device.findObject(By.desc("녹음")).click()
            assertAction(actions, CallAction.RECORD)
            assertFalse("A tap alone must not claim recording succeeded", device.hasObject(By.desc("녹음 중지")))
            instrumentation.runOnMainSync { state.value = state.value.copy(recording = true, recordingStatus = "녹음 중 · 혼합 채널 (양방향 품질 미확인)") }
            assertNotNull(device.wait(Until.findObject(By.desc("녹음 중지")), 5000))
            assertTrue(device.findObject(By.desc("녹음 중지")).isEnabled)
            capture("recording")
            device.findObject(By.desc("녹음 중지")).click()
            device.waitForIdle()
            assertEquals(2, actions.count { action -> action == CallAction.RECORD })
            instrumentation.runOnMainSync { state.value = state.value.copy(recording = false, recordingStatus = "녹음 준비 실패") }
            assertNotNull(device.wait(Until.findObject(By.text("녹음 준비 실패")), 5000))
            assertFalse(device.hasObject(By.desc("녹음 중지")))
            device.findObject(By.desc("키패드")).click()
            assertNotNull(device.wait(Until.findObject(By.text("1")), 5000))
            device.findObject(By.text("1")).click()
            assertEquals(listOf('1'), digits.toList())
            assertTrue(device.findObject(By.desc("통화 종료")).visibleBounds.height() > 0)
            device.findObject(By.desc("키패드 닫기")).click()
            assertNotNull(device.wait(Until.findObject(By.desc("녹음")), 5000))
        }
    }

    @Test fun callStatusDistinguishesDialingAndConnectedAndFormatsElapsedTime() {
        assertEquals("수신 중", callStatus(Call.STATE_RINGING, 0, 1000))
        assertEquals("전화 거는 중…", callStatus(Call.STATE_DIALING, 0, 1000))
        assertEquals("연결 중…", callStatus(Call.STATE_CONNECTING, 0, 1000))
        assertEquals("통화 중 · 00:56", callStatus(Call.STATE_ACTIVE, 1000, 57000))
        assertEquals("통화 중 · 1:00:01", callStatus(Call.STATE_ACTIVE, 1000, 3602000))
        assertEquals("통화 중 · 00:00", callStatus(Call.STATE_ACTIVE, 2000, 1000))
    }
    @Test fun cameraSwitchAndEndStayAccessibleBelowSelfPreview() {
        val actions = CopyOnWriteArrayList<CallAction>()
        render {
            CallScreen(CallScreenState("영상통화 테스트", status = "통화 중 · 00:36", video = true, canVideo = true, audioAvailable = true), { actions += it }, {}, videoContent = {
                VideoPanes(false, .75f, 4f / 3f, peer = {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize())
                }) { androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) }
            })
        }.use {
            val preview = device.wait(Until.findObject(By.desc("내 영상")), 5000)!!.visibleBounds
            assertTrue(preview.bottom <= device.findObject(By.desc("카메라 전환")).visibleBounds.top)
            assertTrue(preview.bottom <= device.findObject(By.desc("통화 종료")).visibleBounds.top)
            device.findObject(By.desc("카메라 전환")).click()
            assertAction(actions, CallAction.SWITCH_CAMERA)
            capture("video-self-controls")
            device.findObject(By.desc("통화 종료")).click()
            assertAction(actions, CallAction.END)
        }
    }

}
