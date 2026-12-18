package kr.smartdialer.localai

object LocalSummaryNative {
    val available: Boolean by lazy { try { System.loadLibrary("smart_summary"); android.util.Log.i("SmartDialerLocalAI", runtimeInfo()); true } catch (_: LinkageError) { false } }
    external fun runtimeInfo(): String
    external fun create(): Long
    external fun cancel(handle: Long)
    external fun destroy(handle: Long)
    external fun generate(handle: Long, model: String, system: ByteArray, user: ByteArray, maxOutput: Int): ByteArray
}
