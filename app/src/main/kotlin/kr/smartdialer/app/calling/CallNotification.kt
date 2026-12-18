package kr.smartdialer.app.calling

import android.app.*
import android.content.Context
import android.graphics.*
import android.graphics.drawable.Icon
import kr.smartdialer.app.R

internal object CallNotification {
    const val INCOMING_CHANNEL = "calls"
    const val VISIBLE_INCOMING_CHANNEL = "visible-incoming-calls"
    const val ONGOING_CHANNEL = "ongoing-calls"
    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(INCOMING_CHANNEL, "전화 수신", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        })
        manager.createNotificationChannel(NotificationChannel(VISIBLE_INCOMING_CHANNEL, "전화 수신 · 전체화면 표시 중", NotificationManager.IMPORTANCE_LOW).apply {
            setSound(null, null); enableVibration(false); setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        })
        manager.createNotificationChannel(NotificationChannel(ONGOING_CHANNEL, "발신·통화 중", NotificationManager.IMPORTANCE_LOW).apply {
            setSound(null, null); enableVibration(false); setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        })
    }
    fun builder(context: Context, label: String, number: String?, incoming: Boolean, video: Boolean,
                open: PendingIntent, decline: PendingIntent, answer: PendingIntent, end: PendingIntent,
                recentDetails: String? = null, quietIncoming: Boolean = false): Notification.Builder {
        val person = Person.Builder().setName(label).setImportant(true).setIcon(avatar(context,label)).build()
        val style = (if(incoming) Notification.CallStyle.forIncomingCall(person,decline,answer)
            else Notification.CallStyle.forOngoingCall(person,end))
            .setIsVideo(video).setAnswerButtonColorHint(CallPalette.Answer).setDeclineButtonColorHint(CallPalette.Decline)
        val channel = when {
            !incoming -> ONGOING_CHANNEL
            quietIncoming -> VISIBLE_INCOMING_CHANNEL
            else -> INCOMING_CHANNEL
        }
        return Notification.Builder(context,channel).setSmallIcon(R.drawable.ic_call_notification)
            .setColor(CallPalette.Navy).setColorized(true)
            .setContentTitle(label).setContentText(listOfNotNull(number, recentDetails).joinToString("\n"))
            .setSubText(if(incoming) (if(video) "영상전화 수신" else "음성전화 수신") else "통화 중")
            .addPerson(person).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setCategory(Notification.CATEGORY_CALL).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(Notification.Builder(context,channel).setSmallIcon(R.drawable.ic_call_notification)
                .setColor(CallPalette.Navy).setContentTitle(if(incoming) "전화 수신" else "통화 중").build())
            .setStyle(style)
    }

    private fun avatar(context:Context,label:String):Icon {
        val bitmap=Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=CallPalette.Blue }
        canvas.drawCircle(64f,64f,64f,paint)
        val initials=label.codePoints().filter { Character.isLetter(it) }.limit(2).toArray()
        if(initials.isNotEmpty()) {
            val text=String(initials,0,initials.size)
            paint.color=CallPalette.White;paint.textSize=48f;paint.textAlign=Paint.Align.CENTER
            paint.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
            canvas.drawText(text,64f,64f-(paint.ascent()+paint.descent())/2,paint)
        } else context.getDrawable(R.drawable.ic_call_notification)?.mutate()?.apply {
            setTint(CallPalette.White);setBounds(34,34,94,94);draw(canvas)
        }
        return Icon.createWithBitmap(bitmap)
    }
}
