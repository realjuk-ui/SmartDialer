package kr.smartdialer.app.calling

import android.app.*
import android.content.*
import android.os.*
import kr.smartdialer.app.MainActivity
import kr.smartdialer.app.R
import kr.smartdialer.platform.contacts.ContactNameResolver

internal object CallAlerts {
    const val MISSED_CHANNEL = "missed-calls"
    const val MISSED_ID = 43
    fun removeLegacy(context:Context) {
        val manager=context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.notification.channelId==MISSED_CHANNEL && it.id!=MISSED_ID }
            .forEach { manager.cancel(it.tag,it.id) }
    }
    fun missed(context: Context, count:Int, number:String?, clear:PendingIntent?=null) {
        val manager = context.getSystemService(NotificationManager::class.java)
        removeLegacy(context)
        if(count<=0) { manager.cancel(MISSED_ID); return }
        manager.createNotificationChannel(NotificationChannel(MISSED_CHANNEL, "부재중 전화", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "받지 못한 전화 · 알림을 누르면 통화목록으로 이동"
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        })
        val label = ContactNameResolver(context).label(number)
        val open = PendingIntent.getActivity(context, MISSED_ID, Intent(context, MainActivity::class.java).putExtra("tab", 1)
            .setData(android.net.Uri.parse("smartdialer://missed")), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title=if(count==1) "부재중 전화 · $label" else "부재중 전화 "+count+"건"
        val detail=if(count==1) number ?: "알 수 없는 번호" else "최근 수신 · $label"
        val notice = Notification.Builder(context, MISSED_CHANNEL).setSmallIcon(R.drawable.ic_call_notification).setColor(CallPalette.Navy)
            .setContentTitle(title).setContentText(detail)
            .setCategory(Notification.CATEGORY_MISSED_CALL).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(Notification.Builder(context, MISSED_CHANNEL).setSmallIcon(R.drawable.ic_call_notification)
                .setColor(CallPalette.Navy).setContentTitle(if(count==1) "부재중 전화" else "부재중 전화 "+count+"건").build())
            .setWhen(System.currentTimeMillis()).setShowWhen(true).setAutoCancel(true).setContentIntent(open).setDeleteIntent(clear).build()
        manager.notify(MISSED_ID, notice)
    }
    fun pulse(context: Context, key: String) {
        if (!context.getSharedPreferences("features", 0).getBoolean(key, false)) return
        val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
        if (vibrator.hasVibrator()) vibrator.vibrate(VibrationEffect.createOneShot(160, VibrationEffect.DEFAULT_AMPLITUDE),
            android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST).build())
    }
}
