package com.omegastratagem.skybridge.ui.channel

import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.omegastratagem.skybridge.comm.ConnectionManager
import com.omegastratagem.skybridge.model.ChannelConfig
import com.omegastratagem.skybridge.model.DefaultProfiles
import com.omegastratagem.skybridge.model.ControlProfile

/**
 * Channel configuration screen.
 *
 * Shows all 12 channels with editable:
 *   - Mapping (which physical stick/switch maps to this channel)
 *   - Min/Mid/Max endpoints
 *   - Reverse toggle
 *   - OOC (failsafe) value
 *
 * Includes preset loading (T12 Default, Left Hand, Right Hand) and
 * sends the config to the controller via the Skydroid protocol.
 */
class ChannelConfigActivity : AppCompatActivity() {

    private lateinit var connManager: ConnectionManager
    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: ChannelAdapter
    private lateinit var spinProfile: Spinner
    private lateinit var btnSave: Button
    private lateinit var btnReset: Button

    private var currentProfile: ControlProfile = DefaultProfiles.t12Default()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_channel_config)

        connManager = ConnectionManager(this)

        bindViews()
        setupListeners()
        loadProfile(currentProfile)
    }

    private fun bindViews() {
        recyclerView = findViewById(R.id.recycler_channels)
        spinProfile = findViewById(R.id.spin_profile)
        btnSave = findViewById(R.id.btn_save_config)
        btnReset = findViewById(R.id.btn_reset_config)

        recyclerView.layoutManager = LinearLayoutManager(this)
        adapter = ChannelAdapter(currentProfile.config) { index, config ->
            currentProfile.config[index] = config
        }
        recyclerView.adapter = adapter

        // Profile presets
        spinProfile.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            listOf("T12 Default", "Left Hand Throttle", "Right Hand Throttle")
        )
    }

    private fun setupListeners() {
        spinProfile.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                currentProfile = when (position) {
                    0 -> DefaultProfiles.t12Default()
                    1 -> DefaultProfiles.leftHandThrottle()
                    2 -> DefaultProfiles.rightHandThrottle()
                    else -> DefaultProfiles.t12Default()
                }
                loadProfile(currentProfile)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        btnSave.setOnClickListener {
            connManager.sendChannelConfig(currentProfile)
            Toast.makeText(this, "Config saved to controller", Toast.LENGTH_SHORT).show()
        }

        btnReset.setOnClickListener {
            currentProfile = DefaultProfiles.t12Default()
            loadProfile(currentProfile)
            Toast.makeText(this, "Reset to defaults", Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadProfile(profile: ControlProfile) {
        adapter.updateChannels(profile.config)
    }
}

/**
 * RecyclerView adapter for channel list.
 */
class ChannelAdapter(
    private var channels: List<ChannelConfig>,
    private val onChange: (Int, ChannelConfig) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.ChannelVH>() {

    fun updateChannels(newChannels: List<ChannelConfig>) {
        channels = newChannels
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): ChannelVH {
        val view = android.view.LayoutInflater.from(parent.context)
            .inflate(R.layout.item_channel, parent, false)
        return ChannelVH(view)
    }

    override fun onBindViewHolder(holder: ChannelVH, position: Int) {
        holder.bind(channels[position], position, onChange)
    }

    override fun getItemCount() = channels.size

    class ChannelVH(view: android.view.View) : RecyclerView.ViewHolder(view) {
        private val txtChannel: TextView = view.findViewById(R.id.txt_channel_num)
        private val txtMapping: TextView = view.findViewById(R.id.txt_mapping)
        private val sliderMin: SeekBar = view.findViewById(R.id.slider_min)
        private val sliderMid: SeekBar = view.findViewById(R.id.slider_mid)
        private val sliderMax: SeekBar = view.findViewById(R.id.slider_max)
        private val txtMin: TextView = view.findViewById(R.id.txt_min_val)
        private val txtMid: TextView = view.findViewById(R.id.txt_mid_val)
        private val txtMax: TextView = view.findViewById(R.id.txt_max_val)
        private val chkReverse: CheckBox = view.findViewById(R.id.chk_reverse)
        private val txtOoc: TextView = view.findViewById(R.id.txt_ooc_val)
        private val sliderOoc: SeekBar = view.findViewById(R.id.slider_ooc)

        fun bind(config: ChannelConfig, index: Int, onChange: (Int, ChannelConfig) -> Unit) {
            txtChannel.text = "CH${config.index + 1}"
            txtMapping.text = "Map: ${config.mapping}"

            // SeekBars: 0-255 maps to channel value range
            sliderMin.max = 200
            sliderMin.progress = config.min
            txtMin.text = config.min.toString()

            sliderMid.max = 200
            sliderMid.progress = config.mid
            txtMid.text = config.mid.toString()

            sliderMax.max = 200
            sliderMax.progress = config.max
            txtMax.text = config.max.toString()

            chkReverse.isChecked = config.reverse

            sliderOoc.max = 200
            sliderOoc.progress = config.ooc
            txtOoc.text = config.ooc.toString()

            sliderMin.setOnSeekBarChangeListener(simpleListener { progress ->
                config.min = progress
                txtMin.text = progress.toString()
                onChange(index, config)
            })
            sliderMid.setOnSeekBarChangeListener(simpleListener { progress ->
                config.mid = progress
                txtMid.text = progress.toString()
                onChange(index, config)
            })
            sliderMax.setOnSeekBarChangeListener(simpleListener { progress ->
                config.max = progress
                txtMax.text = progress.toString()
                onChange(index, config)
            })
            sliderOoc.setOnSeekBarChangeListener(simpleListener { progress ->
                config.ooc = progress
                txtOoc.text = progress.toString()
                onChange(index, config)
            })
            chkReverse.setOnCheckedChangeListener { _, isChecked ->
                config.reverse = isChecked
                onChange(index, config)
            }
        }

        private fun simpleListener(onChange: (Int) -> Unit) =
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) onChange(progress)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar) {}
                override fun onStopTrackingTouch(seekBar: SeekBar) {}
            }
    }
}
