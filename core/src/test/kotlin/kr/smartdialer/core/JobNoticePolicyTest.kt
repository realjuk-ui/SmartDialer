package kr.smartdialer.core

import kr.smartdialer.core.ai.JobNoticePolicy
import kr.smartdialer.core.model.*
import kotlin.test.*
import org.junit.Test

class JobNoticePolicyTest {
    private val failed = Job("job", "recording", JobKind.SUMMARIZE, "transcript", JobState.FAILED, 1, 0, "ENGINE_FAILURE", null, null, 1)
    @Test fun deletedNoticeStaysHiddenUntilTheJobChanges() {
        val signature = JobNoticePolicy.signature(failed)
        assertTrue(JobNoticePolicy.hidden(failed, signature))
        assertFalse(JobNoticePolicy.hidden(failed.copy(attempts = 2), signature))
        assertFalse(JobNoticePolicy.hidden(failed.copy(reason = "OTHER_FAILURE"), signature))
    }
    @Test fun activeAndRetriedJobsCannotBeHidden() {
        for (state in listOf(JobState.WAITING, JobState.RUNNING)) {
            val active = failed.copy(state = state)
            assertFalse(JobNoticePolicy.dismissible(active))
            assertFalse(JobNoticePolicy.hidden(active, JobNoticePolicy.signature(active)))
        }
    }
}
