package com.omegastratagem.skybridge.ui.bridge

import android.content.Intent
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import com.omegastratagem.skybridge.comm.bridge.BridgeService

/**
 * PC Bridge configuration screen.
 *
 * Lets the user:
 *   - Choose bridge mode (UDP broadcast, TCP server, or both)
 *   - Set the target PC IP for UDP
 *   - Configure port mapping (MAVLink, camera, raw, control)
 *   - Start/stop the bridge service
 *   - See connected clients
 */
class PcBridgeActivity : AppCompatActivity() {

    private lateinit var spinMode: Spinner
    private lateinit var edtPcIp: EditText
    private lateinit var edtMavlinkPort: EditText
    private lateinit var edtCameraPort: EditText
    private lateinit var edtTcpPort: EditText
    private lateinit var btnStart: Button
    private lateinit var btnStop: Button
    private lateinit var txtStatus: TextView
    private lateinit var chkFilterMavlink: CheckBox
    private lateinit var chkFilterCamera: CheckBox
    private lateinit var chkFilterRaw: CheckBox

    private var bridgeRunning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_bridge)

        bindViews()
        setupListeners()
    }

    private fun bindViews() {
        spinMode = findViewById(R.id.spin_mode)
        edtPcIp = findViewById(R.id.edt_pc_ip)
        edtMavlinkPort = findViewById(R.id.edt_mavlink_port)
        edtCameraPort = findViewById(R.id.edt_camera_port)
        edtTcpPort = findViewById(R.id.edt_tcp_port)
        btnStart = findViewById(R.id.btn_start_bridge)
        btnStop = findViewById(R.id.btn_stop_bridge)
        txtStatus = findViewById(R.id.txt_bridge_status)
        chkFilterMavlink = findViewById(R.id.chk_filter_mavlink)
        chkFilterCamera = findViewById(R.id.chk_filter_camera)
        chkFilterRaw = findViewById(R.id.chk_filter_raw)

        // Populate bridge mode spinner
        spinMode.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            listOf("UDP Broadcast", "TCP Server", "Both (UDP + TCP)")
        )

        // Default values
        edtMavlinkPort.setText(BridgeService.DEFAULT_MAVLINK_PORT.toString())
        edtCameraPort.setText(BridgeService.DEFAULT_CAMERA_PORT.toString())
        edtTcpPort.setText(BridgeService.DEFAULT_TCP_PORT.toString())
    }

    private fun setupListeners() {
        btnStart.setOnClickListener {
            val mode = when (spinMode.selectedItemPosition) {
                0 -> BridgeService.BridgeMode.UDP
                1 -> BridgeService.BridgeMode.TCP
                2 -> BridgeService.BridgeMode.BOTH
                else -> BridgeService.BridgeMode.UDP
            }

            val intent = Intent(this, BridgeService::class.java).apply {
                action = BridgeService.ACTION_START
                putExtra(BridgeService.EXTRA_MODE, mode.ordinal)
                putExtra(BridgeService.EXTRA_PC_IP, edtPcIp.text.toString())
                putExtra(BridgeService.EXTRA_MAVLINK_PORT,
                    edtMavlinkPort.text.toString().toIntOrNull() ?: BridgeService.DEFAULT_MAVLINK_PORT)
                putExtra(BridgeService.EXTRA_TCP_PORT,
                    edtTcpPort.text.toString().toIntOrNull() ?: BridgeService.DEFAULT_TCP_PORT)
            }
            startForegroundService(intent)
            bridgeRunning = true
            updateStatus()
            Toast.makeText(this, "Bridge started", Toast.LENGTH_SHORT).show()
        }

        btnStop.setOnClickListener {
            val intent = Intent(this, BridgeService::class.java).apply {
                action = BridgeService.ACTION_STOP
            }
            startService(intent)
            bridgeRunning = false
            updateStatus()
            Toast.makeText(this, "Bridge stopped", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateStatus() {
        txtStatus.text = if (bridgeRunning) {
            "● BRIDGE ACTIVE\nMode: ${spinMode.selectedItem}\n" +
            "MAVLink: ${edtMavlinkPort.text}\n" +
            "Camera: ${edtCameraPort.text}\n" +
            "TCP: ${edtTcpPort.text}"
        } else {
            "○ BRIDGE OFFLINE"
        }
        txtStatus.setTextColor(if (bridgeRunning) 0xFF00FF41.toInt() else 0xFF8B949E.toInt())
    }
}
