// Kiri TH28 Pro Max (DS0A03*) BLE GATT protocol encoder and decoder.
// Pure zero-dependency Rust implementation with verified byte-for-byte hardware parity.

pub const FRAME_HEADER: u8 = 0x6A;

pub const CMD_POLL_STATUS: u8 = 0xB1;
pub const CMD_SET_POWER: u8 = 0xB4;
pub const CMD_SET_MODE: u8 = 0xB5;
pub const CMD_SET_FAN: u8 = 0xB6;
pub const CMD_SET_LED: u8 = 0xB7;
pub const CMD_POLL_LED: u8 = 0xB9;

pub const FLAG_POLL: u8 = 0x01;
pub const FLAG_CONTROL: u8 = 0x02;
pub const FLAG_LED: u8 = 0x03;

pub const MODE_L1: u8 = 0x11;
pub const MODE_L2: u8 = 0x12;
pub const MODE_L3: u8 = 0x13;
pub const MODE_AI: u8 = 0x14;
pub const MODE_CUSTOM: u8 = 0x15;

pub const LED_MODE_RAINBOW: u8 = 0x01;
pub const LED_MODE_MONEY: u8 = 0x02;
pub const LED_MODE_TROPHY: u8 = 0x03;
pub const LED_MODE_SLIDE: u8 = 0x04;
pub const LED_MODE_BREATH: u8 = 0x05;
pub const LED_MODE_MONO: u8 = 0x06;

pub const DEFAULT_LED_SPEED: u8 = 0x32;
pub const TEMP_OFFSET_C: i32 = 64;

/// Parses a 6-byte device ID from a BLE advertisement name (e.g. "DS0A0300003168").
pub fn parse_device_id(name: &str) -> Option<[u8; 6]> {
    let hex_part = name.trim().strip_prefix("DS").unwrap_or(name.trim());
    if hex_part.len() != 12 {
        return None;
    }
    let mut id = [0u8; 6];
    for (i, slot) in id.iter_mut().enumerate() {
        let idx = i * 2;
        *slot = u8::from_str_radix(&hex_part[idx..idx + 2], 16).ok()?;
    }
    Some(id)
}

/// Computes the 1's complement checksum over the payload bytes.
#[inline]
pub fn checksum(payload: &[u8]) -> u8 {
    !payload.iter().fold(0u8, |acc, &b| acc.wrapping_add(b))
}

/// Verifies checksum for a complete `[0x6A, cmd, dev_id[6], len, payload..., chk]` frame.
pub fn verify_checksum(frame: &[u8]) -> bool {
    if frame.len() < 10 || frame[0] != FRAME_HEADER {
        return false;
    }
    let plen = frame[8] as usize;
    if frame.len() != 9 + plen + 1 {
        return false;
    }
    checksum(&frame[9..9 + plen]) == frame[9 + plen]
}

fn build_frame(cmd: u8, dev_id: &[u8; 6], flag: u8, seq: u8, ts: u16, data: &[u8]) -> Vec<u8> {
    let plen = 4 + data.len();
    let mut frame = Vec::with_capacity(9 + plen + 1);
    frame.push(FRAME_HEADER);
    frame.push(cmd);
    frame.extend_from_slice(dev_id);
    frame.push(plen as u8);
    frame.push(flag);
    frame.push(seq);
    frame.push((ts >> 8) as u8);
    frame.push((ts & 0xFF) as u8);
    frame.extend_from_slice(data);
    let chk = checksum(&frame[9..]);
    frame.push(chk);
    frame
}

pub fn build_poll_status(dev_id: &[u8; 6], seq: u8, ts: u16) -> Vec<u8> {
    build_frame(CMD_POLL_STATUS, dev_id, FLAG_POLL, seq, ts, &[])
}

pub fn build_poll_led(dev_id: &[u8; 6], seq: u8, ts: u16) -> Vec<u8> {
    build_frame(CMD_POLL_LED, dev_id, FLAG_POLL, seq, ts, &[])
}

pub fn build_set_power(dev_id: &[u8; 6], seq: u8, ts: u16, on: bool) -> Vec<u8> {
    build_frame(CMD_SET_POWER, dev_id, FLAG_CONTROL, seq, ts, &[if on { 1 } else { 0 }])
}

pub fn build_set_mode(dev_id: &[u8; 6], seq: u8, ts: u16, mode: u8) -> Vec<u8> {
    let clamped = match mode {
        MODE_L1 | MODE_L2 | MODE_L3 | MODE_AI | MODE_CUSTOM => mode,
        _ => MODE_L3,
    };
    build_frame(CMD_SET_MODE, dev_id, FLAG_CONTROL, seq, ts, &[clamped])
}

