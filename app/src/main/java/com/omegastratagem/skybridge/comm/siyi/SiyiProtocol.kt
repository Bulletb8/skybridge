package com.omegastratagem.skybridge.comm.siyi

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * SIYI A8 Mini gimbal camera control protocol.
 *
 * The SIYI A8 Mini is a 3-axis gimbal with dual-camera (EO + IR/thermal).
 * It communicates over UART at 115200 baud using SIYI's proprietary protocol.
 *
 * Protocol structure:
 *   [HEADER1 0x0A] [HEADER2 0xAA] [CTRL] [DATA_LEN(2)] [SEQ] [CMD_ID] [PAYLOAD...] [CRC16(2)]
 *
 * Key features:
 *   - Gimbal attitude control (pitch/yaw/roll)
 *   - Zoom control (1x-30x for A8 Mini)
 *   - Thermal palette selection (white hot, black hot, iron, etc.)
 *   - Photo capture and video recording
 *   - PIP (Picture-in-Picture) mode
 *   - Gimbal calibration
 *   - Heartbeat / link status
 */

// ── Protocol constants ──
private const val HEADER1: Byte = 0x0A
private const val HEADER2: Byte = 0xAA.toByte()

// ── Command IDs ──
const val CMD_HEARTBEAT = 0x01
const val CMD_GET_INFO = 0x02
const val CMD_GET_FIRMWARE = 0x03
const val CMD_GIMBAL_ATTITUDE = 0x10
const val CMD_GIMBAL_ROTATE = 0x11
const val CMD_GIMBAL_CENTER = 0x12
const val CMD_GIMBAL_CALIBRATE = 0x13
const val CMD_ZOOM_CONTROL = 0x20
const val CMD_ZOOM_SET = 0x21
const val CMD_PHOTO_CAPTURE = 0x30
const val CMD_VIDEO_RECORD = 0x31
const val CMD_VIDEO_MODE = 0x32
const val CMD_THERMAL_PALETTE = 0x40
const val CMD_THERMAL_PIP = 0x41
const val CMD_THERMAL_SMART = 0x42
const val CMD_CAMERA_SWITCH = 0x43
const val CMD_FOCUS_CONTROL = 0x50

// ── Direction / payload sizes ──
const val DIR_REQUEST = 0x00
const val DIR_RESPONSE = 0x80

// ── Thermal palettes ──
enum class ThermalPalette(val id: Int, val displayName: String) {
    WHITE_HOT(0, "White Hot"),
    BLACK_HOT(1, "Black Hot"),
    RED_HOT(2, "Red Hot"),
    BLUE_HOT(3, "Blue Hot"),
    IRON(4, "Iron"),
    FUSION(5, "Fusion"),
    RAINBOW(6, "Rainbow"),
    MEDICAL(7, "Medical"),
    JUNGLE(8, "Jungle"),
    GLORY(9, "Glory");

    companion object {
        fun fromId(id: Int) = values().find { it.id == id } ?: WHITE_HOT
    }
}

// ── PIP modes ──
enum class PipMode(val id: Int, val displayName: String) {
    OFF(0, "Off"),
    PIP_TOP_RIGHT(1, "PIP Top-Right"),
    PIP_BOTTOM_RIGHT(2, "PIP Bottom-Right"),
    SIDE_BY_SIDE(3, "Side by Side"),
    FULL_EO(4, "Full EO"),
    FULL_IR(5, "Full IR");

    companion object {
        fun fromId(id: Int) = values().find { it.id == id } ?: OFF
    }
}

/**
 * Camera/gimbal state extracted from responses.
 */
data class CameraState(
    var connected: Boolean = false,
    var pitch: Float = 0f,
    var yaw: Float = 0f,
    var roll: Float = 0f,
    var zoomLevel: Int = 1,
    var maxZoom: Int = 30,
    var recording: Boolean = false,
    var thermalPalette: ThermalPalette = ThermalPalette.WHITE_HOT,
    var pipMode: PipMode = PipMode.OFF,
    var activeCamera: Int = 0, // 0=EO, 1=IR
    var batteryPercent: Int = 100,
    var lastHeartbeat: Long = 0
)

/**
 * SIYI frame builder — constructs command frames for the A8 Mini.
 */
object SiyiBuilder {
    private var sequence = 0

    private fun crc16(data: ByteArray, start: Int, end: Int): Int {
        var crc = 0x1D0F // CRC-16/CCITT initial value
        for (i in start until end) {
            crc = crc xor (data[i].toInt() and 0xFF)
            repeat(8) {
                crc = if (crc and 1 != 0) (crc shr 1) xor 0x8408 else crc shr 1
            }
        }
        return crc and 0xFFFF
    }

