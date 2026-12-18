package kr.smartdialer.app.work
import android.content.Context
import androidx.work.*
/** Tombstone for persisted work requests from releases with Qwen downloads. */
class QwenModelWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params) {
    override suspend fun doWork()=Result.success()
}
