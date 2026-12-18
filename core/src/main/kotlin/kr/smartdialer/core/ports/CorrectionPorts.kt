package kr.smartdialer.core.ports

import kr.smartdialer.core.model.*

interface CorrectionPort { suspend fun correct(source: TranscriptResult): Outcome<TranscriptResult> }
interface CorrectionStore { suspend fun completeCorrection(job: Job, token: String, result: TranscriptResult, nowMs: Long): Boolean }