    private fun buildFrame(cmdId: Int, payload: ByteArray): ByteArray {
        val frame = ByteArray(8 + payload.size + 2)
        val bb = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN)

        bb.put(0, HEADER1)
        bb.put(1, HEADER2)
        bb.put(2, DIR_REQUEST.toByte()) // ctrl byte
        bb.putShort(3, payload.size.toShort())
        bb.put(5, (sequence++ and 0xFF).toByte())
        bb.put(6, cmdId.toByte())
        bb.put(7, 0) // reserved

        System.arraycopy(payload, 0, frame, 8, payload.size)

        val crc = crc16(frame, 0, 8 + payload.size)
        bb.putShort(8 + payload.size, crc.toShort())

        return frame
    }

    /**
     * Request heartbeat / link status.
     */
    fun heartbeat(): ByteArray = buildFrame(CMD_HEARTBEAT, ByteArray(0))

    /**
     * Request camera info (model, firmware, serial).
     */
    fun getInfo(): ByteArray = buildFrame(CMD_GET_INFO, ByteArray(0))

    /**
     * Set gimbal attitude (absolute angles in degrees, centi-degrees in protocol).
     * pitch: -90 to +30 degrees (typical for A8 Mini)
     * yaw: -180 to +180 degrees
     * roll: usually left at 0 (stabilized)
     */
    fun setAttitude(pitch: Float, yaw: Float, roll: Float = 0f): ByteArray {
        val payload = ByteArray(6)
        val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        // Convert to centi-degrees (int16)
        bb.putShort(0, (pitch * 100).toInt().toShort())
        bb.putShort(2, (yaw * 100).toInt().toShort())
        bb.putShort(4, (roll * 100).toInt().toShort())
        return buildFrame(CMD_GIMBAL_ATTITUDE, payload)
    }

    /**
     * Rotate gimbal relative to current position.
     * speed: angular speed in degrees/second (centi-degrees in protocol)
     */
    fun rotateGimbal(pitchSpeed: Float, yawSpeed: Float, rollSpeed: Float = 0f): ByteArray {
        val payload = ByteArray(6)
        val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(0, (pitchSpeed * 100).toInt().toShort())
        bb.putShort(2, (yawSpeed * 100).toInt().toShort())
        bb.putShort(4, (rollSpeed * 100).toInt().toShort())
        return buildFrame(CMD_GIMBAL_ROTATE, payload)
    }

    /**
     * Center the gimbal (return to home position).
     */
    fun centerGimbal(): ByteArray = buildFrame(CMD_GIMBAL_CENTER, ByteArray(0))

    /**
     * Start gimbal calibration (compass + accelerometer).
     * Types: 1=auto, 2=manual
     */
    fun calibrateGimbal(type: Int = 1): ByteArray {
        val payload = ByteArray(1)
        payload[0] = type.toByte()
        return buildFrame(CMD_GIMBAL_CALIBRATE, payload)
    }

    /**
     * Zoom in/out by steps.
     * zoom: 1 to maxZoom (A8 Mini = 30x)
     */
    fun setZoom(level: Int): ByteArray {
        val payload = ByteArray(2)
        val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(0, level.toShort())
        return buildFrame(CMD_ZOOM_SET, payload)
    }

    /**
     * Relative zoom control (stop=0, wide=1, tele=2)
     */
    fun zoomControl(direction: Int): ByteArray {
        val payload = ByteArray(1)
        payload[0] = direction.toByte() // 0=stop, 1=wide, 2=tele
        return buildFrame(CMD_ZOOM_CONTROL, payload)
    }

    /**
     * Take a photo.
     */
    fun takePhoto(): ByteArray = buildFrame(CMD_PHOTO_CAPTURE, ByteArray(0))

    /**
     * Start/stop video recording.
     * action: 0=stop, 1=start, 2=toggle
     */
    fun videoRecord(action: Int = 2): ByteArray {
        val payload = ByteArray(1)
        payload[0] = action.toByte()
        return buildFrame(CMD_VIDEO_RECORD, payload)
    }

    /**
     * Set thermal palette.
     */
    fun setThermalPalette(palette: ThermalPalette): ByteArray {
        val payload = ByteArray(1)
        payload[0] = palette.id.toByte()
        return buildFrame(CMD_THERMAL_PALETTE, payload)
    }

    /**
     * Set PIP (Picture-in-Picture) mode.
     */
    fun setPipMode(mode: PipMode): ByteArray {
        val payload = ByteArray(1)
        payload[0] = mode.id.toByte()
        return buildFrame(CMD_THERMAL_PIP, payload)
    }

    /**
     * Switch active camera (0=EO, 1=IR).
     */
    fun switchCamera(camera: Int): ByteArray {
        val payload = ByteArray(1)
        payload[0] = camera.toByte()
        return buildFrame(CMD_CAMERA_SWITCH, payload)
    }

    /**
     * Focus control (0=stop, 1=near, 2=far).
     */
    fun focusControl(direction: Int): ByteArray {
        val payload = ByteArray(1)
        payload[0] = direction.toByte()
        return buildFrame(CMD_FOCUS_CONTROL, payload)
    }
}

