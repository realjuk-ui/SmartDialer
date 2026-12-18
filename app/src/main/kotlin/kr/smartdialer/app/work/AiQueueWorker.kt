package kr.smartdialer.app.work

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.CancellationException
import kr.smartdialer.app.DialerApplication
import kr.smartdialer.core.model.*

class AiQueueWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as DialerApplication).graph
        return try {
            repeat(50) {
                when (val result = graph.runAi()) {
                    is Outcome.Ok -> if (!result.value) return Result.success()
                    is Outcome.Err -> return if (result.problem.code == ErrorCode.BUSY) Result.retry() else Result.success()
                }
            }
            Result.retry()
        } catch (e: CancellationException) { throw e } catch (_: Exception) { Result.retry() }
    }
}
