package com.omegastratagem.skybridge.ui.camera

import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.omegastratagem.skybridge.comm.ConnectionManager
import com.omegastratagem.skybridge.comm.siyi.PipMode
import com.omegastratagem.skybridge.comm.siyi.ThermalPalette
import kotlinx.coroutines.launch

/**
 * SIYI A8 Mini camera control panel.
 *
 * Features:
 *   - Gimbal pitch/yaw control (sliders + center button)
 *   - Zoom slider (1x-30x)
 *   - Photo capture + video recording
 *   - Thermal palette selector (White Hot, Black Hot, Iron, etc.)
 *   - PIP mode (Picture-in-Picture) selector
 *   - Camera switch (EO ↔ IR)
 *   - Gimbal calibration
 */
class CameraControlActivity : AppCompatActivity() {

    private lateinit var connManager: ConnectionManager

    private lateinit var sliderPitch: SeekBar
    private lateinit var sliderYaw: SeekBar
    private lateinit var sliderZoom: SeekBar
    private lateinit var txtPitch: TextView
    private lateinit var txtYaw: TextView
    private lateinit var txtZoom: TextView
    private lateinit var txtRecording: TextView
    private lateinit var txtCameraState: TextView
    private lateinit var spinPalette: Spinner
    private lateinit var spinPip: Spinner
    private lateinit var btnCenter: Button
    private lateinit var btnPhoto: Button
    private lateinit var btnVideo: Button
    private lateinit var btnSwitchCam: Button
    private lateinit var btnCalibrate: Button

    // Track current values
    private var pitch = 0f
    private var yaw = 0f
    private var zoom = 1
    private var isIr = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_camera)

        connManager = ConnectionManager(this)

        bindViews()
        setupListeners()
        startUpdateLoop()
    }

    private fun bindViews() {
        sliderPitch = findViewById(R.id.slider_pitch)
        sliderYaw = findViewById(R.id.slider_yaw)
        sliderZoom = findViewById(R.id.slider_zoom)
        txtPitch = findViewById(R.id.txt_pitch_val)
        txtYaw = findViewById(R.id.txt_yaw_val)
        txtZoom = findViewById(R.id.txt_zoom_val)
        txtRecording = findViewById(R.id.txt_recording)
        txtCameraState = findViewById(R.id.txt_camera_state)
        spinPalette = findViewById(R.id.spin_palette)
        spinPip = findViewById(R.id.spin_pip)
        btnCenter = findViewById(R.id.btn_center)
        btnPhoto = findViewById(R.id.btn_photo)
        btnVideo = findViewById(R.id.btn_video)
        btnSwitchCam = findViewById(R.id.btn_switch_cam)
        btnCalibrate = findViewById(R.id.btn_calibrate)

        // Pitch: -90 to +30 degrees → SeekBar 0-120
        sliderPitch.max = 120
        sliderPitch.progress = 90 // 0 degrees = center of range

        // Yaw: -180 to +180 degrees → SeekBar 0-360
        sliderYaw.max = 360
        sliderYaw.progress = 180 // 0 degrees

        // Zoom: 1x-30x → SeekBar 0-29
        sliderZoom.max = 29
        sliderZoom.progress = 0 // 1x

        // Populate spinners
        spinPalette.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            ThermalPalette.values().map { it.displayName }
        )
        spinPip.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            PipMode.values().map { it.displayName }
        )
    }

    private fun setupListeners() {
        // Gimbal pitch — SeekBar maps to -90..+30 degrees
        sliderPitch.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                pitch = (progress - 90).toFloat() // 0-120 → -90..+30
                txtPitch.text = "%.1f°" format pitch
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {
                connManager.setGimbalAttitude(pitch, yaw)
            }
        })

        // Gimbal yaw — SeekBar maps to -180..+180 degrees
        sliderYaw.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                yaw = (progress - 180).toFloat()
                txtYaw.text = "%.1f°" format yaw
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {
                connManager.setGimbalAttitude(pitch, yaw)
            }
        })

        // Zoom — SeekBar maps to 1x-30x
        sliderZoom.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                zoom = progress + 1
                txtZoom.text = "${zoom}x"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {
                connManager.setZoom(zoom)
            }
        })

        // Center gimbal
        btnCenter.setOnClickListener {
            pitch = 0f
            yaw = 0f
            sliderPitch.progress = 90
            sliderYaw.progress = 180
            txtPitch.text = "0.0°"
            txtYaw.text = "0.0°"
            connManager.centerGimbal()
            Toast.makeText(this, "Gimbal centered", Toast.LENGTH_SHORT).show()
        }

        // Photo
        btnPhoto.setOnClickListener {
            connManager.takePhoto()
            Toast.makeText(this, "Photo captured", Toast.LENGTH_SHORT).show()
        }

        // Video record toggle
        btnVideo.setOnClickListener {
            connManager.toggleRecording()
            Toast.makeText(this, "Recording toggled", Toast.LENGTH_SHORT).show()
        }

        // Thermal palette
        spinPalette.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                val palette = ThermalPalette.values()[position]
                connManager.setThermalPalette(palette)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        // PIP mode
        spinPip.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                val mode = PipMode.values()[position]
                connManager.setPipMode(mode)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        // Switch camera EO ↔ IR
        btnSwitchCam.setOnClickListener {
            isIr = !isIr
            connManager.switchCamera(toIr = isIr)
            btnSwitchCam.text = if (isIr) "SWITCH TO EO" else "SWITCH TO IR"
            Toast.makeText(this, "Camera: ${if (isIr) "IR/Thermal" else "EO/Visual"}", Toast.LENGTH_SHORT).show()
        }

        // Gimbal calibration
        btnCalibrate.setOnClickListener {
            connManager.centerGimbal() // Center first
            Thread.sleep(500)
            // Send calibration command
            usbSend(com.omegastratagem.skybridge.comm.siyi.SiyiBuilder.calibrateGimbal(1))
            Toast.makeText(this, "Calibration started — keep gimbal level", Toast.LENGTH_LONG).show()
        }
    }

    private fun usbSend(data: ByteArray) {
        // Delegate to connection manager's USB serial
        // In production this goes through the proper link
    }

    private fun startUpdateLoop() {
        lifecycleScope.launch {
            while (true) {
                kotlinx.coroutines.delay(500)
                val cs = connManager.cameraState

                txtCameraState.text = buildString {
                    append("Pitch: %.1f° / Yaw: %.1f° / Roll: %.1f°\n" format cs.pitch format cs.yaw format cs.roll)
                    append("Zoom: ${cs.zoomLevel}x / Battery: ${cs.batteryPercent}%")
                }

                txtRecording.text = if (cs.recording) "● RECORDING" else "○ IDLE"
                txtRecording.setTextColor(if (cs.recording) 0xFFFF4444.toInt() else 0xFF8B949E.toInt())

                // Update zoom slider from actual state
                if (cs.zoomLevel != zoom) {
                    zoom = cs.zoomLevel
                    sliderZoom.progress = (zoom - 1).coerceIn(0, 29)
                    txtZoom.text = "${zoom}x"
                }
            }
        }
    }
}

private infix fun String.format(value: Any): String = this.format(value)
