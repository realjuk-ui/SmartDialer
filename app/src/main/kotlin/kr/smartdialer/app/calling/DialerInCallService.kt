package kr.smartdialer.app.calling

import android.app.*
import android.content.*
import android.telecom.*
import kr.smartdialer.app.DialerApplication
import kr.smartdialer.platform.calling.TelecomCallRegistry
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class DialerInCallService : InCallService() {
    private val callbacks = mutableMapOf<Call, Call.Callback>()
    private val cameraSelections = mutableMapOf<Call, CallCameraSelection>()
    private val connected = mutableSetOf<Call>()
    private val ended = mutableSetOf<Call>()
    private val foregroundUiRequests = mutableSetOf<Call>()
    private var callScreenVisible = false
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    private var noticeRevision = 0
    private val displayPreferences by lazy { getSharedPreferences("features", MODE_PRIVATE) }
    private val historyPreferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == INCOMING_RECENT_CALL || key == INCOMING_RECENT_MESSAGE || key == INCOMING_MESSAGE_BODY)
            scope.launch { updateNotification() }
    }
    override fun onCreate() {
        super.onCreate(); active = this
        displayPreferences.registerOnSharedPreferenceChangeListener(historyPreferenceListener)
    }
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        currentAudio.value = audioState
    }
    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        cameraSelections[call] = CallCameraSelection()
        TelecomCallRegistry.add(call)
        val callback = object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) {
                track(call, state)
                changed()
            }
            override fun onDetailsChanged(call: Call, details: Call.Details) {
                changed()
            }
            override fun onVideoCallChanged(call: Call, videoCall: InCallService.VideoCall?) {
                changed()
            }
        }
        callbacks[call] = callback; call.registerCallback(callback)
        track(call, call.details.state)
        changed()
        val screen = getSystemService(android.os.PowerManager::class.java).isInteractive
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val appInForeground = (application as DialerApplication).graph.runtimeState.foreground
        if (call.details.state != Call.STATE_RINGING || appInForeground || !screen || locked)
            try {
                startActivity(Intent(this, CallActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                if (call.details.state == Call.STATE_RINGING && appInForeground && screen && !locked) {
                    foregroundUiRequests += call
                    updateNotification()
                }
            } catch (_: Exception) { }
    }
    private fun track(call: Call, state: Int) {
        if (state == Call.STATE_ACTIVE && connected.add(call)) runCatching { CallAlerts.pulse(this, "vibrate_call_connect") }
        if (state == Call.STATE_DISCONNECTED && call in connected && ended.add(call)) runCatching { CallAlerts.pulse(this, "vibrate_call_end") }
    }
    private fun changed() {
        TelecomCallRegistry.refresh()
        val graph = (application as DialerApplication).graph
        graph.onCallsChanged()
        updateNotification()
    }
    override fun onCallRemoved(call: Call) {
        track(call, Call.STATE_DISCONNECTED)
        connected.remove(call); ended.remove(call)
        foregroundUiRequests.remove(call)
        callbacks.remove(call)?.let { call.unregisterCallback(it) }
        cameraSelections.remove(call)
        callEnd.value = android.os.SystemClock.elapsedRealtimeNanos()
        TelecomCallRegistry.remove(call); changed(); super.onCallRemoved(call)
    }
    override fun onBringToForeground(showDialpad: Boolean) { startActivity(Intent(this, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    internal fun cameraSelection(call: Call): CallCameraSelection? = cameraSelections[call]
    internal fun onCallScreenVisibilityChanged(visible: Boolean) {
        if (callScreenVisible == visible) return
        callScreenVisible = visible
        if (!visible) foregroundUiRequests.clear()
        updateNotification()
    }
    fun refreshContactNames() { updateNotification() }
    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        CallNotification.createChannels(this)
        val call = TelecomCallRegistry.calls.value.firstOrNull { it.state == Call.STATE_RINGING } ?: TelecomCallRegistry.calls.value.firstOrNull()
        if (call == null) { noticeRevision++; stopForeground(STOP_FOREGROUND_REMOVE); manager.cancel(41); return }
        val open = PendingIntent.getActivity(this, 41, Intent(this@DialerInCallService, CallActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun action(name: String) = PendingIntent.getBroadcast(this, name.hashCode(), Intent(this@DialerInCallService, CallActionReceiver::class.java).setAction(name).putExtra("call", call.id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val revision = ++noticeRevision
        val historyOptions = displayPreferences.incomingHistoryOptions()
        scope.launch {
        val label = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { kr.smartdialer.platform.contacts.ContactNameResolver(this@DialerInCallService).label(call.number, call.call.details.handlePresentation) }
        if (revision != noticeRevision) return@launch
        val incoming = call.state == Call.STATE_RINGING
        val notification = CallNotification.builder(this@DialerInCallService,label,
            call.number?.takeIf { call.call.details.handlePresentation == TelecomManager.PRESENTATION_ALLOWED },
            incoming,call.video,open,action("reject"),action("answer"),action("end"),
            quietIncoming = callScreenVisible || call.call in foregroundUiRequests)
        if (incoming && (!getSystemService(android.os.PowerManager::class.java).isInteractive || getSystemService(KeyguardManager::class.java).isKeyguardLocked)) notification.setFullScreenIntent(open, true)
        try {
            startForeground(41, notification.build(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
        } catch (_: SecurityException) {
            // Role/notification permission can be revoked during a live call; keep Telecom connected.
            try { manager.notify(41, notification.setStyle(null).build()) } catch (_: Exception) { }
        } catch (_: IllegalStateException) {
            try { manager.notify(41, notification.setStyle(null).build()) } catch (_: Exception) { }
        }
        val privateHidden = getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
            android.provider.Settings.Secure.getInt(contentResolver, "lock_screen_allow_private_notifications", 0) == 0
        val number = call.number?.takeIf { call.call.details.handlePresentation == TelecomManager.PRESENTATION_ALLOWED }
        if (incoming && number != null && !privateHidden && (historyOptions.showCall || historyOptions.showMessage)) {
            val recent = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                kr.smartdialer.platform.history.RecentCallerReader(this@DialerInCallService)
                    .read(number, call.call.details.creationTimeMillis, historyOptions).present(historyOptions)
            }
            if (revision == noticeRevision) {
                notification.setContentText(listOfNotNull(number, recent.notificationText).joinToString("\n"))
                try { manager.notify(41, notification.build()) } catch (_: Exception) { }
            }
        }
    }
        }
    override fun onDestroy() {
        displayPreferences.unregisterOnSharedPreferenceChangeListener(historyPreferenceListener)
        noticeRevision++
        scope.cancel()
        callbacks.forEach { (call, callback) ->
            call.unregisterCallback(callback)
            TelecomCallRegistry.remove(call)
        }
        callbacks.clear()
        cameraSelections.clear()
        (application as DialerApplication).graph.onCallsChanged()
        if (active === this) { active = null; currentAudio.value = null }
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(41)
        super.onDestroy()
    }
    companion object {
        var active: DialerInCallService? = null; private set
        private val currentAudio = MutableStateFlow<CallAudioState?>(null)
        val audio = currentAudio.asStateFlow()
        private val callEnd = MutableStateFlow(0L)
        val lastCallEnd = callEnd.asStateFlow()
    }
}
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val call = TelecomCallRegistry.find(intent.getStringExtra("call") ?: return) ?: return
        when (intent.action) {
            "answer" -> {
                call.answer(if (VideoProfile.isVideo(call.details.videoState)) call.details.videoState else VideoProfile.STATE_AUDIO_ONLY)
                context.startActivity(Intent(context, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            "reject" -> call.reject(false, null)
            "end" -> {
                call.disconnect()
            }
        }
    }
}
