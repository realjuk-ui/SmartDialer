package kr.smartdialer.app

import android.content.Intent
import android.provider.DocumentsContract as D
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kr.smartdialer.core.model.Outcome
import kr.smartdialer.platform.storage.SafAudioSource
import kr.smartdialer.core.recording.RecordingFileRules as Rules
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(AndroidJUnit4::class)
class RecordingFilesTest {
    @Test fun savedRulesReceiveNewPresetsOnceWithoutOverwritingDisabledRules() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("rules-upgrade-${System.nanoTime()}", 0)
        val saved = Rules.presets().take(4).map { if(it.id == "short-date") it.copy(enabled = false) else it }
        RecordingRuleStore.save(prefs, saved)
        prefs.edit().remove("filename_rules_preset_revision").commit()
        val upgraded = RecordingRuleStore.load(prefs)
        assertFalse(upgraded.single { it.id == "short-date" }.enabled)
        assertTrue(upgraded.any { it.id == "contact-minute" })
        assertTrue(upgraded.any { it.id == "date-minute-number" })
        assertEquals(upgraded, RecordingRuleStore.load(prefs))
        val removed = upgraded.filterNot { it.id == "contact-minute" }
        RecordingRuleStore.save(prefs, removed)
        assertEquals(removed, RecordingRuleStore.load(prefs))
        RecordingRuleStore.save(prefs, emptyList())
        assertTrue(RecordingRuleStore.load(prefs).isEmpty())
    }
    @Test fun multipleRulesPersistIncludingDisabledRulesAndLegacyMigration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("rules-test-${System.nanoTime()}", 0)
        prefs.edit().putString("pattern", ".*(?<number>[0-9]+)_(?<date>[0-9]{8})_(?<time>[0-9]{6}).*").commit()
        val migrated = RecordingRuleStore.load(prefs)
        assertEquals("legacy", migrated.first().id)
        val selected = migrated.map { if(it.id == "short-date") it.copy(enabled = false) else it }
        RecordingRuleStore.save(prefs, selected)
        assertEquals(selected, RecordingRuleStore.load(prefs))
        RecordingRuleStore.save(prefs, emptyList())
        assertTrue(RecordingRuleStore.load(prefs).isEmpty())
    }
    @Test fun copiesThroughSafVerifiesHashAndDoesNotOverwriteOrDeleteSource() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.adoptShellPermissionIdentity("android.permission.MANAGE_DOCUMENTS")
        try {
        val owner = instrumentation.context
        val target = instrumentation.targetContext
        val tree = D.buildTreeDocumentUri("kr.smartdialer.app.test.recordingfiles", ".")
        owner.grantUriPermission(target.packageName, tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        val root = D.buildDocumentUriUsingTree(tree, ".")
        val inputDir = D.createDocument(owner.contentResolver, root, D.Document.MIME_TYPE_DIR, "source-${System.nanoTime()}")!!
        val outputDir = D.createDocument(owner.contentResolver, root, D.Document.MIME_TYPE_DIR, "target-${System.nanoTime()}")!!
        val destinationTree = D.buildTreeDocumentUri(tree.authority, D.getDocumentId(outputDir))
        owner.grantUriPermission(target.packageName, destinationTree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        val source = D.createDocument(owner.contentResolver, inputDir, "audio/wav", "확인필요.wav")!!
        val samples = 8000
        val wave = ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + samples * 2); put("WAVEfmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
            putInt(8000); putInt(16000); putShort(2); putShort(16); put("data".toByteArray()); putInt(samples * 2)
            repeat(samples) { putShort((kotlin.math.sin(it * .2) * 1000).toInt().toShort()) }
        }.array()
        owner.contentResolver.openOutputStream(source)!!.use { it.write(wave) }
        val graph = (target.applicationContext as DialerApplication).graph
        val files = RecordingFiles(target, graph)
        val oldRules = files.prefs.getString("filename_rules", null)
        val hadPresetRevision = files.prefs.contains("filename_rules_preset_revision")
        val oldPresetRevision = files.prefs.getInt("filename_rules_preset_revision", 0)
        try {
            RecordingRuleStore.save(files.prefs, Rules.presets())
            val formats = listOf("01012345678_261130_143025.wav", "2026-11-30 14-30-25_01012345678.wav", "김민수_010-1234-5678_20261130_143025.wav")
            val parsed = formats.map { name ->
                val uri = D.createDocument(owner.contentResolver, inputDir, "audio/wav", name)!!
                owner.contentResolver.openOutputStream(uri)!!.use { it.write(wave) }
                files.analyze(uri).preview.hints
            }
            assertTrue(parsed.all { it.number == "01012345678" && it.callTimeMs != null })
            assertEquals(1, parsed.map { it.callTimeMs }.distinct().size)
            val a = Rules.Rule("a", "첫 번호", "(?<number>0[0-9]{10})_[0-9]+_(?<date>[0-9]{8})_(?<time>[0-9]{6})\\.wav")
            val b = Rules.Rule("b", "둘째 번호", "[0-9]+_(?<number>0[0-9]{10})_(?<date>[0-9]{8})_(?<time>[0-9]{6})\\.wav")
            RecordingRuleStore.save(files.prefs, listOf(a, b))
            val ambiguous = D.createDocument(owner.contentResolver, inputDir, "audio/wav", "01012345678_01087654321_20261130_143025.wav")!!
            owner.contentResolver.openOutputStream(ambiguous)!!.use { it.write(wave) }
            val unresolved = files.analyze(ambiguous)
            assertNull(unresolved.plan.folder)
            assertNull(unresolved.preview.hints.number)
            assertTrue(unresolved.plan.reason.contains("충돌"))
        } finally { files.prefs.edit().apply {
            if(oldRules == null) remove("filename_rules") else putString("filename_rules", oldRules)
            if(hadPresetRevision) putInt("filename_rules_preset_revision", oldPresetRevision) else remove("filename_rules_preset_revision")
        }.commit() }
        val entry = files.analyze(source)
        assertNull(entry.plan.folder)
        assertEquals("확인필요.wav", entry.plan.filename)
        val copied = files.copy(entry, destinationTree)
        assertNotEquals(source, copied)
        val inspector = SafAudioSource(target)
        val original = inspector.inspect(source.toString()) as Outcome.Ok
        val result = inspector.inspect(copied.toString()) as Outcome.Ok
        assertEquals(original.value.sha256, result.value.sha256)
        assertEquals(copied, files.copy(entry, destinationTree)) // Retry reuses verified content.
        assertTrue(owner.contentResolver.openInputStream(source)!!.use { it.read() } >= 0)
        assertEquals(1, files.scan(destinationTree).size)
        val secondDir = D.createDocument(owner.contentResolver, root, D.Document.MIME_TYPE_DIR, "other-${System.nanoTime()}")!!
        val other = D.createDocument(owner.contentResolver, secondDir, "audio/wav", "확인필요.wav")!!
        val changed = wave.clone().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
        owner.contentResolver.openOutputStream(other)!!.use { it.write(changed) }
        val otherEntry = files.analyze(other)
        val collision = files.copy(otherEntry, destinationTree)
        assertNotEquals(copied, collision)
        assertEquals(original.value.sha256, (inspector.inspect(copied.toString()) as Outcome.Ok).value.sha256)
        assertEquals(2, files.scan(destinationTree).size)
        owner.contentResolver.openOutputStream(source, "wt")!!.use { it.write(changed) }
        assertTrue(runCatching { files.copy(entry, destinationTree) }.isFailure)
        } finally { instrumentation.uiAutomation.dropShellPermissionIdentity() }
    }
}
