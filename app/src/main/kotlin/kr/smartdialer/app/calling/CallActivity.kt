package kr.smartdialer.app.calling

import android.os.*
import android.content.Context
import android.graphics.Matrix
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.telecom.*
import android.view.*
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kr.smartdialer.app.*
import kr.smartdialer.platform.calling.TelecomCallRegistry
import kr.smartdialer.platform.contacts.ContactNameResolver

class CallActivity : ComponentActivity() {
    private var proximity: PowerManager.WakeLock? = null


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); setShowWhenLocked(true); setTurnScreenOn(true)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent { SmartDialerTheme(darkBackground = true) {
            val calls by TelecomCallRegistry.calls.collectAsState()
            val graph = (application as DialerApplication).graph
            val recordingId by graph.activeRecordingCallId.collectAsState()
            val recordingStatus by graph.recordingStatus.collectAsState()
            val finalizing by graph.recordingFinalization.collectAsState()
            var sawCall by rememberSaveable { mutableStateOf(calls.isNotEmpty()) }
            val audio by DialerInCallService.audio.collectAsState()
            val videoPrefs = remember { getSharedPreferences("video_orientation", 0) }
            val pixelPreviewDevice = remember {
                Build.MANUFACTURER.equals("Google", ignoreCase = true) &&
                    Build.MODEL.startsWith("Pixel ") && !Build.MODEL.contains("Tablet")
            }
            var landscapePreviewCorrection by remember {
                mutableStateOf(videoPrefs.getBoolean("landscape_preview_correction", true))
            }
            fun readCorrection(lens: String): Int {
                return videoPrefs.getInt("${lens}_override", videoPrefs.getInt(lens, 0))
            }
            var frontCorrection by remember { mutableIntStateOf(readCorrection("front")) }
            var backCorrection by remember { mutableIntStateOf(readCorrection("back")) }
            var error by remember { mutableStateOf<String?>(null) }
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            var locked by remember { mutableStateOf(getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) }
            LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis(); locked = getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked } }
            LaunchedEffect(calls.isEmpty()) {
                if (calls.isNotEmpty()) sawCall = true
                else {
                    updateProximity(true)
                    if (sawCall) kr.smartdialer.core.recording.awaitCallEndRecording(graph.recordingFinalization)
                    finish()
                }
            }
            val speaker = audio?.route?.and(CallAudioState.ROUTE_SPEAKER) != 0 && audio != null

            fun perform(block: () -> Unit) { error = null; try { block() } catch (_: Exception) { error = "이 통화에서 지원되지 않는 동작입니다" } }
            val live = calls.firstOrNull { it.state == Call.STATE_RINGING } ?: calls.firstOrNull { it.state == Call.STATE_ACTIVE } ?: calls.firstOrNull()
            if(live != null) {
                val call = live.call
                val camera = remember(call) { DialerInCallService.active?.cameraSelection(call) ?: CallCameraSelection() }
                val isVideo = live.video || camera.switching
                val manualRotation = if (camera.front) frontCorrection else backCorrection
                fun setCorrection(overrideDegrees: Int?) {
                    camera.fixedOrientation = null
                    val lens = if (camera.front) "front" else "back"
                    val rotation = overrideDegrees ?: 0
                    if (camera.front) frontCorrection = rotation else backCorrection = rotation
                    val editor = videoPrefs.edit().remove(lens)
                    if (overrideDegrees == null) editor.remove("${lens}_override")
                    else editor.putInt("${lens}_override", overrideDegrees)
                    editor.apply()
                }
                LaunchedEffect(speaker, isVideo) { updateProximity(speaker || isVideo) }
                val incoming = live.state == Call.STATE_RINGING
                val keepVideoScreenOn = isVideo && !incoming &&
                    live.state != Call.STATE_DISCONNECTING && live.state != Call.STATE_DISCONNECTED
                DisposableEffect(keepVideoScreenOn) {
                    if (keepVideoScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    onDispose {
                        if (keepVideoScreenOn) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
                val identity = callIdentity(live.number, live.handlePresentation)
                val contactPhoto = incomingContactPhoto(live.id, identity.number, incoming)
                val historyOptions = incomingHistoryOptions()
                val historyCutoff = remember(live.id) {
                    call.details.creationTimeMillis.takeIf { it > 0 } ?: System.currentTimeMillis()
                }
                val recentHistory = incomingCallerHistory(live.id, identity.number, incoming, historyCutoff, historyOptions) { callerNumber, beforeMs ->
                    withContext(Dispatchers.IO) {
                        kr.smartdialer.platform.history.RecentCallerReader(this@CallActivity).read(callerNumber, beforeMs, historyOptions)
                    }
                }
                val number = identity.number?.let {
                    android.telephony.PhoneNumberUtils.formatNumber(it, java.util.Locale.getDefault().country) ?: it
                }
                var contactName by remember(live.id, identity.number) { mutableStateOf<String?>(null) }
                LaunchedEffect(live.id, identity.number, locked, now / 5000) {
                    contactName = identity.number?.let { allowedNumber ->
                        withContext(Dispatchers.IO) { ContactNameResolver(this@CallActivity).name(allowedNumber) }
                    }
                }
                key(live.id) { CallScreen(
                    state = CallScreenState(
                        name = contactName ?: number ?: identity.fallbackLabel,
                        number = number?.takeIf { contactName != null && contactName != it },
                        status = callStatus(live.state, live.connectedAt, now),
                        incoming = incoming,
                        recording = recordingId != null,
                        recordingStatus = recordingStatus,
                        canRecord = live.state == Call.STATE_ACTIVE && !live.number.isNullOrBlank() && !call.details.hasProperty(Call.Details.PROPERTY_NETWORK_IDENTIFIED_EMERGENCY_CALL),
                        canHold = call.details.can(Call.Details.CAPABILITY_HOLD) && live.state in listOf(Call.STATE_ACTIVE, Call.STATE_HOLDING),
                        holding = live.state == Call.STATE_HOLDING,
                        canMerge = call.conferenceableCalls.isNotEmpty(),
                        canVideo = live.videoCall != null && (isVideo || call.details.can(Call.Details.CAPABILITY_SUPPORTS_VT_LOCAL_BIDIRECTIONAL)),
                        video = isVideo, cameraEnabled = camera.enabled, muted = audio?.isMuted == true, speaker = speaker, audioAvailable = audio != null,
                        canMessage = !locked && identity.number != null, error = error, cameraSwitching = camera.switching,
                        outgoingOrientationLocked = camera.fixedOrientation != null,
                        landscapePreviewCorrection = landscapePreviewCorrection.takeIf { pixelPreviewDevice },
                        recentCall = recentHistory?.call,
                        recentMessage = recentHistory?.message,
                        contactPhoto = contactPhoto,
                    ),
                    onAction = { action -> perform {
                        when(action) {
                            CallAction.CAMERA -> camera.enabled = !camera.enabled
                            CallAction.SWITCH_CAMERA -> if (camera.enabled && !camera.switching) {
                                val target = !camera.front
                                val candidate = findVideoCamera(this@CallActivity, target)
                                if (candidate != null) camera.front = target else error = "전환할 카메라를 사용할 수 없습니다"
                            } else Unit
                            CallAction.ROTATE_OUTGOING -> setCorrection(Math.floorMod(manualRotation + 90, 360))
                            CallAction.ROTATE_OUTGOING_COUNTERCLOCKWISE -> setCorrection(Math.floorMod(manualRotation - 90, 360))
                            CallAction.RESET_OUTGOING -> setCorrection(null)
                            CallAction.TOGGLE_OUTGOING_ORIENTATION_LOCK -> {
                                camera.fixedOrientation = if (camera.fixedOrientation == null) 270 else null
                            }
                            CallAction.TOGGLE_LANDSCAPE_PREVIEW_CORRECTION -> {
                                landscapePreviewCorrection = !landscapePreviewCorrection
                                videoPrefs.edit().putBoolean("landscape_preview_correction", landscapePreviewCorrection).apply()
                            }
                            CallAction.RECORD -> if(recordingId != null) graph.stopRecordingManually() else graph.startRecordingManually()
                            CallAction.HOLD -> if(live.state == Call.STATE_HOLDING) call.unhold() else call.hold()
                            CallAction.ADD_CALL, CallAction.MINIMIZE -> startActivity(android.content.Intent(this@CallActivity, MainActivity::class.java))
                            CallAction.MUTE -> checkNotNull(DialerInCallService.active).setMuted(audio?.isMuted != true)
                            CallAction.SPEAKER -> checkNotNull(DialerInCallService.active).setAudioRoute(if(speaker) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_SPEAKER)
                            CallAction.VIDEO -> checkNotNull(call.videoCall).sendSessionModifyRequest(VideoProfile(if(isVideo) VideoProfile.STATE_AUDIO_ONLY else VideoProfile.STATE_BIDIRECTIONAL))
                            CallAction.MERGE -> call.conference(call.conferenceableCalls.first())
                            CallAction.END -> {
                                call.disconnect()
                            }
                            CallAction.ANSWER -> call.answer(if(live.video) VideoProfile.STATE_BIDIRECTIONAL else VideoProfile.STATE_AUDIO_ONLY)
                            CallAction.REJECT -> call.reject(false, null)
                            CallAction.MESSAGE -> if (!locked && identity.number != null) {
                                startActivity(android.content.Intent(android.content.Intent.ACTION_SENDTO, android.net.Uri.fromParts("smsto", identity.number, null)))
                            }
                        }
                    } },
                    onDigit = { digit -> perform {
                        val target = checkNotNull(calls.firstOrNull { it.state == Call.STATE_ACTIVE }?.call)
                        target.playDtmfTone(digit); Handler(mainLooper).postDelayed({ target.stopDtmfTone() }, 180)
                    } },
                    secondaryCalls = {
                        calls.filter { it.id != live.id }.forEach { other ->
                            Surface(color = Color.White.copy(alpha = .1f), shape = RoundedCornerShape(16.dp), modifier = Modifier.padding(top = 16.dp).fillMaxWidth()) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(if(locked) "다른 통화" else other.name ?: other.number ?: "비공개 번호", color = Color.White)
                                        Text(callStatus(other.state, other.connectedAt, now), color = Color.White.copy(alpha = .7f), style = MaterialTheme.typography.bodySmall)
                                    }
                                    if(other.state == Call.STATE_HOLDING && other.call.details.can(Call.Details.CAPABILITY_HOLD)) IconButton(onClick = { perform { other.call.unhold() } }) { AppIcon("play", "다른 통화 보류 해제", Color.White) }
                                    IconButton(onClick = { perform { other.call.disconnect() } }) { AppIcon("hangup", "다른 통화 종료", Color(0xFFFFA4AA)) }
                                }
                            }
                        }
                    },
                    videoContent = {
                        val video = live.videoCall
                        if (video != null && live.state != Call.STATE_RINGING) {
                            key(video) {
                                VideoSurfaces(
                                    video, live.videoState, live.state == Call.STATE_ACTIVE, camera, manualRotation,
                                    rotateLandscapePreview = pixelPreviewDevice && landscapePreviewCorrection,
                                    onError = { error = it },
                                )
                            }
                        }
                    }
                ) }
            } else if (sawCall) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("통화 종료", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                    if (finalizing) { CircularProgressIndicator(); Text("녹음 저장 확인 중", color = Color.White) }
                }
            }
        } }
    }
    override fun onResume() {
        super.onResume()
        DialerInCallService.active?.onCallScreenVisibilityChanged(true)
    }
    override fun onPause() {
        DialerInCallService.active?.onCallScreenVisibilityChanged(false)
        super.onPause()
    }
    private fun updateProximity(speaker: Boolean) {
        try {
            if (speaker) { proximity?.takeIf { it.isHeld }?.release(); return }
            if (proximity == null) proximity = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "SmartDialer:call")
            if (proximity?.isHeld == false) proximity?.acquire(4 * 60 * 60 * 1000L)
        } catch (_: Exception) { }
    }
    override fun onDestroy() { proximity?.takeIf { it.isHeld }?.release(); super.onDestroy() }
}

