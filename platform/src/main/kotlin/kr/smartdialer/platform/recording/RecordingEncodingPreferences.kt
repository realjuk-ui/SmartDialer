package kr.smartdialer.platform.recording

import android.content.Context
import androidx.core.content.edit
import kr.smartdialer.core.recording.RecordingEncoding

class RecordingEncodingPreferences(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("recording_audio", Context.MODE_PRIVATE)
    fun selected() = RecordingEncoding.saved(preferences.getString("quality", null))
    fun select(value: RecordingEncoding) { preferences.edit { putString("quality", value.id) } }
}
