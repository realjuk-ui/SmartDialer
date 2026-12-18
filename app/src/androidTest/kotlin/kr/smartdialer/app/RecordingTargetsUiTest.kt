package kr.smartdialer.app

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import androidx.core.content.FileProvider
import kr.smartdialer.core.recording.AutoRecordingScope
import kr.smartdialer.core.model.Recording
import kr.smartdialer.core.model.Outcome
import kr.smartdialer.core.importing.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Settings changes only in the dedicated emulator, with original preferences restored afterward. */
class RecordingTargetsUiTest {
    @Test fun callListReflectsRegisteredFileAndUpdatesAfterRemoval() = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val graph = (context.applicationContext as DialerApplication).graph
        val prefs = context.getSharedPreferences("features", 0)
        val automatic = listOf("auto_transcribe", "auto_summary").associateWith { prefs.getBoolean(it, true) }
        val hadKeys = automatic.keys.filter(prefs::contains).toSet()
        val previousDiagnostics = graph.diagnosticsOnly
        graph.diagnosticsOnly = true
        prefs.edit().putBoolean("auto_transcribe", false).putBoolean("auto_summary", false).commit()
        val file = java.io.File(context.filesDir, "recordings/qa_history_${java.util.UUID.randomUUID()}.wav")
        file.parentFile!!.mkdirs()
        var batch: String? = null
        try {
            val samples = 8000
            val offset = (System.nanoTime() % 100000).toDouble()
            file.writeBytes(java.nio.ByteBuffer.allocate(44 + samples * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray()); putInt(36 + samples * 2); put("WAVEfmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
                putInt(8000); putInt(16000); putShort(2); putShort(16); put("data".toByteArray()); putInt(samples * 2)
                repeat(samples) { putShort((kotlin.math.sin(it * .2 + offset) * 1000).toInt().toShort()) }
            }.array())
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val previews = graph.api.previewImport(listOf(ImportRequest(uri.toString(), ImportHints("01099990028", System.currentTimeMillis()))))
            check(previews is Outcome.Ok)
            val preview = previews.value.single().result
            check(preview is Outcome.Ok)
            val imported = graph.api.commitImport(listOf(ApprovedImport(preview.value)))
            check(imported is Outcome.Ok)
            batch = imported.value.batchId
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).putExtra("tab", 1)).use {
                assertNotNull(device.wait(Until.findObject(By.desc("녹음 파일 있음")), 10000))
                assertFalse(device.hasObject(By.text("녹음 있음 · 1개")))
                val folder = java.io.File(context.getExternalFilesDir(null), "verification").apply { mkdirs() }
                device.waitForIdle()
                device.takeScreenshot(java.io.File(folder, "call-recording-presence-0.11.29.png"))
                val removed = graph.api.undoImport(batch!!)
                check(removed is Outcome.Ok && removed.value.removedRecordings == 1)
                batch = null
                assertTrue(device.wait(Until.gone(By.desc("녹음 파일 있음")), 5000))
            }
        } finally {
            batch?.let { graph.api.undoImport(it) }
            file.delete()
            graph.diagnosticsOnly = previousDiagnostics
            prefs.edit().apply {
                automatic.forEach { (key, value) -> if (key in hadKeys) putBoolean(key, value) else remove(key) }
            }.commit()
        }
    }

    @Test fun filePresenceDistinguishesReadableEmptyAndDeletedFiles() = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        assumeTrue(UiDevice.getInstance(inst).executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val file = java.io.File(context.filesDir, "recordings/qa_presence_${java.util.UUID.randomUUID()}.m4a")
        file.parentFile!!.mkdirs()
        val row = Recording("qa-presence", "qa-call", FileProvider.getUriForFile(context, "${context.packageName}.files", file).toString(),
            file.name, "synthetic", 3, "audio/mp4", 1000, importedAtMs = 1000)
        try {
            file.writeBytes(byteArrayOf(1, 2, 3))
            assertEquals("녹음 있음 · 1개", inspectCallRecordings(context, listOf(row)).getValue("qa-call").label)
            file.writeBytes(byteArrayOf())
            assertEquals("녹음 파일 확인 필요", inspectCallRecordings(context, listOf(row)).getValue("qa-call").label)
            assertTrue(file.delete())
            assertEquals("녹음 파일 없음", inspectCallRecordings(context, listOf(row)).getValue("qa-call").label)
        } finally { file.delete() }
    }

    @Test fun selectingManagingAndPersistingNumbersControlsTheActualRecordingGate() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val prefs = context.getSharedPreferences("features", 0)
        val previousScope = prefs.getString("auto_record_scope", null)
        val previousTargets = prefs.getString("auto_record_targets", null)
        val enabled = prefs.getBoolean("auto_record", false)
        prefs.edit().remove("auto_record_scope").remove("auto_record_targets").putBoolean("auto_record", true).commit()
        val store = RecordingTargets(context)
        try {
            ActivityScenario.launch<FeaturesActivity>(Intent(context, FeaturesActivity::class.java).putExtra("section", "record")).use {
                assertNotNull(device.wait(Until.findObject(By.text("전체 번호 녹음")), 10000))
                assertEquals(AutoRecordingScope.ALL, store.scope())
                device.findObject(By.text("선택한 번호만 녹음")).click()
                assertNotNull(device.wait(Until.findObject(By.text("녹음할 번호 선택·관리")), 5000))
                assertFalse(store.allows("01011112222"))
                device.findObject(By.text("녹음할 번호 선택·관리")).click()
                val input = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)!!
                input.text = "01011112222"
                device.findObject(By.text("입력 번호 추가")).click()
                device.findObject(By.text("적용")).click()
                assertNotNull(device.wait(Until.findObject(By.text("선택한 번호 1개")), 5000))
                assertTrue(RecordingTargets(context).allows("+821011112222"))
                assertFalse(RecordingTargets(context).allows("01099998888"))
                device.findObject(By.text("녹음할 번호 선택·관리")).click()
                device.wait(Until.findObject(By.text("제외")), 5000)!!.click()
                device.findObject(By.text("취소")).click()
                assertTrue(store.allows("01011112222"))
                device.findObject(By.text("전체 번호 녹음")).click()
                assertTrue(store.allows("01099998888"))
            }
        } finally {
            prefs.edit().putBoolean("auto_record", enabled).apply {
                if (previousScope == null) remove("auto_record_scope") else putString("auto_record_scope", previousScope)
                if (previousTargets == null) remove("auto_record_targets") else putString("auto_record_targets", previousTargets)
            }.commit()
        }
    }
}
