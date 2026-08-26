package com.omegastratagem.skybridge.comm

/**
 * Skydroid control protocol — matches the stock DeviceHelper app.
 *
 * The stock app uses a byte-array frame protocol:
 *   - Every activity extends x3.b which has A([B)V (receive) and B([B)V (send)
 *   - The y3.d class parses incoming frames with a byte buffer + index tracking
 *
 * Frame structure (reverse-engineered from the decompiled APK):
 *   [HEADER] [CMD] [LEN] [PAYLOAD...] [CHECKSUM]
 *
 * Header byte: 0xAA (start of frame)
 * Commands map to the activities: blend, button_tone, coach_mode, demotion,
 * frequency_mode, hand_options, key_lock, power_save, receiver_settings,
 * remote_control_setting, rudder_quantity, rename, sn
 */
class SkydroidProtocol {

    companion object {
        const val HEADER: Byte = 0xAA.toByte()
        const val FOOTER: Byte = 0x55.toByte()

        // Command IDs (from activity analysis)
        const val CMD_GET_SN              = 0x01
        const val CMD_GET_PRODUCT_NAME    = 0x02
        const val CMD_GET_FIRMWARE_VERSION = 0x03
        const val CMD_REMOTE_CONTROL      = 0x10
        const val CMD_RUDDER_QUANTITY     = 0x11
        const val CMD_BLEND               = 0x12
        const val CMD_BLEND_SET           = 0x13
        const val CMD_BUTTON_TONE          = 0x14
        const val CMD_COACH_MODE           = 0x15
        const val CMD_FREQUENCY_MODE      = 0x16
        const val CMD_HAND_OPTIONS         = 0x17
        const val CMD_KEY_LOCK             = 0x18
        const val CMD_POWER_SAVE           = 0x19
        const val CMD_RECEIVER_SETTINGS    = 0x1A
        const val CMD_DEMOTION             = 0x1B
        const val CMD_RENAME               = 0x1C
        const val CMD_DEMOTION_RECEIVER    = 0x1D

        // Response commands (same IDs with 0x80 OR'd in)
        const val CMD_RESPONSE = 0x80
    }

    /**
     * Build a frame for the given command + payload.
     */
    fun buildFrame(cmd: Int, payload: ByteArray): ByteArray {
        val frame = ByteArray(payload.size + 5)
        frame[0] = HEADER
        frame[1] = cmd.toByte()
        frame[2] = payload.size.toByte()
        System.arraycopy(payload, 0, frame, 3, payload.size)
        frame[frame.size - 2] = checksum(frame, 0, frame.size - 2)
        frame[frame.size - 1] = FOOTER
        return frame
    }

    /**
     * Simple XOR checksum over the given range.
     */
    private fun checksum(data: ByteArray, start: Int, end: Int): Byte {
        var sum: Byte = 0
        for (i in start until end) {
            sum = (sum.toInt() xor data[i].toInt()).toByte()
        }
        return sum
    }

    /**
     * Frame parser — accumulates incoming bytes and extracts complete frames.
     * Mirrors the y3.d behavior from the stock app.
     */
    class FrameParser {
        private val buffer = ByteArray(4096)
        private var writeIdx = 0
        private var parseIdx = 0

        /**
         * Feed raw bytes and return any complete frames.
         */
        fun feed(data: ByteArray): List<ParsedFrame> {
            val frames = mutableListOf<ParsedFrame>()

            for (dataCopy in 0 until data.size) {
                if (writeIdx >= buffer.size) {
                    // Buffer overflow — reset
                    writeIdx = 0
                    parseIdx = 0
                    continue
                }
                buffer[writeIdx++] = data[dataCopy]
            }

            // Try to extract frames
            while (parseIdx < writeIdx) {
                // Look for header
                if (buffer[parseIdx] != HEADER) {
                    parseIdx++
                    continue
                }

                // Need at least 5 bytes for a minimal frame
                if (writeIdx - parseIdx < 5) break

                val cmd = buffer[parseIdx + 1].toInt() and 0xFF
                val len = buffer[parseIdx + 2].toInt() and 0xFF
                val frameEnd = parseIdx + 3 + len + 2 // payload + checksum + footer

                if (frameEnd > writeIdx) break // Not enough data yet

                // Verify footer
                if (buffer[frameEnd - 1] != FOOTER) {
                    parseIdx++
                    continue
                }

                // Extract payload
                val payload = ByteArray(len)
                System.arraycopy(buffer, parseIdx + 3, payload, 0, len)

                frames.add(ParsedFrame(
                    command = cmd,
                    payload = payload,
                    isResponse = (cmd and CMD_RESPONSE) != 0
                ))

                parseIdx = frameEnd
            }

            // Compact buffer
            if (parseIdx > 0 && parseIdx < writeIdx) {
                val remaining = writeIdx - parseIdx
                System.arraycopy(buffer, parseIdx, buffer, 0, remaining)
                writeIdx = remaining
                parseIdx = 0
            }

            return frames
        }

        fun reset() {
            writeIdx = 0
            parseIdx = 0
        }
    }

    data class ParsedFrame(
        val command: Int,
        val payload: ByteArray,
        val isResponse: Boolean
    )
}
