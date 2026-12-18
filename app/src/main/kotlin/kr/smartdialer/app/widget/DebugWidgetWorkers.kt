package kr.smartdialer.app.widget

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.*
import kr.smartdialer.app.DialerApplication
import kr.smartdialer.core.model.*
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

internal fun debuggingRequestMessage(on: Boolean, observed: Boolean?): String = when {
    observed == null -> "디버깅 ${if (on) "ON" else "OFF"} 적용 완료 · 현재 상태 조회 불가"
    observed == on -> "디버깅 ${if (on) "ON" else "OFF"} 상태 확인"
    else -> "요청과 다른 디버깅 ${if (observed) "ON" else "OFF"} 상태입니다 · 시스템·외부 앱의 자동 설정을 확인하세요"
}

class DebugWidgetRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val state = (applicationContext as DialerApplication).graph.automation.debuggingSettingsStatus()
        val cache = DebugWidgetState(applicationContext)
        cache.observed(state)
        val observed = observedDebuggingState(state)
        if (observed != null) cache.clearFailure()
        if (inputData.keyValueMap.containsKey("expected_on")) {
            cache.detail = debuggingRequestMessage(inputData.getBoolean("expected_on", false), observedDebuggingState(state))
        } else if (observed != null) {
            cache.detail = debuggingRequestMessage(observed, observed)
        } else if (cache.failedRequest == null) {
            cache.detail = cache.lastRequest?.let { debuggingRequestMessage(it, null) } ?: "현재 디버깅 상태 조회 불가"
        }
        val busy = WorkManager.getInstance(applicationContext).getWorkInfosForUniqueWorkFlow("debug-widget-action").first().any { !it.state.isFinished }
        DebugToggleWidget.updateAll(applicationContext, state, busy = busy)
        Result.success()
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { DebugToggleWidget.updateAll(applicationContext, null, "상태 조회 실패 · 새로고침"); Result.failure() }
}

class DebugWidgetActionWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!inputData.keyValueMap.containsKey("on")) return Result.failure()
        val graph = (applicationContext as DialerApplication).graph
        val cache = DebugWidgetState(applicationContext)
        val on = inputData.getBoolean("on", false)
        DebugToggleWidget.updateAll(applicationContext, cache.cached(), "${if (on) "켜기" else "끄기"} 요청 처리 중", true)
        suspend fun failed(message: String): Result {
            cache.failed(on)
            cache.detail = message
            withContext(Dispatchers.Main) { android.widget.Toast.makeText(applicationContext, message, android.widget.Toast.LENGTH_LONG).show() }
            DebugToggleWidget.updateAll(applicationContext, cache.cached(), message)
            return Result.failure(workDataOf("message" to message))
        }
        return try {
            if (applicationContext.getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) return failed("잠금 해제 후 위젯을 사용하세요")
            if (!graph.runtimeState.snapshot().idle) return failed("통화 중이거나 통화 상태를 확인할 수 없습니다")
            val result = if (graph.automation.enabled) {
                if (on) graph.automation.start() else graph.automation.stop(manual = true)
            } else graph.automation.setDebuggingOnly(on)
            val state = graph.automation.debuggingSettingsStatus()
            cache.observed(state)
            if (result is Outcome.Err) failed(result.problem.reason) else {
                cache.applied(on)
                val observed = observedDebuggingState(state)
                val message = debuggingRequestMessage(on, observed)
                cache.detail = message
                DebugToggleWidget.updateAll(applicationContext, state, message)
                // Read-only follow-up catches delayed changes without touching the Shizuku lifecycle.
                WorkManager.getInstance(applicationContext).enqueueUniqueWork("debug-widget-post-toggle-check", ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<DebugWidgetRefreshWorker>().setInitialDelay(3, TimeUnit.SECONDS)
                        .setInputData(workDataOf("expected_on" to on)).build())
                if (observed != null && observed != on) failed(message) else Result.success(workDataOf("message" to message))
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed("디버깅 설정 제어 권한을 확인하세요") }
    }
}
