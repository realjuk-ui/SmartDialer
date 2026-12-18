package kr.smartdialer.app.calling

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal class CallCameraSelection {
    var front by mutableStateOf(true)
    var enabled by mutableStateOf(true)
    var switching by mutableStateOf(false)
    var fixedOrientation by mutableStateOf<Int?>(null)
}

internal fun displayToDeviceDegrees(displayQuarterTurns: Int): Int =
    Math.floorMod(-90 * displayQuarterTurns, 360)

internal fun previewAspect(width: Int, height: Int, sensorDegrees: Int, displayTurns: Int): Float =
    if ((sensorDegrees - displayTurns * 90) % 180 == 0) width.toFloat() / height
    else height.toFloat() / width

/** Tracks requests made to a single VideoCall provider, not the provider's actual state. */
internal class OutgoingVideoControls<Preview : Any>(
    private val setCamera: (String?) -> Unit,
    private val setOrientation: (Int) -> Unit,
    private val requestCameraCapabilities: () -> Unit,
    private val onSwitching: (Boolean) -> Unit = {},
    private val onSwitchFailed: (previousId: String) -> Unit = {},
    private val bindPreview: (Preview?, Int, Int) -> Unit,
) {
    private data class CameraSwitch(val previous: String, val target: String, val attempt: Int)
    private data class OrientationRequest(val degrees: Int, val fixed: Int?, val refresh: Int)

    private var cameraId: String? = null
    private var desiredOrientation = OrientationRequest(0, null, 0)
    private var sentOrientation: OrientationRequest? = null
    private var callActive = false
    private var connectionResendPending = false
    private var preview: Preview? = null
    private var boundPreview: Preview? = null
    private var cameraSize: Pair<Int, Int>? = null
    private var previewNeedsBinding = false
    private var allowUnmeasuredPreview = false
    private var cameraSwitch: CameraSwitch? = null
    private var switchSequence = 0L
    private var previewFrames = 0
    private var providerReportedReady = false
    private var providerReportedFailure = false
    var switchTimeoutToken by mutableStateOf<Long?>(null)
        private set

    fun apply(
        cameraId: String?,
        deviceOrientation: Int,
        correction: Int,
        refresh: Int,
        fixedOrientation: Int? = null,
        active: Boolean = false,
    ) {
        desiredOrientation = OrientationRequest(
            fixedOrientation ?: Math.floorMod(deviceOrientation + correction, 360),
            fixedOrientation,
            refresh,
        )
        if (!active) connectionResendPending = false
        else if (!callActive) connectionResendPending = true
        callActive = active
        val previous = this.cameraId
        if (cameraId != previous) {
            if (cameraId != null && previous != null) {
                if (cameraSwitch?.target == cameraId) return
                startSwitch(CameraSwitch(previous, cameraId, attempt = 1))
                return
            }
            finishSwitch()
            requestCamera(cameraId)
        }
        if (cameraId == null) {
            updatePreviewBinding()
            return
        }
        if (connectionResendPending) {
            sendOrientation()
            connectionResendPending = false
        }
        // Apply orientation once the selected camera has its preview surface.
        // In particular, changing the correction must never restart capture.
        if (previewNeedsBinding && !allowUnmeasuredPreview) return
        if (sentOrientation != desiredOrientation) sendOrientation()
    }

    private fun sendOrientation() {
        val request = desiredOrientation
        setOrientation(request.degrees)
        sentOrientation = request
    }

    private fun requestCamera(id: String?) {
        setCamera(id)
        cameraId = id
        sentOrientation = null
        cameraSize = null
        allowUnmeasuredPreview = false
        previewNeedsBinding = true
        previewFrames = 0
        if (id != null) requestCameraCapabilities()
    }

    private fun startSwitch(attempt: CameraSwitch) {
        cameraSwitch = attempt
        switchTimeoutToken = ++switchSequence
        providerReportedReady = false
        providerReportedFailure = false
        previewFrames = 0
        onSwitching(true)
        try {
            requestCamera(attempt.target)
        } catch (_: Exception) {
            providerReportedFailure = true
            // Even when the first request throws, use the same single retry budget.
        }
    }

    fun onSwitchTimeout(token: Long) {
        if (switchTimeoutToken != token) return
        val attempt = cameraSwitch ?: return
        if (attempt.attempt == 1) startSwitch(attempt.copy(attempt = 2))
        else rollback(attempt)
    }

    fun onCameraPermissionError() {
        cameraSwitch?.let(::rollback)
    }

    fun onCameraReady() {
        if (cameraSwitch != null) providerReportedReady = true
    }

    fun onCameraFailure() {
        if (cameraSwitch != null) providerReportedFailure = true
    }

    private fun rollback(attempt: CameraSwitch) {
        finishSwitch()
        try {
            requestCamera(attempt.previous)
        } finally {
            onSwitchFailed(attempt.previous)
        }
    }

    private fun finishSwitch() {
        if (cameraSwitch == null) return
        cameraSwitch = null
        switchTimeoutToken = null
        onSwitching(false)
    }

    fun onPreviewFrame(target: Preview) {
        val attempt = cameraSwitch ?: return
        if (cameraId != attempt.target || previewNeedsBinding || target !== boundPreview ||
            !providerReportedReady || providerReportedFailure) return
        if (++previewFrames < 2) return
        finishSwitch()
        sendOrientation()
    }

    fun onCameraCapabilities(width: Int, height: Int) {
        if (cameraId == null || width <= 0 || height <= 0) return
        val size = width to height
        if (cameraSwitch != null) {
            onCameraReady()
        }
        if (size != cameraSize) {
            cameraSize = size
            previewNeedsBinding = true
        }
        updatePreviewBinding()
    }

    fun setPreview(preview: Preview?) {
        this.preview = preview
        updatePreviewBinding()
    }

    fun allowPreviewWithoutCapabilities(cameraId: String): Boolean {
        if (cameraId != this.cameraId || cameraSize != null || allowUnmeasuredPreview) return false
        allowUnmeasuredPreview = true
        updatePreviewBinding()
        return true
    }

    private fun updatePreviewBinding() {
        val target = preview
        if (target == null || cameraId == null) {
            if (boundPreview != null) {
                bindPreview(null, 0, 0)
                boundPreview = null
            }
            return
        }
        val size = cameraSize
        if (size == null && !allowUnmeasuredPreview) return
        if (target === boundPreview && !previewNeedsBinding) return
        bindPreview(target, size?.first ?: 0, size?.second ?: 0)
        boundPreview = target
        previewNeedsBinding = false
        previewFrames = 0
    }

    fun stop() = apply(null, 0, 0, 0)
}
