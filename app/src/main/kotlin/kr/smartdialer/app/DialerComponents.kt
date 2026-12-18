package kr.smartdialer.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp

/** Dialpad punctuation is optically centered, independently of font ascent/descender space. */
@Composable fun DialpadSymbol(symbol: String, color: Color = LocalContentColor.current, scale: Float = 1f, symbolSize: Dp = (22 * scale).dp) {
    Canvas(Modifier.size(symbolSize).semantics { contentDescription = symbol }) {
        val stroke = (1.8f * scale).dp.toPx()
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color,
            androidx.compose.ui.geometry.Offset(size.width * x1, size.height * y1),
            androidx.compose.ui.geometry.Offset(size.width * x2, size.height * y2), stroke, StrokeCap.Round)
        if (symbol == "*") {
            line(.5f, .12f, .5f, .88f)
            line(.17f, .31f, .83f, .69f)
            line(.17f, .69f, .83f, .31f)
        } else {
            line(.4f, .12f, .28f, .88f); line(.72f, .12f, .6f, .88f)
            line(.16f, .36f, .88f, .36f); line(.12f, .64f, .84f, .64f)
        }
    }
}

private val paths = mapOf(
    "phone" to "M7 3H4A1 1 0 0 0 3 4C3 13.4 10.6 21 20 21A1 1 0 0 0 21 20V17L16 15L14 17A14 14 0 0 1 7 10L9 8Z",
    "star" to "M12 3L14.8 8.8L21.2 9.7L16.6 14.2L17.7 20.5L12 17.5L6.3 20.5L7.4 14.2L2.8 9.7L9.2 8.8Z",
    "contact" to "M16 8A4 4 0 1 1 8 8A4 4 0 1 1 16 8M4 21V19A8 8 0 0 1 20 19V21",
    "addContact" to "M14 7A4 4 0 1 1 6 7A4 4 0 1 1 14 7M2 21V19A8 8 0 0 1 14 12M19 12V20M15 16H23",
    "record" to "M8 6A4 4 0 0 1 16 6V11A4 4 0 0 1 8 11ZM5 10V12A7 7 0 0 0 19 12V10M12 19V22M8 22H16",
    "gear" to "M9 3L8.4 5.4L6.4 6.3L4 5.6L2 9L3.8 10.7V13.3L2 15L4 18.4L6.4 17.7L8.4 18.6L9 21H15L15.6 18.6L17.6 17.7L20 18.4L22 15L20.2 13.3V10.7L22 9L20 5.6L17.6 6.3L15.6 5.4L15 3ZM15 12A3 3 0 1 1 9 12A3 3 0 1 1 15 12",
    "videoOff" to "M3 3L21 21M3 8V16A3 3 0 0 0 6 19H12A3 3 0 0 0 15 16V10L21 6V18L17 15M6 5H12A3 3 0 0 1 15 8",
    "more" to "M5 12L5.1 12M12 12L12.1 12M19 12L19.1 12",
    "switchCamera" to "M4 7H7L9 4H15L17 7H20V20H4ZM8 14A4 4 0 0 1 15 11M15 8V12H11M16 14A4 4 0 0 1 9 17M9 20V16H13",
    "rotateCounterclockwise" to "M3 11A9 9 0 1 1 12 20C9.51 20 7.27 19 5.64 17.36M3 4V11H10",
    "video" to "M6 5H12A3 3 0 0 1 15 8V16A3 3 0 0 1 12 19H6A3 3 0 0 1 3 16V8A3 3 0 0 1 6 5ZM15 10L21 6V18L15 14",
    "search" to "M17 10.5A6.5 6.5 0 1 1 4 10.5A6.5 6.5 0 1 1 17 10.5M16 16L21 21",
    "keyboard" to "M3 5H21V19H3ZM7 9H7.2M12 9H12.2M17 9H17.2M7 12H7.2M12 12H12.2M17 12H17.2M8 15H16",
    "delete" to "M9 5H21V19H9L2 12ZM12 9L18 15M18 9L12 15",
    "back" to "M15 5L8 12L15 19",
    "code" to "M7 7L2 12L7 17M17 7L22 12L17 17M11 21L13 3",
    "signal" to "M4 19V16M9 19V12M14 19V8M19 19V4",
    "shield" to "M12 2L20 6V12C20 17 12 22 12 22C12 22 4 17 4 12V6ZM8 12L11 15L16 9",
    "chevron" to "M9 5L16 12L9 19",
    "plus" to "M12 5V19M5 12H19",
    "info" to "M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12M12 11V17M12 7V7.2",
    "cloud" to "M7 18A5 5 0 1 1 6 8A7 7 0 0 1 19 9A4.5 4.5 0 0 1 18 18M12 13V22M9 19L12 22L15 19",
    "sparkle" to "M12 3L14.7 9.3L21 12L14.7 14.7L12 21L9.3 14.7L3 12L9.3 9.3Z",
    "moon" to "M21 13A9 9 0 0 1 11 3A9 9 0 1 0 21 13Z",
    "play" to "M8 5L19 12L8 19Z",
    "hangup" to "M3 15.5L6.5 16.5C7.2 16.7 8 16.2 8 15.5V12A14 14 0 0 1 16 12V15.5C16 16.2 16.8 16.7 17.5 16.5L21 15.5C21.6 15.3 22 14.8 22 14.2V12.5C22 11.8 21.7 11.1 21.1 10.7C16 7.1 8 7.1 2.9 10.7C2.3 11.1 2 11.8 2 12.5V14.2C2 14.8 2.4 15.3 3 15.5Z",
    "callRecord" to "M5 5H19V19H5ZM10 11A2 2 0 1 1 6 11A2 2 0 1 1 10 11M18 11A2 2 0 1 1 14 11A2 2 0 1 1 18 11M8 13V16H16V13",
    "stop" to "M7 7H17V17H7Z",
    "pause" to "M8 5V19M16 5V19",
    "mute" to "M9 6V5A3 3 0 0 1 15 5V12M9 10V11A3 3 0 0 0 14 13M5 10V12A7 7 0 0 0 17 17M19 10V12M12 19V22M8 22H16M3 3L21 21",
    "speaker" to "M3 9H7L12 4V20L7 15H3ZM16 8C18 10 18 14 16 16M19 5C23 9 23 15 19 19",
    "merge" to "M6 21V15C6 12 12 12 12 9V3M18 21V15C18 12 12 12 12 9M8 7L12 3L16 7",
    "message" to "M4 4H20V17H9L4 21ZM8 8H16M8 12H14"
)

