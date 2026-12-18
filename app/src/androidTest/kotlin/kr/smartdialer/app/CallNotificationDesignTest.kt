package kr.smartdialer.app

import android.app.*
import android.content.*
import android.graphics.*
import android.telecom.TelecomManager
import android.view.View
import android.widget.FrameLayout
import androidx.test.platform.app.InstrumentationRegistry
import kr.smartdialer.app.calling.*
import org.junit.Test
import org.junit.Assert.*

/** Render real platform notification views without posting a notification or creating a call. */
class CallNotificationDesignTest {
    @Test fun outgoingUsesQuietChannelAndKeepsReturnAndEndActions() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        CallNotification.createChannels(context)
        val quiet = context.getSystemService(NotificationManager::class.java).getNotificationChannel(CallNotification.ONGOING_CHANNEL)
        assertEquals(NotificationManager.IMPORTANCE_LOW, quiet.importance)
        assertNull(quiet.sound)
        assertFalse(quiet.shouldVibrate())
        val open = PendingIntent.getActivity(context, 9201, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun action(name: String) = PendingIntent.getBroadcast(context, name.hashCode(),
            Intent(context, CallActionReceiver::class.java).setAction("test-$name"), PendingIntent.FLAG_IMMUTABLE)
        val end = action("end")
        val notification = CallNotification.builder(context, "테스트 연락처", "01000000000", false, false,
            open, action("decline"), action("answer"), end).build()
        assertEquals(CallNotification.ONGOING_CHANNEL, notification.channelId)
        assertEquals(open, notification.contentIntent)
        assertTrue(notification.actions.any { it.actionIntent == end })
        assertNull(notification.fullScreenIntent)
        assertEquals(CallNotification.ONGOING_CHANNEL, notification.publicVersion.channelId)
        val incoming = CallNotification.builder(context, "테스트", "01000000000", true, false,
            open, action("decline"), action("answer"), end, "최근 통화 · 어제\n최근 문자 · 합성 자료").build()
        assertEquals(CallNotification.INCOMING_CHANNEL, incoming.channelId)
        assertTrue(incoming.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("합성 자료"))
        assertFalse(incoming.publicVersion.extras.toString().contains("합성 자료"))
    }
    @Test fun renderCallViewsAndVerifyTelecomDelegation() {
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext
        fun action(name:String)=PendingIntent.getBroadcast(context,name.hashCode(),
            Intent(context,CallActionReceiver::class.java).setAction("design-preview-$name"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val open=PendingIntent.getActivity(context,9101,Intent(context,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val decline=action("decline");val answer=action("answer");val end=action("end")
        val directory=java.io.File(context.getExternalFilesDir(null),"verification/call-notification-design").apply { mkdirs() }
        val graph=(context.applicationContext as DialerApplication).graph
        graph.diagnosticsOnly=true
        try {
        androidx.test.core.app.ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).putExtra("tab",4)).use { scenario ->
            for(video in listOf(false,true)) {
                val notification=CallNotification.builder(context,"테스트 연락처","010-0000-0000",true,video,open,decline,answer,end).build()
                assertTrue(notification.actions.any { it.actionIntent==answer })
                assertTrue(notification.actions.any { it.actionIntent==decline })
                assertFalse(notification.publicVersion.extras.toString().contains("010-0000-0000"))
                notification.flags=notification.flags or Notification.FLAG_FOREGROUND_SERVICE
                var rendered:View?=null
                scenario.onActivity { host ->
                    val builder=Notification.Builder.recoverBuilder(host,notification)
                    val views=builder.createHeadsUpContentView()
                    assertNotNull(views)
                    val frame=FrameLayout(host)
                    val view=views.apply(host,frame)
                    frame.addView(view)
                    host.setContentView(frame)
                    rendered=view
                }
                // Platform emphasized call buttons glue their icon/text after attachment.
                inst.waitForIdleSync()
                android.os.SystemClock.sleep(300)
                scenario.onActivity {
                    val view=requireNotNull(rendered)
                    fun labels(node:View):List<String> = when(node) {
                        is android.widget.TextView -> listOf(node.text.toString())
                        is android.view.ViewGroup -> (0 until node.childCount).flatMap { labels(node.getChildAt(it)) }
                        else -> emptyList()
                    }
                    notification.actions.forEach { action -> assertTrue("Required call action label must render",labels(view).any { it.contains(action.title.toString()) }) }
                    val width=(360*context.resources.displayMetrics.density).toInt()
                    view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
                    assertTrue(view.measuredHeight>0)
                    view.layout(0,0,width,view.measuredHeight)
                    val image=Bitmap.createBitmap(width,view.measuredHeight,Bitmap.Config.ARGB_8888)
                    val canvas=Canvas(image)
                    canvas.drawColor(notification.color)
                    view.draw(canvas)
                    java.io.File(directory,if(video)"video-headsup.png" else "voice-headsup.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG,100,it) }
                }
            }
        }
        } finally { graph.diagnosticsOnly=false }
        val receivers=context.packageManager.queryBroadcastReceivers(Intent(TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION).setPackage(context.packageName),0)
        assertEquals("Telecom must resolve exactly one missed-call delegate",1,receivers.size)
        assertEquals(MissedCallReceiver::class.java.name,receivers.single().activityInfo.name)
        assertEquals("android.permission.MODIFY_PHONE_STATE",receivers.single().activityInfo.permission)
    }

    @Test fun cleanObservedLegacyDuplicatesWithoutChangingCallLogReadState() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("cleanupLegacy")=="true")
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        fun readState():String {
            val digest=java.security.MessageDigest.getInstance("SHA-256")
            context.contentResolver.query(android.provider.CallLog.Calls.CONTENT_URI,arrayOf("_id","new","is_read"),null,null,"_id")?.use { rows ->
                while(rows.moveToNext()) digest.update("${rows.getLong(0)}:${rows.getInt(1)}:${rows.getInt(2)};".toByteArray())
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        val before=readState()
        CallAlerts.removeLegacy(context)
        assertEquals(before,readState())
        assertTrue(context.getSystemService(NotificationManager::class.java).activeNotifications.none {
            it.notification.channelId==CallAlerts.MISSED_CHANNEL && it.id!=CallAlerts.MISSED_ID
        })
    }
}
