package com.omegastratagem.skybridge.ui.pixhawk

import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.omegastratagem.skybridge.comm.ConnectionManager
import com.omegastratagem.skybridge.comm.mavlink.*
import kotlinx.coroutines.launch

/**
 * Pixhawk 6C control panel.
 *
 * Features:
 *   - Stream rate presets (Light/Normal/Heavy/Custom) — one tap
 *   - Flight mode quick-switch (RTL, AUTO, LOITER, GUIDED, MANUAL)
 *   - Arm/Disarm
 *   - Live attitude display (roll, pitch, yaw)
 *   - Battery, GPS, altitude readouts
 *   - Failsafe status
 */
class PixhawkActivity : AppCompatActivity() {

    private lateinit var connManager: ConnectionManager

    private lateinit var txtMode: TextView
    private lateinit var txtArmed: TextView
    private lateinit var txtRoll: TextView
    private lateinit var txtPitch: TextView
    private lateinit var txtYaw: TextView
    private lateinit var txtAlt: TextView
    private lateinit var txtBattery: TextView
    private lateinit var txtGps: TextView
    private lateinit var txtGroundSpeed: TextView
    private lateinit var txtAirSpeed: TextView
    private lateinit var txtClimb: TextView
    private lateinit var txtStatus: TextView
    private lateinit var spinStreamPreset: Spinner
    private lateinit var btnApplyPreset: Button
    private lateinit var btnArm: Button
    private lateinit var btnDisarm: Button
    private lateinit var btnRtl: Button
    private lateinit var btnAuto: Button
    private lateinit var btnLoiter: Button
    private lateinit var btnGuided: Button
    private lateinit var btnManual: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pixhawk)

        connManager = (application as com.omegastratagem.skybridge.SkyBridgeApp)
            .let { ConnectionManager(this) }

        bindViews()
        setupListeners()
        startUpdateLoop()
    }

    private fun bindViews() {
        txtMode = findViewById(R.id.txt_mode)
        txtArmed = findViewById(R.id.txt_armed)
        txtRoll = findViewById(R.id.txt_roll)
        txtPitch = findViewById(R.id.txt_pitch)
        txtYaw = findViewById(R.id.txt_yaw)
        txtAlt = findViewById(R.id.txt_alt)
        txtBattery = findViewById(R.id.txt_battery)
        txtGps = findViewById(R.id.txt_gps)
        txtGroundSpeed = findViewById(R.id.txt_ground_speed)
        txtAirSpeed = findViewById(R.id.txt_air_speed)
        txtClimb = findViewById(R.id.txt_climb)
        txtStatus = findViewById(R.id.txt_status_text)
        spinStreamPreset = findViewById(R.id.spin_stream_preset)
        btnApplyPreset = findViewById(R.id.btn_apply_preset)
        btnArm = findViewById(R.id.btn_arm)
        btnDisarm = findViewById(R.id.btn_disarm)
        btnRtl = findViewById(R.id.btn_rtl)
        btnAuto = findViewById(R.id.btn_auto)
        btnLoiter = findViewById(R.id.btn_loiter)
        btnGuided = findViewById(R.id.btn_guided)
        btnManual = findViewById(R.id.btn_manual)

        // Populate stream preset spinner
        val presets = StreamPreset.values().map { it.displayName }
        spinStreamPreset.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, presets)
        spinStreamPreset.setSelection(1) // Normal
    }

    private fun setupListeners() {
        btnApplyPreset.setOnClickListener {
            val presetName = spinStreamPreset.selectedItem.toString()
            val preset = StreamPreset.fromName(presetName)
            connManager.configurePixhawkStreams(preset)
            Toast.makeText(this, "Streams: ${preset.displayName}", Toast.LENGTH_SHORT).show()
        }

        btnArm.setOnClickListener {
            connManager.armDisarm(true)
            Toast.makeText(this, "ARM command sent", Toast.LENGTH_SHORT).show()
        }

        btnDisarm.setOnClickListener {
            connManager.armDisarm(false)
            Toast.makeText(this, "DISARM command sent", Toast.LENGTH_SHORT).show()
        }

        btnRtl.setOnClickListener { connManager.setFlightMode(PLANE_MODE_RTL); Toast.makeText(this, "RTL", Toast.LENGTH_SHORT).show() }
        btnAuto.setOnClickListener { connManager.setFlightMode(PLANE_MODE_AUTO); Toast.makeText(this, "AUTO", Toast.LENGTH_SHORT).show() }
        btnLoiter.setOnClickListener { connManager.setFlightMode(PLANE_MODE_LOITER); Toast.makeText(this, "LOITER", Toast.LENGTH_SHORT).show() }
        btnGuided.setOnClickListener { connManager.setFlightMode(PLANE_MODE_GUIDED); Toast.makeText(this, "GUIDED", Toast.LENGTH_SHORT).show() }
        btnManual.setOnClickListener { connManager.setFlightMode(PLANE_MODE_MANUAL); Toast.makeText(this, "MANUAL", Toast.LENGTH_SHORT).show() }
    }

    private fun startUpdateLoop() {
        lifecycleScope.launch {
            while (true) {
                kotlinx.coroutines.delay(200) // 5Hz update
                val fd = connManager.flightData

                txtMode.text = fd.mode
                txtArmed.text = if (fd.armed) "● ARMED" else "○ DISARMED"
                txtArmed.setTextColor(if (fd.armed) 0xFFFF4444.toInt() else 0xFF8B949E.toInt())
                txtRoll.text = "%.1f°" format fd.roll
                txtPitch.text = "%.1f°" format fd.pitch
                txtYaw.text = "%.1f°" format fd.yaw
                txtAlt.text = "%.1fm" format fd.relativeAlt
                txtBattery.text = "%.1fV (%d%%)" format fd.batteryVoltage format fd.batteryRemaining
                txtGps.text = "Fix:%d Sats:%d" format fd.gpsFix format fd.gpsSatellites
                txtGroundSpeed.text = "%.1fm/s" format fd.groundSpeed
                txtAirSpeed.text = "%.1fm/s" format fd.airSpeed
                txtClimb.text = "%.1fm/s" format fd.climbRate
                txtStatus.text = fd.statusText

                // Color battery low
                txtBattery.setTextColor(
                    when {
                        fd.batteryRemaining <= 20 -> 0xFFFF4444.toInt()
                        fd.batteryRemaining <= 40 -> 0xFFFFAA00.toInt()
                        else -> 0xFF00FF41.toInt()
                    }
                )
            }
        }
    }
}

// Extension for cleaner formatting
private infix fun String.format(value: Any): String = this.format(value)