@Composable fun AppIcon(name: String, description: String? = null, color: Color = LocalContentColor.current, modifier: Modifier = Modifier) {
    val path = remember(name) { PathParser().parsePathString(paths[name] ?: "").toPath() }
    Canvas(modifier.size(24.dp).then(if (description == null) Modifier else Modifier.semantics { contentDescription = description })) {
        scale(size.width / 24f, size.height / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            if (name == "grid" || name == "more") {
                val xs = if (name == "grid") listOf(6f, 12f, 18f) else listOf(12f)
                val ys = if (name == "grid") listOf(4f, 10f, 16f) else listOf(5f, 12f, 19f)
                xs.forEach { x -> ys.forEach { y -> drawCircle(color, 1.5f, androidx.compose.ui.geometry.Offset(x, y)) } }
                if (name == "grid") drawCircle(color, 1.5f, androidx.compose.ui.geometry.Offset(12f, 22f))
            } else drawPath(path, color, style = if(name == "hangup" || name == "stop") Fill else Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable fun ContactAvatar(name: String, modifier: Modifier = Modifier) {
    Box(modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
        Text(name.take(1).ifEmpty { "#" }, style = MaterialTheme.typography.labelLarge, fontSize = (14 * LocalAppTextSizes.current.contactScale).sp, lineHeight = (18 * LocalAppTextSizes.current.contactScale).sp, fontWeight=LocalAppTextSizes.current.contactWeight,fontFamily=LocalAppFonts.current.family(LocalAppTextSizes.current.contactWeight), color = MaterialTheme.colorScheme.primary)
    }
}

@Composable internal fun DialerSearch(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, readOnly: Boolean = false) {
    TextField(value, onValueChange, modifier = modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp),
        readOnly = readOnly,
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = LocalAppTextSizes.current.searchWeight, fontFamily = LocalAppFonts.current.family(LocalAppTextSizes.current.searchWeight), fontSize = (16 * LocalAppTextSizes.current.searchScale).sp, lineHeight = (24 * LocalAppTextSizes.current.searchScale).sp),
        placeholder = { Text("이름 또는 전화번호 검색", style = MaterialTheme.typography.bodyMedium, fontSize = (14 * LocalAppTextSizes.current.searchScale).sp, lineHeight = (20 * LocalAppTextSizes.current.searchScale).sp) }, singleLine = true,
        leadingIcon = { AppIcon("search", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(19.dp)) },
        shape = RoundedCornerShape(14.dp), colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
}

@Composable fun QuietEmpty(icon: String, title: String, description: String = "", modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        AppIcon(icon, color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.size(30.dp))
        Text(title, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (description.isNotBlank()) Text(description, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
    }
}

@Composable fun SettingsBanner(title: String, description: String) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(17.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable fun DialerSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Switch(checked, onCheckedChange, modifier, enabled = enabled, colors = SwitchDefaults.colors(
        checkedThumbColor = Color.White, checkedTrackColor = MaterialTheme.colorScheme.primary,
        uncheckedThumbColor = Color.White, uncheckedTrackColor = MaterialTheme.colorScheme.outlineVariant,
        uncheckedBorderColor = Color.Transparent, disabledUncheckedBorderColor = Color.Transparent,
        disabledUncheckedThumbColor = Color.White, disabledUncheckedTrackColor = MaterialTheme.colorScheme.outlineVariant))
}
