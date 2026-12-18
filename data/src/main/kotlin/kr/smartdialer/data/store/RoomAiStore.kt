package kr.smartdialer.data.store

import androidx.room.withTransaction
import kr.smartdialer.core.ai.AiPolicy
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*
import kr.smartdialer.data.db.*
import org.json.JSONArray
import org.json.JSONObject

class RoomAiStore(private val db: DialerDatabase, private val ids: IdGenerator) : AiStore, CorrectionStore {
    private val dao get() = db.dao()
    suspend fun markManual(jobId: String) { dao.putSetting(SettingEntity("ai.origin.$jobId", "manual", System.currentTimeMillis())) }
    suspend fun markAutomatic(jobId: String) { dao.putSetting(SettingEntity("ai.origin.$jobId", "automatic", System.currentTimeMillis())) }
    suspend fun isAutomatic(jobId: String): Boolean = when(dao.setting("ai.origin.$jobId")?.valueJson) {
        "manual" -> false
        "automatic" -> true
        else -> requestedEngine(jobId) == null
    }
    suspend fun disableAutomatic(kind:JobKind) = db.withTransaction {
        dao.pendingJobs(kind.name).filter { isAutomatic(it.id) }.forEach { dao.stopAutomatic(it.id,"자동 처리 OFF · 필요한 항목을 수동 실행하세요") }
    }
    private fun summaryKey(jobId:String)="ai.summary.job."+jobId
    suspend fun requestedSummaryModel(jobId:String):String?=dao.setting(summaryKey(jobId))?.valueJson?.let{JSONObject(it).getString("model")}
    suspend fun enqueueSummary(recordingId:String,inputVersion:String,model:String,nowMs:Long,replaceCompleted:Boolean=false,automatic:Boolean=false):Outcome<Job> = storage {
        require(model in setOf("nano","nano_adapter","clova","exaone","chatgpt"))
        db.withTransaction {
            val existing=dao.existingJob(recordingId,"SUMMARIZE",inputVersion)
            if(existing!=null){
                if(existing.state in setOf("WAITING","RUNNING","INTERRUPTED")){
                    if(replaceCompleted && (requestedSummaryModel(existing.id) ?: "nano")!=model)throw Abort(Problem(ErrorCode.CONFLICT,"다른 요약 모델의 작업이 있습니다. 취소한 뒤 다시 선택하세요"))
                    if(!automatic) markManual(existing.id)
                    return@withTransaction existing.domain()
                }
                if(!replaceCompleted)return@withTransaction existing.domain()
                check(dao.deleteTerminalSummaryJob(existing.id)==1)
                dao.deleteSetting(summaryKey(existing.id))
            }
            when(val result=enqueue(recordingId,JobKind.SUMMARIZE,inputVersion,nowMs,false)){
                is Outcome.Err->throw Abort(result.problem)
                is Outcome.Ok->{dao.putSetting(SettingEntity(summaryKey(result.value.id),JSONObject().put("model",model).toString(),nowMs));if(automatic)markAutomatic(result.value.id)else markManual(result.value.id);result.value}
            }
        }
    }
    private fun engineKey(jobId: String) = "ai.speech.job.$jobId"
    suspend fun requestedEngine(jobId: String): SpeechEngine? = dao.setting(engineKey(jobId))?.valueJson?.let { SpeechEngine.valueOf(JSONObject(it).getString("engine")) }

