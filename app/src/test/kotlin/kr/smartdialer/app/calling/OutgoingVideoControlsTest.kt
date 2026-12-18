package kr.smartdialer.app.calling

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class OutgoingVideoControlsTest {
    private val commands = mutableListOf<String>()
    private val controls = OutgoingVideoControls<String>(
        setCamera = { commands += "camera:$it" },
        setOrientation = { commands += "orientation:$it" },
        requestCameraCapabilities = { commands += "capabilities" },
        bindPreview = { preview, width, height -> commands += "preview:$preview:$width:$height" },
    )

    @Test fun `rotation and transmission restart do not reselect the camera`() {
        controls.apply("rear", 0, 0, 0)
        controls.allowPreviewWithoutCapabilities("rear")
        commands.clear()

        controls.apply("rear", 0, 90, 0)
        controls.apply("rear", 0, 90, 0)
        controls.apply("rear", 0, 90, 1)
        controls.apply("rear", 0, 0, 1)

        assertEquals(listOf("orientation:90", "orientation:90", "orientation:0"), commands)
    }

    @Test fun `preview is attached before counterclockwise correction and subsequent correction keeps the lens`() {
        controls.setPreview("surface")
        controls.apply("front", 0, 270, 0)
        controls.apply("front", 0, 270, 1) // Call became active while awaiting the camera.
        assertEquals(listOf("camera:front", "capabilities"), commands)
        controls.onCameraCapabilities(640, 480)
        controls.apply("front", 0, 270, 2)
        controls.apply("front", 0, 90, 2)
        assertEquals(listOf("camera:front", "capabilities", "preview:surface:640:480",
            "orientation:270", "orientation:90"), commands)
    }

    @Test fun `call connection forces the corrected angle immediately before preview is ready`() {
        controls.setPreview("surface")
        controls.apply("front", 0, 0, 0, fixedOrientation = 270)
        controls.apply("front", 0, 0, 0, fixedOrientation = 270, active = true)
        controls.apply("front", 90, 0, 0, fixedOrientation = 270, active = true)
        assertEquals(listOf("camera:front", "capabilities", "orientation:270"), commands)

        controls.onCameraCapabilities(640, 480)
        controls.apply("front", 0, 0, 1, fixedOrientation = 270, active = true)
        assertEquals(listOf("camera:front", "capabilities", "orientation:270",
            "preview:surface:640:480", "orientation:270"), commands)
    }

    @Test fun `display fallback follows sensor convention`() {
        assertEquals(listOf(0, 270, 180, 90), (0..3).map(::displayToDeviceDegrees))
    }

    @Test fun `fixed 270 sends exactly 270 across sensor changes and resends on refresh`() {
        controls.setPreview("surface")
        controls.apply("front", 0, -90, 0)
        controls.onCameraCapabilities(640, 480)
        controls.apply("front", 0, -90, 1)
        commands.clear()

        controls.apply("front", 0, -90, 1, fixedOrientation = 270)
        controls.apply("front", 90, 180, 1, fixedOrientation = 270)
        controls.apply("front", 180, 180, 2, fixedOrientation = 270)
        controls.apply("front", 180, 180, 2)

        assertEquals(listOf("orientation:270", "orientation:270", "orientation:0"), commands)
    }

    @Test fun `preview swaps axes only for a quarter turn between sensor and display`() {
        for (sensor in listOf(90, 270)) {
            assertEquals(.75f, previewAspect(640, 480, sensor, 0))
            assertEquals(4f / 3f, previewAspect(640, 480, sensor, 1))
        }
        assertEquals(.75f, previewAspect(480, 640, 0, 0))
    }

    @Test fun `switch reconnects the preview after new camera capabilities even at the same size`() {
        controls.apply("front", 90, 0, 0)
        controls.setPreview("surface")
        controls.onCameraCapabilities(640, 480)
        commands.clear()

        controls.apply("rear", 90, 270, 0)
        assertEquals(listOf("camera:rear", "capabilities"), commands)
        controls.onCameraCapabilities(640, 480)
        controls.apply("rear", 90, 270, 1)
        controls.onCameraCapabilities(640, 480)
        controls.onPreviewFrame("surface")
        assertNotNull(controls.switchTimeoutToken)
        controls.onPreviewFrame("surface")
        assertNull(controls.switchTimeoutToken)

        assertEquals(listOf("camera:rear", "capabilities", "preview:surface:640:480", "orientation:0", "orientation:0"), commands)
    }

    @Test fun `stalled switch retries once and restores the previous lens without dropping the surface`() {
        val switching = OutgoingVideoControls<String>(
            setCamera = { commands += "camera:$it" },
            setOrientation = { commands += "orientation:$it" },
            requestCameraCapabilities = { commands += "capabilities" },
            onSwitchFailed = { commands += "reverted:$it" },
            bindPreview = { target, width, height -> commands += "preview:$target:$width:$height" },
        )
        switching.setPreview("surface")
        switching.apply("front", 0, 0, 0)
        switching.onCameraCapabilities(640, 480)
        commands.clear()

        switching.apply("rear", 0, 0, 0)
        val first = assertNotNull(switching.switchTimeoutToken)
        switching.onCameraFailure()
        switching.onCameraCapabilities(640, 480)
        repeat(2) { switching.onPreviewFrame("surface") }
        assertEquals(first, switching.switchTimeoutToken)
        switching.onSwitchTimeout(first)
        val retry = assertNotNull(switching.switchTimeoutToken)
        switching.onSwitchTimeout(first)
        switching.onSwitchTimeout(retry)
        switching.onCameraCapabilities(640, 480)

        assertNull(switching.switchTimeoutToken)
        assertEquals(listOf("camera:rear", "capabilities", "preview:surface:640:480", "camera:rear",
            "capabilities", "camera:front", "capabilities", "reverted:front", "preview:surface:640:480"), commands)
    }

    @Test fun `manual correction sends only orientation while capture is ready`() {
        controls.apply("rear", 0, 0, 0)
        controls.setPreview("surface")
        controls.onCameraCapabilities(640, 480)
        commands.clear()

        controls.apply("rear", 0, 90, 0)
        controls.apply("rear", 0, 90, 1)
        controls.apply("rear", 90, 90, 1)

        assertEquals(listOf("orientation:90", "orientation:90", "orientation:180"), commands)
    }

    @Test fun `missing capabilities allow fallback binding only for the current lens`() {
        controls.setPreview("surface")
        controls.apply("rear", 0, 0, 0)
        commands.clear()

        controls.allowPreviewWithoutCapabilities("front")
        assertEquals(emptyList(), commands)
        controls.allowPreviewWithoutCapabilities("rear")
        controls.onCameraCapabilities(1280, 720)
        controls.setPreview(null)

        assertEquals(listOf("preview:surface:0:0", "preview:surface:1280:720", "preview:null:0:0"), commands)
    }

    @Test fun `turning camera off ignores rotation and reopening restores the selected lens`() {
        controls.apply("rear", 0, 0, 0)
        controls.setPreview("surface")
        controls.onCameraCapabilities(640, 480)
        commands.clear()

        controls.apply(null, 90, 90, 1)
        controls.apply(null, 180, 90, 2)
        controls.apply("rear", 180, 90, 2)
        controls.onCameraCapabilities(640, 480)
        controls.apply("rear", 180, 90, 3)

        assertEquals(listOf("camera:null", "preview:null:0:0", "camera:rear", "capabilities",
            "preview:surface:640:480", "orientation:270"), commands)
    }
}