pub fn build_set_fan(dev_id: &[u8; 6], seq: u8, ts: u16, fan_pct: u8) -> Vec<u8> {
    build_frame(CMD_SET_FAN, dev_id, FLAG_CONTROL, seq, ts, &[fan_pct.min(100)])
}

pub fn build_set_led(
    dev_id: &[u8; 6],
    seq: u8,
    ts: u16,
    brightness: u8,
    led_mode: u8,
    speed: u8,
    r: u8,
    g: u8,
    b: u8,
) -> Vec<u8> {
    let clamped_bright = brightness.min(100);
    let clamped_mode = led_mode.clamp(LED_MODE_RAINBOW, LED_MODE_MONO);
    let needs_rgb = matches!(clamped_mode, LED_MODE_TROPHY | LED_MODE_BREATH | LED_MODE_MONO);
    if needs_rgb {
        build_frame(
            CMD_SET_LED,
            dev_id,
            FLAG_LED,
            seq,
            ts,
            &[clamped_bright, clamped_mode, speed, r, g, b],
        )
    } else {
        build_frame(
            CMD_SET_LED,
            dev_id,
            FLAG_LED,
            seq,
            ts,
            &[clamped_bright, clamped_mode, speed],
        )
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct CoolerStatus {
    pub power_on: bool,
    pub mode: u8,
    pub temp_c: i32,
    pub fan_pct: u8,
    pub voltage_dv: u8,
    pub watts: Option<u16>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct LedState {
    pub brightness: u8,
    pub led_mode: u8,
    pub speed: u8,
    pub r: u8,
    pub g: u8,
    pub b: u8,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DecodedFrame {
    Status(CoolerStatus),
    Led(LedState),
    Ack { cmd: u8, status: u8 },
}

/// Parses an RX `0xB1` status notification:
/// - Full 22-byte frame (MTU >= 25): verifies checksum and reads exact hardware `watts` from `body[6..=7]`.
/// - Truncated 20-byte frame fallback: parses without `watts` (`None`) so telemetry estimation can fill in.
pub fn parse_status_frame(frame: &[u8]) -> Option<CoolerStatus> {
    if frame.len() < 19 || frame[0] != FRAME_HEADER || frame[1] != CMD_POLL_STATUS {
        return None;
    }
    let watts = if frame.len() >= 22 {
        if !verify_checksum(frame) {
            return None;
        }
        Some(u16::from_be_bytes([frame[19], frame[20]]))
    } else {
        None
    };
    let body = &frame[13..];
    Some(CoolerStatus {
        power_on: body[1] != 0,
        mode: body[2],
        temp_c: (body[3] as i32) - TEMP_OFFSET_C,
        fan_pct: body[4].min(100),
        voltage_dv: body[5],
        watts,
    })
}

/// Parses an RX `0xB9` LED state notification (20 bytes, checksum verified).
pub fn parse_led_frame(frame: &[u8]) -> Option<LedState> {
    if frame.len() < 20 || frame[0] != FRAME_HEADER || frame[1] != CMD_POLL_LED {
        return None;
    }
    if !verify_checksum(frame) {
        return None;
    }
    let body = &frame[13..19];
    Some(LedState {
        brightness: body[0].min(100),
        led_mode: body[1],
        speed: body[2],
        r: body[3],
        g: body[4],
        b: body[5],
    })
}

/// Parses an RX ACK frame for `0xB4..0xB7` (15 bytes, checksum verified).
pub fn parse_ack_frame(frame: &[u8]) -> Option<(u8, u8)> {
    if frame.len() < 15 || frame[0] != FRAME_HEADER || !verify_checksum(frame) {
        return None;
    }
    Some((frame[1], frame[13]))
}

/// Dispatches any incoming notification frame from characteristic `6e400003`.
pub fn decode_frame(frame: &[u8]) -> Option<DecodedFrame> {
    if frame.len() < 14 || frame[0] != FRAME_HEADER {
        return None;
    }
    match frame[1] {
        CMD_POLL_STATUS => parse_status_frame(frame).map(DecodedFrame::Status),
        CMD_POLL_LED => parse_led_frame(frame).map(DecodedFrame::Led),
        CMD_SET_POWER | CMD_SET_MODE | CMD_SET_FAN | CMD_SET_LED => {
            parse_ack_frame(frame).map(|(cmd, status)| DecodedFrame::Ack { cmd, status })
        }
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const DEV: [u8; 6] = [0x0A, 0x03, 0x00, 0x00, 0x31, 0x68];

    fn hex(s: &str) -> Vec<u8> {
        s.split_whitespace()
            .map(|p| u8::from_str_radix(p, 16).unwrap())
            .collect()
    }

    #[test]
    fn test_parse_device_id() {
        assert_eq!(parse_device_id("DS0A0300003168"), Some(DEV));
        assert_eq!(parse_device_id("0A0300003168"), Some(DEV));
        assert_eq!(parse_device_id("DS1234"), None);
    }

    #[test]
    fn test_real_captured_tx_frames() {
        assert_eq!(
            build_poll_status(&DEV, 0x87, 0xBF30),
            hex("6a b1 0a 03 00 00 31 68 04 01 87 bf 30 88")
        );
        assert_eq!(
            build_poll_led(&DEV, 0x89, 0xBFC4),
            hex("6a b9 0a 03 00 00 31 68 04 01 89 bf c4 f2")
        );
        assert_eq!(
            build_set_power(&DEV, 0xDC, 0xC265, false),
            hex("6a b4 0a 03 00 00 31 68 05 02 dc c2 65 00 fa")
        );
        assert_eq!(
            build_set_power(&DEV, 0xE1, 0xCAD1, true),
            hex("6a b4 0a 03 00 00 31 68 05 02 e1 ca d1 01 80")
        );
        assert_eq!(
            build_set_mode(&DEV, 0x6A, 0xF8F9, MODE_L1),
            hex("6a b5 0a 03 00 00 31 68 05 02 6a f8 f9 11 91")
        );
        assert_eq!(
            build_set_mode(&DEV, 0x74, 0x09F7, MODE_AI),
            hex("6a b5 0a 03 00 00 31 68 05 02 74 09 f7 14 75")
        );
        assert_eq!(
            build_set_fan(&DEV, 0xCE, 0xADE4, 100),
            hex("6a b6 0a 03 00 00 31 68 05 02 ce ad e4 64 3a")
        );
        assert_eq!(
            build_set_led(&DEV, 0x4F, 0x98D1, 100, LED_MODE_MONO, 0x32, 0xFF, 0x00, 0x05),
            hex("6a b7 0a 03 00 00 31 68 0a 03 4f 98 d1 64 06 32 ff 00 05 a4")
        );
        assert_eq!(
            build_set_led(&DEV, 0x16, 0x3017, 100, LED_MODE_MONEY, 0x32, 0, 0, 0),
            hex("6a b7 0a 03 00 00 31 68 07 03 16 30 17 64 02 32 07")
        );
    }

    #[test]
    fn test_real_captured_rx_frames() {
        // Full 22-byte 0xB1 frame from hardware: 12W (0x000C), 4C, L3, fan 0%, 14.2V (0x8E), chk=0xFF
        let full_status = hex("6a b1 0a 03 00 00 31 68 0c 01 01 a5 64 03 01 13 44 00 8e 00 0c ff");
        assert_eq!(
            decode_frame(&full_status),
            Some(DecodedFrame::Status(CoolerStatus {
                power_on: true,
                mode: MODE_L3,
                temp_c: 4,
                fan_pct: 0,
                voltage_dv: 142,
                watts: Some(12),
            }))
        );

        // Truncated 20-byte fallback at -15C, fan 91%, voltage 14.8V (0x94)
        let pd_status = hex("6a b1 0a 03 00 00 31 68 0c 01 00 00 00 03 01 15 31 5b 94 00");
        assert_eq!(
            decode_frame(&pd_status),
            Some(DecodedFrame::Status(CoolerStatus {
                power_on: true,
                mode: MODE_CUSTOM,
                temp_c: -15,
                fan_pct: 91,
                voltage_dv: 148,
                watts: None,
            }))
        );

        let led_rx = hex("6a b9 0a 03 00 00 31 68 0a 01 89 bf c4 64 01 32 b3 fe 77 33");
        assert_eq!(
            decode_frame(&led_rx),
            Some(DecodedFrame::Led(LedState {
                brightness: 100,
                led_mode: LED_MODE_RAINBOW,
                speed: 0x32,
                r: 0xB3,
                g: 0xFE,
                b: 0x77,
            }))
        );

        let ack_rx = hex("6a b4 0a 03 00 00 31 68 05 02 e1 ca d1 00 81");
        assert_eq!(
            decode_frame(&ack_rx),
            Some(DecodedFrame::Ack {
                cmd: CMD_SET_POWER,
                status: 0,
            })
        );
    }
}
