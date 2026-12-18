package kr.smartdialer.app

import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kr.smartdialer.core.library.CallHistoryRules
import kr.smartdialer.core.model.*
import kr.smartdialer.core.recording.RecordingFileRules
import kr.smartdialer.platform.history.CallLogReader
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import java.io.File
import java.time.*
import kotlin.math.abs

/** User-requested metadata audit only. No sync, import, deletion, playback, transcription or summary. */
class RecordingHistoryAuditTest {
    @Test fun reportDebuggingWidgetState() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val widget = context.getSharedPreferences("debug_widget", 0)
        val report = JSONObject()
            .put("sdk", android.os.Build.VERSION.SDK_INT)
            .put("appUsbRead", android.provider.Settings.Global.getString(context.contentResolver, "adb_enabled"))
            .put("appWirelessRead", android.provider.Settings.Global.getString(context.contentResolver, "adb_wifi_enabled"))
            .put("hasAppliedRequest", widget.contains("applied_on"))
            .put("lastAppliedOn", widget.getBoolean("applied_on", false))
            .put("lastAppliedAt", widget.getLong("applied_at", 0))
            .put("lastObservedUsb", widget.getString("usb", null))
            .put("lastObservedWireless", widget.getString("wireless", null))
            .put("detail", widget.getString("detail", ""))
            .put("automationEnabled", context.getSharedPreferences("shizuku_automation", 0).getBoolean("enabled", false))
        inst.sendStatus(0, Bundle().apply { putString("stream", report.toString(2) + "\n") })
    }

    @Test fun enableAutomationAtExplicitUserRequest() {
        check(InstrumentationRegistry.getArguments().getString("enableAutomation") == "true") { "Explicit user request required" }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val graph = (context.applicationContext as DialerApplication).graph
        check(graph.runtimeState.snapshot().idle)
        graph.automation.setEnabled(true)
        check(graph.automation.enabled)
        reportAutomaticRecordingPrerequisites()
    }
    @Test fun reportAutomaticRecordingPrerequisites() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val graph = (context.applicationContext as DialerApplication).graph
        val prefs = context.getSharedPreferences("shizuku_automation", 0)
        val selection = RecordingTargets(context)
        val report = JSONObject()
            .put("autoRecordEnabled", context.getSharedPreferences("features", 0).getBoolean("auto_record", false))
            .put("scope", selection.scope().name).put("selectedNumberCount", selection.targets().size)
            .put("automationEnabled", prefs.getBoolean("enabled", false))
            .put("automationKeyConfigured", graph.automation.hasKey)
            .put("settingsControlPermission", graph.automation.settingsPermission)
            .put("permissionServiceConnectionEnabled", graph.debug.connectionEnabled)
            .put("unverifiedRecording", prefs.getBoolean("recording_unverified", false))
        inst.sendStatus(0, Bundle().apply { putString("stream", report.toString(2) + "\n") })
    }

    @Test fun compareSystemCallsWithRegisteredAndUnregisteredFiles() = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val graph = (context.applicationContext as DialerApplication).graph
        val args = InstrumentationRegistry.getArguments()
        val zone = ZoneId.of("Asia/Seoul")
        val from = args.getString("fromMs")!!.toLong()
        val to = args.getString("toMs")!!.toLong()
        fun inWindow(time: Long?) = time != null && time in from..to
        fun date(time: Long?) = time?.let { Instant.ofEpochMilli(it).atZone(zone).toString() }
        fun peer(number: String?) = number?.filter(Char::isDigit)?.takeLast(4)?.let { "****$it" } ?: "unknown"
        withContext(Dispatchers.IO) {
            check(graph.runtimeState.snapshot().idle) { "Audit requires an idle phone" }
            val calls = graph.savedCallHistory()
            val recordings = graph.recordings()
            val byCall = recordings.groupBy { it.callId }
            val system = CallLogReader(context).read().filter { inWindow(it.startedAtMs) }
            val report = JSONObject().put("from", date(from)).put("to", date(to))
                .put("autoRecordNow", context.getSharedPreferences("features", 0).getBoolean("auto_record", false))
                .put("pendingRecordingNow", context.getSharedPreferences("shizuku_automation", 0).getBoolean("recording_unverified", false))
                .put("savedCallCount", calls.size).put("registeredRecordingCount", recordings.size)
            val systemRows = JSONArray()
            for (row in system) {
                val direct = calls.filter { it.systemCallId != null && it.systemCallId == row.systemCallId }
                val near = calls.filter { CallHistoryRules.sameNumber(it.normalizedNumber, row.normalizedNumber) &&
                    it.startedAtMs != null && row.startedAtMs != null && abs(it.startedAtMs!! - row.startedAtMs!!) <= 900000 }
                val json = JSONObject().put("systemId", row.systemCallId).put("time", date(row.startedAtMs))
                    .put("durationMs", row.durationMs).put("direction", row.direction.name).put("media", row.media.name)
                    .put("peer", peer(row.normalizedNumber)).put("directRecordingIds", JSONArray(direct.flatMap { byCall[it.id].orEmpty() }.map { it.id }))
                json.put("nearbySavedCalls", JSONArray(near.map { saved ->
                    JSONObject().put("id", saved.id).put("systemId", saved.systemCallId).put("time", date(saved.startedAtMs))
                        .put("durationMs", saved.durationMs).put("recordingIds", JSONArray(byCall[saved.id].orEmpty().map { it.id }))
                }))
                systemRows.put(json)
            }
            report.put("systemCalls", systemRows)
            val focusRecordings = recordings.filter { inWindow(it.importedAtMs) || inWindow(calls.firstOrNull { c -> c.id == it.callId }?.startedAtMs) }
            report.put("recordings", JSONArray(focusRecordings.map { recording ->
                val call = calls.firstOrNull { it.id == recording.callId }
                val json = JSONObject().put("id", recording.id).put("callId", recording.callId)
                    .put("callTime", date(call?.startedAtMs)).put("importedAt", date(recording.importedAtMs))
                    .put("peer", peer(call?.normalizedNumber)).put("durationMs", recording.durationMs)
                    .put("sizeBytes", recording.sizeBytes).put("quality", recording.quality.name).put("state", recording.state.name)
                try {
                    context.contentResolver.openFileDescriptor(Uri.parse(recording.uri), "r")?.use { fd ->
                        json.put("readable", true).put("actualSizeBytes", fd.statSize)
                    } ?: json.put("readable", false)
                } catch (e: Exception) { json.put("readable", false).put("accessError", e.javaClass.simpleName) }
                json
            }))
            val registeredUris = recordings.map { it.uri }.toSet()
            val staging = File(context.filesDir, "recordings").listFiles().orEmpty()
            report.put("stagingFileCount", staging.size)
            report.put("unregisteredStaging", JSONArray(staging.filter { file ->
                file.isFile && FileProvider.getUriForFile(context, "${context.packageName}.files", file).toString() !in registeredUris
            }.map { file ->
                val fileTime = Regex("^통화_(\\d{13})_").find(file.name)?.groupValues?.get(1)?.toLongOrNull()
                JSONObject().put("fileToken", file.name).put("startedAt", date(fileTime)).put("modifiedAt", date(file.lastModified()))
                    .put("sizeBytes", file.length()).put("inWindow", inWindow(fileTime) || inWindow(file.lastModified()))
            }))
            val files = RecordingFiles(context, graph)
            val root = files.root()
            report.put("rootConfigured", root != null)
            if (root != null) try {
                val scanned = files.scan(root)
                report.put("rootAudioCount", scanned.size)
                val unregistered = JSONArray()
                for (uri in scanned.filter { it.toString() !in registeredUris }) {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { rows ->
                        if (rows.moveToFirst()) {
                            val name = rows.getString(0)
                            val detection = RecordingFileRules.detect(name, RecordingRuleStore.load(files.prefs))
                            val modified = rows.getLong(2)
                            if (inWindow(detection.parsed.timeMs) || inWindow(modified)) unregistered.put(JSONObject()
                                .put("fileToken", "root-file-${unregistered.length() + 1}").put("time", date(detection.parsed.timeMs))
                                .put("modifiedAt", date(modified)).put("peer", peer(detection.parsed.number)).put("sizeBytes", rows.getLong(1)))
                        }
                    }
                }
                report.put("unregisteredRootNearby", unregistered)
            } catch (e: Exception) { report.put("rootScanError", e.javaClass.simpleName) }
            val target = File(context.getExternalFilesDir(null), "verification/recording-history-audit.json").apply { parentFile!!.mkdirs() }
            target.writeText(report.toString(2))
            inst.sendStatus(0, Bundle().apply { putString("stream", "Read-only audit saved; system calls=${system.size}, nearby recordings=${focusRecordings.size}, staging files=${staging.size}\n") })
        }
    }
}
