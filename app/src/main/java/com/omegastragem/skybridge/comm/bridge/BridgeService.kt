package com.omegastratagem.skybridge.comm.bridge

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * PC Bridge Service — forwards data streams to a connected PC.
 *
 * Modes:
 *   - UDP: Broadcast MAVLink/telemetry to a PC on configurable ports
 *   - TCP: Accept incoming connections (Mission Planner, QGroundControl)
 *   - WiFi Hotspot: The H12 Pro creates a hotspot, PC connects and receives streams
 *
 * Default port mapping:
 *   14550 → MAVLink telemetry (QGroundControl compatible)
 *   14551 → SIYI camera control passthrough
 *   14552 → Raw serial passthrough
 *   14553 → Skydroid control protocol
 *
 * The bridge runs as a foreground service so it survives backgrounding.
 */
class BridgeService : Service() {

    companion object {
        const val TAG = "PcBridge"

        const val DEFAULT_MAVLINK_PORT = 14550
        const val DEFAULT_CAMERA_PORT = 14551
        const val DEFAULT_RAW_PORT = 14552
        const val DEFAULT_CTRL_PORT = 14553
        const val DEFAULT_TCP_PORT = 5760  // Mission Planner default
        const val BUFFER_SIZE = 4096

        const val ACTION_START = "START_BRIDGE"
        const val ACTION_STOP = "STOP_BRIDGE"
        const val EXTRA_MODE = "BRIDGE_MODE"
        const val EXTRA_MAVLINK_PORT = "MAVLINK_PORT"
        const val EXTRA_TCP_PORT = "TCP_PORT"
        const val EXTRA_PC_IP = "PC_IP"
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var udpSocket: DatagramSocket? = null
    private var tcpServer: ServerSocket? = null
    private val tcpClients = mutableListOf<Socket>()
    private val sendQueue = ConcurrentLinkedQueue<Pair<ByteArray, Int>>() // data, port

    private val _bridgeActive = MutableStateFlow(false)
    val bridgeActive get() = _bridgeActive.value

    var mavlinkPort = DEFAULT_MAVLINK_PORT
    var cameraPort = DEFAULT_CAMERA_PORT
    var rawPort = DEFAULT_RAW_PORT
    var ctrlPort = DEFAULT_CTRL_PORT
    var tcpPort = DEFAULT_TCP_PORT
    var pcIp: String? = null
    var bridgeMode = BridgeMode.UDP

    enum class BridgeMode { UDP, TCP, BOTH }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                intent.getStringExtra(EXTRA_PC_IP)?.let { pcIp = it }
                intent.getIntExtra(EXTRA_MAVLINK_PORT, DEFAULT_MAVLINK_PORT).let { mavlinkPort = it }
                intent.getIntExtra(EXTRA_TCP_PORT, DEFAULT_TCP_PORT).let { tcpPort = it }
                startBridge()
            }
            ACTION_STOP -> {
                stopBridge()
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun startBridge() {
        Log.i(TAG, "Starting bridge: mode=$bridgeMode, MAVLink=$mavlinkPort, TCP=$tcpPort, PC=$pcIp")
        _bridgeActive.value = true

        // Start UDP sender if we have a target IP
        if (bridgeMode == BridgeMode.UDP || bridgeMode == BridgeMode.BOTH) {
            scope.launch { runUdpBridge() }
        }

        // Start TCP server for incoming connections
        if (bridgeMode == BridgeMode.TCP || bridgeMode == BridgeMode.BOTH) {
            scope.launch { runTcpServer() }
        }
    }

    /**
     * UDP bridge — broadcasts data to the PC.
     */
    private fun runUdpBridge() {
        try {
            udpSocket = DatagramSocket()
            val targetIp = pcIp?.let { InetAddress.getByName(it) } ?: InetAddress.getByName("255.255.255.255")

            while (_bridgeActive.value) {
                val item = sendQueue.poll() ?: continue
                val (data, port) = item

                val packet = DatagramPacket(data, data.size, targetIp, port)
                udpSocket?.send(packet)
            }
        } catch (e: Exception) {
            Log.e(TAG, "UDP bridge error", e)
        } finally {
            udpSocket?.close()
            udpSocket = null
        }
    }

    /**
     * TCP server — accepts connections and streams data.
     * Compatible with Mission Planner (port 5760) and QGroundControl.
     */
    private fun runTcpServer() {
        try {
            tcpServer = ServerSocket(tcpPort)
            Log.i(TAG, "TCP server listening on port $tcpPort")

            while (_bridgeActive.value) {
                val client = tcpServer?.accept() ?: break
                Log.i(TAG, "PC connected: ${client.inetAddress}")
                synchronized(tcpClients) {
                    tcpClients.add(client)
                }
                scope.launch { handleTcpClient(client) }
            }
        } catch (e: Exception) {
            Log.e(TAG, "TCP server error", e)
        } finally {
            tcpServer?.close()
            tcpServer = null
        }
    }

    /**
     * Handle a single TCP client — forward data to them.
     */
    private fun handleTcpClient(client: Socket) {
        try {
            val output = client.getOutputStream()
            val input = client.getInputStream()
            val readBuffer = ByteArray(BUFFER_SIZE)

            // Forward data from the send queue to this client
            while (_bridgeActive.value && !client.isClosed) {
                val item = sendQueue.poll()
                if (item != null && item.second == 0) { // port 0 = TCP broadcast
                    output.write(item.first)
                    output.flush()
                }

                // Also read from client (commands back to Pixhawk)
                if (input.available() > 0) {
                    val len = input.read(readBuffer)
                    if (len > 0) {
                        // Route back to the Pixhawk — caller handles this
                        onDataFromPc(readBuffer.copyOf(len))
                    }
                }

                Thread.sleep(10) // Prevent busy-wait
            }
        } catch (e: Exception) {
            Log.w(TAG, "TCP client disconnected: ${e.message}")
        } finally {
            synchronized(tcpClients) {
                tcpClients.remove(client)
            }
            try { client.close() } catch (_: Exception) {}
        }
    }

    /**
     * Queue data to be sent to PC via UDP or TCP.
     * port: target UDP port (0 for TCP broadcast to all clients)
     */
    fun sendData(data: ByteArray, port: Int) {
        sendQueue.add(data to port)
    }

    /**
     * Queue MAVLink data for PC forwarding.
     */
    fun sendMavlink(data: ByteArray) {
        sendData(data, mavlinkPort)
        // Also forward to TCP clients
        synchronized(tcpClients) {
            tcpClients.forEach { client ->
                try {
                    if (!client.isClosed) {
                        client.getOutputStream().write(data)
                        client.getOutputStream().flush()
                    }
                } catch (_: Exception) {}
            }
        }
    }

    /**
     * Queue SIYI camera data for PC forwarding.
     */
    fun sendCamera(data: ByteArray) {
        sendData(data, cameraPort)
    }

    /**
     * Override point — called when the PC sends data back (commands to Pixhawk).
     */
    var onDataFromPc: (ByteArray) -> Unit = {}

    private fun stopBridge() {
        _bridgeActive.value = false
        scope.cancel()
        udpSocket?.close()
        tcpServer?.close()
        synchronized(tcpClients) {
            tcpClients.forEach { try { it.close() } catch (_: Exception) {} }
            tcpClients.clear()
        }
        Log.i(TAG, "Bridge stopped")
    }

    override fun onDestroy() {
        stopBridge()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

/**
 * Bridge configuration for persistence.
 */
data class BridgeConfig(
    var enabled: Boolean = false,
    var mode: BridgeService.BridgeMode = BridgeService.BridgeMode.UDP,
    var pcIp: String = "",
    var mavlinkPort: Int = BridgeService.DEFAULT_MAVLINK_PORT,
    var cameraPort: Int = BridgeService.DEFAULT_CAMERA_PORT,
    var rawPort: Int = BridgeService.DEFAULT_RAW_PORT,
    var ctrlPort: Int = BridgeService.DEFAULT_CTRL_PORT,
    var tcpPort: Int = BridgeService.DEFAULT_TCP_PORT,
    var filterMavlink: Boolean = true,
    var filterCamera: Boolean = true,
    var filterRaw: Boolean = false
)
