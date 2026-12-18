package kr.smartdialer.app.ims

import android.app.NotificationManager
import android.content.Context

/** One-time cleanup of retired notification channels. No monitoring or icon creation. */
object RemovedImsIndicator {
    fun clean(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancel(74)
        manager.deleteNotificationChannel("volte_connected")
        manager.deleteNotificationChannel("ims_registration_monitor")
    }
}