/**
 * SIYI response parser — extracts data from A8 Mini responses.
 */
class SiyiParser {

    private val buffer = ByteArray(512)
    private var bufferLen = 0
    val cameraState = CameraState()

    companion object {
        const val TAG = "SiyiParser"
    }

    fun feed(data: ByteArray): List<SiyiResponse> {
        val responses = mutableListOf<SiyiResponse>()

        for (byte in data) {
            if (bufferLen >= buffer.size) bufferLen = 0
            buffer[bufferLen++] = byte

            if (bufferLen >= 2 && buffer[0] == HEADER1 && buffer[1] == HEADER2) {
                if (bufferLen >= 5) {
                    val dataLen = ((buffer[3].toInt() and 0xFF) or
                            ((buffer[4].toInt() and 0xFF) shl 8))
                    val totalLen = 8 + dataLen + 2 // header(8) + payload + CRC(2)

                    if (bufferLen >= totalLen) {
                        val response = parseResponse(buffer, dataLen)
                        if (response != null) {
                            responses.add(response)
                            updateState(response)
                        }
                        bufferLen = 0
                    }
                }
            } else if (bufferLen == 1 && byte != HEADER2) {
                bufferLen = 0
            }
        }

        if (System.currentTimeMillis() - cameraState.lastHeartbeat > 3000) {
            cameraState.connected = false
        }

        return responses
    }

    private fun parseResponse(data: ByteArray, dataLen: Int): SiyiResponse? {
        val cmdId = data[6].toInt() and 0xFF
        val payload = ByteArray(dataLen)
        System.arraycopy(data, 8, payload, 0, dataLen)
        return SiyiResponse(cmdId = cmdId, payload = payload)
    }

    private fun updateState(response: SiyiResponse) {
        when (response.cmdId) {
            CMD_HEARTBEAT -> {
                cameraState.connected = true
                cameraState.lastHeartbeat = System.currentTimeMillis()
                if (response.payload.size >= 4) {
                    val bb = ByteBuffer.wrap(response.payload).order(ByteOrder.LITTLE_ENDIAN)
                    cameraState.batteryPercent = bb.get(0).toInt() and 0xFF
                }
            }
            CMD_GIMBAL_ATTITUDE -> {
                if (response.payload.size >= 6) {
                    val bb = ByteBuffer.wrap(response.payload).order(ByteOrder.LITTLE_ENDIAN)
                    cameraState.pitch = bb.getShort(0) / 100f
                    cameraState.yaw = bb.getShort(2) / 100f
                    cameraState.roll = bb.getShort(4) / 100f
                }
            }
            CMD_ZOOM_SET, CMD_ZOOM_CONTROL -> {
                if (response.payload.size >= 2) {
                    val bb = ByteBuffer.wrap(response.payload).order(ByteOrder.LITTLE_ENDIAN)
                    cameraState.zoomLevel = bb.getShort(0).toInt() and 0xFFFF
                }
            }
            CMD_THERMAL_PALETTE -> {
                if (response.payload.isNotEmpty()) {
                    cameraState.thermalPalette = ThermalPalette.fromId(response.payload[0].toInt() and 0xFF)
                }
            }
            CMD_THERMAL_PIP -> {
                if (response.payload.isNotEmpty()) {
                    cameraState.pipMode = PipMode.fromId(response.payload[0].toInt() and 0xFF)
                }
            }
            CMD_VIDEO_RECORD -> {
                if (response.payload.isNotEmpty()) {
                    cameraState.recording = response.payload[0].toInt() == 1
                }
            }
        }
    }

    fun reset() {
        bufferLen = 0
    }
}

data class SiyiResponse(
    val cmdId: Int,
    val payload: ByteArray
)
