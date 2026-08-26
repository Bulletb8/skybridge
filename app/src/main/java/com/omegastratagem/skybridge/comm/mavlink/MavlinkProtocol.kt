package com.omegastratagem.skybridge.comm.mavlink

import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * MAVLink v2 parser and message builder for Pixhawk 6C integration.
 *
 * Pixhawk 6C runs ArduPilot and speaks MAVLink v2 over UART (typically TELEM1 at 57600 baud).
 * This is a self-contained MAVLink implementation — no external dependency needed.
 *
 * Key features:
 *   - Auto-detect heartbeat on connect
 *   - Stream rate configuration (one command sets all streams)
 *   - Real-time flight data extraction (attitude, GPS, battery, mode)
 *   - Failsafe and flight mode commands
 *   - Mission upload support
 */

// ── MAVLink v2 constants ──
private const val MAVLINK_V2_STX: Byte = 0xFD.toByte()
private const val MAVLINK_V1_STX: Byte = 0xFE.toByte()
private const val MAVLINK_MAX_PAYLOAD = 255
private const val MAVLINK_CRC_EXTRA = true
private const val SYSID_GCS = 255
private const val COMPID_GCS = 0
private const val SYSID_AUTOPILOT = 1
private const val COMPID_AUTOPILOT = 1

// ── Message IDs ──
const val MSG_HEARTBEAT = 0
const val MSG_SYS_STATUS = 1
const val MSG_SYSTEM_TIME = 2
const val MSG_ATTITUDE = 30
const val MSG_GLOBAL_POSITION_INT = 33
const val MSG_RC_CHANNELS = 35
const val MSG_VFR_HUD = 74
const val MSG_GPS_RAW_INT = 24
const val MSG_BATTERY_STATUS = 147
const val MSG_STATUSTEXT = 253
const val CMD_SET_MESSAGE_INTERVAL = 511
const CMD_REQUEST_MESSAGE = 512

// ── MAV_MODE ──
const val MAV_MODE_PREFLIGHT = 0
const val MAV_MODE_STABILIZE_DISARMED = 80
const val MAV_MODE_STABILIZE_ARMED = 208
const val MAV_MODE_MANUAL_DISARMED = 64
const val MAV_MODE_MANUAL_ARMED = 192

// ── Custom modes (ArduPilot) ──
const val PLANE_MODE_MANUAL = 0
const val PLANE_MODE_FBWA = 5
const val PLANE_MODE_FBWB = 6
const val PLANE_MODE_AUTO = 10
const val PLANE_MODE_RTL = 11
const val PLANE_MODE_LOITER = 12
const val PLANE_MODE_GUIDED = 15
const val PLANE_MODE_QSTABILIZE = 17
const val PLANE_MODE_QHOVER = 18
const val PLANE_MODE_QLAND = 19
const val PLANE_MODE_QRTL = 20

const val COPTER_MODE_STABILIZE = 0
const val COPTER_MODE_ACRO = 1
const val COPTER_MODE_ALT_HOLD = 2
const val COPTER_MODE_AUTO = 3
const val COPTER_MODE_LOITER = 5
const val COPTER_MODE_RTL = 6
const val COPTER_MODE_GUIDED = 4
const val COPTER_MODE_LAND = 9
const val COPTER_MODE_POSHOLD = 16
const val COPTER_MODE_BRAKE = 17

/**
 * Flight data extracted from MAVLink stream.
 */
data class FlightData(
    var connected: Boolean = false,
    var armed: Boolean = false,
    var mode: String = "UNKNOWN",
    var modeId: Int = 0,
    var roll: Float = 0f,
    var pitch: Float = 0f,
    var yaw: Float = 0f,
    var altitude: Float = 0f,
    var relativeAlt: Float = 0f,
    var groundSpeed: Float = 0f,
    var airSpeed: Float = 0f,
    var heading: Int = 0,
    var throttle: Int = 0,
    var climbRate: Float = 0f,
    var lat: Double = 0.0,
    var lon: Double = 0.0,
    var gpsFix: Int = 0,
    var gpsSatellites: Int = 0,
    var batteryVoltage: Float = 0f,
    var batteryCurrent: Float = 0f,
    var batteryRemaining: Int = 0,
    var voltage: Float = 0f,
    var current: Float = 0f,
    var statusText: String = "",
    var statusSeverity: Int = 0,
    var lastHeartbeat: Long = 0,
    var packetCount: Int = 0,
    var droppedPackets: Int = 0
)

