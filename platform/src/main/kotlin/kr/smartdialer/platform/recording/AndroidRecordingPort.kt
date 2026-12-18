package kr.smartdialer.platform.recording

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*
import kr.smartdialer.platform.shizuku.ShizukuDebugPort
import kr.smartdialer.platform.storage.SafAudioSource
import java.io.File
import java.util.UUID

class AndroidRecordingPort(context: Context, private val debug: ShizukuDebugPort) : RecordingPort {
    private val app = context.applicationContext
    private var file: File? = null
    private var call: String? = null
    private var recordingService: kr.smartdialer.platform.shizuku.IDebugService? = null
    override suspend fun capability() = debug.capability()
    override suspend fun start(callId: String): Outcome<Unit> = withContext(Dispatchers.IO) {
        if (file != null) return@withContext failure(ErrorCode.BUSY, "이미 녹음 중입니다")
        val service = debug.service() ?: return@withContext failure(ErrorCode.PERMISSION_REQUIRED, "권한 서버 연결이 필요합니다")
        val folder = File(app.filesDir, "recordings").apply { mkdirs() }
        val target = File(folder, "통화_${System.currentTimeMillis()}_${UUID.randomUUID()}.m4a")
        try {
            val descriptor = ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_TRUNCATE)
            val encoding = RecordingEncodingPreferences(app).selected()
            val result = descriptor.use { service.startRecordingWithQuality(it, encoding.id) }
            if (result != "STARTED") { target.delete(); return@withContext if (result == "BUSY") failure(ErrorCode.BUSY, "권한 서버에서 이미 녹음 중입니다. 기존 녹음 상태를 확인하세요") else failure(ErrorCode.UNSUPPORTED, "양방향 VOICE_CALL 캡처를 지원하지 않거나 권한이 없습니다 ($result)") }
            file = target; call = callId; recordingService = service; Outcome.Ok(Unit)
        } catch (e: CancellationException) { throw e } catch (_: Exception) { target.delete(); failure(ErrorCode.NOT_READY, "녹음을 시작하지 못했습니다") }
    }
    override suspend fun stopAndVerify(): Outcome<Recording> = withContext(Dispatchers.IO) {
        val target = file ?: return@withContext failure(ErrorCode.NOT_READY, "진행 중인 녹음이 없습니다")
        val id = call
        file = null; call = null
        val state = try { recordingService?.stopRecording() } catch (_: Exception) { null }
        recordingService = null
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", target)
        val inspected = SafAudioSource(app).inspect(uri.toString())
        if (inspected is Outcome.Err) return@withContext failure(ErrorCode.INTEGRITY_FAILURE, "녹음 저장/오디오 검증 실패. 부분 파일은 보존했습니다")
        val asset = (inspected as Outcome.Ok).value
        if ((asset.durationMs ?: 0) <= 0) return@withContext failure(ErrorCode.INTEGRITY_FAILURE, "녹음이 비어 있습니다")
        Outcome.Ok(Recording(UUID.randomUUID().toString(), id, uri.toString(), target.name, asset.sha256, asset.sizeBytes,
            asset.mimeType, asset.durationMs, ChannelLayout.MIXED, if (state == "STOPPED") AudioQuality.UNKNOWN else AudioQuality.PARTIAL,
            RecordingState.READY, System.currentTimeMillis()))
    }
}
