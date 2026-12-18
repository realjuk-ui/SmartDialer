package kr.smartdialer.app

import android.os.Build
import android.provider.Settings
import android.content.ComponentName
import android.content.Intent
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kr.smartdialer.app.widget.DebugToggleWidget
import kr.smartdialer.app.work.AutomationStopWorker
import kr.smartdialer.core.model.*
import org.junit.*
import org.junit.Assert.*
import rikka.shizuku.Shizuku
import java.io.File

/** No UiAutomation: USB OFF deliberately kills the ADB process hosting that connection.
 * Device-side JUnit evidence survives until the test restores the disposable transport.
 */
class AutomationLifecycleTest {
    @Test fun flushBarrierStopColdRestartAndWidgetWorkers() = runBlocking<Unit> {
        Assume.assumeTrue(Build.MODEL.startsWith("sdk_gphone") && Build.HARDWARE in setOf("ranchu", "goldfish"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val graph = (context.applicationContext as DialerApplication).graph
        val directory = context.getExternalFilesDir(null)!!
        val work = WorkManager.getInstance(context)
        val host = AppWidgetHost(context, 985)
        val widgetId = host.allocateAppWidgetId()
        assertTrue("Grant emulator widget binding before the test", AppWidgetManager.getInstance(context).bindAppWidgetIdIfAllowed(widgetId, ComponentName(context, DebugToggleWidget::class.java)))
        File(directory, "qa-lifecycle-observation.txt").writeText("")
        suspend fun offEvidence(phase: String, expectServerStopped: Boolean = true) {
            if (expectServerStopped) assertFalse(Shizuku.pingBinder())
            // Android 17 can redact reads. These corroborate successful writes, not the
            // widget's independently observable OFF status (which remains unknown).
            assertEquals("0", Settings.Global.getString(context.contentResolver, "adb_enabled"))
            assertEquals("0", Settings.Global.getString(context.contentResolver, "adb_wifi_enabled"))
            val ack = File(directory, "qa-$phase.ack"); ack.delete()
            File(directory, "qa-lifecycle-phase.txt").writeText(phase)
            withTimeout(25000) { while (!ack.exists()) delay(200) }
            assertEquals("USB=0 WIFI=0", ack.readText().trim())
            File(directory, "qa-lifecycle-observation.txt").appendText("$phase : writes succeeded; app USB=0 WIFI=0; server stop required=$expectServerStopped\n")
            delay(2000)
            if (expectServerStopped) assertFalse(Shizuku.pingBinder())
        }
        suspend fun completed(request: OneTimeWorkRequest) {
            work.enqueue(request)
            val info = withTimeout(45000) { work.getWorkInfoByIdFlow(request.id).first { it?.state?.isFinished == true }!! }
            assertEquals(info.outputData.getString("message"), WorkInfo.State.SUCCEEDED, info.state)
        }
        suspend fun connected() {
            withTimeout(12000) { while (graph.debug.service() == null) delay(100) }
            val state = graph.debug.read()
            assertTrue(state is Outcome.Ok && state.value.usb == true)
        }
        suspend fun widget(on: Boolean) {
            val previous = work.getWorkInfosForUniqueWorkFlow("debug-widget-action").first().map { it.id }.toSet()
            context.sendBroadcast(Intent(context, DebugToggleWidget::class.java).setAction("${context.packageName}.DEBUG_WIDGET_TOGGLE")
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId).putExtra("on", on))
            val info = withTimeout(45000) {
                work.getWorkInfosForUniqueWorkFlow("debug-widget-action").first { list -> list.any { it.id !in previous && it.state.isFinished } }
                    .first { it.id !in previous && it.state.isFinished }
            }
            assertEquals(info.outputData.getString("message"), WorkInfo.State.SUCCEEDED, info.state)
        }
        graph.debug.selectModule("external"); graph.debug.enableConnection()
        try {
            withTimeout(10000) { while (!Shizuku.pingBinder()) delay(100) }
            connected()
            assertTrue(graph.automation.settingsPermission)
            graph.automation.save("moe.shizuku.privileged.api", "SmartDialer-QA-only-auth-token")
            graph.automation.setEnabled(true)
            assertTrue(graph.automation.start(forRecording = true) is Outcome.Ok)
            graph.automation.recordingOpening()
            assertTrue(graph.automation.stop() is Outcome.Err)
            assertTrue(Shizuku.pingBinder())
            // Lifecycle fixture only; no claim about captured physical-call audio.
            graph.automation.recordingSaved()
            completed(OneTimeWorkRequestBuilder<AutomationStopWorker>().build())
            assertFalse(graph.automation.managed)
            offEvidence("automatic-off")
            assertTrue("Independent permission must restart a stopped server", graph.automation.start(forRecording = true) is Outcome.Ok)
            connected()
            graph.automation.setEnabled(false)
            assertTrue(graph.automation.start() is Outcome.Ok)
            assertFalse("Manual start is not owned by idle cleanup", graph.automation.managed)
            widget(false)
            offEvidence("widget-off", expectServerStopped = false)
            widget(true)
            // The debugging-only widget no longer requests a server start.
            assertTrue(graph.automation.start() is Outcome.Ok)
            connected()
            assertTrue(graph.automation.stop(manual = true) is Outcome.Ok)
            offEvidence("manual-off")
            graph.automation.clearKey()
        } finally {
            host.deleteAppWidgetId(widgetId)
            // Restore only the disposable emulator transport, never a physical device.
            if (graph.automation.settingsPermission) Settings.Global.putInt(context.contentResolver, "adb_enabled", 1)
        }
    }
}
