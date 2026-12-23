package app.ruslin.cooler.core

import androidx.compose.runtime.Immutable

enum class CoolerMode(val code: Int, val label: String) {
    L1(0x11, "L1"),
    L2(0x12, "L2"),
    L3(0x13, "L3"),
    AI(0x14, "AI"),
    CUSTOM(0x15, "Tùy chỉnh");

    companion object {
        fun fromCode(code: Int): CoolerMode = entries.firstOrNull { it.code == code } ?: L3
    }
}

enum class LedMode(val code: Int, val label: String, val supportsColor: Boolean) {
    RAINBOW(1, "Cầu vồng", false),
    MONEY(2, "Tài lộc", false),
    TROPHY(3, "Chiến thắng", true),
    SLIDE(4, "Trượt sóng", false),
    BREATH(5, "Đèn thở", true),
    MONO(6, "Đơn sắc", true);

    companion object {
        fun fromCode(code: Int): LedMode = entries.firstOrNull { it.code == code } ?: RAINBOW
    }
}

@Immutable
data class CoolerStatus(
    val powerOn: Boolean = false,
    val mode: CoolerMode = CoolerMode.L3,
    val tempC: Int = 0,
    val fanPct: Int = 50,
    val voltageDv: Int = 0,
    val watts: Int = 0,
) {
    val voltageVolts: Float get() = voltageDv / 10f
    val isPdFastPower: Boolean get() = voltageDv >= 70
}

@Immutable
data class LedState(
    val brightness: Int = 100,
    val mode: LedMode = LedMode.RAINBOW,
    val speed: Int = 0x32,
    val r: Int = 0x38,
    val g: Int = 0xBD,
    val b: Int = 0xF8,
) {
    val isDndOff: Boolean get() = brightness == 0
}

@Immutable
data class PhoneThermalState(
    val batteryTempDc: Int = 0,
    val socTempDc: Int = 0,
) {
    val batteryTempC: Float get() = batteryTempDc / 10f
    val socTempC: Float get() = socTempDc / 10f
    val maxTempDc: Int get() = maxOf(batteryTempDc, socTempDc)
}

@Immutable
data class SmartGuardConfig(
    val enabled: Boolean = false,
    val targetPhoneC: Int = 36,
    val antiCondensation: Boolean = true,
)

@Immutable
data class ScannedCoolerDevice(
    val name: String,
    val address: String,
    val rssi: Int,
)

enum class ConnectionState {
    DISCONNECTED,
    SCANNING,
    CONNECTING,
    CONNECTED,
}

@Immutable
data class CoolerUiState(
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val status: CoolerStatus = CoolerStatus(),
    val led: LedState = LedState(),
    val phoneThermal: PhoneThermalState = PhoneThermalState(),
    val smartGuard: SmartGuardConfig = SmartGuardConfig(),
    val rememberLastSetup: Boolean = true,
    val coolerHistory: List<Int> = emptyList(),
    val phoneHistoryDc: List<Int> = emptyList(),
    val scannedDevices: List<ScannedCoolerDevice> = emptyList(),
    val lastError: String? = null,
)

sealed interface DecodedBlePacket {
    data class Status(val status: CoolerStatus) : DecodedBlePacket
    data class Led(val led: LedState) : DecodedBlePacket
    data class Ack(val cmd: Int, val status: Int) : DecodedBlePacket
}

data class SmartControlDecision(
    val shouldApply: Boolean,
    val targetMode: CoolerMode,
    val targetFanPct: Int,
)

/**
 * Type-safe Kotlin bridge to the native Rust `libcooler_core.so` library.
 */
object CoolerNative {
    init {
        System.loadLibrary("cooler_core")
    }

    private external fun nativeParseDeviceId(name: String): ByteArray?
    private external fun nativeBuildPollStatus(devId: ByteArray, seq: Int, ts: Int): ByteArray?
    private external fun nativeBuildPollLed(devId: ByteArray, seq: Int, ts: Int): ByteArray?
    private external fun nativeBuildSetPower(devId: ByteArray, seq: Int, ts: Int, on: Boolean): ByteArray?
    private external fun nativeBuildSetMode(devId: ByteArray, seq: Int, ts: Int, mode: Int): ByteArray?
    private external fun nativeBuildSetFan(devId: ByteArray, seq: Int, ts: Int, fanPct: Int): ByteArray?
    private external fun nativeBuildSetLed(
        devId: ByteArray,
        seq: Int,
        ts: Int,
        brightness: Int,
        ledMode: Int,
        speed: Int,
        r: Int,
        g: Int,
        b: Int,
    ): ByteArray?

