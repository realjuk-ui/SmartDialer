package kr.smartdialer.app

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kr.smartdialer.core.ai.SummaryFormatting
import kr.smartdialer.core.ai.SummaryPrompts
import kr.smartdialer.core.ai.AiPolicy
import kr.smartdialer.core.model.Outcome
import kr.smartdialer.localai.LocalSummaryNative
import org.junit.Test
import org.junit.Assert.*

/** Only pinned EXAONE weights and the fixed synthetic dialogue; no recording DB access. */
class ExaoneDeviceDiagnosticTest {
    @Test fun syntheticProductTestMustPassWithoutChangingDefaultModel() = runBlocking<Unit> {
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext
        val graph=(context.applicationContext as DialerApplication).graph
        val selected=graph.summaryModel()
        graph.diagnosticsOnly=true
        try {
            val ready=graph.exaoneModels.snapshot()
            assertTrue("Already downloaded EXAONE is required",ready.ready)
            val message=graph.checks.summary("exaone")
            inst.sendStatus(0,Bundle().apply { putString("stream","EXAONE PRODUCT TEST: $message\n") })
            assertTrue(message,graph.checks.passed("exaone"))
            assertTrue(graph.summaryEngine.capabilityFor("ko-KR","exaone").ready)
            val result=graph.withEngineTest { graph.exaone.summarize(AiEngineChecks.SAMPLE) }
            assertTrue("Second synthetic inference must also succeed: $result",result is Outcome.Ok)
            val summary=(result as Outcome.Ok).value
            assertTrue(AiPolicy.validSummary(summary,AiEngineChecks.SAMPLE))
            assertFalse(summary.formattedText.orEmpty().contains("think",true))
            inst.sendStatus(0,Bundle().apply { putString("stream","EXAONE MODEL: ${summary.modelVersion}\nSYNTHETIC SUMMARY: ${summary.formattedText}\n") })
            assertEquals(selected,graph.summaryModel())
        } finally { graph.diagnosticsOnly=false }
    }

    @Test fun reportSyntheticNativeStage() = runBlocking<Unit> {
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext
        val graph=(context.applicationContext as DialerApplication).graph
        fun report(value:String)=inst.sendStatus(0,Bundle().apply { putString("stream",value+"\n") })
        graph.diagnosticsOnly=true
        try {
            val state=graph.exaoneModels.snapshot()
            report("EXAONE state=${state.phase}; ${state.message}")
            if(!state.ready) return@runBlocking
            graph.withEngineTest {
                graph.exaoneModels.useModel { file ->
                    report("EXAONE modelBytes=${file.length()}; native=${LocalSummaryNative.available}")
                    val handle=LocalSummaryNative.create()
                    val monitor=CoroutineScope(Dispatchers.Default).launch(start=CoroutineStart.UNDISPATCHED) {
                        try { awaitCancellation() } finally { LocalSummaryNative.cancel(handle) }
                    }
                    try {
                        val input=AiEngineChecks.SAMPLE.segments.joinToString("\n") { it.text }
                        val started=android.os.SystemClock.elapsedRealtime()
                        val bytes=withContext(Dispatchers.IO) { LocalSummaryNative.generate(handle,file.absolutePath,SummaryPrompts.conversationInstruction.toByteArray(),SummaryPrompts.conversation(input).toByteArray(),1500) }
                        val output=bytes.toString(Charsets.UTF_8)
                        report("EXAONE elapsedMs=${android.os.SystemClock.elapsedRealtime()-started}; outputBytes=${bytes.size}; valid=${SummaryFormatting.valid(SummaryPrompts.CONVERSATION_FORMAT,SummaryFormatting.clean(output))}")
                        report("SYNTHETIC OUTPUT: "+output.take(3000))
                    } catch(e:Exception) {
                        report("EXAONE native failure=${e.javaClass.simpleName}; ${e.message?.take(250)}")
                    } finally { withContext(NonCancellable) { monitor.cancelAndJoin(); LocalSummaryNative.destroy(handle) } }
                }
            }
        } finally { graph.diagnosticsOnly=false }
    }
}
