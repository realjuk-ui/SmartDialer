package kr.smartdialer.app

import android.content.Context
import androidx.core.content.edit
import kr.smartdialer.core.ai.JobNoticePolicy
import kr.smartdialer.core.model.Job

class JobNotices(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("dismissed_job_notices", Context.MODE_PRIVATE)
    fun hidden(job: Job) = JobNoticePolicy.hidden(job, preferences.getString(job.id, null))
    fun dismiss(jobs: List<Job>) {
        preferences.edit { jobs.filter(JobNoticePolicy::dismissible).forEach { putString(it.id, JobNoticePolicy.signature(it)) } }
    }
}
