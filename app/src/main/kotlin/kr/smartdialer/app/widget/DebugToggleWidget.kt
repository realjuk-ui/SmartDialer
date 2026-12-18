package kr.smartdialer.app.widget

import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.net.Uri
import android.widget.RemoteViews
import androidx.work.*
import kr.smartdialer.app.*
import kr.smartdialer.app.R
import kr.smartdialer.platform.shizuku.AutomationStatus
import kotlinx.coroutines.*

class DebugToggleWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) { updateAll(context, DebugWidgetState(context).cached()) }
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == "${context.packageName}.DEBUG_WIDGET_REFRESH") requestRefresh(context)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            WorkManager.getInstance(context).cancelUniqueWork("debug-widget-refresh")
            updateAll(context, DebugWidgetState(context).cached())
            requestRefresh(context)
        }
        if (intent.action == "${context.packageName}.DEBUG_WIDGET_TOGGLE") {
            val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            if (AppWidgetManager.getInstance(context).getAppWidgetInfo(id)?.provider != ComponentName(context, DebugToggleWidget::class.java) || !intent.hasExtra("on")) return
            val pending = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    withTimeout(8000) {
                        WorkManager.getInstance(context).enqueueUniqueWork("debug-widget-action", ExistingWorkPolicy.KEEP,
                            OneTimeWorkRequestBuilder<DebugWidgetActionWorker>().setInputData(workDataOf("on" to intent.getBooleanExtra("on", true)))
                                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build()).await()
                    }
                } catch (_: Exception) {
                    val cache = DebugWidgetState(context)
                    cache.detail = "요청을 등록하지 못했습니다. 다시 눌러주세요"
                    updateAll(context, cache.cached())
                } finally { pending.finish() }
            }
        }
    }
    companion object {
        fun requestRefresh(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork("debug-widget-refresh", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<DebugWidgetRefreshWorker>().setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build())
        }
        fun views(context: Context, id: Int, status: AutomationStatus?, detail: String? = null, busy: Boolean = false): RemoteViews {
            val observed = observedDebuggingState(status)
            val cache = DebugWidgetState(context)
            val failed = cache.failedRequest
            val displayed = observed ?: cache.lastRequest
            val label = when {
                busy -> "변경 중"
                failed != null -> if (failed) "켜기 실패" else "끄기 실패"
                observed != null -> if (observed) "ON" else "OFF"
                cache.lastRequest != null -> if (cache.lastRequest == true) "ON 적용" else "OFF 적용"
                else -> "조회 불가"
            }
            val note = when {
                busy -> "잠시 대기"
                failed != null && observed != null -> if (observed) "현재 ON" else "현재 OFF"
                observed != null -> "상태 확인"
                cache.lastRequest != null -> "조회 불가"
                else -> "새로고침"
            }
            val title = "디버깅 $label"
            val updatedAt = cache.updatedAt
            return RemoteViews(context.packageName, R.layout.debug_toggle_widget).apply {
                setTextViewText(R.id.widget_status, "DEBUG")
                setTextViewText(R.id.widget_state, label)
                setTextViewText(R.id.widget_note, note)
                setTextViewText(R.id.widget_updated, if (updatedAt == 0L) "--:--" else java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(updatedAt)))
                setContentDescription(R.id.widget_card, listOfNotNull(title, detail ?: cache.detail).joinToString(" · "))
                setContentDescription(R.id.widget_updated, "마지막 상태 확인 또는 토글 적용 시각")
                val toggleOn = failed ?: ((displayed ?: cache.lastApplied) != true)
                setContentDescription(R.id.widget_toggle, "$title · $note · ON/OFF 토글 · ${if (toggleOn) "켜기" else "끄기"}")
                setImageViewResource(R.id.widget_toggle, when { busy -> R.drawable.debug_widget_busy; failed != null -> R.drawable.debug_widget_error; displayed == true -> R.drawable.debug_switch_on; displayed == false -> R.drawable.debug_switch_off; else -> R.drawable.debug_switch_unknown })
                setBoolean(R.id.widget_toggle, "setEnabled", !busy)
                val toggle = Intent(context, DebugToggleWidget::class.java).setAction("${context.packageName}.DEBUG_WIDGET_TOGGLE")
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND).setData(Uri.parse("smartdialer://debug-toggle/$id"))
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).putExtra("on", toggleOn)
                setOnClickPendingIntent(R.id.widget_toggle, PendingIntent.getBroadcast(context, id, toggle, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                val refresh = Intent(context, DebugToggleWidget::class.java).setAction("${context.packageName}.DEBUG_WIDGET_REFRESH")
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .setData(Uri.parse("smartdialer://debug-refresh/$id"))
                setOnClickPendingIntent(R.id.widget_refresh, PendingIntent.getBroadcast(context, id, refresh, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
        }
        fun updateAll(context: Context, status: AutomationStatus?, detail: String? = null, busy: Boolean = false) {
            val manager = AppWidgetManager.getInstance(context)
            manager.getAppWidgetIds(ComponentName(context, DebugToggleWidget::class.java)).forEach { id -> manager.updateAppWidget(id, views(context, id, status, detail, busy)) }
        }
    }
}