    private external fun nativeDecodeFrame(frame: ByteArray): IntArray
    private external fun nativeReadPhoneTemps(): IntArray
    private external fun nativePushTempSample(coolerTempC: Int, phoneTempDc: Int)
    private external fun nativeClearTempHistory()
    private external fun nativeGetCoolerHistory(): IntArray
    private external fun nativeGetPhoneHistory(): IntArray
    private external fun nativeEvaluateSmartControl(
        phoneTempDc: Int,
        coolerTempC: Int,
        targetPhoneC: Int,
        antiCondensation: Boolean,
        nowMs: Long,
    ): IntArray

    private external fun nativeResetSmartControl()
    private external fun nativeHsvToRgb(hue: Float, sat: Float, value: Float): Int
    private external fun nativeRgbToHsv(r: Int, g: Int, b: Int): FloatArray

    fun parseDeviceId(name: String): ByteArray? = nativeParseDeviceId(name)

    fun buildPollStatus(devId: ByteArray, seq: Int, ts: Int): ByteArray =
        nativeBuildPollStatus(devId, seq, ts) ?: ByteArray(0)

    fun buildPollLed(devId: ByteArray, seq: Int, ts: Int): ByteArray =
        nativeBuildPollLed(devId, seq, ts) ?: ByteArray(0)

    fun buildSetPower(devId: ByteArray, seq: Int, ts: Int, on: Boolean): ByteArray =
        nativeBuildSetPower(devId, seq, ts, on) ?: ByteArray(0)

    fun buildSetMode(devId: ByteArray, seq: Int, ts: Int, mode: CoolerMode): ByteArray =
        nativeBuildSetMode(devId, seq, ts, mode.code) ?: ByteArray(0)

    fun buildSetFan(devId: ByteArray, seq: Int, ts: Int, fanPct: Int): ByteArray =
        nativeBuildSetFan(devId, seq, ts, fanPct.coerceIn(0, 100)) ?: ByteArray(0)

    fun buildSetLed(
        devId: ByteArray,
        seq: Int,
        ts: Int,
        brightness: Int,
        ledMode: LedMode,
        speed: Int,
        r: Int,
        g: Int,
        b: Int,
    ): ByteArray = nativeBuildSetLed(
        devId,
        seq,
        ts,
        brightness.coerceIn(0, 100),
        ledMode.code,
        speed,
        r.coerceIn(0, 255),
        g.coerceIn(0, 255),
        b.coerceIn(0, 255),
    ) ?: ByteArray(0)

    fun decodeFrame(frame: ByteArray): DecodedBlePacket? {
        val out = nativeDecodeFrame(frame)
        if (out.isEmpty()) return null
        return when (out[0]) {
            0xB1 -> if (out.size >= 7) {
                DecodedBlePacket.Status(
                    CoolerStatus(
                        powerOn = out[1] != 0,
                        mode = CoolerMode.fromCode(out[2]),
                        tempC = out[3],
                        fanPct = out[4],
                        voltageDv = out[5],
                        watts = out[6],
                    ),
                )
            } else null

            0xB9 -> if (out.size >= 7) {
                DecodedBlePacket.Led(
                    LedState(
                        brightness = out[1],
                        mode = LedMode.fromCode(out[2]),
                        speed = out[3],
                        r = out[4],
                        g = out[5],
                        b = out[6],
                    ),
                )
            } else null

            else -> if (out.size >= 2) DecodedBlePacket.Ack(out[0], out[1]) else null
        }
    }

    fun readPhoneTemps(): PhoneThermalState {
        val temps = nativeReadPhoneTemps()
        return if (temps.size >= 2) {
            PhoneThermalState(batteryTempDc = temps[0], socTempDc = temps[1])
        } else {
            PhoneThermalState()
        }
    }

    fun pushTempSample(coolerTempC: Int, phoneTempDc: Int) =
        nativePushTempSample(coolerTempC, phoneTempDc)

    fun clearTempHistory() = nativeClearTempHistory()

    fun getCoolerHistory(): List<Int> = nativeGetCoolerHistory().toList()

    fun getPhoneHistory(): List<Int> = nativeGetPhoneHistory().toList()

    fun evaluateSmartControl(
        phoneTempDc: Int,
        coolerTempC: Int,
        config: SmartGuardConfig,
        nowMs: Long,
    ): SmartControlDecision {
        val res = nativeEvaluateSmartControl(
            phoneTempDc,
            coolerTempC,
            config.targetPhoneC,
            config.antiCondensation,
            nowMs,
        )
        return if (res.size >= 3) {
            SmartControlDecision(
                shouldApply = res[0] != 0,
                targetMode = CoolerMode.fromCode(res[1]),
                targetFanPct = res[2],
            )
        } else {
            SmartControlDecision(false, CoolerMode.L3, 50)
        }
    }

    fun resetSmartControl() = nativeResetSmartControl()

    fun hsvToRgb(hue: Float, sat: Float, value: Float): Int = nativeHsvToRgb(hue, sat, value)

    fun rgbToHsv(r: Int, g: Int, b: Int): FloatArray = nativeRgbToHsv(r, g, b)
}
