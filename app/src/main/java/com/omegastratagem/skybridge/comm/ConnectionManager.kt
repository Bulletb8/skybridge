package com.omegastratagem.skybridge.comm

import android.content.Context
import android.util.Log
import com.omegastratagem.skybridge.comm.bridge.BridgeService
import com.omegastratagem.skybridge.comm.mavlink.FlightData
import com.omegastratagem.skybridge.comm.mavlink.FlightDataProcessor
import com.omegastratagem.skybridge.comm.mavlink.MavlinkBuilder
import com.omegastratagem.skybridge.comm.mavlink.MavlinkParser
import com.omegastratagem.skybridge.comm.mavlink.StreamPreset
import com.omegastratagem.skybridge.comm.siyi.CameraState
import com.omegastratagem.skybridge.comm.siyi.SiyiBuilder
import com.omegastratagem.skybridge.comm.siyi.SiyiParser
import com.omegastratagem.skybridge.comm.usb.UsbSerialManager
import com.omegastratagem.skybridge.model.ChannelConfig
import com.omegastratagem.skybridge.model.ControlProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Central connection manager — ties together all communication links.
 *
 * Manages three concurrent data paths:
 *   1. Skydroid controller (USB serial / Bluetooth) — stick data + settings
 *   2. Pixhawk 6C (MAVLink over UART passthrough) — flight control + telemetry
 *   3. SIYI A8 Mini (SIYI protocol over UART passthrough) — gimbal + camera
 *
 * All three can run simultaneously. Data from Pixhawk and SIYI can be
 * bridged to a PC via the BridgeService.
 */
class ConnectionManager(context: Context) : LinkListener {

    companion object {
        const val TAG = "ConnManager"

        // Pixhawk 6C typical config
        const val PIXHAWK_BAUD = 57600
        const val PIXHAWK_UART_PORT = 0 // TELEM1

        // SIYI A8 Mini typical config
        const val SIYI_BAUD = 115200
        const val SIYI_UART_PORT = 1 // Second UART/Ethernet port
    }

    private val usbManager = UsbSerialManager(context)
    private val mavlinkProcessor = FlightDataProcessor()
    private val siyiParser = SiyiParser()
    private val skydroidParser = SkydroidProtocol.FrameParser()

    // State flows for UI binding
    private val _controllerConnected = MutableStateFlow(false)
    val controllerConnected: StateFlow<Boolean> = _controllerConnected

    private val _pixhawkConnected = MutableStateFlow(false)
    val pixhawkConnected: StateFlow<Boolean> = _pixhawkConnected

    private val _cameraConnected = MutableStateFlow(false)
    val cameraConnected: StateFlow<Boolean> = _cameraConnected

    val flightData: FlightData get() = mavlinkProcessor.flightData
    val cameraState: CameraState get() = siyiParser.cameraState

    var bridgeService: BridgeService? = null
    var channelConfig: ControlProfile? = null

    init {
        usbManager.listener = this
    }

    /**
     * Start USB connection and register receivers.
     */
    fun start() {
        usbManager.register()
        // Auto-connect to first available device
        val devices = usbManager.listDevices()
        if (devices.isNotEmpty()) {
            Log.i(TAG, "Auto-connecting to ${devices[0].name}")
            // Request permission and connect
        }
    }

    /**
     * Clean up all connections.
     */
    fun stop() {
        usbManager.unregister()
        bridgeService?.stopSelf()
    }

    /**
     * Connect to the H12 Pro controller.
     */
    fun connectController() {
        val devices = usbManager.listDevices()
        if (devices.isNotEmpty()) {
            // The UsbSerialManager handles permission and connection
        } else {
            Log.w(TAG, "No USB serial devices found")
        }
    }

    /**
     * Send channel configuration to the controller.
     * Builds a Skydroid protocol frame with the channel config.
     */
    fun sendChannelConfig(profile: ControlProfile) {
        val protocol = SkydroidProtocol()
        // Serialize each channel config as a byte array payload
        val payload = ByteArray(profile.config.size * 8)
        for ((i, ch) in profile.config.withIndex()) {
            payload[i * 8] = ch.index.toByte()
            payload[i * 8 + 1] = ch.mapping.toByte()
            payload[i * 8 + 2] = ch.min.toByte()
            payload[i * 8 + 3] = ch.mid.toByte()
            payload[i * 8 + 4] = ch.max.toByte()
            payload[i * 8 + 5] = if (ch.reverse) 1 else 0
            payload[i * 8 + 6] = (ch.ooc shr 8).toByte()
            payload[i * 8 + 7] = (ch.ooc and 0xFF).toByte()
        }
        val frame = protocol.buildFrame(SkydroidProtocol.CMD_REMOTE_CONTROL, payload)
        usbManager.send(frame)
        channelConfig = profile
        Log.i(TAG, "Sent channel config: ${profile.name} (${profile.config.size} channels)")
    }

