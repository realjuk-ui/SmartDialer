package kr.smartdialer.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*

import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ModelAndServerTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    @Test fun googleModelsReportRuntimeAvailabilityWithoutCloudFallback() = runBlocking<Unit> {
        val graph = (context.applicationContext as DialerApplication).graph
        withTimeout(20000) {
            val speech = graph.speech.capabilities()
            assertEquals(3, speech.size)
            assertTrue(speech.all { it.capability.reason.isNotBlank() })
            assertTrue(graph.nano.capability("ko-KR").reason.isNotBlank())
        }
    }
    @Test fun embeddedServerProviderIsAbsent() {
        assertNull(context.packageManager.resolveContentProvider("${context.packageName}.embedded", 0))
        assertEquals("external", kr.smartdialer.platform.shizuku.ShizukuDebugPort(context).module)
    }
}

