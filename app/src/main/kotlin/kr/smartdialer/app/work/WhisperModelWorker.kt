package kr.smartdialer.app.work

import android.content.Context
import androidx.work.*
import kr.smartdialer.app.DialerApplication

/** DownloadManager owns the transfer; this worker finishes verification even after the UI closes. */
class WhisperModelWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    companion object { const val NAME = "whisper-small-download" }
    override suspend fun doWork(): Result {
        val models = (applicationContext as DialerApplication).graph.whisperModels
        return awaitModelDownload { models.snapshot().let { it.ready to it.downloading } }
    }
}
