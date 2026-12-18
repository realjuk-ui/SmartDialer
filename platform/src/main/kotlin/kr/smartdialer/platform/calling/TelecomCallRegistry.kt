package kr.smartdialer.platform.calling

import android.telecom.Call
import android.telecom.InCallService
import android.telecom.VideoProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

data class LiveCall(
    val id: String, val call: Call, val state: Int, val number: String?, val name: String?,
    val video: Boolean, val connectedAt: Long, val videoCall: InCallService.VideoCall?, val videoState: Int,
    val handlePresentation: Int,
)
object TelecomCallRegistry {
    private val entries = linkedMapOf<String, Call>()
    private val numbers = CallNumberCache()
    private val state = MutableStateFlow<List<LiveCall>>(emptyList())
    val calls = state.asStateFlow()
    fun add(call: Call): String {
        val id = UUID.randomUUID().toString(); entries[id] = call; refresh(); return id
    }
    fun remove(call: Call) {
        entries.filterValues { it === call }.keys.toList().forEach { id ->
            entries.remove(id)
            numbers.remove(id)
        }
        refresh()
    }
    fun refresh() {
        state.value = entries.map { (id, call) ->
            val details = call.details
            LiveCall(id, call, details.state, numbers.update(id, details.handle?.schemeSpecificPart, details.handlePresentation),
                details.callerDisplayName?.toString()?.trim()?.takeIf { it.isNotEmpty() },
                VideoProfile.isVideo(details.videoState), details.connectTimeMillis, call.videoCall, details.videoState,
                details.handlePresentation)
        }
    }
    fun find(id: String) = entries[id]
}