internal fun callStatus(state: Int, connectedAt: Long, now: Long): String = when(state) {
    Call.STATE_RINGING -> "수신 중"
    Call.STATE_DIALING -> "전화 거는 중…"
    Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT -> "연결 중…"
    Call.STATE_HOLDING -> "보류 중"
    Call.STATE_ACTIVE -> {
        val seconds = if(connectedAt > 0) (now - connectedAt).coerceAtLeast(0) / 1000 else 0
        "통화 중 · " + if(seconds >= 3600) String.format(java.util.Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
        else String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
    }
    Call.STATE_DISCONNECTING -> "통화 종료 중…"
    Call.STATE_DISCONNECTED -> "통화 종료"
    else -> "통화 준비 중…"
}

private data class VideoCamera(val id: String, val sensorOrientation: Int?)

private fun findVideoCamera(context: Context, front: Boolean): VideoCamera? = runCatching {
    val manager = context.getSystemService(CameraManager::class.java)
    val facing = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
    manager.cameraIdList.firstNotNullOfOrNull { id ->
        val info = runCatching { manager.getCameraCharacteristics(id) }.getOrNull()
        if (info?.get(CameraCharacteristics.LENS_FACING) == facing) {
            VideoCamera(id, info.get(CameraCharacteristics.SENSOR_ORIENTATION))
        } else null
    }
}.getOrNull()

@Composable private fun VideoSurfaces(
    video: InCallService.VideoCall,
    videoState: Int,
    active: Boolean,
    selection: CallCameraSelection,
    correction: Int,
    rotateLandscapePreview: Boolean,
    onError: (String) -> Unit,
) {
    var request by remember { mutableStateOf<VideoProfile?>(null) }
    var peerSize by remember { mutableStateOf<android.util.Size?>(null) }
    var cameraSize by remember { mutableStateOf<android.util.Size?>(null) }
    var orientationRefresh by remember { mutableIntStateOf(0) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val isVideo = VideoProfile.isVideo(videoState) || selection.switching
    val useCamera = selection.enabled && ((videoState and VideoProfile.STATE_TX_ENABLED) != 0 || selection.switching)
    val latestError by rememberUpdatedState(onError)
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val displayTurns = context.display.rotation
    var sensorDegrees by remember { mutableStateOf<Int?>(null) }
    val autoOrientation = sensorDegrees ?: displayToDeviceDegrees(displayTurns)
    val fixedOrientation = selection.fixedOrientation
    DisposableEffect(context, video) {
        val listener = object : android.view.OrientationEventListener(context) {
            override fun onOrientationChanged(degrees: Int) {
                if(degrees != ORIENTATION_UNKNOWN) sensorDegrees = ((degrees + 45) / 90 * 90) % 360
            }
        }
        if(listener.canDetectOrientation()) listener.enable()
        onDispose { listener.disable() }
    }
    val front = selection.front
    val camera = remember(context, front, useCamera) {
        if (useCamera) findVideoCamera(context, front) else null
    }
    val cameraId = camera?.id
    val outgoing = remember(video, selection) {
        OutgoingVideoControls<VideoOutput>(
            setCamera = { id ->
                video.setCamera(id)
            },
            setOrientation = { degrees ->
                video.setDeviceOrientation(degrees)
            },
            requestCameraCapabilities = video::requestCameraCapabilities,
            onSwitching = { selection.switching = it },
            onSwitchFailed = { id ->
                selection.front = findVideoCamera(context, true)?.id == id
                latestError("카메라 전환에 실패했습니다. 이전 카메라 연결을 다시 요청했습니다")
            },
        ) { output, width, height ->
            output?.setBufferSize(width, height)
            if (width > 0 && height > 0) cameraSize = android.util.Size(width, height)
            video.setPreviewSurface(output?.surface)
            if (output != null) orientationRefresh++
        }
    }
    LaunchedEffect(outgoing, useCamera, cameraId, autoOrientation, correction, orientationRefresh, fixedOrientation, active) {
        if (useCamera && cameraId == null) {
            latestError("선택한 영상 카메라를 사용할 수 없습니다")
            return@LaunchedEffect
        }
        runCatching { outgoing.apply(cameraId, autoOrientation, correction, orientationRefresh, fixedOrientation, active) }
            .onFailure { latestError("영상 카메라 또는 송신 방향 설정을 전달하지 못했습니다") }
    }
    val switchToken = outgoing.switchTimeoutToken
    LaunchedEffect(outgoing, cameraId, switchToken) {
        if (cameraId == null) return@LaunchedEffect
        delay(800)
        runCatching {
            if (outgoing.allowPreviewWithoutCapabilities(cameraId)) orientationRefresh++
        }
            .onFailure { latestError("영상 카메라 미리보기를 연결하지 못했습니다") }
    }
    LaunchedEffect(outgoing, switchToken) {
        val token = switchToken ?: return@LaunchedEffect
        delay(2_600)
        runCatching { outgoing.onSwitchTimeout(token) }
            .onFailure { latestError("이전 카메라를 다시 연결하지 못했습니다") }
    }
    DisposableEffect(video) {
        val callback = object : InCallService.VideoCall.Callback() {
            override fun onSessionModifyRequestReceived(profile: VideoProfile) {
                request = profile
            }
            override fun onSessionModifyResponseReceived(status: Int, requestedProfile: VideoProfile?, responseProfile: VideoProfile?) {
                if (status != Connection.VideoProvider.SESSION_MODIFY_REQUEST_SUCCESS) latestError("영상 전환이 거절되었거나 실패했습니다 ($status)")
            }
            override fun onCallSessionEvent(event: Int) {
                when (event) {
                    Connection.VideoProvider.SESSION_EVENT_TX_START,
                    Connection.VideoProvider.SESSION_EVENT_CAMERA_READY -> {
                        outgoing.onCameraReady()
                        orientationRefresh++
                    }
                    Connection.VideoProvider.SESSION_EVENT_CAMERA_FAILURE -> {
                        outgoing.onCameraFailure()
                        if (!selection.switching) latestError("영상 카메라 시작에 실패했습니다")
                    }
                    Connection.VideoProvider.SESSION_EVENT_CAMERA_PERMISSION_ERROR -> {
                        runCatching { outgoing.onCameraPermissionError() }
                        latestError("Smart Dialer의 카메라 권한을 확인하세요")
                    }
                }
            }
            override fun onPeerDimensionsChanged(width: Int, height: Int) {
                if (width > 0 && height > 0) peerSize = android.util.Size(width, height)
            }
            override fun onVideoQualityChanged(videoQuality: Int) { }
            override fun onCallDataUsageChanged(dataUsage: Long) { }
            override fun onCameraCapabilitiesChanged(capabilities: VideoProfile.CameraCapabilities?) {
                if(capabilities != null && capabilities.width > 0 && capabilities.height > 0) {
                    runCatching { outgoing.onCameraCapabilities(capabilities.width, capabilities.height) }
                        .onFailure { latestError("영상 카메라 미리보기를 연결하지 못했습니다") }
                }
            }
        }
        video.registerCallback(callback)
        onDispose {
            video.unregisterCallback(callback)
            runCatching { outgoing.stop() }
        }
    }
    if (isVideo) {
        val peerAspect = peerSize?.let { it.width.toFloat() / it.height } ?: .75f
        val localAspect = cameraSize?.let { size ->
            val sensor = camera?.sensorOrientation ?: return@let null
            previewAspect(size.width, size.height, sensor, displayTurns)
        } ?: if (landscape) 4f / 3f else .75f
        val previewRotation = if (landscape && rotateLandscapePreview) displayToDeviceDegrees(displayTurns) else 0
        VideoPanes(landscape, peerAspect, localAspect, peer = {
            VideoTexture(Modifier.fillMaxSize()) { output ->
                video.setDisplaySurface(output?.surface)
            }
        }) {
            if (useCamera) VideoTexture(Modifier.fillMaxSize(), contentRotation = previewRotation, onFrame = { frame ->
                runCatching { outgoing.onPreviewFrame(frame) }
                    .onFailure { latestError("카메라 전환 후 송신 방향을 다시 전달하지 못했습니다") }
            }) { output ->
                runCatching { outgoing.setPreview(output) }
                    .onFailure { latestError("영상 카메라 미리보기를 연결하지 못했습니다") }
            }
            else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                AppIcon("videoOff", color = Color.White)
                Text("카메라 꺼짐", color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    request?.let { profile -> AlertDialog(onDismissRequest = { video.sendSessionModifyResponse(VideoProfile(videoState)); request = null }, text = { Text("영상통화 전환 요청") }, confirmButton = { TextButton(onClick = { video.sendSessionModifyResponse(profile); request = null }) { Text("수락") } }, dismissButton = { TextButton(onClick = { video.sendSessionModifyResponse(VideoProfile(videoState)); request = null }) { Text("거절") } }) }
}

/** TextureView participates in Compose clipping and overlays, unlike a separate SurfaceView window. */
private class VideoOutput(val texture: android.graphics.SurfaceTexture) {
    val surface = android.view.Surface(texture)
    fun setBufferSize(width: Int, height: Int) {
        if (width > 0 && height > 0) texture.setDefaultBufferSize(width, height)
    }
}

@Composable private fun VideoTexture(
    modifier: Modifier,
    contentRotation: Int = 0,
    onFrame: ((VideoOutput) -> Unit)? = null,
    onOutputChanged: (VideoOutput?) -> Unit,
) {
    val latestOutputChanged by rememberUpdatedState(onOutputChanged)
    val latestFrame by rememberUpdatedState(onFrame)
    val latestRotation by rememberUpdatedState(contentRotation)
    val output = remember { arrayOfNulls<VideoOutput>(1) }
    fun detach() {
        val previous = output[0] ?: return
        output[0] = null
        try {
            latestOutputChanged(null)
        } finally {
            previous.surface.release()
        }
    }
    DisposableEffect(Unit) { onDispose { detach() } }
    AndroidView(modifier = modifier, factory = { context -> TextureView(context).apply {
        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: android.graphics.SurfaceTexture, width: Int, height: Int) {
                applyVideoTransform(latestRotation, width, height)
                val target = VideoOutput(texture)
                output[0] = target
                latestOutputChanged(target)
            }
            override fun onSurfaceTextureSizeChanged(texture: android.graphics.SurfaceTexture, width: Int, height: Int) {
                applyVideoTransform(latestRotation, width, height)
            }
            override fun onSurfaceTextureDestroyed(texture: android.graphics.SurfaceTexture): Boolean { detach(); return true }
            override fun onSurfaceTextureUpdated(texture: android.graphics.SurfaceTexture) {
                output[0]?.let { latestFrame?.invoke(it) }
            }
        }
    } }, update = { view -> view.applyVideoTransform(contentRotation, view.width, view.height) })
}

private fun TextureView.applyVideoTransform(degrees: Int, width: Int, height: Int) {
    if (width <= 0 || height <= 0) return
    if (degrees == 0) {
        setTransform(null)
        return
    }
    val pivotX = width / 2f
    val pivotY = height / 2f
    // Rotate the displayed texture within its fitted bounds, leaving the source Surface intact.
    val transform = Matrix().apply {
        setRotate(degrees.toFloat(), pivotX, pivotY)
        if (degrees % 180 != 0) postScale(width.toFloat() / height, height.toFloat() / width, pivotX, pivotY)
    }
    setTransform(transform)
}
