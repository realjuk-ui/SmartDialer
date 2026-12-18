package kr.smartdialer.app

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.*
import kr.smartdialer.core.model.*
import java.io.FileNotFoundException

internal enum class RecordingFilePresence(val label: String) {
    PRESENT("파일 있음"), MISSING("파일 없음"), DENIED("접근 권한 필요"), EMPTY("빈 파일"), UNKNOWN("파일 확인 필요")
}
internal data class LinkedRecording(val recording: Recording, val presence: RecordingFilePresence)
internal data class CallRecordingInfo(val entries: List<LinkedRecording>) {
    val presentCount get() = entries.count { it.presence == RecordingFilePresence.PRESENT }
    val label get() = when {
        entries.isEmpty() -> "녹음 없음"
        presentCount > 0 -> "녹음 있음 · ${presentCount}개"
        entries.any { it.presence == RecordingFilePresence.DENIED } -> "녹음 권한 확인"
        entries.all { it.presence == RecordingFilePresence.MISSING } -> "녹음 파일 없음"
        else -> "녹음 파일 확인 필요"
    }
    companion object {
        val NONE = CallRecordingInfo(emptyList())
        fun index(entries: List<LinkedRecording>): Map<String, CallRecordingInfo> = entries
            .filter { it.recording.callId != null && it.recording.state != RecordingState.TRASHED }
            .groupBy { it.recording.callId!! }.mapValues { CallRecordingInfo(it.value) }
    }
}

internal suspend fun inspectCallRecordings(context: Context, rows: List<Recording>): Map<String, CallRecordingInfo> = withContext(Dispatchers.IO) {
    val entries = rows.filter { it.callId != null && it.state != RecordingState.TRASHED }.map { recording ->
        ensureActive()
        val presence = try {
            context.contentResolver.openFileDescriptor(Uri.parse(recording.uri), "r")?.use { fd ->
                when {
                    fd.statSize == 0L -> RecordingFilePresence.EMPTY
                    recording.quality == AudioQuality.CORRUPT || recording.state == RecordingState.FAILED -> RecordingFilePresence.UNKNOWN
                    else -> RecordingFilePresence.PRESENT
                }
            } ?: RecordingFilePresence.UNKNOWN
        } catch (_: SecurityException) { RecordingFilePresence.DENIED }
        catch (_: FileNotFoundException) { RecordingFilePresence.MISSING }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { RecordingFilePresence.UNKNOWN }
        LinkedRecording(recording, presence)
    }
    CallRecordingInfo.index(entries)
}