    /**
     * Configure Pixhawk MAVLink stream rates.
     * Sends COMMAND_LONG with SET_MESSAGE_INTERVAL for each standard message.
     */
    fun configurePixhawkStreams(preset: StreamPreset) {
        val frames = MavlinkBuilder.requestAllStreams(preset)
        for (frame in frames) {
            usbManager.send(frame)
            // Also forward to bridge if active
            bridgeService?.sendMavlink(frame)
        }
        Log.i(TAG, "Configured Pixhawk streams: ${preset.displayName}")
    }

    /**
     * Set Pixhawk flight mode.
     */
    fun setFlightMode(customMode: Int) {
        val frame = MavlinkBuilder.setMode(customMode)
        usbManager.send(frame)
        bridgeService?.sendMavlink(frame)
        Log.i(TAG, "Set flight mode: $customMode")
    }

    /**
     * Arm or disarm the Pixhawk.
     */
    fun armDisarm(arm: Boolean) {
        val frame = MavlinkBuilder.armDisarm(arm)
        usbManager.send(frame)
        bridgeService?.sendMavlink(frame)
        Log.i(TAG, if (arm) "Armed" else "Disarmed")
    }

    /**
     * Send heartbeat to Pixhawk (keep the GCS link alive).
     */
    fun sendHeartbeat() {
        val frame = MavlinkBuilder.heartbeat()
        usbManager.send(frame)
    }

    // ── SIYI A8 Mini controls ──

    /**
     * Center the gimbal.
     */
    fun centerGimbal() {
        usbManager.send(SiyiBuilder.centerGimbal())
        Log.i(TAG, "Gimbal centered")
    }

    /**
     * Set gimbal attitude (absolute angles in degrees).
     */
    fun setGimbalAttitude(pitch: Float, yaw: Float, roll: Float = 0f) {
        usbManager.send(SiyiBuilder.setAttitude(pitch, yaw, roll))
    }

    /**
     * Set zoom level (1-30 for A8 Mini).
     */
    fun setZoom(level: Int) {
        usbManager.send(SiyiBuilder.setZoom(level))
        Log.i(TAG, "Zoom set to ${level}x")
    }

    /**
     * Take a photo.
     */
    fun takePhoto() {
        usbManager.send(SiyiBuilder.takePhoto())
        Log.i(TAG, "Photo captured")
    }

    /**
     * Start/stop video recording.
     */
    fun toggleRecording() {
        usbManager.send(SiyiBuilder.videoRecord(2)) // toggle
        Log.i(TAG, "Recording toggled")
    }

    /**
     * Set thermal palette.
     */
    fun setThermalPalette(palette: com.omegastratagem.skybridge.comm.siyi.ThermalPalette) {
        usbManager.send(SiyiBuilder.setThermalPalette(palette))
        Log.i(TAG, "Thermal palette: ${palette.displayName}")
    }

    /**
     * Set PIP mode.
     */
    fun setPipMode(mode: com.omegastratagem.skybridge.comm.siyi.PipMode) {
        usbManager.send(SiyiBuilder.setPipMode(mode))
        Log.i(TAG, "PIP mode: ${mode.displayName}")
    }

    /**
     * Switch between EO and IR cameras.
     */
    fun switchCamera(toIr: Boolean) {
        usbManager.send(SiyiBuilder.switchCamera(if (toIr) 1 else 0))
        Log.i(TAG, "Camera: ${if (toIr) "IR" else "EO"}")
    }

    // ── LinkListener ──

    override fun onDataReceived(data: ByteArray, source: LinkType) {
        when (source) {
            LinkType.USB_SERIAL -> {
                // Try parsing as MAVLink first (Pixhawk on TELEM1)
                val mavlinkProcessed = mavlinkProcessor.feed(data)
                if (mavlinkProcessed && flightData.connected) {
                    _pixhawkConnected.value = true
                    // Forward to PC bridge
                    bridgeService?.sendMavlink(data)
                    return
                }

                // Try parsing as SIYI (camera on second port)
                val siyiResponses = siyiParser.feed(data)
                if (siyiResponses.isNotEmpty() && cameraState.connected) {
                    _cameraConnected.value = true
                    // Forward to PC bridge
                    bridgeService?.sendCamera(data)
                    return
                }

                // Try as Skydroid control protocol
                val frames = skydroidParser.feed(data)
                if (frames.isNotEmpty()) {
                    // Process controller responses
                    for (frame in frames) {
                        Log.d(TAG, "Skydroid frame: cmd=0x${frame.command.toString(16)}")
                    }
                }
            }
            else -> {}
        }
    }

    override fun onStateChanged(state: ConnectionState, link: LinkType) {
        when (link) {
            LinkType.USB_SERIAL -> {
                _controllerConnected.value = state == ConnectionState.CONNECTED
                if (state == ConnectionState.CONNECTED) {
                    Log.i(TAG, "Controller connected")
                    // Send heartbeat to detect Pixhawk
                    sendHeartbeat()
                    // Request SIYI info
                    usbManager.send(SiyiBuilder.getInfo())
                }
            }
            else -> {}
        }
    }

    override fun onError(message: String, link: LinkType) {
        Log.e(TAG, "Link error ($link): $message")
    }
}
