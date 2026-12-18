package kr.smartdialer.core.recording

enum class RecordingEncoding(val id: String, val label: String, val sampleRate: Int, val bitRate: Int, val sizePerMinute: String) {
    COMPACT("compact", "용량 절약", 16000, 64000, "약 0.48 MB/분"),
    STANDARD("standard", "표준", 44100, 128000, "약 0.96 MB/분"),
    HIGH("high", "고음질", 48000, 192000, "약 1.44 MB/분");

    companion object {
        fun saved(value: String?) = entries.firstOrNull { it.id == value } ?: STANDARD
    }
}