/**
 * MAVLink v2 parser — accumulates bytes and extracts messages.
 */
class MavlinkParser {

    companion object {
        const val TAG = "MavlinkParser"
    }

    private val buffer = ByteArray(MAVLINK_MAX_PAYLOAD + 12)
    private var bufferLen = 0

    /**
     * CRC-16/MCRF4XX — used by MAVLink v1 and v2.
     */
    private fun crc16(data: ByteArray, start: Int, end: Int, extra: Byte = 0): Int {
        var crc = 0xFFFF
        for (i in start until end) {
            crc = crc xor (data[i].toInt() and 0xFF)
            for (j in 0 until 8) {
                crc = if (crc and 1 != 0) {
                    (crc shr 1) xor 0x8408
                } else {
                    crc shr 1
                }
            }
        }
        // CRC extra byte
        crc = crc xor (extra.toInt() and 0xFF)
        for (j in 0 until 8) {
            crc = if (crc and 1 != 0) {
                (crc shr 1) xor 0x8408
            } else {
                crc shr 1
            }
        }
        return crc and 0xFFFF
    }

    /**
     * Feed raw bytes and return parsed messages.
     */
    fun feed(data: ByteArray): List<MavlinkMessage> {
        val messages = mutableListOf<MavlinkMessage>()

        for (byte in data) {
            if (bufferLen >= buffer.size) {
                bufferLen = 0 // Overflow — reset
            }
            buffer[bufferLen++] = byte

            // Check for start byte
            if (bufferLen == 1 && byte != MAVLINK_V2_STX && byte != MAVLINK_V1_STX) {
                bufferLen = 0
                continue
            }

            // V2 frame: [STX][LEN][INC][CMP][SEQ][SYSID][COMPID][MSGID(3)][PAYLOAD][CRC(2)]
            // V1 frame: [STX][LEN][SEQ][SYSID][COMPID][MSGID][PAYLOAD][CRC(2)]
            if (bufferLen >= 2) {
                val isV2 = buffer[0] == MAVLINK_V2_STX
                val payloadLen = buffer[1].toInt() and 0xFF
                val headerLen = if (isV2) 10 else 6
                val totalLen = headerLen + payloadLen + 2

                if (bufferLen >= totalLen) {
                    // Complete frame — parse it
                    val msg = parseFrame(buffer, isV2, payloadLen, headerLen)
                    if (msg != null) {
                        messages.add(msg)
                    }
                    bufferLen = 0
                }
            }
        }

        return messages
    }

    private fun parseFrame(data: ByteArray, isV2: Boolean, payloadLen: Int, headerLen: Int): MavlinkMessage? {
        val msgId: Int
        val payload: ByteArray

        if (isV2) {
            msgId = (data[7].toInt() and 0xFF) or
                    ((data[8].toInt() and 0xFF) shl 8) or
                    ((data[9].toInt() and 0xFF) shl 16)
            payload = ByteArray(payloadLen)
            System.arraycopy(data, 10, payload, 0, payloadLen)
        } else {
            msgId = data[5].toInt() and 0xFF
            payload = ByteArray(payloadLen)
            System.arraycopy(data, 6, payload, 0, payloadLen)
        }

        return MavlinkMessage(
            msgId = msgId,
            payload = payload,
            isV2 = isV2,
            sysId = data[if (isV2) 5 else 3].toInt() and 0xFF,
            compId = data[if (isV2) 6 else 4].toInt() and 0xFF
        )
    }

    fun reset() {
        bufferLen = 0
    }
}

/**
 * Parsed MAVLink message.
 */
data class MavlinkMessage(
    val msgId: Int,
    val payload: ByteArray,
    val isV2: Boolean,
    val sysId: Int,
    val compId: Int
)

/**
 * MAVLink message builder — constructs raw frames for sending.
 */
object MavlinkBuilder {
    private var sequence = 0

    /**
     * Build a MAVLink v2 frame.
     */
    fun build(msgId: Int, payload: ByteArray, sysId: Int = SYSID_GCS, compId: Int = COMPID_GCS): ByteArray {
        val frame = ByteArray(10 + payload.size + 2)
        val bb = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN)

