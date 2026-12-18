package kr.smartdialer.app.work

import androidx.work.ListenableWorker.Result
import kotlinx.coroutines.*

/** Shared policy for workers that monitor DownloadManager-owned model transfers. */
internal suspend fun awaitModelDownload(snapshot: suspend () -> Pair<Boolean, Boolean>): Result = try {
    withTimeout(8 * 60 * 1000L) {
        while (true) {
            val (ready, downloading) = snapshot()
            if (ready) return@withTimeout Result.success()
            if (!downloading) return@withTimeout Result.failure()
            delay(2000)
        }
        @Suppress("UNREACHABLE_CODE") Result.failure()
    }
} catch (_: TimeoutCancellationException) { Result.retry() }
catch (e: CancellationException) { throw e }
catch (_: Exception) { Result.retry() }
