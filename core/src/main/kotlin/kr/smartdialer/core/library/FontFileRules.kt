package kr.smartdialer.core.library

object FontFileRules {
    const val MAX_BYTES = 20L * 1024 * 1024
    fun supportedHeader(bytes: ByteArray): Boolean = bytes.size >= 4 && (
        bytes.take(4) == listOf<Byte>(0, 1, 0, 0) || bytes.take(4).toByteArray().contentEquals("OTTO".toByteArray(Charsets.US_ASCII)))
}
