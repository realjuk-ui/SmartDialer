package kr.smartdialer.data.db

import kr.smartdialer.core.model.*

fun CallEntity.domain() = CallEntry(id, systemCallId, contactLookupKey, displayName, normalizedNumber,
    startedAtMs, durationMs, Direction.valueOf(direction), simAccountId, MediaKind.valueOf(media),
    CallSource.valueOf(source), Confidence.valueOf(confidence), emergency, revision)
fun RecordingEntity.domain() = Recording(id, callId, uri, originalName, sha256, sizeBytes, mimeType,
    durationMs, ChannelLayout.valueOf(channels), AudioQuality.valueOf(quality), RecordingState.valueOf(state), importedAtMs, revision)
fun JobEntity.domain() = Job(id, recordingId, JobKind.valueOf(kind), inputVersion, JobState.valueOf(state),
    attempts, progress, reason, leaseToken, leaseUntilMs, createdAtMs, bulk)
