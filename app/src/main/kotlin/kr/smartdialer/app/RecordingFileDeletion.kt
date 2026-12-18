package kr.smartdialer.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.*
import kr.smartdialer.core.model.*

/** Deletes only the exact content URI confirmed in the UI; never deletes a folder or scans siblings. */
class RecordingFileDeletion(private val context: Context) {
    suspend fun remove(value: String): Outcome<Unit> = withContext(Dispatchers.IO) {
        val uri = Uri.parse(value)
        if(uri.scheme != "content") return@withContext failure(ErrorCode.INVALID_INPUT, "이 파일 위치에서는 삭제를 지원하지 않습니다")
        try {
            if(context.contentResolver.getType(uri) == DocumentsContract.Document.MIME_TYPE_DIR)
                return@withContext failure(ErrorCode.INVALID_INPUT, "폴더는 삭제하지 않습니다")
            val deleted = if(DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.deleteDocument(context.contentResolver, uri)
                else context.contentResolver.delete(uri, null, null) > 0
            if(deleted) Outcome.Ok(Unit) else failure(ErrorCode.PERMISSION_REQUIRED, "파일 삭제 권한이 없거나 저장소에서 삭제를 지원하지 않습니다")
        } catch (_: SecurityException) { failure(ErrorCode.PERMISSION_REQUIRED, "원본 파일 삭제 권한이 없습니다. 폴더 접근 권한을 다시 확인하세요") }
        catch (_: java.io.FileNotFoundException) { Outcome.Ok(Unit) }
        catch (_: Exception) { failure(ErrorCode.STORAGE_FAILURE, "원본 파일 삭제 실패 · 녹음 목록을 유지했습니다") }
    }
}
