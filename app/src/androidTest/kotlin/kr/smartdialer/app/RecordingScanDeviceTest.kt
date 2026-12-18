package kr.smartdialer.app

import android.content.Intent
import android.provider.DocumentsContract as Docs
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

/** Scans synthetic provider metadata only. No user audio, app DB writes or file moves. */
class RecordingScanDeviceTest {
    @Test fun scansMoreThan1000FilesAcrossSubfoldersAndSupportsCancellation() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val owner = instrumentation.context
        val target = instrumentation.targetContext
        instrumentation.uiAutomation.adoptShellPermissionIdentity("android.permission.MANAGE_DOCUMENTS")
        try {
            val authority = "kr.smartdialer.app.test.recordingfiles"
            val root = Docs.buildDocumentUriUsingTree(Docs.buildTreeDocumentUri(authority, "."), ".")
            val base = Docs.createDocument(owner.contentResolver, root, Docs.Document.MIME_TYPE_DIR, "large-scan-${System.nanoTime()}")!!
            for (folder in 0..2) {
                val parent = Docs.createDocument(owner.contentResolver, base, Docs.Document.MIME_TYPE_DIR, "sub-$folder")!!
                repeat(if (folder == 2) 401 else 400) { index ->
                    Docs.createDocument(owner.contentResolver, parent, "audio/wav", "recording-$index.wav")!!
                }
            }
            val tree = Docs.buildTreeDocumentUri(authority, Docs.getDocumentId(base))
            owner.grantUriPermission(target.packageName, tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
            val files = RecordingFiles(target, (target.applicationContext as DialerApplication).graph)
            var reported = 0
            val found = files.scan(tree) { reported = it }
            assertEquals(1201, found.size)
            assertEquals(1201, found.toSet().size)
            assertEquals(1201, reported)
            var cancelled = false
            try { files.scan(tree) { if (it >= 100) throw CancellationException("QA cancel") } }
            catch (_: CancellationException) { cancelled = true }
            assertTrue(cancelled)
        } finally { instrumentation.uiAutomation.dropShellPermissionIdentity() }
    }
}