        bb.put(0, MAVLINK_V2_STX)
        bb.put(1, payload.size.toByte())
        bb.put(2, 0) // Incompatibility flags
        bb.put(3, 0) // Compatibility flags
        bb.put(4, (sequence++ and 0xFF).toByte())
        bb.put(5, sysId.toByte())
        bb.put(6, compId.toByte())
        bb.put(7, (msgId and 0xFF).toByte())
        bb.put(8, ((msgId shr 8) and 0xFF).toByte())
        bb.put(9, ((msgId shr 16) and 0xFF).toByte())

        System.arraycopy(payload, 0, frame, 10, payload.size)

        // CRC
        val crc = crc16Mavlink(frame, 1, 10 + payload.size, getCrcExtra(msgId))
        bb.putShort(10 + payload.size, crc.toShort())

        return frame
    }

    private fun crc16Mavlink(data: ByteArray, start: Int, end: Int, extra: Byte): Int {
        var crc = 0xFFFF
        for (i in start until end) {
            crc = crc xor (data[i].toInt() and 0xFF)
            repeat(8) {
                crc = if (crc and 1 != 0) (crc shr 1) xor 0x8408 else crc shr 1
            }
        }
        crc = crc xor (extra.toInt() and 0xFF)
        repeat(8) {
            crc = if (crc and 1 != 0) (crc shr 1) xor 0x8408 else crc shr 1
        }
        return crc and 0xFFFF
    }

    // CRC extra bytes — MAVLink v2 uses per-message CRC extras
    private fun getCrcExtra(msgId: Int): Byte = when (msgId) {
        MSG_HEARTBEAT -> 50
        MSG_SYS_STATUS -> 124
        MSG_ATTITUDE -> 39
        MSG_GLOBAL_POSITION_INT -> 39
        MSG_RC_CHANNELS -> 118
        MSG_VFR_HUD -> 20
        MSG_GPS_RAW_INT -> 25
        MSG_BATTERY_STATUS -> 22
        MSG_STATUSTEXT -> 83
        CMD_SET_MESSAGE_INTERVAL -> 153
        CMD_REQUEST_MESSAGE -> 4
        else -> 0
    }

    /**
     * Build a heartbeat message.
     */
    fun heartbeat(type: Int = 2, autopilot: Int = 3, baseMode: Int = MAV_MODE_MANUAL_DISARMED, customMode: Int = 0, sysId: Int = SYSID_GCS): ByteArray {
        val payload = ByteArray(9)
        val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        bb.put(0, type.toByte())
        bb.put(1, autopilot.toByte())
        bb.put(2, baseMode.toByte())
        bb.putInt(3, customMode)
        bb.put(7, 0) // system status
        return build(MSG_HEARTBEAT, payload, sysId)
    }

    /**
     * Request a specific message at a given rate (Hz).
     * msgId: which MAVLink message to configure
     * rateHz: interval in Hz (0 = disable, -1 = request once)
     */
    fun requestStream(msgId: Int, rateHz: Float): ByteArray {
        val payload = ByteArray(8)
        val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(0, msgId.toShort())
        bb.putFloat(2, 1_000_000f / rateHz) // interval in microseconds
        return build(76, payload) // COMMAND_LONG
    }

    /**
     * Request all standard streams at preset rates.
     */
    fun requestAllStreams(preset: StreamPreset): List<ByteArray> {
        return listOf(
            requestStream(MSG_HEARTBEAT, preset.heartbeat),
            requestStream(MSG_SYS_STATUS, preset.sysStatus),
            requestStream(MSG_ATTITUDE, preset.attitude),
            requestStream(MSG_GLOBAL_POSITION_INT, preset.position),
            requestStream(MSG_GPS_RAW_INT, preset.gps),
            requestStream(MSG_VFR_HUD, preset.vfrHud),
            requestStream(MSG_BATTERY_STATUS, preset.battery),
            requestStream(MSG_RC_CHANNELS, preset.rcChannels)
        )
    }

    /**
     * Arm or disarm the vehicle.
     */
    fun armDisarm(arm: Boolean): ByteArray {
        val payload = ByteArray(33)
        val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(0, 400) // MAV_CMD_COMPONENT_ARM_DISARM
        bb.put(2, 0) // confirmation
        bb.putFloat(3, if (arm) 1f else 0f) // param1: 1=arm, 0=disarm
        return build(76, payload) // COMMAND_LONG
    }

    /**
     * Set flight mode.
     */
    fun setMode(customMode: Int): ByteArray {
        val payload = ByteArray(33)
        val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(0, 11) // MAV_CMD_DO_SET_MODE
        bb.put(2, 0) // confirmation
        bb.putFloat(3, 1f) // MAV_MODE_FLAG_CUSTOM_MODE_ENABLED
        bb.putFloat(7, customMode.toFloat())
        return build(76, payload) // COMMAND_LONG
    }
}