    /** Persist the selection and job atomically without changing the existing audio-version key. */
    suspend fun enqueueTranscription(recordingId: String, inputVersion: String, engine: SpeechEngine, nowMs: Long, automatic:Boolean=false): Outcome<Job> = storage {
        db.withTransaction {
            val existing = dao.existingJob(recordingId, JobKind.TRANSCRIBE.name, inputVersion)
            if (existing != null) {
                if (existing.state in setOf("WAITING", "RUNNING", "INTERRUPTED")) {
                    if (requestedEngine(existing.id) != engine)
                        throw Abort(Problem(ErrorCode.CONFLICT, "이미 다른 모듈의 전사 작업이 있습니다. 기존 작업을 취소한 뒤 다시 선택하세요"))
                    if(!automatic) markManual(existing.id)
                    return@withTransaction existing.domain()
                }
                check(dao.deleteTerminalTranscriptionJob(existing.id) == 1)
                dao.deleteSetting(engineKey(existing.id))
            }
            when (val result = enqueue(recordingId, JobKind.TRANSCRIBE, inputVersion, nowMs, false)) {
                is Outcome.Err -> throw Abort(result.problem)
                is Outcome.Ok -> {
                    dao.putSetting(SettingEntity(engineKey(result.value.id), JSONObject().put("engine", engine.name).toString(), nowMs))
                    if(automatic)markAutomatic(result.value.id)else markManual(result.value.id)
                    result.value
                }
            }
        }
    }
    override suspend fun enqueue(recordingId: String, kind: JobKind, inputVersion: String, nowMs: Long, bulk: Boolean): Outcome<Job> = storage {
        db.withTransaction {
            val recording = dao.recording(recordingId) ?: throw Abort(Problem(ErrorCode.NOT_FOUND, "Recording missing"))
            if (recording.callId?.let { dao.call(it)?.emergency } == true)
                throw Abort(Problem(ErrorCode.INVALID_INPUT, "Emergency call audio must not enter AI queue"))
            if (recording.state !in setOf("REFERENCED", "READY")) throw Abort(Problem(ErrorCode.NOT_READY, "Audio unavailable"))
            if (kind == JobKind.TRANSCRIBE && inputVersion != recording.sha256)
                throw Abort(Problem(ErrorCode.STALE_STATE, "Use current audio hash as inputVersion"))
            if (kind != JobKind.TRANSCRIBE && dao.transcript(inputVersion)?.recordingId != recordingId)
                throw Abort(Problem(ErrorCode.INVALID_INPUT, "Use immutable transcript ID as inputVersion"))
            dao.insertJob(JobEntity(ids.next(), recordingId, kind.name, inputVersion, "WAITING", 0, 0, null, null, null, nowMs, bulk))
            requireNotNull(dao.existingJob(recordingId, kind.name, inputVersion)).domain()
        }
    }
    override suspend fun claim(nowMs: Long, leaseMs: Long, token: String, allowedKinds: Set<JobKind>, allowBulk: Boolean): Job? = db.withTransaction {
        require(leaseMs in 1000..300_000 && token.isNotBlank())
        dao.recoverExpired(nowMs)
        dao.resumeDeferred()
        val next = dao.nextJob(allowedKinds.map { it.name }, allowBulk) ?: return@withTransaction null
        if (dao.claim(next.id, token, nowMs + leaseMs) == 1) dao.job(next.id)?.domain() else null
    }
    override suspend fun heartbeat(id: String, token: String, nowMs: Long, leaseMs: Long, progress: Int): Boolean {
        require(progress in 0..99 && leaseMs in 1000..300_000)
        return dao.heartbeat(id, token, nowMs, nowMs + leaseMs, progress) == 1
    }
    override suspend fun finish(id: String, token: String, nowMs: Long, state: JobState, reason: String?): Boolean {
        require(state in setOf(JobState.FAILED, JobState.INTERRUPTED)) { "Use atomic output commit for COMPLETED" }
        return dao.finish(id, token, nowMs, state.name, reason) == 1
    }
    override suspend fun cancel(id: String) = dao.cancel(id) == 1
    override suspend fun retry(id: String) = dao.retry(id) == 1
    override suspend fun get(id: String) = dao.job(id)?.domain()
    override suspend fun recording(id: String) = dao.recording(id)?.domain()
    override suspend fun transcript(id: String): StoredTranscript? = db.withTransaction {
        val row = dao.transcript(id) ?: return@withTransaction null
        StoredTranscript(row.id, row.recordingId, row.version, TranscriptResult(SpeechEngine.valueOf(row.engine), row.engineVersion,
            row.language, dao.segments(id).map { TranscriptSegment(it.ordinal, it.text, it.startMs, it.endMs, it.speaker) }))
    }
    private suspend fun owns(job: Job, token: String, nowMs: Long): Boolean {
        val current = dao.job(job.id) ?: return false
        return current.state == "RUNNING" && current.leaseToken == token && (current.leaseUntilMs ?: 0) > nowMs &&
            current.inputVersion == job.inputVersion && current.recordingId == job.recordingId
    }
    override suspend fun completeTranscript(job: Job, token: String, result: TranscriptResult, nowMs: Long): Boolean = db.withTransaction {
        if (job.kind != JobKind.TRANSCRIBE || !owns(job, token, nowMs) || !AiPolicy.validTranscript(result) ||
            dao.recording(job.recordingId)?.sha256 != job.inputVersion) return@withTransaction false
        val id = ids.next()
        dao.insertTranscript(TranscriptEntity(id, job.recordingId, dao.nextTranscriptVersion(job.recordingId),
            result.language, result.engine.name, result.engineVersion, "ORIGINAL", null,
            result.segments.joinToString("\n") { it.text }, "COMPLETED", nowMs))
        dao.insertSegments(result.segments.map { SegmentEntity(id, it.index, it.text, it.startMs, it.endMs, it.speaker) })
        check(dao.finish(job.id, token, nowMs, "COMPLETED", null) == 1)
        true
    }
    override suspend fun completeSummary(job: Job, token: String, result: SummaryResult, nowMs: Long): Boolean = db.withTransaction {
        if (job.kind != JobKind.SUMMARIZE || !owns(job, token, nowMs)) return@withTransaction false
        val transcript = transcript(job.inputVersion) ?: return@withTransaction false
        if (transcript.recordingId != job.recordingId || !AiPolicy.validSummary(result, transcript.result)) return@withTransaction false
        val id = ids.next()
        val payload = JSONObject().put("highlights", points(result.highlights)).put("details", points(result.details))
        result.formattedText?.let { payload.put("formattedText", it).put("format", result.format) }
        dao.insertSummary(SummaryEntity(id, transcript.id, transcript.version, result.model, result.modelVersion,
            "GENERAL", payload.toString(), null, "COMPLETED", nowMs))
        dao.insertTasks(result.actions.map { TaskEntity(ids.next(), id, it.text, it.assignee, it.dueIso, evidence(it.evidence).toString()) })
        check(dao.finish(job.id, token, nowMs, "COMPLETED", null) == 1)
        true
    }
    private fun points(rows: List<SummaryPoint>) = JSONArray().apply { rows.forEach {
        put(JSONObject().put("text", it.text).put("evidence", evidence(it.evidence)))
    } }
    override suspend fun completeCorrection(job: Job, token: String, result: TranscriptResult, nowMs: Long): Boolean = db.withTransaction {
        if (job.kind != JobKind.CORRECT || !owns(job, token, nowMs) || !AiPolicy.validTranscript(result)) return@withTransaction false
        val source = dao.transcript(job.inputVersion) ?: return@withTransaction false
        if (source.recordingId != job.recordingId) return@withTransaction false
        val id = ids.next()
        dao.insertTranscript(TranscriptEntity(id, job.recordingId, dao.nextTranscriptVersion(job.recordingId), result.language, result.engine.name,
            result.engineVersion, "CORRECTED", source.id, result.segments.joinToString("\n") { it.text }, "COMPLETED", nowMs))
        dao.insertSegments(result.segments.map { SegmentEntity(id, it.index, it.text, it.startMs, it.endMs, it.speaker) })
        check(dao.finish(job.id, token, nowMs, "COMPLETED", null) == 1)
        true
    }
    private fun evidence(rows: List<Evidence>) = JSONArray().apply { rows.forEach {
        put(JSONObject().put("segmentIndex", it.segmentIndex).put("quote", it.quote))
    } }
}
