package kr.smartdialer.app.calling

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kr.smartdialer.app.AppIcon
import kr.smartdialer.app.DialpadSymbol

data class CallScreenState(
    val name: String,
    val number: String? = null,
    val status: String,
    val incoming: Boolean = false,
    val recording: Boolean = false,
    val recordingStatus: String = "녹음 대기",
    val canRecord: Boolean = false,
    val canHold: Boolean = false,
    val holding: Boolean = false,
    val canMerge: Boolean = false,
    val canVideo: Boolean = false,
    val video: Boolean = false,
    val cameraEnabled: Boolean = true,
    val muted: Boolean = false,
    val speaker: Boolean = false,
    val audioAvailable: Boolean = false,
    val canMessage: Boolean = false,
    val error: String? = null,
    val cameraSwitching: Boolean = false,
    val outgoingOrientationLocked: Boolean = false,
    val landscapePreviewCorrection: Boolean? = null,
    val recentCall: String? = null,
    val recentMessage: String? = null,
    val contactPhoto: ImageBitmap? = null,
)

enum class CallAction { ROTATE_OUTGOING, ROTATE_OUTGOING_COUNTERCLOCKWISE, RESET_OUTGOING, TOGGLE_OUTGOING_ORIENTATION_LOCK, TOGGLE_LANDSCAPE_PREVIEW_CORRECTION, CAMERA, SWITCH_CAMERA, RECORD, HOLD, ADD_CALL, MUTE, VIDEO, MERGE, SPEAKER, END, ANSWER, REJECT, MESSAGE, MINIMIZE }

private val CallWhite = Color(CallPalette.White)
private val CallRed = Color(CallPalette.Decline)
private val CallGreen = Color(CallPalette.Answer)

/** Shared by the actual Telecom activity and instrumented UI captures. No preview data in the app. */
@Composable fun CallScreen(
    state: CallScreenState,
    onAction: (CallAction) -> Unit,
    onDigit: (Char) -> Unit,
    secondaryCalls: @Composable () -> Unit = {},
    videoContent: @Composable () -> Unit = {}
) {
    var keypad by rememberSaveable { mutableStateOf(false) }
    var digits by rememberSaveable { mutableStateOf("") }
    val latestVideoContent by rememberUpdatedState(videoContent)
    val callVideoContent = remember { movableContentOf { latestVideoContent() } }
    LaunchedEffect(state.incoming) { if(state.incoming) { keypad = false; digits = "" } }
    if (state.video && !state.incoming) {
        VideoCallScreen(state, onAction, secondaryCalls, callVideoContent)
        return
    }
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.linearGradient(listOf(Color(CallPalette.DeepNavy), Color(CallPalette.Navy), Color(CallPalette.BottomNavy)), Offset.Zero, Offset(size.width, size.height)))
            drawRect(Brush.radialGradient(listOf(Color(CallPalette.Blue).copy(alpha = .7f), Color.Transparent), center = Offset(size.width * .05f, size.height * .62f), radius = size.height * .65f))
            drawRect(Brush.radialGradient(listOf(Color(CallPalette.LightBlue).copy(alpha = .38f), Color.Transparent), center = Offset(size.width * 1.2f, size.height * .08f), radius = size.width * 1.3f))
        }
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val compact = maxHeight < 620.dp || LocalDensity.current.fontScale > 1.4f
        Column(Modifier.fillMaxSize().then(if(compact) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(horizontal = 24.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onAction(CallAction.MINIMIZE) }) { AppIcon("back", "앱으로 돌아가기", CallWhite, Modifier.size(24.dp)) }
                Text("Smart Dialer", color = CallWhite.copy(alpha = .6f), style = MaterialTheme.typography.labelMedium)
            }
            Column((if(compact) Modifier.fillMaxWidth().heightIn(min = 220.dp) else Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())).padding(top = 28.dp, bottom = 16.dp)) {
                if (state.incoming) state.contactPhoto?.let { photo ->
                    Box(Modifier.padding(bottom = 18.dp)) {
                        Image(photo, "연락처 사진", Modifier.size(176.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                    }
                }
                Text(state.name, color = CallWhite, fontSize = 38.sp, lineHeight = 46.sp, fontWeight = FontWeight.Normal, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if(!state.number.isNullOrBlank() && state.number != state.name) Text(state.number, Modifier.padding(top = 10.dp), color = CallWhite.copy(alpha = .85f), fontSize = 20.sp)
                Text(if(state.incoming) (if(state.video) "영상전화 수신 중" else "음성전화 수신 중") else state.status, Modifier.padding(top = 26.dp).semantics { contentDescription = "통화 상태" }, color = CallWhite.copy(alpha = .9f), fontSize = 17.sp)
                if (state.incoming && (state.recentCall != null || state.recentMessage != null)) {
                    Surface(color = CallWhite.copy(alpha = .10f), shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 20.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            state.recentCall?.let { Text(it, color = CallWhite.copy(alpha = .9f), fontSize = 14.sp) }
                            state.recentMessage?.let { Text(it, color = CallWhite.copy(alpha = .9f), fontSize = 14.sp, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
                if(state.recording) {
                    Surface(color = CallRed.copy(alpha = .18f), shape = RoundedCornerShape(24.dp), modifier = Modifier.padding(top = 16.dp).semantics { stateDescription = state.recordingStatus }) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Box(Modifier.size(6.dp).background(CallRed, CircleShape))
                            Text("녹음 중", color = CallWhite, fontSize = 12.sp)
                        }
                    }
                } else if(!state.incoming && state.recordingStatus != "녹음 대기") {
                    Text(state.recordingStatus, Modifier.padding(top = 14.dp), color = CallWhite.copy(alpha = .75f), style = MaterialTheme.typography.bodySmall)
                }
                state.error?.let { Text(it, Modifier.padding(top = 14.dp), color = Color(0xFFFFB8BB), style = MaterialTheme.typography.bodySmall) }
                secondaryCalls()
                callVideoContent()
            }
            if(state.incoming) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 24.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    RoundCallControl("hangup", "거절", background = CallRed, diameter = 76, onClick = { onAction(CallAction.REJECT) })
                    SwipeUpAnswer(state.video) { onAction(CallAction.ANSWER) }
                }
                Box(Modifier.fillMaxWidth().heightIn(min = 80.dp).padding(bottom = 24.dp), contentAlignment = Alignment.Center) {
                    if(state.canMessage) Surface(onClick = { onAction(CallAction.MESSAGE) }, color = CallWhite.copy(alpha = .14f), shape = RoundedCornerShape(30.dp)) {
                        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon("message", color = CallWhite, modifier = Modifier.size(18.dp))
                            Text("메시지로 답장", color = CallWhite, fontSize = 13.sp)
                        }
                    }
                }
            } else {
                if(keypad) {
                    Text(digits.ifEmpty { "번호 입력" }, Modifier.fillMaxWidth().padding(bottom = 8.dp), color = CallWhite, fontSize = 24.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    "123456789*0#".chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                            row.forEach { digit -> TextButton(onClick = { digits = (digits + digit).takeLast(32); onDigit(digit) }, modifier = Modifier.size(64.dp)) {
                                if (digit == '*' || digit == '#') DialpadSymbol(digit.toString(), CallWhite)
                                else Text(digit.toString(), color = CallWhite, fontSize = 29.sp, fontWeight = FontWeight.Light)
                            } }
                        }
                    }
                } else {
                    CallControlRow {
                        RoundCallControl(if(state.recording) "stop" else "callRecord", if(state.recording) "녹음 중지" else "녹음", selected = state.recording, enabled = state.canRecord || state.recording, background = if(state.recording) CallRed else null) { onAction(CallAction.RECORD) }
                        RoundCallControl(if(state.holding) "play" else "pause", if(state.holding) "보류 해제" else "보류", selected = state.holding, enabled = state.canHold) { onAction(CallAction.HOLD) }
                        RoundCallControl("plus", "통화 추가") { onAction(CallAction.ADD_CALL) }
                    }
                    Spacer(Modifier.height(22.dp))
                    CallControlRow {
                        RoundCallControl("mute", "음소거", selected = state.muted, enabled = state.audioAvailable) { onAction(CallAction.MUTE) }
                        RoundCallControl("video", if(state.video) "음성 전환" else "영상 전환", selected = state.video, enabled = state.canVideo) { onAction(CallAction.VIDEO) }
                        RoundCallControl("merge", "통화 합치기", enabled = state.canMerge) { onAction(CallAction.MERGE) }
                    }
                }
                Spacer(Modifier.height(28.dp))
                CallControlRow {
                    RoundCallControl("speaker", "스피커", selected = state.speaker, enabled = state.audioAvailable) { onAction(CallAction.SPEAKER) }
                    RoundCallControl("hangup", "통화 종료", background = CallRed) { onAction(CallAction.END) }
                    RoundCallControl("grid", if(keypad) "키패드 닫기" else "키패드", selected = keypad) { keypad = !keypad }
                }
                Spacer(Modifier.height(36.dp))
            }
        }
        }
    }
}

