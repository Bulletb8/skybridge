package com.omegastratagem.skybridge.model

import com.google.gson.annotations.SerializedName

/**
 * Channel configuration — matches the stock Skydroid RemoteControlSettingItem.
 *
 * Stored as JSON in assets/params.en/*.json in the stock app.
 * Example:
 *   {"index":0,"mapping":11,"min":105,"mid":150,"max":195,"reverse":false,"ooc":150}
 */
data class ChannelConfig(
    var index: Int = 0,
    var mapping: Int = 0,
    var min: Int = 100,
    var mid: Int = 150,
    var max: Int = 200,
    var reverse: Boolean = false,
    var ooc: Int = 150    // Out-of-control (failsafe) value
)

/**
 * Remote control setting profile — matches RemoteControlSetting bean.
 */
data class ControlProfile(
    @SerializedName("id") val id: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("intro") val intro: String = "",
    @SerializedName("remote_control_model") val remoteControlModel: String = "",
    @SerializedName("config") val config: List<ChannelConfig> = emptyList()
)

/**
 * Control type enum — maps to ControlType in the stock app.
 */
enum class ControlType(val displayName: String) {
    STICK("Stick"),
    SWITCH("Switch"),
    KNOB("Knob"),
    SLIDER("Slider");

    companion object {
        fun fromValue(v: Int): ControlType = values().getOrElse(v) { STICK }
    }
}

/**
 * T12 channel mapping — maps physical inputs to channel numbers.
 * Matches T12MapEnum from the stock app.
 */
enum class T12Mapping(val code: String, val displayName: String) {
    CH1("ch1", "Channel 1"),
    CH2("ch2", "Channel 2"),
    CH3("ch3", "Channel 3"),
    CH4("ch4", "Channel 4"),
    CH5("ch5", "Channel 5"),
    CH6("ch6", "Channel 6"),
    CH7("ch7", "Channel 7"),
    CH8("ch8", "Channel 8"),
    CH9("ch9", "Channel 9"),
    CH10("ch10", "Channel 10"),
    CH11("ch11", "Channel 11"),
    CH12("ch12", "Channel 12"),
    CH13("ch13", "Left Dial"),
    CH14("ch14", "Right Dial");

    companion object {
        fun fromCode(code: String): T12Mapping = values().find { it.code == code } ?: CH1
        fun fromInt(value: Int): T12Mapping = values().getOrElse(value - 1) { CH1 }
    }
}

/**
 * T10 channel mapping (for H10 Pro controller).
 */
enum class T10Mapping(val code: String, val displayName: String) {
    CH1("ch1", "Channel 1"),
    CH2("ch2", "Channel 2"),
    CH3("ch3", "Channel 3"),
    CH4("ch4", "Channel 4"),
    CH5("ch5", "Channel 5"),
    CH6("ch6", "Channel 6"),
    CH7("ch7", "Channel 7"),
    CH8("ch8", "Channel 8"),
    CH9("ch9", "Channel 9"),
    CH10("ch10", "Channel 10");

    companion object {
        fun fromCode(code: String): T10Mapping = values().find { it.code == code } ?: CH1
    }
}

/**
 * Default T12 profiles — same as the stock app's JSON files.
 */
object DefaultProfiles {
    fun t12Default() = ControlProfile(
        id = "t12_default",
        name = "T12 Default",
        intro = "Standard 12-channel configuration",
        remoteControlModel = "H12Pro",
        config = listOf(
            ChannelConfig(0, 11, 105, 150, 195, false, 150),
            ChannelConfig(1, 12, 105, 150, 195, false, 150),
            ChannelConfig(2, 10, 105, 150, 195, false, 150),
            ChannelConfig(3, 9, 105, 150, 195, false, 150),
            ChannelConfig(4, 5, 105, 150, 195, true, 130),
            ChannelConfig(5, 7, 105, 150, 195, false, 0),
            ChannelConfig(6, 8, 105, 150, 195, true, 0),
            ChannelConfig(7, 6, 105, 150, 195, true, 0),
            ChannelConfig(8, 1, 105, 150, 195, false, 0),
            ChannelConfig(9, 2, 105, 150, 195, false, 0),
            ChannelConfig(10, 3, 105, 150, 195, false, 0),
            ChannelConfig(11, 4, 105, 150, 195, false, 0)
        )
    )

    fun leftHandThrottle() = ControlProfile(
        id = "t12_left_throttle",
        name = "Left Hand Throttle",
        intro = "Mode 2 — throttle on left stick",
        remoteControlModel = "H12Pro",
        config = listOf(
            ChannelConfig(0, 11, 100, 150, 200, false, 150),
            ChannelConfig(1, 12, 100, 150, 200, false, 150),
            ChannelConfig(2, 10, 100, 150, 200, false, 90),
            ChannelConfig(3, 9, 100, 150, 200, false, 150),
            ChannelConfig(4, 5, 100, 150, 200, false, 0),
            ChannelConfig(5, 6, 100, 150, 200, false, 0),
            ChannelConfig(6, 13, 100, 150, 200, false, 0),
            ChannelConfig(7, 14, 100, 150, 200, false, 0),
            ChannelConfig(8, 1, 100, 150, 200, false, 0),
            ChannelConfig(9, 2, 100, 150, 200, false, 0),
            ChannelConfig(10, 3, 100, 150, 200, false, 0),
            ChannelConfig(11, 4, 100, 150, 200, false, 0)
        )
    )

    fun rightHandThrottle() = ControlProfile(
        id = "t12_right_throttle",
        name = "Right Hand Throttle",
        intro = "Mode 1 — throttle on right stick",
        remoteControlModel = "H12Pro",
        config = listOf(
            ChannelConfig(0, 11, 100, 150, 200, false, 150),
            ChannelConfig(1, 10, 100, 150, 200, true, 150),
            ChannelConfig(2, 12, 100, 150, 200, true, 90),
            ChannelConfig(3, 9, 100, 150, 200, false, 150),
            ChannelConfig(4, 5, 100, 150, 200, false, 0),
            ChannelConfig(5, 6, 100, 150, 200, false, 0),
            ChannelConfig(6, 13, 100, 150, 200, false, 0),
            ChannelConfig(7, 14, 100, 150, 200, false, 0),
            ChannelConfig(8, 1, 100, 150, 200, false, 0),
            ChannelConfig(9, 2, 100, 150, 200, false, 0),
            ChannelConfig(10, 3, 100, 150, 200, false, 0),
            ChannelConfig(11, 4, 100, 150, 200, false, 0)
        )
    )
}