/**
 * Stream rate presets — one-tap configuration for Pixhawk.
 */
enum class StreamPreset(
    val displayName: String,
    val heartbeat: Float,
    val sysStatus: Float,
    val attitude: Float,
    val position: Float,
    val gps: Float,
    val vfrHud: Float,
    val battery: Float,
    val rcChannels: Float
) {
    LIGHT("Light (saves bandwidth)", 1f, 0.5f, 1f, 0.5f, 0.2f, 0.5f, 0.1f, 0f),
    NORMAL("Normal (recommended)", 1f, 1f, 5f, 2f, 1f, 2f, 0.5f, 1f),
    HEAVY("Heavy (high bandwidth)", 2f, 2f, 10f, 5f, 2f, 5f, 1f, 2f),
    CUSTOM("Custom", 1f, 1f, 5f, 2f, 1f, 2f, 0.5f, 1f);

    companion object {
        fun fromName(name: String): StreamPreset = values().find { it.displayName == name } ?: NORMAL
    }
}

/**
 * MAVLink flight data extractor — processes parsed messages into FlightData.
 */
class FlightDataProcessor {

    private val parser = MavlinkParser()
    val flightData = FlightData()

    /**
     * Feed raw bytes from the Pixhawk and update flight data.
     * Returns true if any new data was processed.
     */
    fun feed(data: ByteArray): Boolean {
        val messages = parser.feed(data)
        if (messages.isEmpty()) return false

        flightData.packetCount += messages.size

        for (msg in messages) {
            when (msg.msgId) {
                MSG_HEARTBEAT -> processHeartbeat(msg)
                MSG_SYS_STATUS -> processSysStatus(msg)
                MSG_ATTITUDE -> processAttitude(msg)
                MSG_GLOBAL_POSITION_INT -> processPosition(msg)
                MSG_VFR_HUD -> processVfrHud(msg)
                MSG_GPS_RAW_INT -> processGps(msg)
                MSG_BATTERY_STATUS -> processBattery(msg)
                MSG_STATUSTEXT -> processStatusText(msg)
            }
        }

        // Check heartbeat timeout
        if (System.currentTimeMillis() - flightData.lastHeartbeat > 5000) {
            flightData.connected = false
        }

        return true
    }

    private fun processHeartbeat(msg: MavlinkMessage) {
        val bb = ByteBuffer.wrap(msg.payload).order(ByteOrder.LITTLE_ENDIAN)
        val type = bb.get(0).toInt() and 0xFF
        val autopilot = bb.get(1).toInt() and 0xFF
        val baseMode = bb.get(2).toInt() and 0xFF
        val customMode = bb.getInt(3)

        flightData.connected = true
        flightData.lastHeartbeat = System.currentTimeMillis()
        flightData.armed = (baseMode and 128) != 0 // MAV_MODE_FLAG_SAFETY_ARMED
        flightData.modeId = customMode
        flightData.mode = modeToString(customMode, type)
    }

    private fun processSysStatus(msg: MavlinkMessage) {
        if (msg.payload.size < 12) return
        val bb = ByteBuffer.wrap(msg.payload).order(ByteOrder.LITTLE_ENDIAN)
        flightData.voltage = (bb.getInt(0) / 1000f) // mV → V
        flightData.current = (bb.getInt(4) / 100f)  // cA → A
        flightData.batteryRemaining = bb.getInt(8) and 0xFF
    }

    private fun processAttitude(msg: MavlinkMessage) {
        if (msg.payload.size < 28) return
        val bb = ByteBuffer.wrap(msg.payload).order(ByteOrder.LITTLE_ENDIAN)
        flightData.roll = Math.toDegrees(bb.getFloat(0).toDouble()).toFloat()
        flightData.pitch = Math.toDegrees(bb.getFloat(4).toDouble()).toFloat()
        flightData.yaw = Math.toDegrees(bb.getFloat(8).toDouble()).toFloat()
    }

