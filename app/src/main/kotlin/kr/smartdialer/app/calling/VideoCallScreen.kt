package kr.smartdialer.app.calling

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import kr.smartdialer.app.AppIcon

@Composable internal fun VideoCallScreen(
    state: CallScreenState,
    onAction: (CallAction) -> Unit,
    secondaryCalls: @Composable () -> Unit,
    videoContent: @Composable () -> Unit,
) {
    var controls by rememberSaveable { mutableStateOf(true) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF141A23)).safeDrawingPadding()) {
        val railWidth = if (landscape && controls) {
            (maxWidth * .10f).coerceAtLeast(56.dp).coerceAtMost(maxWidth / 3)
        } else 0.dp
        val footerHeight = if (!landscape && controls) 60.dp else 0.dp
        Box(
            Modifier.fillMaxSize().padding(top = if (controls) 52.dp else 0.dp, end = railWidth, bottom = footerHeight)
                .pointerInput(Unit) { detectTapGestures { controls = !controls } },
        ) {
            videoContent()
        }

        if (controls) {
            Column(Modifier.fillMaxWidth().padding(end = railWidth)) {
                Row(
                    Modifier.fillMaxWidth().height(52.dp).background(Color(0xFF0B0F16).copy(alpha = .72f))
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { onAction(CallAction.MINIMIZE) }) {
                        AppIcon("back", "앱으로 돌아가기", Color(CallPalette.White))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(state.name, color = Color(CallPalette.White), style = MaterialTheme.typography.titleMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(state.status, color = Color(0xFFBDC1C6), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (state.recording) Text("녹음 중", Modifier.padding(horizontal = 20.dp),
                    color = Color(0xFFF28B82), style = MaterialTheme.typography.labelSmall)
                state.error?.let { Text(it, Modifier.padding(horizontal = 20.dp),
                    color = Color(0xFFF28B82), style = MaterialTheme.typography.bodySmall) }
                secondaryCalls()
            }
            if (landscape) {
                Column(
                    Modifier.align(Alignment.CenterEnd).width(railWidth).fillMaxHeight().padding(4.dp)
                        .clip(RoundedCornerShape(18.dp)).background(Color(0xFF202124))
                        .verticalScroll(rememberScrollState(), reverseScrolling = true),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly,
                ) {
                    VideoMoreMenu(state, onAction)
                    VideoActions(state, onAction)
                }
            } else {
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(footerHeight).padding(4.dp)
                        .clip(RoundedCornerShape(18.dp)).background(Color(0xFF202124))
                        .horizontalScroll(rememberScrollState(), reverseScrolling = true).padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    VideoMoreMenu(state, onAction)
                    VideoActions(state, onAction)
                }
            }
        }
    }
}

@Composable private fun VideoMoreMenu(state: CallScreenState, onAction: (CallAction) -> Unit) {
    var more by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { more = true }, modifier = Modifier.background(Color(0xFF262C36), CircleShape)) {
            AppIcon("more", "통화 더보기", Color(CallPalette.White))
        }
        DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
            state.landscapePreviewCorrection?.let { enabled ->
                DropdownMenuItem(
                    text = { Text(if (enabled) "가로 미리보기 보정 끄기" else "가로 미리보기 보정 켜기") },
                    onClick = {
                        more = false
                        onAction(CallAction.TOGGLE_LANDSCAPE_PREVIEW_CORRECTION)
                    },
                )
            }
            listOf(
                Triple(if (state.outgoingOrientationLocked) "송신 방향 270° 고정 해제" else "송신 방향 270° 고정",
                    CallAction.TOGGLE_OUTGOING_ORIENTATION_LOCK, state.cameraEnabled || state.outgoingOrientationLocked),
                Triple("송신 방향 보정 −90°", CallAction.ROTATE_OUTGOING_COUNTERCLOCKWISE, state.cameraEnabled),
                Triple("송신 방향 보정 +90°", CallAction.ROTATE_OUTGOING, state.cameraEnabled),
                Triple("송신 방향 보정 해제", CallAction.RESET_OUTGOING, true),
                Triple("음성 전환", CallAction.VIDEO, state.canVideo),
                Triple(if (state.recording) "녹음 중지" else "녹음", CallAction.RECORD, state.canRecord || state.recording),
                Triple(if (state.holding) "보류 해제" else "보류", CallAction.HOLD, state.canHold),
                Triple("통화 추가", CallAction.ADD_CALL, true),
                Triple("통화 합치기", CallAction.MERGE, state.canMerge),
            ).forEach { (label, action, enabled) ->
                DropdownMenuItem(text = { Text(label) }, enabled = enabled, onClick = {
                    more = false
                    onAction(action)
                })
            }
        }
    }
}