@Composable private fun CallControlRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround, content = content)
}

@Composable private fun SwipeUpAnswer(video: Boolean, onAnswer: () -> Unit) {
    val label = if (video) "영상 응답" else "응답"
    val latestAnswer by rememberUpdatedState(onAnswer)
    val swipeDistance = with(LocalDensity.current) { 56.dp.toPx() }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    Column(
        Modifier.width(112.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                role = Role.Button
                onClick(label = label) {
                    latestAnswer()
                    true
                }
            }
            .pointerInput(swipeDistance) {
                detectVerticalDragGestures(
                    onDragStart = { dragOffset = 0f },
                    onDragCancel = { dragOffset = 0f },
                    onDragEnd = {
                        val shouldAnswer = dragOffset <= -swipeDistance
                        dragOffset = 0f
                        if (shouldAnswer) latestAnswer()
                    },
                    onVerticalDrag = { _, delta -> dragOffset += delta },
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = CircleShape,
            color = CallGreen,
            modifier = Modifier.size(76.dp).graphicsLayer {
                translationY = dragOffset.coerceIn(-swipeDistance, 0f)
            },
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                AppIcon("chevron", color = CallWhite, modifier = Modifier.size(17.dp).rotate(-90f))
                AppIcon(if (video) "video" else "phone", color = CallWhite, modifier = Modifier.size(27.dp))
            }
        }
        Text("위로 밀어 받기", Modifier.padding(top = 9.dp), color = CallWhite, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

@Composable private fun RoundCallControl(
    icon: String,
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    background: Color? = null,
    diameter: Int = 66,
    onClick: () -> Unit
) {
    val colored = background != null
    val fill = background ?: if(selected) CallWhite else CallWhite.copy(alpha = if(enabled) .16f else .06f)
    val ink = if(!enabled) CallWhite.copy(alpha = .3f) else if(selected && !colored) Color(0xFF203454) else CallWhite
    Column(Modifier.width(98.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(onClick = onClick, enabled = enabled, shape = CircleShape, color = fill, modifier = Modifier.size(diameter.dp).semantics { contentDescription = label; this.selected = selected }) {
            Box(contentAlignment = Alignment.Center) { AppIcon(icon, color = ink, modifier = Modifier.size(28.dp)) }
        }
        Text(label, Modifier.padding(top = 9.dp), color = CallWhite.copy(alpha = if(enabled) .88f else .35f), fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 2)
    }
}
