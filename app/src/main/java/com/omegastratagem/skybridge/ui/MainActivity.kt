package com.omegastratagem.skybridge.ui

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.omegastratagem.skybridge.R
import com.omegastratagem.skybridge.comm.ConnectionManager
import com.omegastratagem.skybridge.comm.bridge.BridgeService
import com.omegastratagem.skybridge.ui.channel.ChannelConfigActivity
import com.omegastratagem.skybridge.ui.pixhawk.PixhawkActivity
import com.omegastratagem.skybridge.ui.camera.CameraControlActivity
import com.omegastratagem.skybridge.ui.bridge.PcBridgeActivity
import kotlinx.coroutines.launch

/**
 * Main dashboard — shows connection status for all three links and
 * provides navigation to each subsystem.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var connManager: ConnectionManager

    // UI elements
    private lateinit var txtControllerStatus: TextView
    private lateinit var txtPixhawkStatus: TextView
    private lateinit var txtCameraStatus: TextView
    private lateinit var txtFlightMode: TextView
    private lateinit var txtBattery: TextView
    private lateinit var txtAltitude: TextView
    private lateinit var txtGpsFix: TextView
    private lateinit var txtZoom: TextView
    private lateinit var txtRecording: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        connManager = ConnectionManager(this)

        bindViews()
        observeState()
        startConnectionLoop()
    }

    private fun bindViews() {
        txtControllerStatus = findViewById(R.id.txt_controller_status)
        txtPixhawkStatus = findViewById(R.id.txt_pixhawk_status)
        txtCameraStatus = findViewById(R.id.txt_camera_status)
        txtFlightMode = findViewById(R.id.txt_flight_mode)
        txtBattery = findViewById(R.id.txt_battery)
        txtAltitude = findViewById(R.id.txt_altitude)
        txtGpsFix = findViewById(R.id.txt_gps_fix)
        txtZoom = findViewById(R.id.txt_zoom)
        txtRecording = findViewById(R.id.txt_recording)

        // Navigation buttons
        findViewById<android.widget.Button>(R.id.btn_channel_config).setOnClickListener {
            startActivity(Intent(this, ChannelConfigActivity::class.java))
        }
        findViewById<android.widget.Button>(R.id.btn_pixhawk).setOnClickListener {
            startActivity(Intent(this, PixhawkActivity::class.java))
        }
        findViewById<android.widget.Button>(R.id.btn_camera).setOnClickListener {
            startActivity(Intent(this, CameraControlActivity::class.java))
        }
        findViewById<android.widget.Button>(R.id.btn_bridge).setOnClickListener {
            startActivity(Intent(this, PcBridgeActivity::class.java))
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            connManager.controllerConnected.collect { connected ->
                txtControllerStatus.text = if (connected) "● CONNECTED" else "○ DISCONNECTED"
                txtControllerStatus.setTextColor(
                    if (connected) 0xFF00FF41.toInt() else 0xFF8B949E.toInt()
                )
            }
        }

        lifecycleScope.launch {
            connManager.pixhawkConnected.collect { connected ->
                txtPixhawkStatus.text = if (connected) "● CONNECTED" else "○ DISCONNECTED"
                txtPixhawkStatus.setTextColor(
                    if (connected) 0xFF00FF41.toInt() else 0xFF8B949E.toInt()
                )
            }
        }

        lifecycleScope.launch {
            connManager.cameraConnected.collect { connected ->
                txtCameraStatus.text = if (connected) "● CONNECTED" else "○ DISCONNECTED"
                txtCameraStatus.setTextColor(
                    if (connected) 0xFF00FF41.toInt() else 0xFF8B949E.toInt()
                )
            }
        }
    }

    /**
     * Periodic loop — updates flight data display and sends heartbeats.
     */
    private fun startConnectionLoop() {
        lifecycleScope.launch {
            while (true) {
                kotlinx.coroutines.delay(500) // 2Hz UI update

                val fd = connManager.flightData
                if (fd.connected) {
                    txtFlightMode.text = fd.mode
                    txtBattery.text = "%.1fV %d%%".format(fd.batteryVoltage, fd.batteryRemaining)
                    txtAltitude.text = "%.1fm".format(fd.relativeAlt)
                    txtGpsFix.text = "GPS: %d (%d sat)".format(fd.gpsFix, fd.gpsSatellites)
                }

                val cs = connManager.cameraState
                if (cs.connected) {
                    txtZoom.text = "${cs.zoomLevel}x"
                    txtRecording.text = if (cs.recording) "● REC" else "○ IDLE"
                }

                // Send heartbeat to keep Pixhawk GCS link alive
                if (connManager.controllerConnected.value) {
                    connManager.sendHeartbeat()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        connManager.start()
    }

    override fun onPause() {
        super.onPause()
        connManager.stop()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_channel_config -> {
                startActivity(Intent(this, ChannelConfigActivity::class.java))
                true
            }
            R.id.action_pixhawk -> {
                startActivity(Intent(this, PixhawkActivity::class.java))
                true
            }
            R.id.action_camera -> {
                startActivity(Intent(this, CameraControlActivity::class.java))
                true
            }
            R.id.action_bridge -> {
                startActivity(Intent(this, PcBridgeActivity::class.java))
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }
}
