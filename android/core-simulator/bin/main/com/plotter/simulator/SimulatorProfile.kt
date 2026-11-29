package com.plotter.simulator

import com.plotter.protocol.FeatureFlags
import com.plotter.protocol.PairingQrParser
import com.plotter.protocol.PlotterAuth
import com.plotter.protocol.ProtocolContract

enum class FirmwareProfile(val authRequired: Boolean) {
    CORE(false),
    FULL(true)
}

data class SimulatorSettings(
    val profile: FirmwareProfile = FirmwareProfile.CORE,
    val deviceName: String = "cnc-plotter",
    val fwVersion: Long = 0x00020000L,
    val ipAddress: String = "192.168.4.1",
    val port: Int = ProtocolContract.DEFAULT_PORT,
    val secretHex: String = "A8F4B92C11E03D7A9C44B20F6E81A5C3",
    val littleFsCapacityBytes: Long = 1_048_576L,
    val littleFsMounted: Boolean = true,
    val freeHeapBytes: Long = 245_760L,
    val initialBootId: Long = 0x10203040L,
    val enableBiArc: Boolean = false
) {
    fun featureFlags(): Int {
        var flags = FeatureFlags.FW_BACKLASH or FeatureFlags.WIFI_PROV or FeatureFlags.CHIPTUNE
        if (profile == FirmwareProfile.FULL) {
            flags = flags or FeatureFlags.AUTH_REQUIRED or FeatureFlags.TFT_HUD or FeatureFlags.KEYPAD
        }
        if (littleFsMounted) {
            flags = flags or FeatureFlags.LITTLEFS
        }
        if (enableBiArc) {
            flags = flags or FeatureFlags.BI_ARC
        }
        return flags
    }

    fun secretBytes(): ByteArray = requireNotNull(PlotterAuth.parseHexSecret(secretHex))

    fun pairingQrPayload(): String = PairingQrParser.format(ipAddress, port, secretBytes())
}

enum class ChiptuneMelody(val id: Int) {
    STARTUP_CHIME(0),
    JOB_COMPLETE(1),
    ALERT_ERROR(2);

    companion object {
        private val byId = entries.associateBy { it.id }
        fun fromId(id: Int): ChiptuneMelody? = byId[id]
    }
}

data class ChiptuneEvent(
    val melodyId: Int,
    val timestampMs: Long
)

data class HttpSimResponse(
    val statusCode: Int,
    val bodyJson: String
)