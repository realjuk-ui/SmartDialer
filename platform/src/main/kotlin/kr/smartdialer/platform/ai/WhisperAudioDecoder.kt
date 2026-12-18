package kr.smartdialer.platform.ai

import android.content.Context
import android.media.*
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kr.smartdialer.core.ai.AudioResampler
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Decodes the original file without playing it. Only mono 16 kHz float PCM reaches native code. */
internal class WhisperAudioDecoder(private val app: Context) {
    suspend fun decode(uri: String, target: File) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(app, Uri.parse(uri), null)
            val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: error("음성 트랙이 없습니다")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            val decoder = MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)))
            codec = decoder; decoder.configure(format, null, null, 0); decoder.start()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            var resampler: AudioResampler? = null
            var inputEnded = false; var outputEnded = false
            var lastOutput = android.os.SystemClock.elapsedRealtime()
            var total = 0L
            val floats = ByteBuffer.allocate(16384).order(ByteOrder.LITTLE_ENDIAN)
            target.outputStream().buffered(128 * 1024).use { output ->
                fun flush() { if (floats.position() > 0) { output.write(floats.array(), 0, floats.position()); total += floats.position(); floats.clear() } }
                fun emit(value: Float) { if (floats.remaining() < 4) flush(); floats.putFloat(value) }
                val info = MediaCodec.BufferInfo()
                while (!outputEnded) {
                    currentCoroutineContext().ensureActive()
                    check(android.os.SystemClock.elapsedRealtime() - lastOutput < 30000) { "오디오 디코더 응답이 없습니다" }
                    check(total < 2_000_000_000L && target.parentFile!!.usableSpace > 32L * 1024 * 1024) { "전사 임시 저장 공간이 부족하거나 파일이 너무 깁니다" }
                    if (!inputEnded) {
                        val index = decoder.dequeueInputBuffer(10000)
                        if (index >= 0) {
                            val buffer = requireNotNull(decoder.getInputBuffer(index)); buffer.clear()
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) { decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputEnded = true }
                            else { decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0); extractor.advance() }
                        }
                    }
                    when (val index = decoder.dequeueOutputBuffer(info, 10000)) {
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            check(resampler == null) { "오디오 형식이 중간에 바뀌었습니다" }
                            val decoded = decoder.outputFormat
                            rate = decoded.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = decoded.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            encoding = if (decoded.containsKey(MediaFormat.KEY_PCM_ENCODING)) decoded.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
                            check(channels in 1..8 && encoding in setOf(AudioFormat.ENCODING_PCM_16BIT, AudioFormat.ENCODING_PCM_FLOAT)) { "지원되지 않는 PCM 형식입니다" }
                        }
                        else -> if (index >= 0) {
                            try {
                                if (info.size > 0) {
                                    lastOutput = android.os.SystemClock.elapsedRealtime()
                                    val buffer = requireNotNull(decoder.getOutputBuffer(index)).order(ByteOrder.LITTLE_ENDIAN)
                                    buffer.position(info.offset); buffer.limit(info.offset + info.size)
                                    val sampler = resampler ?: AudioResampler(rate, ::emit).also { resampler = it }
                                    val width = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
                                    check(buffer.remaining() % (channels * width) == 0) { "잘못된 PCM 프레임입니다" }
                                    while (buffer.remaining() >= channels * width) {
                                        var sum = 0f
                                        repeat(channels) { sum += if (width == 4) buffer.float else buffer.short / 32768f }
                                        val value = sum / channels
                                        check(value.isFinite()) { "잘못된 PCM 샘플입니다" }
                                        sampler.accept(value)
                                    }
                                }
                                outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            } finally { decoder.releaseOutputBuffer(index, false) }
                        }
                    }
                }
                resampler?.finish(); flush()
            }
            check(target.length() >= 16000) { "전사할 음성이 너무 짧습니다" }
        } finally {
            codec?.let { try { it.stop() } catch (_: Exception) { }; it.release() }
            extractor.release()
        }
    }
}
