package kr.smartdialer.app

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.HapticFeedbackConstants
import android.view.View

/** Local keypad feedback; never sends an in-call DTMF command or places a call. */
class DialpadFeedback(context: Context) {
    private val prefs = context.getSharedPreferences("features", Context.MODE_PRIVATE)
    private val audio = context.getSystemService(AudioManager::class.java)
    private var tones: ToneGenerator? = null

    fun press(view: View, digit: Char) {
        val tone = when (digit) {
            in '0'..'9' -> ToneGenerator.TONE_DTMF_0 + (digit - '0')
            '*' -> ToneGenerator.TONE_DTMF_S
            '#' -> ToneGenerator.TONE_DTMF_P
            else -> return
        }
        if (prefs.getBoolean("dialpad_haptic", true)) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        if (prefs.getBoolean("dialpad_tone", true) && audio?.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            runCatching {
                val generator = tones ?: ToneGenerator(AudioManager.STREAM_DTMF, 65).also { tones = it }
                generator.startTone(tone, 100)
            }.onFailure { release() }
        }
    }

    fun release() {
        runCatching { tones?.release() }
        tones = null
    }
}
