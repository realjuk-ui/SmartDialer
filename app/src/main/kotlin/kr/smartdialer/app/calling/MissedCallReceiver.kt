package kr.smartdialer.app.calling

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.TelecomManager
import kotlinx.coroutines.*
import kr.smartdialer.app.AppSetup

/** Telecom delegates here instead of also posting its own missed-call notification. */
class MissedCallReceiver : BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action!=TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION || !AppSetup.isDefault(context)) return
        val pending=goAsync()
        CoroutineScope(SupervisorJob()+Dispatchers.IO).launch {
            try {
                CallAlerts.missed(context.applicationContext,
                    intent.getIntExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT,0),
                    intent.getStringExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER),
                    androidx.core.content.IntentCompat.getParcelableExtra(intent,"android.telecom.extra.CLEAR_MISSED_CALLS_INTENT",android.app.PendingIntent::class.java))
            } catch(e:CancellationException) { throw e } catch(_:Exception) { android.util.Log.w("SmartDialerCalls","부재중 알림 처리 실패 · 알림 권한을 확인하세요") } finally { pending.finish() }
        }
    }
}