@Composable private fun VideoActions(
    state: CallScreenState,
    onAction: (CallAction) -> Unit,
) {
    VideoButton(
        if (state.cameraEnabled) "video" else "videoOff",
        if (state.cameraEnabled) "카메라 끄기" else "카메라 켜기",
        selected = !state.cameraEnabled,
    ) { onAction(CallAction.CAMERA) }
    VideoButton("switchCamera", if (state.cameraSwitching) "카메라 전환 중" else "카메라 전환",
        enabled = state.cameraEnabled && !state.cameraSwitching) { onAction(CallAction.SWITCH_CAMERA) }
    VideoButton("speaker", "스피커", selected = state.speaker, enabled = state.audioAvailable) {
        onAction(CallAction.SPEAKER)
    }
    VideoButton("mute", "음소거", selected = state.muted, enabled = state.audioAvailable) {
        onAction(CallAction.MUTE)
    }
    VideoButton("hangup", "통화 종료", end = true) { onAction(CallAction.END) }
}

@Composable private fun VideoButton(
    icon: String,
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    end: Boolean = false,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp).padding(2.dp)
            .background(if (end) Color(CallPalette.Decline) else if (selected) Color(0xFF8AB4F8) else Color(0xFF3C4043), CircleShape)
            .semantics { contentDescription = label; this.selected = selected },
    ) {
        val color = if (!enabled) Color.Gray else if (selected) Color(0xFF202124) else Color(CallPalette.White)
        AppIcon(icon, color = color, modifier = Modifier.size(22.dp))
    }
}

@Composable private fun BoxWithConstraintsScope.VideoTile(
    landscape: Boolean,
    own: Boolean,
    tileModifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val paneWidth = if (landscape) maxWidth / 2 else maxWidth
    val paneHeight = if (landscape) maxHeight else maxHeight / 2
    val alignment = if (landscape) {
        if (own) Alignment.CenterEnd else Alignment.CenterStart
    } else {
        if (own) Alignment.BottomCenter else Alignment.TopCenter
    }
    val side = (minOf(paneWidth, paneHeight) - 12.dp).coerceAtLeast(0.dp)
    val innerPadding = if (landscape) {
        if (own) Modifier.padding(start = 6.dp) else Modifier.padding(end = 6.dp)
    } else Modifier
    val tileAlignment = if (landscape) {
        if (own) Alignment.CenterStart else Alignment.CenterEnd
    } else Alignment.Center
    Box(Modifier.align(alignment).size(paneWidth, paneHeight).then(innerPadding), contentAlignment = tileAlignment) {
        Box(Modifier.size(side).then(tileModifier), content = content)
    }
}

@Composable internal fun VideoPanes(
    landscape: Boolean,
    peerAspect: Float,
    localAspect: Float,
    peer: @Composable () -> Unit,
    local: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val displayPreferences = remember(context) { context.getSharedPreferences("video_display", 0) }
    fun storedRotation(key: String): Int {
        val value = displayPreferences.getInt(key, 0)
        return Math.floorMod(value, 360).takeIf { it % 90 == 0 } ?: 0
    }
    var peerRotation by remember(displayPreferences) { mutableIntStateOf(storedRotation("peer_ccw_degrees")) }
    var localRotation by remember(displayPreferences) { mutableIntStateOf(storedRotation("local_ccw_degrees")) }
    val frame = Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xFF242424))
    BoxWithConstraints(Modifier.fillMaxSize()) {
        VideoTile(landscape, own = false, tileModifier = frame.semantics { contentDescription = "상대 영상" }) {
            // Rotate only the square viewport. Texture/Surface binding and Telecom orientation stay unchanged.
            Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = -peerRotation.toFloat() }) {
                CroppedVideo(peerAspect, peer)
            }
            DisplayRotationButton("상대 영상", peerRotation) {
                peerRotation = (peerRotation + 90) % 360
                displayPreferences.edit().putInt("peer_ccw_degrees", peerRotation).apply()
            }
        }
        VideoTile(landscape, own = true, tileModifier = frame.semantics { contentDescription = "내 영상" }) {
            Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = -localRotation.toFloat() }) {
                CroppedVideo(localAspect, local)
            }
            DisplayRotationButton("내 영상", localRotation) {
                localRotation = (localRotation + 90) % 360
                displayPreferences.edit().putInt("local_ccw_degrees", localRotation).apply()
            }
        }
    }
}

@Composable private fun BoxScope.DisplayRotationButton(label: String, degrees: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).size(48.dp)
        .background(Color.Black.copy(alpha = .65f), CircleShape)
        .semantics {
            contentDescription = "$label 반시계 90도 회전"
            stateDescription = "표시 회전 반시계 ${degrees}도"
        }) {
        AppIcon("rotateCounterclockwise", color = Color.White, modifier = Modifier.size(24.dp))
    }
}

@Composable private fun CroppedVideo(aspect: Float, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val width = maxOf(maxWidth, maxHeight * aspect)
        Box(Modifier.requiredSize(width, width / aspect), contentAlignment = Alignment.Center) {
            content()
        }
    }
}
