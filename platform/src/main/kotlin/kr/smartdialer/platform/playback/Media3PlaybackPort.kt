package kr.smartdialer.platform.playback

import android.content.Context
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.PlaybackPort

class Media3PlaybackPort(context: Context, private val lookup: suspend (String) -> Recording?) : PlaybackPort {
    private val app = context.applicationContext
    private var player: ExoPlayer? = null
    private var current: String? = null
    private val positions = mutableMapOf<String, Long>()
    var error: String? = null; private set
    private fun player(): ExoPlayer = player ?: ExoPlayer.Builder(app).build().apply {
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
        setHandleAudioBecomingNoisy(true)
        addListener(object : Player.Listener { override fun onPlayerError(exception: PlaybackException) { error = "파일 권한 또는 오디오 형식을 확인하세요" } })
    }.also { player = it }
    override suspend fun open(recordingId: String): Outcome<Unit> {
        val recording = withContext(Dispatchers.IO) { lookup(recordingId) } ?: return failure(ErrorCode.NOT_FOUND, "녹음 없음")
        return withContext(Dispatchers.Main) { try {
            val active = player(); current?.let { positions[it] = active.currentPosition }
            current = recordingId; error = null
            active.setMediaItem(MediaItem.fromUri(recording.uri)); active.prepare(); active.seekTo(positions[recordingId] ?: 0); active.play()
            Outcome.Ok(Unit)
        } catch (_: Exception) { failure(ErrorCode.NOT_READY, "재생을 시작할 수 없습니다") } }
    }
    override suspend fun pause(): Outcome<Unit> = withContext(Dispatchers.Main) { player?.pause(); Outcome.Ok(Unit) }
    suspend fun forget(ids: Set<String>) = withContext(Dispatchers.Main) {
        if(current in ids) { player?.stop(); player?.clearMediaItems(); current = null; error = null }
        ids.forEach { positions.remove(it) }
    }
    fun resume() { player?.play() }
    fun pauseNow() { player?.pause() }
    fun seek(position: Long) { player?.seekTo(position.coerceAtLeast(0)) }
    fun speed(value: Float) { player?.setPlaybackSpeed(value.coerceIn(0.5f, 2f)) }
    fun position() = player?.currentPosition ?: 0
    fun duration() = player?.duration?.coerceAtLeast(0) ?: 0
    fun close() { player?.release(); player = null }
}