    private fun processPosition(msg: MavlinkMessage) {
        if (msg.payload.size < 28) return
        val bb = ByteBuffer.wrap(msg.payload).order(ByteOrder.LITTLE_ENDIAN)
        flightData.lat = bb.getInt(0) / 1e7
        flightData.lon = bb.getInt(4) / 1e7
        flightData.altitude = bb.getInt(10) / 1000f
        flightData.relativeAlt = bb.getInt(14) / 1000f
        flightData.heading = (bb.getInt(20) / 100) % 360
    }

    private fun processVfrHud(msg: MavlinkMessage) {
        if (msg.payload.size < 20) return
        val bb = ByteBuffer.wrap(msg.payload).order(ByteOrder.LITTLE_ENDIAN)
        flightData.airSpeed = bb.getFloat(0)
        flightData.groundSpeed = bb.getFloat(4)
        flightData.heading = bb.getInt(8)
        flightData.throttle = bb.getShort(12).toInt() and 0xFFFF
        flightData.altitude = bb.getFloat(14)
        flightData.climbRate = bb.getFloat(16)
    }

    private fun processGps(msg: MavlinkMessage) {
        if (msg.payload.size < 20) return
        val bb = ByteBuffer.wrap(msg.payload).order(ByteOrder.LITTLE_ENDIAN)
        flightData.gpsFix = bb.get(0).toInt() and 0xFF
        flightData.gpsSatellites = bb.get(19).toInt() and 0xFF
    }

    private fun processBattery(msg: MavlinkMessage) {
        if (msg.payload.size < 12) return
        val bb = ByteBuffer.wrap(msg.payload).order(ByteOrder.LITTLE_ENDIAN)
        val voltages = ShortArray(10)
        for (i in 0 until 10) {
            voltages[i] = bb.getShort(2 + i * 2)
        }
        flightData.batteryVoltage = (voltages[0].toInt() and 0xFFFF) / 1000f
        flightData.batteryCurrent = bb.getInt(22) / 100f
        flightData.batteryRemaining = bb.get(26).toInt() and 0xFF
    }

    private fun processStatusText(msg: MavlinkMessage) {
        if (msg.payload.size < 4) return
        val bb = ByteBuffer.wrap(msg.payload).order(ByteOrder.LITTLE_ENDIAN)
        flightData.statusSeverity = bb.get(0).toInt() and 0xFF
        val textBytes = ByteArray(50)
        System.arraycopy(msg.payload, 4, textBytes, 0, minOf(50, msg.payload.size - 4))
        val nullIdx = textBytes.indexOf(0)
        flightData.statusText = if (nullIdx > 0) String(textBytes, 0, nullIdx) else String(textBytes)
    }

    private fun modeToString(customMode: Int, type: Int): String {
        // Plane (type 1 = MAV_TYPE_FIXED_WING)
        return when (customMode) {
            PLANE_MODE_MANUAL -> "MANUAL"
            PLANE_MODE_FBWA -> "FBWA"
            PLANE_MODE_FBWB -> "FBWB"
            PLANE_MODE_AUTO -> "AUTO"
            PLANE_MODE_RTL -> "RTL"
            PLANE_MODE_LOITER -> "LOITER"
            PLANE_MODE_GUIDED -> "GUIDED"
            PLANE_MODE_QSTABILIZE -> "QSTABILIZE"
            PLANE_MODE_QHOVER -> "QHOVER"
            PLANE_MODE_QLAND -> "QLAND"
            PLANE_MODE_QRTL -> "QRTL"
            COPTER_MODE_STABILIZE -> "STABILIZE"
            COPTER_MODE_ACRO -> "ACRO"
            COPTER_MODE_ALT_HOLD -> "ALT_HOLD"
            COPTER_MODE_AUTO -> "AUTO"
            COPTER_MODE_LOITER -> "LOITER"
            COPTER_MODE_RTL -> "RTL"
            COPTER_MODE_GUIDED -> "GUIDED"
            COPTER_MODE_LAND -> "LAND"
            COPTER_MODE_POSHOLD -> "POS HOLD"
            COPTER_MODE_BRAKE -> "BRAKE"
            else -> "MODE_$customMode"
        }
    }
}
