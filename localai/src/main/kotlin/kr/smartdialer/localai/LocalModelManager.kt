package kr.smartdialer.localai

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

data class LocalModelState(val phase: String, val message: String, val downloaded: Long = 0, val total: Long = 1) {
    val ready get() = phase == "ready"
    val downloading get() = phase == "downloading"
}

/** The model is user downloaded, hash verified, and excluded from Android/app backups. */
class LocalModelManager(context: Context, val spec: LocalModelSpec) {
    private val BYTES get() = spec.bytes
    private val SHA256 get() = spec.sha256
    private val URL get() = spec.url
    private val app = context.applicationContext
    private val downloads = app.getSystemService(DownloadManager::class.java)
    private val prefs = app.getSharedPreferences("summary_model_" + spec.id, Context.MODE_PRIVATE)
    private val directory = File(app.noBackupFilesDir, "summary-models").apply { mkdirs() }
    private val model = File(directory, spec.id + ".gguf")
    private val staging get() = File(requireNotNull(app.getExternalFilesDir("summary-models")), spec.id + ".download")
    private val mutex = Mutex()
    private val readers = AtomicInteger()
    private var verifiedStamp: Pair<Long, Long>? = null
    val supported get() = LocalSummaryNative.available

    private suspend fun valid(file: File): Boolean {
        if (!file.isFile || file.length() != BYTES) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer); if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } == SHA256
    }
    suspend fun snapshot(): LocalModelState = withContext(Dispatchers.IO) { mutex.withLock { state() } }
    private suspend fun state(): LocalModelState {
        if (!supported) return LocalModelState("unsupported", "이 CPU에서 요약 엔진을 불러올 수 없습니다")
        if (model.isFile) {
            val stamp = model.length() to model.lastModified()
            if (verifiedStamp == stamp || valid(model)) {
                verifiedStamp = stamp
                return LocalModelState("ready", "${spec.label} 준비됨 · 한국어 · 기기 내 처리", BYTES)
            }
            model.delete(); verifiedStamp = null
            prefs.edit().putString("error", "모델 검증에 실패했습니다. 다시 다운로드해 주세요").apply()
        }
        val id = prefs.getLong("download", -1)
        if (id < 0) return LocalModelState("missing", prefs.getString("error", null) ?: "모델 다운로드 필요 · ${BYTES / 1_000_000} MB")
        downloads.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
            if (cursor.moveToFirst()) {
                val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val bytes = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)).coerceAtLeast(0)
                if (status == DownloadManager.STATUS_SUCCESSFUL) {
                    if (!valid(staging)) return fail(id, "다운로드 파일 검증 실패 · 다시 다운로드해 주세요")
                    if (directory.usableSpace <= BYTES + 32L * 1024 * 1024) return fail(id, "모델 저장 공간이 부족합니다. 공간을 확보한 뒤 다시 다운로드해 주세요")
                    val pending = File(directory, spec.id + ".pending")
                    try {
                        staging.inputStream().use { input -> pending.outputStream().use { output ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) { currentCoroutineContext().ensureActive(); val count = input.read(buffer); if (count < 0) break; output.write(buffer, 0, count) }
                            output.fd.sync()
                        } }
                        check(pending.length() == BYTES && pending.renameTo(model)) { "모델 저장 실패" }
                        verifiedStamp = model.length() to model.lastModified()
                    } finally { pending.delete() }
                    downloads.remove(id); prefs.edit().remove("download").remove("error").apply()
                    return LocalModelState("ready", "${spec.label} 준비됨 · 한국어 · 기기 내 처리", BYTES)
                }
                if (status == DownloadManager.STATUS_FAILED) return fail(id, "네트워크·저장 공간을 확인한 뒤 다시 다운로드해 주세요")
                return LocalModelState("downloading", if (status == DownloadManager.STATUS_PAUSED) "다운로드 대기 중 · 네트워크를 확인하세요" else "모델 다운로드 중", bytes, BYTES)
            }
        }
        return fail(id, "다운로드가 취소되었습니다. 다시 다운로드할 수 있습니다")
    }
    private fun fail(id: Long, reason: String): LocalModelState {
        downloads.remove(id); prefs.edit().remove("download").putString("error", reason).apply()
        return LocalModelState("missing", reason)
    }
    suspend fun start(): LocalModelState = withContext(Dispatchers.IO) { mutex.withLock {
        val current = state()
        if (current.ready || current.downloading) return@withLock current
        check(supported) { current.message }
        check(directory.usableSpace > BYTES * 2 + 64L * 1024 * 1024) { "모델 다운로드에 ${BYTES * 2 / 1_000_000} MB의 여유 공간이 필요합니다" }
        staging.delete()
        val request = DownloadManager.Request(Uri.parse(URL))
            .setTitle("Smart Dialer · ${spec.label}")
            .setDescription("기기 내 요약 모델 · ${BYTES / 1_000_000} MB")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverRoaming(false).setAllowedOverMetered(true)
            .setDestinationUri(Uri.fromFile(staging))
        val id = downloads.enqueue(request)
        if (!prefs.edit().putLong("download", id).remove("error").commit()) { downloads.remove(id); error("다운로드 상태 저장 실패") }
        LocalModelState("downloading", "모델 다운로드 시작", 0, BYTES)
    } }
    suspend fun remove() = withContext(Dispatchers.IO) { mutex.withLock {
        check(readers.get() == 0) { "요약 중에는 모델을 삭제할 수 없습니다" }
        val id = prefs.getLong("download", -1); if (id >= 0) downloads.remove(id)
        staging.delete(); File(directory, spec.id + ".pending").delete()
        check(!model.exists() || model.delete()) { "모델 삭제 실패" }
        verifiedStamp = null; prefs.edit().remove("download").remove("error").commit()
        Unit
    } }
    suspend fun <T> useModel(block: suspend (File) -> T): T {
        var acquired = false
        try {
            val file = withContext(Dispatchers.IO) { mutex.withLock {
                check(state().ready) { "${spec.label} 모델 다운로드가 필요합니다" }
                readers.incrementAndGet(); acquired = true; model
            } }
            return block(file)
        } finally { if (acquired) readers.decrementAndGet() }
    }
}
