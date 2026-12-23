// Smart Thermal Guard hysteresis controller and HSV<->RGB color conversion.

use crate::protocol::{MODE_L1, MODE_L2, MODE_L3, MODE_CUSTOM};
use std::sync::Mutex;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SmartDecision {
    pub should_apply: bool,
    pub target_mode: u8,
    pub target_fan_pct: u8,
}

struct GuardState {
    last_apply_ms: u64,
    last_mode: u8,
    last_fan_pct: u8,
}

static GUARD_STATE: Mutex<GuardState> = Mutex::new(GuardState {
    last_apply_ms: 0,
    last_mode: 0,
    last_fan_pct: 0,
});

const COOLDOWN_MS: u64 = 5_000;

/// Evaluates whether the cooler mode/fan should adjust based on phone battery/SoC temp (0.1°C),
/// cooler plate temp (°C), target phone temp (°C), and anti-condensation protection.
pub fn evaluate_smart_control(
    phone_temp_dc: i32,
    cooler_temp_c: i32,
    target_phone_c: i32,
    anti_condensation: bool,
    now_ms: u64,
) -> SmartDecision {
    let target_dc = target_phone_c.clamp(28, 45) * 10;
    let delta_dc = phone_temp_dc - target_dc;

    // Anti-condensation guard: if plate drops below +2C while phone is already below target,
    // dial back to L1 to avoid moisture buildup on the back glass.
    let (desired_mode, desired_fan) = if anti_condensation && cooler_temp_c <= 2 && delta_dc <= 0 {
        (MODE_L1, 30u8)
    } else if delta_dc >= 50 {
        // >= +5.0C above target -> full Turbo 100%
        (MODE_CUSTOM, 100u8)
    } else if delta_dc >= 25 {
        // +2.5C..+4.9C above target -> L3 High
        (MODE_L3, 75u8)
    } else if delta_dc >= 5 {
        // +0.5C..+2.4C above target -> L2 Balanced
        (MODE_L2, 50u8)
    } else {
        // At or below target -> L1 Whisper
        (MODE_L1, 25u8)
    };

    let Ok(mut state) = GUARD_STATE.lock() else {
        return SmartDecision {
            should_apply: false,
            target_mode: desired_mode,
            target_fan_pct: desired_fan,
        };
    };

    let elapsed = now_ms.saturating_sub(state.last_apply_ms);
    let changed = desired_mode != state.last_mode || desired_fan != state.last_fan_pct;

    if changed && (state.last_apply_ms == 0 || elapsed >= COOLDOWN_MS) {
        state.last_apply_ms = now_ms;
        state.last_mode = desired_mode;
        state.last_fan_pct = desired_fan;
        SmartDecision {
            should_apply: true,
            target_mode: desired_mode,
            target_fan_pct: desired_fan,
        }
    } else {
        SmartDecision {
            should_apply: false,
            target_mode: desired_mode,
            target_fan_pct: desired_fan,
        }
    }
}

pub fn reset_smart_control() {
    if let Ok(mut state) = GUARD_STATE.lock() {
        state.last_apply_ms = 0;
        state.last_mode = 0;
        state.last_fan_pct = 0;
    }
}

/// Converts HSV (`hue` in 0..360, `sat` in 0..1, `val` in 0..1) to packed `0xRRGGBB`.
pub fn hsv_to_rgb(hue: f32, sat: f32, val: f32) -> u32 {
    let h = ((hue % 360.0) + 360.0) % 360.0;
    let s = sat.clamp(0.0, 1.0);
    let v = val.clamp(0.0, 1.0);

    let c = v * s;
    let x = c * (1.0 - (((h / 60.0) % 2.0) - 1.0).abs());
    let m = v - c;

    let (r1, g1, b1) = if h < 60.0 {
        (c, x, 0.0)
    } else if h < 120.0 {
        (x, c, 0.0)
    } else if h < 180.0 {
        (0.0, c, x)
    } else if h < 240.0 {
        (0.0, x, c)
    } else if h < 300.0 {
        (x, 0.0, c)
    } else {
        (c, 0.0, x)
    };

    let r = ((r1 + m) * 255.0).round().clamp(0.0, 255.0) as u32;
    let g = ((g1 + m) * 255.0).round().clamp(0.0, 255.0) as u32;
    let b = ((b1 + m) * 255.0).round().clamp(0.0, 255.0) as u32;
    (r << 16) | (g << 8) | b
}

/// Converts RGB (0..255) to `(hue 0..360, sat 0..1, val 0..1)`.
pub fn rgb_to_hsv(r: u8, g: u8, b: u8) -> (f32, f32, f32) {
    let rf = r as f32 / 255.0;
    let gf = g as f32 / 255.0;
    let bf = b as f32 / 255.0;

    let max = rf.max(gf).max(bf);
    let min = rf.min(gf).min(bf);
    let delta = max - min;

    let hue = if delta < 1e-6 {
        0.0
    } else if (max - rf).abs() < 1e-6 {
        60.0 * (((gf - bf) / delta).rem_euclid(6.0))
    } else if (max - gf).abs() < 1e-6 {
        60.0 * ((bf - rf) / delta + 2.0)
    } else {
        60.0 * ((rf - gf) / delta + 4.0)
    };

    let sat = if max < 1e-6 { 0.0 } else { delta / max };
    (hue, sat, max)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_smart_control_hysteresis_and_anticondensation() {
        reset_smart_control();
        // Hot phone (+6C above 36C target) -> Turbo 100%
        let d1 = evaluate_smart_control(420, 10, 36, true, 1000);
        assert!(d1.should_apply);
        assert_eq!(d1.target_mode, MODE_CUSTOM);
        assert_eq!(d1.target_fan_pct, 100);

        // Cooldown blocks immediate re-trigger within 5s
        let d2 = evaluate_smart_control(360, 10, 36, true, 3000);
        assert!(!d2.should_apply);

        // After cooldown, cool phone + freezing plate -> anti-condensation L1
        let d3 = evaluate_smart_control(350, 0, 36, true, 7000);
        assert!(d3.should_apply);
        assert_eq!(d3.target_mode, MODE_L1);
        assert_eq!(d3.target_fan_pct, 30);
    }

    #[test]
    fn test_hsv_rgb_roundtrip() {
        assert_eq!(hsv_to_rgb(0.0, 1.0, 1.0), 0xFF0000);
        assert_eq!(hsv_to_rgb(120.0, 1.0, 1.0), 0x00FF00);
        assert_eq!(hsv_to_rgb(240.0, 1.0, 1.0), 0x0000FF);

        let (h, s, v) = rgb_to_hsv(0x14, 0xFF, 0x00);
        let packed = hsv_to_rgb(h, s, v);
        assert_eq!(packed, 0x14FF00);
    }
}
