// Thermal telemetry, wattage estimation, sysfs phone sensor readers,
// and a lock-protected 60-sample ring buffer for live sparkline rendering.

use std::sync::Mutex;

const RING_CAPACITY: usize = 60;

static TEMP_RING: Mutex<TempRingBuffer> = Mutex::new(TempRingBuffer::new());

struct TempRingBuffer {
    cooler_c: [i32; RING_CAPACITY],
    phone_dc: [i32; RING_CAPACITY],
    len: usize,
    head: usize,
}

impl TempRingBuffer {
    const fn new() -> Self {
        Self {
            cooler_c: [0; RING_CAPACITY],
            phone_dc: [0; RING_CAPACITY],
            len: 0,
            head: 0,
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

/// Estimates real cooler wattage in Watts from hardware voltage telemetry (`voltage_dv` in 0.1V).
/// Calibrated against Kiri TH28 Pro Max hardware screenshots:
/// - USB 5V (`voltage_dv < 70`): 4.8V+ -> 3W, 4.4V..4.7V -> 5W
/// - PD 15V (`voltage_dv >= 70`): 14.8V -> 35W via `round((V)^2 / 6.26)`
pub fn estimate_watts(power_on: bool, voltage_dv: u8, _mode: u8, _fan_pct: u8) -> i32 {
    if !power_on || voltage_dv == 0 {
        return 0;
    }
    if voltage_dv < 70 {
        if voltage_dv >= 48 {
            3
        } else {
            5
        }
    } else {
        let v = (voltage_dv as f32) / 10.0;
        ((v * v) / 6.26).round().clamp(1.0, 45.0) as i32
    }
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
        assert_eq!(estimate_watts(false, 148, 0x13, 50), 0);
        assert_eq!(estimate_watts(true, 44, 0x13, 50), 5);
        assert_eq!(estimate_watts(true, 48, 0x13, 50), 3);
        assert_eq!(estimate_watts(true, 148, 0x15, 91), 35);
        assert_eq!(estimate_watts(true, 147, 0x13, 0), 35);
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
