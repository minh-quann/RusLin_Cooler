// Thermal telemetry, wattage estimation, sysfs phone sensor readers,
// and a lock-protected 60-sample ring buffer for live sparkline rendering.

use std::sync::Mutex;

use crate::protocol::{MODE_AI, MODE_CUSTOM, MODE_L1, MODE_L2, MODE_L3};

const RING_CAPACITY: usize = 60;
const VOLTAGE_WINDOW: usize = 4;

static TEMP_RING: Mutex<TempRingBuffer> = Mutex::new(TempRingBuffer::new());

struct TempRingBuffer {
    cooler_c: [i32; RING_CAPACITY],
    phone_dc: [i32; RING_CAPACITY],
    len: usize,
    head: usize,
    voltage_buf: [u8; VOLTAGE_WINDOW],
    voltage_len: usize,
    voltage_head: usize,
}

impl TempRingBuffer {
    const fn new() -> Self {
        Self {
            cooler_c: [0; RING_CAPACITY],
            phone_dc: [0; RING_CAPACITY],
            len: 0,
            head: 0,
            voltage_buf: [0; VOLTAGE_WINDOW],
            voltage_len: 0,
            voltage_head: 0,
        }
    }

    fn push(&mut self, cooler_temp_c: i32, phone_temp_dc: i32) {
        self.cooler_c[self.head] = cooler_temp_c;
        self.phone_dc[self.head] = phone_temp_dc;
        self.head = (self.head + 1) % RING_CAPACITY;
        if self.len < RING_CAPACITY {
            self.len += 1;
        }
    }

    fn clear(&mut self) {
        self.len = 0;
        self.head = 0;
        self.voltage_len = 0;
        self.voltage_head = 0;
    }

    fn push_voltage(&mut self, voltage_dv: u8) -> f32 {
        if self.voltage_len > 0 {
            let last_idx = (self.voltage_head + VOLTAGE_WINDOW - 1) % VOLTAGE_WINDOW;
            let diff = self.voltage_buf[last_idx].abs_diff(voltage_dv);
            if diff >= 20 {
                self.voltage_len = 0;
                self.voltage_head = 0;
            }
        }
        self.voltage_buf[self.voltage_head] = voltage_dv;
        self.voltage_head = (self.voltage_head + 1) % VOLTAGE_WINDOW;
        if self.voltage_len < VOLTAGE_WINDOW {
            self.voltage_len += 1;
        }
        let sum: u32 = self.voltage_buf[..self.voltage_len].iter().map(|&v| v as u32).sum();
        (sum as f32) / (self.voltage_len as f32)
    }

    fn snapshot_cooler(&self) -> Vec<i32> {
        let mut out = Vec::with_capacity(self.len);
        let start = if self.len < RING_CAPACITY { 0 } else { self.head };
        for i in 0..self.len {
            out.push(self.cooler_c[(start + i) % RING_CAPACITY]);
        }
        out
    }

    fn snapshot_phone(&self) -> Vec<i32> {
        let mut out = Vec::with_capacity(self.len);
        let start = if self.len < RING_CAPACITY { 0 } else { self.head };
        for i in 0..self.len {
            out.push(self.phone_dc[(start + i) % RING_CAPACITY]);
        }
        out
    }
}

/// Smooths 0.1V ADC jitter using a 4-sample moving average, resetting immediately
/// when switching power rails (e.g. 5V USB <-> 15V PD).
fn smooth_voltage_dv(voltage_dv: u8) -> f32 {
    if voltage_dv == 0 {
        return 0.0;
    }
    TEMP_RING
        .lock()
        .map(|mut g| g.push_voltage(voltage_dv))
        .unwrap_or(voltage_dv as f32)
}

/// Estimates cooler wattage in Watts from input rail voltage (`voltage_dv` in 0.1V),
/// active cooling mode, fan duty (`fan_pct`), and cooler surface temperature (`temp_c`).
/// Note: Kiri TH28 Pro Max hardware has no current shunt sensor, so this models
/// PWM duty across L1/L2/L3/AI/Custom on top of the measured supply rail.
pub fn estimate_watts(
    power_on: bool,
    voltage_dv: u8,
    mode: u8,
    fan_pct: u8,
    temp_c: i32,
) -> i32 {
    if !power_on || voltage_dv == 0 {
        return 0;
    }
    let max_w = if voltage_dv < 70 {
        if voltage_dv >= 48 {
            3.0
        } else {
            5.0
        }
    } else {
        let v = smooth_voltage_dv(voltage_dv) / 10.0;
        ((v * v) / 6.26).clamp(8.0, 37.0)
    };
    let duty = match mode {
        MODE_L1 => 0.42,
        MODE_L2 => 0.66,
        MODE_L3 => 1.00,
        MODE_AI => {
            if temp_c >= 15 {
                0.88
            } else if temp_c >= 5 {
                0.72
            } else if temp_c >= -3 {
                0.58
            } else {
                0.45
            }
        }
        MODE_CUSTOM => 0.25 + 0.75 * (fan_pct.min(100) as f32 / 100.0),
        _ => 1.00,
    };
    (max_w * duty).round().clamp(1.0, 45.0) as i32
}

