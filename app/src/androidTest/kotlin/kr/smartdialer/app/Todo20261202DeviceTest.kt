package kr.smartdialer.app

import android.content.Intent
import android.os.Bundle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import kotlinx.coroutines.*
import kr.smartdialer.core.model.*
import org.junit.Test
import org.junit.Assert.*

/** Read settings and run only prepared engines against bundled synthetic data. No user audio/DB writes. */
class Todo20261202DeviceTest {
    @Test fun settingsAndSyntheticEngineChecks() = runBlocking<Unit> {
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext
        val graph=(context.applicationContext as DialerApplication).graph
        val device=UiDevice.getInstance(inst)
        fun report(text:String)=inst.sendStatus(0,Bundle().apply { putString("stream",text+"\n") })
        graph.diagnosticsOnly=true
        try {
            ActivityScenario.launch<FeaturesActivity>(Intent(context,FeaturesActivity::class.java).putExtra("section","call_alerts")).use {
                assertTrue(device.wait(Until.hasObject(By.text("통화 연결 시 진동")),15000))
                assertTrue(device.hasObject(By.text("통화 종료 시 진동")))
                assertTrue(device.hasObject(By.text("통화·부재중 알림 설정")))
                report("Call alert settings: separate connection/end vibration toggles and notification settings present")
                val directory=java.io.File(context.getExternalFilesDir(null),"verification").apply { mkdirs() }
                device.takeScreenshot(java.io.File(directory,"call-alerts.png"))
            }
            ActivityScenario.launch<FeaturesActivity>(Intent(context,FeaturesActivity::class.java).putExtra("section","transcription")).use {
                assertTrue(device.wait(Until.hasObject(By.text("자동 전사")),15000))
                val capabilities=withContext(Dispatchers.IO) { graph.rawSpeech.capabilities() }
                for(cap in capabilities.filter { it.engine in setOf(SpeechEngine.WHISPER_SMALL,SpeechEngine.MLKIT_ADVANCED,SpeechEngine.MLKIT_BASIC) }) {
                    report("Speech ${cap.engine}: ${cap.capability.availability} · ${cap.capability.reason}")
                    if(cap.capability.ready) report("Speech test ${cap.engine}: ${graph.checks.speech(cap.engine)}")
                }
            }
            ActivityScenario.launch<FeaturesActivity>(Intent(context,FeaturesActivity::class.java).putExtra("section","summary")).use {
                assertTrue(device.wait(Until.hasObject(By.text("자동 요약")),15000))
                for((id,_) in summaryOptions) {
                    val cap=withTimeoutOrNull(20000) { graph.rawSummary(id)!!.capability("ko-KR") }
                    report("Summary $id: ${cap?.availability} · ${cap?.reason}")
                    if(cap?.ready==true) report("Summary test $id: ${graph.checks.summary(id)}")
                }
                assertNull(graph.rawSummary("qwen"))
                report("Qwen routing: rejected; no replacement engine selected implicitly")
                val directory=java.io.File(context.getExternalFilesDir(null),"verification").apply { mkdirs() }
                device.takeScreenshot(java.io.File(directory,"summary-engines.png"))
            }
        } finally { graph.diagnosticsOnly=false }
    }
}
