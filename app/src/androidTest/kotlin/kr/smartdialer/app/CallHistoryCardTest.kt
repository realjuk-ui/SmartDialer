package kr.smartdialer.app

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import kr.smartdialer.app.calling.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.model.Direction
import kr.smartdialer.platform.history.RecentCallerHistory
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Test

/** Synthetic content and intercepted actions: never places calls or sends texts. */
class CallHistoryCardTest {
    @Test fun cardActionsAndNumberSpecificHistory() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        val graph = (context.applicationContext as DialerApplication).graph
        val actions = java.util.concurrent.CopyOnWriteArrayList<String>()
        val row = CallEntry("new", displayName = "테스트 연락처", normalizedNumber = "01012345678", startedAtMs = 2000, source = CallSource.SYSTEM)
        val rows = listOf(row, row.copy(id = "old", normalizedNumber = "+821012345678", startedAtMs = 1000),
            row.copy(id = "other", normalizedNumber = "01099999999"))
        graph.diagnosticsOnly = true
        try {
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).putExtra("tab", 4)).use { screen ->
                fun render(call: CallEntry = row) {
                    screen.onActivity { activity -> activity.setContent { SmartDialerTheme {
                        CallHistoryCard(call, rows, onDismiss = { actions += "close" },
                            onCall = { number, video -> actions += "$number:$video" },
                            onMessage = { actions += "sms:$it" })
                    } } }
                    assertNotNull(device.wait(Until.findObject(By.text("전화")), 10000))
                }
                render()
                device.findObject(By.text("전화")).click()
                inst.waitForIdleSync()
                assertEquals(listOf("close", "01012345678:false"), actions.toList())
                device.findObject(By.text("영상통화")).click()
                inst.waitForIdleSync()
                assertEquals("01012345678:true", actions.last())
                device.findObject(By.text("문자")).click()
                inst.waitForIdleSync()
                assertEquals("sms:01012345678", actions.last())
                device.findObject(By.text("문자 대화 바로가기")).click()
                inst.waitForIdleSync()
                assertEquals(2, actions.count { it == "sms:01012345678" })
                device.findObject(By.text("최근 통화")).click()
                assertNotNull(device.wait(Until.findObject(By.text("최근 통화 · 2건")), 5000))
                assertTrue(device.hasObject(By.text("카드로 돌아가기")))
                device.pressBack()
                assertNotNull(device.wait(Until.findObject(By.text("전화")), 5000))
                val folder = java.io.File(context.getExternalFilesDir(null), "verification").apply { mkdirs() }
                device.takeScreenshot(java.io.File(folder, "call-history-card.png"))
                render(row.copy(id = "private", normalizedNumber = null, displayName = "비공개 번호"))
                val before = actions.size
                device.findObject(By.text("전화")).click()
                device.findObject(By.text("문자")).click()
                device.findObject(By.text("영상통화")).click()
                inst.waitForIdleSync()
                assertEquals(before, actions.size)
            }
        } finally { graph.diagnosticsOnly = false }
    }

    @Test fun lockedIncomingLoadsHistoryWhenPrivateNotificationPreviewsAreHidden() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        val graph = (context.applicationContext as DialerApplication).graph
        val loaded = CompletableDeferred<RecentCallerHistory>()
        val queried = java.util.concurrent.CopyOnWriteArrayList<String>()
        graph.diagnosticsOnly = true
        try {
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).putExtra("tab", 4)).use { screen ->
                screen.onActivity { activity -> activity.setContent { SmartDialerTheme(darkBackground = true) {
                    val identity = callIdentity("01012345678", android.telecom.TelecomManager.PRESENTATION_ALLOWED)
                    val history = incomingCallerHistory("synthetic-incoming", identity.number, true, 3000) { number, _ ->
                        queried += number
                        loaded.await()
                    }
                    CallScreen(CallScreenState("테스트 연락처", identity.number, "수신 중", incoming = true,
                        recentCall = history?.call, recentMessage = history?.message), {}, {})
                } } }
                assertNotNull(device.wait(Until.findObject(By.text("최근 통화 · 불러오는 중")), 10000))
                assertTrue(device.hasObject(By.text("최근 문자 · 불러오는 중")))
                loaded.complete(RecentCallerHistory(callAtMs = 1000, callDirection = Direction.OUTGOING,
                    messageAtMs = 2000, messageBody = "회의 시간 확인 부탁드립니다."))
                assertNotNull(device.wait(Until.findObject(By.textContains("회의 시간 확인 부탁드립니다.")), 10000))
                assertEquals(listOf("01012345678"), queried.toList())
                assertTrue(device.hasObject(By.textContains("회의 시간 확인 부탁드립니다.")))
                assertTrue(device.hasObject(By.desc("응답")))
                assertTrue(device.hasObject(By.desc("거절")))
                val folder = java.io.File(context.getExternalFilesDir(null), "verification").apply { mkdirs() }
                device.takeScreenshot(java.io.File(folder, "incoming-recent-history.png"))
            }
        } finally { graph.diagnosticsOnly = false }
    }
}
