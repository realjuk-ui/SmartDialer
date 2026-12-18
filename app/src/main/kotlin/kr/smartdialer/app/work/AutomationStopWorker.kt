package kr.smartdialer.app.work

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.CancellationException
import kr.smartdialer.app.DialerApplication
import kr.smartdialer.core.model.*

class AutomationStopWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as DialerApplication).graph
        if (!graph.automation.enabled || !graph.automaticStopRequested()) return Result.success()
        if (!graph.automaticStopAllowed()) return Result.success()
        return try {
            when (val result = graph.stopAutomaticServer()) {
                is Outcome.Ok -> Result.success()
                is Outcome.Err -> when {
                    result.problem.code == ErrorCode.BUSY && !graph.automaticStopAllowed() -> Result.success()
                    result.problem.code == ErrorCode.BUSY && runAttemptCount < 6 && !graph.automation.pendingRecording -> Result.retry()
                    else -> Result.failure()
                }
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { Result.failure() }
    }
}
