package kr.smartdialer.core.recording

/** Bounded pending binds and generation checks for callbacks from an old server connection. */
class ServiceBindingAttempts(private val timeoutMs: Long = 5000) {
    init { require(timeoutMs > 0) }
    private var generation = 0L
    private var pendingSince: Long? = null

    fun begin(nowMs: Long): Long? {
        val since = pendingSince
        if (since != null && nowMs - since < timeoutMs) return null
        generation++
        pendingSince = nowMs
        return generation
    }

    fun connected(ticket: Long): Boolean {
        if (ticket != generation || pendingSince == null) return false
        pendingSince = null
        return true
    }

    fun invalidate(ticket: Long? = null): Boolean {
        if (ticket != null && ticket != generation) return false
        generation++
        pendingSince = null
        return true
    }
}
