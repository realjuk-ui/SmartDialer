package kr.smartdialer.app.work

import androidx.work.ListenableWorker.Result
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ModelDownloadWaitTest {
    @Test fun verifiedFileWinsOverStoppedTransfer() = runTest {
        assertEquals(Result.success(), awaitModelDownload { true to false })
        assertEquals(0, currentTime)
    }

    @Test fun pollsUntilVerificationCompletes() = runTest {
        var polls = 0
        val result = awaitModelDownload {
            polls++
            if (polls == 1) false to true else true to false
        }
        assertEquals(Result.success(), result)
        assertEquals(2, polls)
        assertEquals(2000, currentTime)
    }

    @Test fun stoppedUnverifiedTransferFailsWithoutRetry() = runTest {
        assertEquals(Result.failure(), awaitModelDownload { false to false })
        assertEquals(0, currentTime)
    }

    @Test fun runningTransferRetriesAfterEightMinutes() = runTest {
        assertEquals(Result.retry(), awaitModelDownload { false to true })
        assertEquals(480000, currentTime)
    }

    @Test fun snapshotFailureRetries() = runTest {
        assertEquals(Result.retry(), awaitModelDownload { error("unavailable") })
    }

    @Test fun callerCancellationPropagatesWithoutReturningAWorkResult() = runTest {
        val entered = CompletableDeferred<Unit>()
        var returned = false
        val job = launch {
            awaitModelDownload {
                entered.complete(Unit)
                awaitCancellation()
            }
            returned = true
        }
        runCurrent()
        assertTrue(entered.isCompleted)
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertFalse(returned)
    }
}
