package kr.smartdialer.platform.ai

internal object WhisperNative {
    val available: Boolean by lazy { try { System.loadLibrary("smart_whisper"); true } catch (_: LinkageError) { false } }
    external fun create(): Long
    external fun cancel(handle: Long)
    external fun destroy(handle: Long)
    external fun transcribe(handle: Long, model: String, pcm: String, threads: Int): String
}
