package com.omegastratagem.skybridge.comm

/**
 * Connection state for any device link.
 */
enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

/**
 * Connection type identifier.
 */
enum class LinkType {
    USB_SERIAL,     // H12 Pro controller via CP2102
    BLUETOOTH,       // H12 Pro controller via BT
    UART_PASSTHROUGH, // Pixhawk/SIYI through air unit Ethernet
    WIFI_BRIDGE       // PC bridge via WiFi
}

/**
 * Device descriptor for discovered devices.
 */
data class DeviceInfo(
    val name: String,
    val type: LinkType,
    val identifier: String,
    val baudRate: Int = 0,
    val vendorId: Int = 0,
    val productId: Int = 0
)

/**
 * Callback interface for data and state events.
 */
interface LinkListener {
    fun onDataReceived(data: ByteArray, source: LinkType)
    fun onStateChanged(state: ConnectionState, link: LinkType)
    fun onError(message: String, link: LinkType)
}

/**
 * Protocol type for the data stream on a link.
 */
enum class StreamProtocol {
    SKYDROID_CTRL,   // Stock Skydroid control protocol (byte array frames)
    MAVLINK_V2,       // MAVLink v2 — Pixhawk 6C
    SIYI_UART,        // SIYI A8 Mini gimbal protocol
    RAW_SERIAL,       // Raw passthrough
    UDP_TCP          // Network bridge
}
