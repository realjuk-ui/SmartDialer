package kr.smartdialer.core.recording

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kr.smartdialer.core.model.*

data class AutomaticPreparationState(val busy: Boolean = false, val message: String = "")

/** Share one preparation across settings and incoming/outgoing calls, without cancelling a sent START. */
class AutomaticServerPreparation(
    private val scope: CoroutineScope,
    private val prepare: suspend () -> Outcome<Unit>,
    private val completed: () -> Unit,
) {
    private val attempted = mutableSetOf<String>()
    private val demand = MutableStateFlow<Set<String>>(emptySet())
    private var job: Deferred<Outcome<Unit>>? = null
    private val mutableState = MutableStateFlow(AutomaticPreparationState())
    val state = mutableState.asStateFlow()

    // Call from the owning scope's dispatcher, just like the settings/call demand updates.
    fun update(reasons: Set<String>, retry: Boolean = false) {
        demand.value = reasons.toSet()
        attempted.retainAll(reasons)
        if (reasons.isEmpty()) {
            if (job?.isActive != true) mutableState.value = AutomaticPreparationState()
            return
        }
        if (job?.isActive == true) return
        if (!retry && attempted.containsAll(reasons)) return
        mutableState.value = AutomaticPreparationState(true, "Shizuku 준비 중")
        val next = scope.async(start = CoroutineStart.LAZY) {
            try {
                var result: Outcome<Unit> = Outcome.Ok(Unit)
                while (demand.value.isNotEmpty()) {
                    attempted.addAll(demand.value)
                    result = try { prepare() }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { failure(ErrorCode.NOT_READY, "Shizuku 자동 준비 실패") }
                    if (result is Outcome.Ok) {
                        // One successful START can satisfy calls/settings that arrived while waiting.
                        attempted.addAll(demand.value)
                        break
                    }
                    // A failed request from a missed call must not consume the next call's attempt.
                    if (attempted.containsAll(demand.value)) break
                }
                mutableState.value = if (demand.value.isEmpty()) AutomaticPreparationState()
                    else AutomaticPreparationState(false, if (result is Outcome.Err) result.problem.reason else "Shizuku 준비됨")
                result
            } finally {
                if (mutableState.value.busy) mutableState.value =
                    if (demand.value.isEmpty()) AutomaticPreparationState() else AutomaticPreparationState(false, "Shizuku 준비 중단")
                completed()
            }
        }
        job = next
        next.start()
    }

    suspend fun awaitCurrent(): Outcome<Unit>? = job?.await()
    suspend fun awaitInFlight(): Outcome<Unit>? = job?.takeIf { it.isActive }?.await()

    /** Stop waiting for a call that ended, while the already-sent shared START finishes safely. */
    suspend fun awaitFor(reason: String): Outcome<Unit>? {
        val pending = job?.takeIf { it.isActive } ?: return null
        return coroutineScope {
            val noLongerNeeded = async(start = CoroutineStart.UNDISPATCHED) {
                demand.first { reason !in it }
                failure(ErrorCode.BUSY, "통화 준비 요청이 종료되었습니다", true)
            }
            try {
                select {
                    noLongerNeeded.onAwait { it }
                    pending.onAwait { it }
                }
            } finally { noLongerNeeded.cancel() }
        }
    }
}
