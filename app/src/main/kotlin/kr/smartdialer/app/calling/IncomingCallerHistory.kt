package kr.smartdialer.app.calling

import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kr.smartdialer.platform.history.RecentCallerHistory
import kr.smartdialer.platform.history.RecentCallerOptions

/** Full-screen caller details are independent of the lock-screen notification preview setting. */
@Composable
internal fun incomingCallerHistory(
    callId: String, number: String?, incoming: Boolean, beforeMs: Long,
    options: RecentCallerOptions = RecentCallerOptions(),
    read: suspend (String, Long) -> RecentCallerHistory,
): RecentCallerPresentation? {
    val allowedNumber = number?.takeIf { it.isNotBlank() }
    val enabled = incoming && allowedNumber != null && (options.showCall || options.showMessage)
    fun presentation(call: String, message: String) = RecentCallerPresentation(call.takeIf { options.showCall }, message.takeIf { options.showMessage })
    var result by remember(callId, allowedNumber, incoming, beforeMs, options) {
        mutableStateOf(if (enabled) presentation("최근 통화 · 불러오는 중", "최근 문자 · 불러오는 중") else null)
    }
    val latestRead by rememberUpdatedState(read)
    LaunchedEffect(callId, allowedNumber, incoming, beforeMs, options) {
        if (enabled && allowedNumber != null) {
            result = try { latestRead(allowedNumber, beforeMs).present(options) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { presentation("최근 통화 · 조회 실패", "최근 문자 · 조회 실패") }
        }
    }
    return result
}