/// Reads phone battery temperature in 0.1°C units from `/sys/class/power_supply/battery/temp`.
pub fn read_phone_battery_temp_dc() -> i32 {
    std::fs::read_to_string("/sys/class/power_supply/battery/temp")
        .ok()
        .and_then(|s| s.trim().parse::<i32>().ok())
        .filter(|&v| v > -200 && v < 1200)
        .unwrap_or(0)
}

/// Reads the warmest CPU/SoC thermal zone in 0.1°C units from `/sys/class/thermal/thermal_zone*`.
pub fn read_phone_soc_temp_dc() -> i32 {
    let mut best_dc = 0i32;
    for idx in 0..48 {
        let type_path = format!("/sys/class/thermal/thermal_zone{idx}/type");
        let Ok(kind) = std::fs::read_to_string(&type_path) else {
            continue;
        };
        let k = kind.trim().to_ascii_lowercase();
        let is_soc = k.contains("cpu") || k.contains("soc") || k.contains("tsens") || k.contains("skin");
        if !is_soc {
            continue;
        }
        let temp_path = format!("/sys/class/thermal/thermal_zone{idx}/temp");
        let Some(raw) = std::fs::read_to_string(&temp_path)
            .ok()
            .and_then(|s| s.trim().parse::<i32>().ok())
        else {
            continue;
        };
        // Normalize millidegrees C to 0.1 C
        let dc = if raw > 1000 { raw / 100 } else { raw };
        if (100..1200).contains(&dc) && dc > best_dc {
            best_dc = dc;
        }
    }
    best_dc
}

pub fn push_temp_sample(cooler_temp_c: i32, phone_temp_dc: i32) {
    if let Ok(mut guard) = TEMP_RING.lock() {
        guard.push(cooler_temp_c, phone_temp_dc);
    }
}

pub fn clear_temp_samples() {
    if let Ok(mut guard) = TEMP_RING.lock() {
        guard.clear();
    }
}

pub fn snapshot_cooler_history() -> Vec<i32> {
    TEMP_RING
        .lock()
        .map(|g| g.snapshot_cooler())
        .unwrap_or_default()
}

pub fn snapshot_phone_history() -> Vec<i32> {
    TEMP_RING
        .lock()
        .map(|g| g.snapshot_phone())
        .unwrap_or_default()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_wattage_curve_matches_hardware() {
        clear_temp_samples();
        assert_eq!(estimate_watts(false, 148, MODE_L3, 50, -10), 0);
        assert_eq!(estimate_watts(true, 44, MODE_L3, 50, -3), 5);
        assert_eq!(estimate_watts(true, 48, MODE_L3, 50, 0), 3);
        assert_eq!(estimate_watts(true, 44, MODE_L1, 50, 0), 2);
        assert_eq!(estimate_watts(true, 44, MODE_L2, 50, 0), 3);

        clear_temp_samples();
        assert_eq!(estimate_watts(true, 148, MODE_L3, 50, -10), 35);
        clear_temp_samples();
        assert_eq!(estimate_watts(true, 148, MODE_L2, 50, -10), 23);
        clear_temp_samples();
        assert_eq!(estimate_watts(true, 148, MODE_L1, 50, -10), 15);

        clear_temp_samples();
        let ai_hot = estimate_watts(true, 148, MODE_AI, 50, 20);
        clear_temp_samples();
        let ai_cold = estimate_watts(true, 148, MODE_AI, 50, -10);
        assert!(ai_hot > ai_cold);

        clear_temp_samples();
        let custom_low = estimate_watts(true, 148, MODE_CUSTOM, 0, -10);
        clear_temp_samples();
        let custom_high = estimate_watts(true, 148, MODE_CUSTOM, 100, -10);
        assert_eq!(custom_low, 9);
        assert_eq!(custom_high, 35);
    }

    #[test]
    fn test_ring_buffer_order_and_wraparound() {
        clear_temp_samples();
        for i in 0..65 {
            push_temp_sample(i - 20, 300 + i);
        }
        let hist = snapshot_cooler_history();
        assert_eq!(hist.len(), 60);
        assert_eq!(hist[0], 5 - 20);
        assert_eq!(hist[59], 64 - 20);
    }
}
