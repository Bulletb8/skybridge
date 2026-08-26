package com.omegastratagem.skybridge.comm.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.util.Log
import com.omegastratagem.skybridge.comm.ConnectionState
import com.omegastratagem.skybridge.comm.DeviceInfo
import com.omegastratagem.skybridge.comm.LinkListener
import com.omegastratagem.skybridge.comm.LinkType
import com.omegastratagem.skybridge.comm.StreamProtocol
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Manages USB serial communication with the H12 Pro controller.
 *
 * Uses the same CP2102 CDC ACM driver the stock Skydroid app uses.
 * The stock app communicates via byte-array frames — A([B)V for receive,
 * B([B)V for send. We replicate that protocol here.
 */
class UsbSerialManager(private val context: Context) : SerialInputOutputManager.Listener {

    companion object {
        const val TAG = "UsbSerial"
        const val ACTION_USB_PERMISSION = "com.omegastratagem.skybridge.USB_PERMISSION"
        const val DEFAULT_BAUD = 115200
        const val READ_TIMEOUT = 1000
        const val WRITE_TIMEOUT = 1000
        const val BUFFER_SIZE = 4096
    }

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private var serialPort: UsbSerialPort? = null
    private var ioManager: SerialInputOutputManager? = null
    private val executor = Executors.newSingleThreadExecutor()

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState

    private val _connectedDevice = MutableStateFlow<DeviceInfo?>(null)
    val connectedDevice: StateFlow<DeviceInfo?> = _connectedDevice

    var listener: LinkListener? = null

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                    device?.let { discoverAndConnect(it) }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                    device?.let { detachIfMatches(it) }
                }
                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    val device = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                    if (granted && device != null) {
                        connect(device)
                    } else {
                        _connectionState.value = ConnectionState.ERROR
                        listener?.onError("USB permission denied", LinkType.USB_SERIAL)
                    }
                }
            }
        }
    }

    /**
     * Register for USB attach/detach events.
     */
    fun register() {
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ACTION_USB_PERMISSION)
        }
        context.registerReceiver(usbReceiver, filter)
    }

    /**
     * Unregister receivers and disconnect.
     */
    fun unregister() {
        disconnect()
        try {
            context.unregisterReceiver(usbReceiver)
        } catch (e: Exception) {
            Log.w(TAG, "Receiver already unregistered")
        }
    }

    /**
     * List all connected USB serial devices.
     */
    fun listDevices(): List<DeviceInfo> {
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        return drivers.map { driver ->
            val device = driver.device
            DeviceInfo(
                name = device.deviceName ?: "Unknown USB Device",
                type = LinkType.USB_SERIAL,
                identifier = "${device.vendorId}:${device.productId}",
                baudRate = DEFAULT_BAUD,
                vendorId = device.vendorId,
                productId = device.productId
            )
        }
    }

    /**
     * Discover a device and request permission if needed.
     */
    fun discoverAndConnect(device: UsbDevice) {
        if (usbManager.hasPermission(device)) {
            connect(device)
        } else {
            val intent = PendingIntent.getBroadcast(
                context, 0,
                Intent(ACTION_USB_PERMISSION).setPackage(context.packageName),
                PendingIntent.FLAG_IMMUTABLE
            )
            usbManager.requestPermission(device, intent)
        }
    }

    /**
     * Connect to a USB device and start I/O.
     */
    fun connect(device: UsbDevice, baudRate: Int = DEFAULT_BAUD) {
        _connectionState.value = ConnectionState.CONNECTING
        listener?.onStateChanged(ConnectionState.CONNECTING, LinkType.USB_SERIAL)

        try {
            val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
            val driver = drivers.find { it.device == device }
                ?: UsbSerialProber.getDefaultProber().probeDevice(device)

            if (driver == null || driver.ports.isEmpty()) {
                _connectionState.value = ConnectionState.ERROR
                listener?.onError("No serial driver found for ${device.deviceName}", LinkType.USB_SERIAL)
                return
            }

            val connection = usbManager.openDevice(device)
                ?: run {
                    _connectionState.value = ConnectionState.ERROR
                    listener?.onError("Failed to open USB device", LinkType.USB_SERIAL)
                    return
                }

            serialPort = driver.ports[0].also {
                it.open(connection)
                it.setParameters(baudRate, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            }

            _connectedDevice.value = DeviceInfo(
                name = device.deviceName ?: "USB Serial",
                type = LinkType.USB_SERIAL,
                identifier = "${device.vendorId}:${device.productId}",
                baudRate = baudRate,
                vendorId = device.vendorId,
                productId = device.productId
            )

            // Start I/O manager
            ioManager = SerialInputOutputManager(serialPort, this).apply {
                setReadTimeout(READ_TIMEOUT)
                setWriteTimeout(WRITE_TIMEOUT)
                setReadBufferSize(BUFFER_SIZE)
            }
            executor.submit(ioManager)

            _connectionState.value = ConnectionState.CONNECTED
            listener?.onStateChanged(ConnectionState.CONNECTED, LinkType.USB_SERIAL)
            Log.i(TAG, "Connected to ${device.deviceName} @ ${baudRate} baud")

        } catch (e: IOException) {
            _connectionState.value = ConnectionState.ERROR
            listener?.onError("Connection failed: ${e.message}", LinkType.USB_SERIAL)
            Log.e(TAG, "Connect failed", e)
        }
    }

    /**
     * Send raw bytes to the controller.
     */
    fun send(data: ByteArray) {
        try {
            serialPort?.write(data, WRITE_TIMEOUT)
        } catch (e: IOException) {
            Log.e(TAG, "Write failed", e)
            listener?.onError("Write failed: ${e.message}", LinkType.USB_SERIAL)
        }
    }

    /**
     * Disconnect and clean up.
     */
    fun disconnect() {
        ioManager?.stop()
        ioManager = null
        try {
            serialPort?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Port close error: ${e.message}")
        }
        serialPort = null
        _connectionState.value = ConnectionState.DISCONNECTED
        _connectedDevice.value = null
        listener?.onStateChanged(ConnectionState.DISCONNECTED, LinkType.USB_SERIAL)
    }

    private fun detachIfMatches(device: UsbDevice) {
        if (serialPort?.driver?.device == device) {
            disconnect()
        }
    }

    // ── SerialInputOutputManager.Listener ──

    override fun onNewData(data: ByteArray) {
        listener?.onDataReceived(data, LinkType.USB_SERIAL)
    }

    override fun onRunError(e: Exception) {
        _connectionState.value = ConnectionState.ERROR
        listener?.onError("Serial I/O error: ${e.message}", LinkType.USB_SERIAL)
        disconnect()
    }
}
