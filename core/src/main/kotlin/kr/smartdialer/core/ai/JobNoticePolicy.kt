package kr.smartdialer.core.ai

import kr.smartdialer.core.model.Job
import kr.smartdialer.core.model.JobState

object JobNoticePolicy {
    fun dismissible(job: Job) = job.state !in setOf(JobState.WAITING, JobState.RUNNING)
    fun signature(job: Job) = "${job.state}:${job.attempts}:${job.reason.orEmpty()}"
    fun hidden(job: Job, dismissedSignature: String?) = dismissible(job) && signature(job) == dismissedSignature
}
