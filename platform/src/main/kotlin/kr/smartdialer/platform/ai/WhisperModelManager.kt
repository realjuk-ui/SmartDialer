package kr.smartdialer.platform.ai

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

data class WhisperModelState(val phase: String, val message: String, val downloaded: Long = 0, val total: Long = WhisperModelManager.BYTES) {
    val ready get() = phase == "ready"
    val downloading get() = phase == "downloading"
}

/** The model is user downloaded, hash verified, and excluded from Android/app backups. */
class WhisperModelManager(context: Context) {
    companion object {
        const val BYTES = 190085487L
        const val SHA256 = "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb"
        const val URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/0b364b566045a405be7225ee1e415a073e04da77/ggml-small-q5_1.bin"
    }
    private val app = context.applicationContext
    private val downloads = app.getSystemService(DownloadManager::class.java)
    private val prefs = app.getSharedPreferences("whisper_model", Context.MODE_PRIVATE)
    private val directory = File(app.noBackupFilesDir, "speech-models").apply { mkdirs() }
    private val model = File(directory, "whisper-small-q5_1.bin")
    private val staging get() = File(requireNotNull(app.getExternalFilesDir("speech-models")), "small.download")
    private val mutex = Mutex()
    private val readers = AtomicInteger()
    private var verifiedStamp: Pair<Long, Long>? = null
    val supported get() = WhisperNative.available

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
    suspend fun snapshot(): WhisperModelState = withContext(Dispatchers.IO) { mutex.withLock { state() } }
    private suspend fun state(): WhisperModelState {
        if (!supported) return WhisperModelState("unsupported", "이 CPU에서 Whisper 엔진을 불러올 수 없습니다")
        if (model.isFile) {
            val stamp = model.length() to model.lastModified()
            if (verifiedStamp == stamp || valid(model)) {
                verifiedStamp = stamp
                return WhisperModelState("ready", "Whisper small 준비됨 · 한국어 · 기기 내 처리", BYTES)
            }
            model.delete(); verifiedStamp = null
            prefs.edit().putString("error", "모델 검증에 실패했습니다. 다시 다운로드해 주세요").apply()
        }
        val id = prefs.getLong("download", -1)
        if (id < 0) return WhisperModelState("missing", prefs.getString("error", null) ?: "모델 다운로드 필요 · 약 190 MB")
        downloads.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
            if (cursor.moveToFirst()) {
                val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val bytes = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)).coerceAtLeast(0)
                if (status == DownloadManager.STATUS_SUCCESSFUL) {
                    if (!valid(staging)) return fail(id, "다운로드 파일 검증 실패 · 다시 다운로드해 주세요")
                    if (directory.usableSpace <= BYTES + 32L * 1024 * 1024) return fail(id, "모델 저장 공간이 부족합니다. 공간을 확보한 뒤 다시 다운로드해 주세요")
                    val pending = File(directory, "small.pending")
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
                    return WhisperModelState("ready", "Whisper small 준비됨 · 한국어 · 기기 내 처리", BYTES)
                }
                if (status == DownloadManager.STATUS_FAILED) return fail(id, "네트워크·저장 공간을 확인한 뒤 다시 다운로드해 주세요")
                return WhisperModelState("downloading", if (status == DownloadManager.STATUS_PAUSED) "다운로드 대기 중 · 네트워크를 확인하세요" else "모델 다운로드 중", bytes)
            }
        }
        return fail(id, "다운로드가 취소되었습니다. 다시 다운로드할 수 있습니다")
    }
    private fun fail(id: Long, reason: String): WhisperModelState {
        downloads.remove(id); prefs.edit().remove("download").putString("error", reason).apply()
        return WhisperModelState("missing", reason)
    }
    suspend fun start(): WhisperModelState = withContext(Dispatchers.IO) { mutex.withLock {
        val current = state()
        if (current.ready || current.downloading) return@withLock current
        check(supported) { current.message }
        check(directory.usableSpace > BYTES * 2 + 64L * 1024 * 1024) { "모델 다운로드에 약 450 MB의 여유 공간이 필요합니다" }
        staging.delete()
        val request = DownloadManager.Request(Uri.parse(URL))
            .setTitle("Smart Dialer · Whisper small")
            .setDescription("한국어 오프라인 전사 모델 · 약 190 MB")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverRoaming(false).setAllowedOverMetered(true)
            .setDestinationUri(Uri.fromFile(staging))
        val id = downloads.enqueue(request)
        if (!prefs.edit().putLong("download", id).remove("error").commit()) { downloads.remove(id); error("다운로드 상태 저장 실패") }
        WhisperModelState("downloading", "모델 다운로드 시작")
    } }
    suspend fun remove() = withContext(Dispatchers.IO) { mutex.withLock {
        check(readers.get() == 0) { "전사 중에는 모델을 삭제할 수 없습니다" }
        val id = prefs.getLong("download", -1); if (id >= 0) downloads.remove(id)
        staging.delete(); File(directory, "small.pending").delete()
        check(!model.exists() || model.delete()) { "모델 삭제 실패" }
        verifiedStamp = null; prefs.edit().remove("download").remove("error").commit()
        Unit
    } }
    suspend fun <T> useModel(block: suspend (File) -> T): T {
        var acquired = false
        try {
            val file = withContext(Dispatchers.IO) { mutex.withLock {
                check(state().ready) { "Whisper small 모델 다운로드가 필요합니다" }
                readers.incrementAndGet(); acquired = true; model
            } }
            return block(file)
        } finally { if (acquired) readers.decrementAndGet() }
    }
}
