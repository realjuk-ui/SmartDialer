package kr.smartdialer.app.calling

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.smartdialer.platform.contacts.ContactPhotoReader

internal const val INCOMING_CONTACT_PHOTO = "incoming_contact_photo"

@Composable internal fun incomingContactPhoto(callId: String, number: String?, incoming: Boolean): ImageBitmap? {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("features", 0) }
    var enabled by remember(prefs) { mutableStateOf(prefs.getBoolean(INCOMING_CONTACT_PHOTO, true)) }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == INCOMING_CONTACT_PHOTO) enabled = prefs.getBoolean(INCOMING_CONTACT_PHOTO, true)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var photo by remember(callId, number, incoming, enabled) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(callId, number, incoming, enabled) {
        if (enabled && incoming && number != null) {
            photo = withContext(Dispatchers.IO) { ContactPhotoReader(context).read(number)?.asImageBitmap() }
        }
    }
    return photo
}
