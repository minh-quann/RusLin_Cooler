# RusLin Cooler

Standalone Android + Rust + Liquid Glass controller for the **Kiri TH28 Pro Max** (`DS0A03*`) semiconductor phone cooler, replacing the WeChat Mini Program with a native zero-dependency BLE GATT app.

## Architecture

- **`rust-core/` (`libcooler_core.so`, `arm64-v8a`):**
  - `protocol.rs`: Zero-dependency encoder/decoder for Kiri TH28 `0x6A` BLE frames, 1's-complement checksum, and device ID parsing.
  - `telemetry.rs`: Hardware voltage-to-wattage calibration (`USB 5V` & `PD 15V 35W`), `/sys/class/power_supply/battery/temp` & `/sys/class/thermal/thermal_zone*` readers, and a 60-sample thermal ring buffer.
  - `auto_control.rs`: Smart Thermal Guard hysteresis controller with anti-condensation floor (`<= 2°C`) and HSV↔RGB color math.
  - `lib.rs`: Panic-free JNI vtable FFI bridge (`CoolerNative`).
- **`liquid-glass/`:** Custom AGSL shader + Compose Liquid Glass UI library (`LiquidCard`, `LiquidButton`, `LiquidHeadingBar`, `LiquidSlider`, `LiquidToggle`, `LiquidBottomSheet`, `LiquidConfirmationModal`).
- **`app/` (`app.ruslin.cooler`):**
  - `CoolerBleManager`: BLE scanning (`DS*`), auto-reconnect, serialized write queue, 1s telemetry polling, and Smart Thermal Guard execution.
  - `CoolerForegroundService`: Persistent `connectedDevice` notification with live temperature, wattage, and quick power toggle.
  - `CoolerQsTileService`: Android Quick Settings Tile showing live cooler temperature & wattage.
  - `CoolerDashboardScreen`: Thermal aurora backdrop, 60s temperature sparkline, L1/L2/L3/AI/Custom fan controls, Turbo confirmation modal, and interactive RGB color wheel.

## Decoded Kiri TH28 Pro Max BLE Protocol

- **GATT Service (Nordic UART Service):** `6e400001-b5a3-f393-e0a9-e50e24dcca9e`
  - **Write (No Response):** `6e400002-b5a3-f393-e0a9-e50e24dcca9e`
  - **Notify:** `6e400003-b5a3-f393-e0a9-e50e24dcca9e`
- **Frame Format:** `[0x6A] [CMD] [DevID 6B] [LEN] [FLAG] [SEQ] [TS_HI] [TS_LO] [DATA...] [CHECKSUM]`
  - `CHECKSUM = (~sum(PAYLOAD)) & 0xFF`

| Feature | CMD | Payload Data (Hex) | Notes |
| :--- | :--- | :--- | :--- |
| **Power** | `0xB4` | `01` (On) / `00` (Off) | ACK `00` |
| **Cooling Mode** | `0xB5` | `11` (L1), `12` (L2), `13` (L3), `14` (AI), `15` (Custom) | Send `15` before `0xB6` |
| **Fan Speed / Turbo** | `0xB6` | `00`..`64` (`0`..`100%`) | Turbo = `0x64` (`100%`) |
| **LED Mode & RGB** | `0xB7` | `[Bright] [Mode] [32]` or `[Bright] [Mode] [32] [R] [G] [B]` | DND = `Bright 00`; Modes `03/05/06` include RGB |
| **Poll Status** | `0xB1` | *(empty)* | RX: `tempC = byte[3] - 64`, `fanPct = byte[4]`, `voltageDv = byte[5]` |
| **Poll LED** | `0xB9` | *(empty)* | RX: `[Bright] [LedMode] [Speed] [R] [G] [B]` |

## Build & Test

```bash
# Run Rust protocol, telemetry, and smart-control unit tests
cd rust-core && cargo test

# Compile Kotlin, Liquid Glass, and ARM64 Rust JNI library
./gradlew :app:compileDebugKotlin :app:mergeDebugJniLibFolders
```
