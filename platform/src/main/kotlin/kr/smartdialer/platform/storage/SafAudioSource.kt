package kr.smartdialer.platform.storage

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.AudioSource
import java.security.MessageDigest

/** Reads only granted SAF documents. Never writes, renames or deletes the original. */
class SafAudioSource(context: Context) : AudioSource {
    private val app = context.applicationContext
    override suspend fun inspect(uri: String): Outcome<AudioAsset> = withContext(Dispatchers.IO) {
        val parsed = Uri.parse(uri)
        if (parsed.scheme != "content") return@withContext failure(ErrorCode.INVALID_INPUT, "A granted content URI is required")
        try {
            var name = "audio"
            app.contentResolver.query(parsed, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) name = cursor.getString(0) ?: name
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            val input = app.contentResolver.openInputStream(parsed)
                ?: return@withContext failure(ErrorCode.NOT_FOUND, "Audio document unavailable")
            input.use { stream ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = stream.read(buffer)
                    if (count < 0) break
                    if (count > 0) { digest.update(buffer, 0, count); size += count }
                }
            }
            if (size == 0L) return@withContext failure(ErrorCode.INTEGRITY_FAILURE, "Audio document is empty")
            val metadata = MediaMetadataRetriever()
            val duration: Long?
            try {
                metadata.setDataSource(app, parsed)
                duration = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                if (metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != "yes")
                    return@withContext failure(ErrorCode.UNSUPPORTED, "Document has no decodable audio track")
            } finally { metadata.release() }
            Outcome.Ok(AudioAsset(uri, name, digest.digest().joinToString("") { "%02x".format(it) }, size,
                app.contentResolver.getType(parsed), duration))
        } catch (e: CancellationException) { throw e }
        catch (_: SecurityException) { failure(ErrorCode.PERMISSION_REQUIRED, "Re-select the audio document to restore access") }
        catch (_: java.io.FileNotFoundException) { failure(ErrorCode.NOT_FOUND, "Audio document missing") }
        catch (_: Exception) { failure(ErrorCode.INTEGRITY_FAILURE, "Unable to read or decode audio document") }
    }
}
