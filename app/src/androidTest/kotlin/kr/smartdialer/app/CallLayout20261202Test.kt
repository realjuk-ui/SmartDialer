package kr.smartdialer.app

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import kr.smartdialer.app.calling.*
import org.junit.Test
import org.junit.Assert.*

/** Synthetic screens only; never creates or answers a Telecom call. */
class CallLayout20261202Test {
    @Test fun landscapeGroupsEqualSquareVideosBesideSeparateControls() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        val graph = (context.applicationContext as DialerApplication).graph
        graph.diagnosticsOnly = true
        try {
            device.setOrientationLeft()
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).putExtra("tab", 4)).use { screen ->
                screen.onActivity { activity ->
                    activity.setContent {
                        SmartDialerTheme(darkBackground = true) {
                            CallScreen(CallScreenState("영상통화 테스트", status = "통화 중", video = true, audioAvailable = true), {}, {}) {
                                VideoPanes(landscape = true, peerAspect = .75f, localAspect = 4f / 3f, peer = {
                                    Box(Modifier.fillMaxSize())
                                }) { Box(Modifier.fillMaxSize()) }
                            }
                        }
                    }
                }
                val peer = device.wait(Until.findObject(By.desc("상대 영상")), 10000)!!.visibleBounds
                val self = device.findObject(By.desc("내 영상")).visibleBounds
                val speaker = device.findObject(By.desc("스피커")).visibleBounds
                val end = device.findObject(By.desc("통화 종료")).visibleBounds
                assertEquals(1.0, peer.width().toDouble() / peer.height(), .01)
                assertEquals(1.0, self.width().toDouble() / self.height(), .01)
                assertTrue(kotlin.math.abs(peer.width() - self.width()) <= 1)
                val gapDp = (self.left - peer.right) / context.resources.displayMetrics.density
                assertEquals(12f, gapDp, 2f)
                assertEquals(peer.centerY(), self.centerY())
                assertTrue(self.right <= speaker.left)
                assertTrue(self.right <= end.left)
                assertEquals(speaker.centerX(), end.centerX())
                assertTrue(speaker.bottom <= end.top)
            }
        } finally {
            device.setOrientationNatural()
            device.unfreezeRotation()
            graph.diagnosticsOnly = false
        }
    }

    @Test fun incomingAndVideoUseConsistentLayoutAndDispatchActions() {
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext
        val graph=(context.applicationContext as DialerApplication).graph
        val device=UiDevice.getInstance(inst)
        val directory=java.io.File(context.getExternalFilesDir(null),"verification").apply { mkdirs() }
        fun capture(name:String) { device.waitForIdle(); inst.waitForIdleSync(); android.os.SystemClock.sleep(500); device.takeScreenshot(java.io.File(directory,name)) }
        val actions=java.util.concurrent.CopyOnWriteArrayList<CallAction>()
        graph.diagnosticsOnly=true
        try {
            ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).putExtra("tab",4)).use { screen ->
                fun render(state:CallScreenState) { screen.onActivity { activity ->
                    activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    activity.setContent { SmartDialerTheme(darkBackground = true) {
                        CallScreen(state,{actions+=it},{},videoContent={
                            if(state.video && !state.incoming) VideoPanes(landscape = false, peerAspect = .75f, localAspect = 4f / 3f, peer = {
                                Box(Modifier.fillMaxSize().background(Color(0xFF34465A)))
                            }) { Box(Modifier.fillMaxSize()) }
                        })
                    } }
                }; device.waitForIdle() }
                render(CallScreenState("테스트 연락처","010-0000-0000","수신 중",incoming=true,canMessage=true))
                assertNotNull(device.wait(Until.findObject(By.desc("응답")),10000))
                assertTrue(device.hasObject(By.desc("거절")))
                assertTrue(device.hasObject(By.text("음성전화 수신 중")))
                capture("incoming-voice.png")
                val voiceAnswer = device.findObject(By.desc("응답")).visibleBounds
                assertTrue(device.swipe(voiceAnswer.centerX(), voiceAnswer.centerY(), voiceAnswer.centerX(), voiceAnswer.centerY() - voiceAnswer.height(), 24))
                inst.waitForIdleSync()
                assertEquals(CallAction.ANSWER,actions.last())
                render(CallScreenState("테스트 연락처","010-0000-0000","수신 중",incoming=true,video=true))
                assertNotNull(device.wait(Until.findObject(By.desc("영상 응답")),10000))
                assertTrue(device.hasObject(By.text("영상전화 수신 중")))
                capture("incoming-video.png")
                val videoAnswer = device.findObject(By.desc("영상 응답")).visibleBounds
                assertTrue(device.swipe(videoAnswer.centerX(), videoAnswer.centerY(), videoAnswer.centerX(), videoAnswer.centerY() - videoAnswer.height(), 24))
                inst.waitForIdleSync()
                assertEquals(2, actions.count { it == CallAction.ANSWER })
                render(CallScreenState("영상통화 테스트",status="통화 중 · 00:36",video=true,canVideo=true,audioAvailable=true))
                assertNotNull(device.wait(Until.findObject(By.desc("통화 종료")),10000))
                val viewport = device.findObject(By.desc("상대 영상")).visibleBounds
                val self = device.findObject(By.desc("내 영상")).visibleBounds
                val end=device.findObject(By.desc("통화 종료")).visibleBounds
                assertTrue(viewport.bottom < self.top)
                assertEquals(viewport.width(), self.width())
                assertEquals(viewport.height(), self.height())
                assertTrue(self.bottom <= end.top)
                val speaker = device.findObject(By.desc("스피커"))
                val cameraSwitch = device.findObject(By.desc("카메라 전환"))
                assertEquals(cameraSwitch.visibleBounds.centerY(), speaker.visibleBounds.centerY())
                assertTrue(cameraSwitch.visibleBounds.right <= speaker.visibleBounds.left)
                val more = device.findObject(By.desc("통화 더보기")).visibleBounds
                assertTrue(self.bottom <= more.top)
                assertEquals(speaker.visibleBounds.centerY(), end.centerY())
                speaker.click()
                inst.waitForIdleSync()
                assertEquals(CallAction.SPEAKER, actions.last())
                capture("video-fullscreen.png")
                device.click(viewport.centerX(),viewport.centerY())
                assertTrue(device.wait(Until.gone(By.desc("통화 종료")),5000))
                device.click(viewport.centerX(),viewport.centerY())
                assertNotNull(device.wait(Until.findObject(By.desc("통화 종료")),5000))
                device.findObject(By.desc("통화 더보기")).click()
                device.wait(Until.findObject(By.text("송신 방향 보정 −90°")),5000)!!.click()
                inst.waitForIdleSync()
                assertEquals(CallAction.ROTATE_OUTGOING_COUNTERCLOCKWISE,actions.last())
            }
        } finally { graph.diagnosticsOnly=false }
    }
}
