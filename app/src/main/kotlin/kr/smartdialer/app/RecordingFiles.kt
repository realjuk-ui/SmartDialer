package kr.smartdialer.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.DocumentsContract as Docs
import kotlinx.coroutines.*
import kr.smartdialer.core.importing.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.recording.RecordingFileRules as Rules
import kr.smartdialer.core.recording.RecordingMetadata
import kr.smartdialer.platform.storage.SafAudioSource

class RecordingFiles(private val context: Context, private val graph: AppGraph) {
    val prefs = context.getSharedPreferences("recording_files", 0)
    data class Entry(val preview: ImportPreview, val existing: Recording?, val plan: Rules.Plan)
    private val source = SafAudioSource(context)
    fun root(): Uri? = prefs.getString("root", null)?.let(Uri::parse)
    private fun doc(tree: Uri) = Docs.buildDocumentUriUsingTree(tree, Docs.getTreeDocumentId(tree))
    private fun children(tree: Uri, parent: Uri): List<Triple<Uri, String, String>> {
        val result = mutableListOf<Triple<Uri, String, String>>()
        val uri = Docs.buildChildDocumentsUriUsingTree(tree, Docs.getDocumentId(parent))
        val cursor = context.contentResolver.query(uri, arrayOf(Docs.Document.COLUMN_DOCUMENT_ID, Docs.Document.COLUMN_DISPLAY_NAME, Docs.Document.COLUMN_MIME_TYPE), null, null, null)
            ?: error("폴더를 읽을 수 없습니다. 다시 지정하세요")
        cursor.use { while(it.moveToNext()) result += Triple(Docs.buildDocumentUriUsingTree(tree, it.getString(0)), it.getString(1), it.getString(2)) }
        return result
    }
    suspend fun scan(tree: Uri, onProgress: (Int) -> Unit = {}): List<Uri> = withContext(Dispatchers.IO) {
        val files = mutableListOf<Uri>(); val visited = mutableSetOf<String>()
        suspend fun visit(parent: Uri, depth: Int) {
            currentCoroutineContext().ensureActive()
            check(depth <= 64) { "폴더 깊이가 너무 큽니다" }
            if(!visited.add(Docs.getDocumentId(parent))) return
            for ((uri, name, mime) in children(tree, parent)) {
                currentCoroutineContext().ensureActive()
                if(mime == Docs.Document.MIME_TYPE_DIR) visit(uri, depth + 1)
                else if(mime.startsWith("audio/") || name.substringAfterLast('.').lowercase() in setOf("m4a","mp3","wav","ogg","flac","amr","3gp","aac","opus")) {
                    files += uri
                    if (files.size == 1 || files.size % 100 == 0) onProgress(files.size)
                }
            }
        }
        visit(doc(tree), 0); onProgress(files.size); files
    }
    private fun contacts(number: String): List<String>? {
        if(context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        return try {
            val names = linkedMapOf<Long, String>()
            val cursor = context.contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)), arrayOf(ContactsContract.PhoneLookup._ID, ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null) ?: return null
            cursor.use { while(it.moveToNext()) names[it.getLong(0)] = it.getString(1).orEmpty() }
            if(names.values.any { it.isBlank() }) null else names.values.toList()
        } catch (_: Exception) { null }
    }
    suspend fun analyze(uri: Uri, known: Recording? = null): Entry = withContext(Dispatchers.IO) {
        val inspected = source.inspect(uri.toString())
        check(inspected is Outcome.Ok) { (inspected as Outcome.Err).problem.reason }
        val asset = inspected.value
        val detection = Rules.detect(asset.originalName, RecordingRuleStore.load(prefs))
        val existing = known ?: graph.recordingByHash(asset.sha256)
        val call = existing?.callId?.let { graph.recordingCall(it) }
        val labelContacts = detection.contactLabel?.let { label ->
            (graph.contacts.directory(label, null, true) as? Outcome.Ok)?.value?.contacts
        }.orEmpty()
        val metadata = RecordingMetadata.resolve(detection, call, labelContacts)
        val number = metadata.number
        val time = metadata.timeMs
        val names = number?.let(::contacts)
        val resolved = Rules.plan(asset.originalName, number, time, names, prefs.getString("template", Rules.DEFAULT_NAME)!!)
        val plan = if(!metadata.confirmed) Rules.Plan(null, asset.originalName, metadata.reason)
            else resolved.copy(reason = resolved.reason + " · " + metadata.reason)
        val hint = ImportHints(number, time, names?.singleOrNull(), metadata.reason)
        val response = graph.api.previewImport(listOf(ImportRequest(uri.toString(), hint)))
        check(response is Outcome.Ok) { "가져오기 미리보기 실패" }
        val preview = response.value.single().result
        check(preview is Outcome.Ok) { (preview as Outcome.Err).problem.reason }
        Entry(preview.value, existing, plan)
    }
    suspend fun copy(entry: Entry, tree: Uri): Uri = withContext(Dispatchers.IO) {
        var parent = doc(tree)
        entry.plan.folder?.let { folder ->
            val found = children(tree, parent).firstOrNull { it.second == folder }
            check(found == null || found.third == Docs.Document.MIME_TYPE_DIR) { "같은 이름의 파일이 폴더 생성을 막고 있습니다" }
            parent = found?.first ?: (Docs.createDocument(context.contentResolver, parent, Docs.Document.MIME_TYPE_DIR, folder) ?: error("폴더 생성 실패"))
        }
        val asset = entry.preview.asset
        val current = source.inspect(asset.uri)
        check(current is Outcome.Ok && current.value.sha256 == asset.sha256 && current.value.sizeBytes == asset.sizeBytes) { "미리보기 이후 원본이 변경되었습니다. 다시 분석하세요" }
        var name = entry.plan.filename
        val list = children(tree, parent)
        for (attempt in 0..100) {
            val found = list.firstOrNull { it.second == name }
            if(found == null) break
            val inspected = source.inspect(found.first.toString())
            if(inspected is Outcome.Ok && inspected.value.sha256 == asset.sha256) return@withContext found.first
            check(attempt < 100) { "파일명 충돌을 해결하지 못했습니다" }
            name = entry.plan.filename.substringBeforeLast('.', entry.plan.filename) + "_${asset.sha256.take(8)}_$attempt." + entry.plan.filename.substringAfterLast('.', "m4a")
        }
        val target = Docs.createDocument(context.contentResolver, parent, asset.mimeType ?: "audio/*", name) ?: error("대상 파일 생성 실패")
        var verified = false
        try {
            context.contentResolver.openInputStream(Uri.parse(asset.uri))!!.use { input ->
                context.contentResolver.openOutputStream(target, "w")!!.use { output ->
                    val buffer = ByteArray(65536)
                    while(true) { currentCoroutineContext().ensureActive(); val count = input.read(buffer); if(count < 0) break; output.write(buffer, 0, count) }
                    output.flush()
                }
            }
            val verifiedAsset = source.inspect(target.toString())
            check(verifiedAsset is Outcome.Ok && verifiedAsset.value.sha256 == asset.sha256 && verifiedAsset.value.sizeBytes == asset.sizeBytes) { "복사 무결성 확인 실패" }
            verified = true; target
        } finally { if(!verified) withContext(NonCancellable) { runCatching { Docs.deleteDocument(context.contentResolver, target) } } }
    }
    suspend fun execute(entry: Entry, migration: Boolean, move: Boolean): String = withContext(Dispatchers.IO) {
        if(!graph.runtimeState.snapshot().idle) return@withContext "중단 · 통화 중 또는 상태 미확인"
        if(entry.existing != null && !migration) return@withContext "중복 · 기존 녹음 유지"
        val tree = root() ?: error("저장 기준 폴더를 먼저 지정하세요")
        entry.preview.hints.number?.let { number ->
            val currentPlan = Rules.plan(entry.preview.asset.originalName, number, entry.preview.hints.callTimeMs,
                contacts(number), prefs.getString("template", Rules.DEFAULT_NAME)!!)
            check(currentPlan.folder == entry.plan.folder && currentPlan.filename == entry.plan.filename) {
                "주소록 또는 파일명 설정이 변경됐습니다. 다시 분석해 정리 경로를 확인하세요"
            }
        }
        val target = copy(entry, tree)
        val targetAsset = source.inspect(target.toString())
        check(targetAsset is Outcome.Ok) { "대상 파일 확인 실패" }
        val registered = graph.recordingByHash(entry.preview.asset.sha256)
        if(entry.existing != null) {
            check(registered?.id == entry.existing.id) { "앱 기록 변경 충돌 · 복사본은 보존했습니다" }
            // A prior attempt may have committed this target before source deletion failed.
            if(registered.uri != target.toString()) {
                check(graph.relocateRecording(entry.existing, target.toString(), targetAsset.value.originalName)) { "앱 기록 변경 충돌 · 복사본은 보존했습니다" }
            }
        } else if(registered == null) {
            val hints = entry.preview.hints
            val previews = graph.api.previewImport(listOf(ImportRequest(target.toString(), hints)))
            check(previews is Outcome.Ok) { "등록 미리보기 실패 · 복사본 보존" }
            val preview = previews.value.single().result
            check(preview is Outcome.Ok) { "대상 등록 실패 · 복사본 보존" }
            val result = graph.api.commitImport(listOf(ApprovedImport(preview.value)))
            check(result is Outcome.Ok) { "앱 등록 실패 · 복사본 보존" }
        }
        check(graph.recordingByHash(entry.preview.asset.sha256)?.uri == target.toString()) { "앱 등록 경로 변경 충돌 · 원본과 복사본 보존" }
        if(move && target != Uri.parse(entry.preview.asset.uri)) {
            val sameDocument = runCatching { Docs.getDocumentId(target) == Docs.getDocumentId(Uri.parse(entry.preview.asset.uri)) && target.authority == Uri.parse(entry.preview.asset.uri).authority }.getOrDefault(false)
            if(!sameDocument) {
                val current = source.inspect(entry.preview.asset.uri)
                if(current !is Outcome.Ok || current.value.sha256 != entry.preview.asset.sha256) return@withContext "등록 완료 · 원본 변경으로 원본 삭제 중단"
                val deleted = runCatching { Docs.deleteDocument(context.contentResolver, Uri.parse(entry.preview.asset.uri)) }.getOrDefault(false)
                if(!deleted) return@withContext "등록 완료 · 원본 삭제 불가로 원본도 유지"
            }
        }
        "완료 · ${entry.plan.folder ?: "ROOT (확인 필요)"}/${targetAsset.value.originalName}"
    }
    suspend fun saveNew(recording: Recording): Recording = withContext(Dispatchers.IO) {
        val tree = root() ?: return@withContext recording
        val entry = analyze(Uri.parse(recording.uri), recording)
        val target = copy(entry, tree)
        val actual = source.inspect(target.toString())
        check(actual is Outcome.Ok) { "새 저장 폴더 확인 실패" }
        recording.copy(uri = target.toString(), originalName = actual.value.originalName)
    }
}
