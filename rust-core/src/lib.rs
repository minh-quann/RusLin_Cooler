// Zero-dependency JNI bridge for RusLin Cooler (`app.ruslin.cooler.core.CoolerNative`).
// Guarantees panic-free FFI boundaries and verified NDK r28 JNINativeInterface vtable indices.

pub mod auto_control;
pub mod protocol;
pub mod telemetry;

use std::ffi::c_void;
use std::os::raw::{c_char, c_int};

pub type JNIEnv = *mut c_void;
pub type JClass = *mut c_void;
pub type JObject = *mut c_void;
pub type JString = *mut c_void;
pub type JBoolean = u8;

// Verified against Android NDK 28.2.13676358 sysroot/usr/include/jni.h
const JNI_GET_STRING_UTF_CHARS_INDEX: usize = 169;
const JNI_RELEASE_STRING_UTF_CHARS_INDEX: usize = 170;
const JNI_GET_ARRAY_LENGTH_INDEX: usize = 171;
const JNI_NEW_BYTE_ARRAY_INDEX: usize = 176;
const JNI_NEW_INT_ARRAY_INDEX: usize = 179;
const JNI_NEW_FLOAT_ARRAY_INDEX: usize = 181;
const JNI_GET_BYTE_ARRAY_REGION_INDEX: usize = 200;
const JNI_SET_BYTE_ARRAY_REGION_INDEX: usize = 208;
const JNI_SET_INT_ARRAY_REGION_INDEX: usize = 211;
const JNI_SET_FLOAT_ARRAY_REGION_INDEX: usize = 213;

type GetStringUtfCharsFn = unsafe extern "C" fn(JNIEnv, JString, *mut JBoolean) -> *const c_char;
type ReleaseStringUtfCharsFn = unsafe extern "C" fn(JNIEnv, JString, *const c_char);
type GetArrayLengthFn = unsafe extern "C" fn(JNIEnv, JObject) -> i32;
type NewArrayFn = unsafe extern "C" fn(JNIEnv, i32) -> JObject;
type GetByteArrayRegionFn = unsafe extern "C" fn(JNIEnv, JObject, i32, i32, *mut i8);
type SetByteArrayRegionFn = unsafe extern "C" fn(JNIEnv, JObject, i32, i32, *const i8);
type SetIntArrayRegionFn = unsafe extern "C" fn(JNIEnv, JObject, i32, i32, *const i32);
type SetFloatArrayRegionFn = unsafe extern "C" fn(JNIEnv, JObject, i32, i32, *const f32);

unsafe fn jni_vtable_fn(env: JNIEnv, index: usize) -> Option<*const c_void> {
    if env.is_null() {
        return None;
    }
    let vtable = *(env as *const *const *const c_void);
    if vtable.is_null() {
        return None;
    }
    let ptr = *vtable.add(index);
    if ptr.is_null() { None } else { Some(ptr) }
}

unsafe fn jstring_to_string(env: JNIEnv, jstr: JString) -> Option<String> {
    if env.is_null() || jstr.is_null() {
        return None;
    }
    let get_ptr = jni_vtable_fn(env, JNI_GET_STRING_UTF_CHARS_INDEX)?;
    let rel_ptr = jni_vtable_fn(env, JNI_RELEASE_STRING_UTF_CHARS_INDEX)?;
    let get_utf: GetStringUtfCharsFn = std::mem::transmute(get_ptr);
    let rel_utf: ReleaseStringUtfCharsFn = std::mem::transmute(rel_ptr);

    let c_ptr = get_utf(env, jstr, std::ptr::null_mut());
    if c_ptr.is_null() {
        return None;
    }
    let s = std::ffi::CStr::from_ptr(c_ptr).to_string_lossy().into_owned();
    rel_utf(env, jstr, c_ptr);
    Some(s)
}

unsafe fn new_jni_byte_array(env: JNIEnv, data: &[u8]) -> JObject {
    let (Some(new_ptr), Some(set_ptr)) = (
        jni_vtable_fn(env, JNI_NEW_BYTE_ARRAY_INDEX),
        jni_vtable_fn(env, JNI_SET_BYTE_ARRAY_REGION_INDEX),
    ) else {
        return std::ptr::null_mut();
    };
    let Ok(len) = i32::try_from(data.len()) else {
        return std::ptr::null_mut();
    };
    let new_arr: NewArrayFn = std::mem::transmute(new_ptr);
    let arr = new_arr(env, len);
    if arr.is_null() {
        return std::ptr::null_mut();
    }
    if len > 0 {
        let set_region: SetByteArrayRegionFn = std::mem::transmute(set_ptr);
        set_region(env, arr, 0, len, data.as_ptr() as *const i8);
    }
    arr
}

unsafe fn new_jni_int_array(env: JNIEnv, data: &[i32]) -> JObject {
    let (Some(new_ptr), Some(set_ptr)) = (
        jni_vtable_fn(env, JNI_NEW_INT_ARRAY_INDEX),
        jni_vtable_fn(env, JNI_SET_INT_ARRAY_REGION_INDEX),
    ) else {
        return std::ptr::null_mut();
    };
    let Ok(len) = i32::try_from(data.len()) else {
        return std::ptr::null_mut();
    };
    let new_arr: NewArrayFn = std::mem::transmute(new_ptr);
    let arr = new_arr(env, len);
    if arr.is_null() {
        return std::ptr::null_mut();
    }
    if len > 0 {
        let set_region: SetIntArrayRegionFn = std::mem::transmute(set_ptr);
        set_region(env, arr, 0, len, data.as_ptr());
    }
    arr
}

unsafe fn new_jni_float_array(env: JNIEnv, data: &[f32]) -> JObject {
    let (Some(new_ptr), Some(set_ptr)) = (
        jni_vtable_fn(env, JNI_NEW_FLOAT_ARRAY_INDEX),
        jni_vtable_fn(env, JNI_SET_FLOAT_ARRAY_REGION_INDEX),
    ) else {
        return std::ptr::null_mut();
    };
    let Ok(len) = i32::try_from(data.len()) else {
        return std::ptr::null_mut();
    };
    let new_arr: NewArrayFn = std::mem::transmute(new_ptr);
    let arr = new_arr(env, len);
    if arr.is_null() {
        return std::ptr::null_mut();
    }
    if len > 0 {
        let set_region: SetFloatArrayRegionFn = std::mem::transmute(set_ptr);
        set_region(env, arr, 0, len, data.as_ptr());
    }
    arr
}

unsafe fn copy_jni_byte_array(env: JNIEnv, arr: JObject, out: &mut [u8]) -> usize {
    if arr.is_null() || out.is_empty() {
        return 0;
    }
    let (Some(len_ptr), Some(get_ptr)) = (
        jni_vtable_fn(env, JNI_GET_ARRAY_LENGTH_INDEX),
        jni_vtable_fn(env, JNI_GET_BYTE_ARRAY_REGION_INDEX),
    ) else {
        return 0;
    };
    let get_arr_len: GetArrayLengthFn = std::mem::transmute(len_ptr);
    let arr_len = get_arr_len(env, arr).max(0) as usize;
    let to_copy = arr_len.min(out.len());
    if to_copy == 0 {
        return 0;
    }
    let get_region: GetByteArrayRegionFn = std::mem::transmute(get_ptr);
    get_region(env, arr, 0, to_copy as i32, out.as_mut_ptr() as *mut i8);
    to_copy
}

unsafe fn copy_device_id(env: JNIEnv, arr: JObject) -> Option<[u8; 6]> {
    let mut id = [0u8; 6];
    if copy_jni_byte_array(env, arr, &mut id) == 6 {
        Some(id)
    } else {
        None
    }
}

#[no_mangle]
pub unsafe extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeParseDeviceId(
    env: JNIEnv,
    _clazz: JClass,
    name: JString,
) -> JObject {
    let Some(name_str) = jstring_to_string(env, name) else {
        return std::ptr::null_mut();
    };
    let Some(id) = protocol::parse_device_id(&name_str) else {
        return std::ptr::null_mut();
    };
    new_jni_byte_array(env, &id)
}

#[no_mangle]
pub unsafe extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeBuildPollStatus(
    env: JNIEnv,
    _clazz: JClass,
    dev_id: JObject,
    seq: c_int,
    ts: c_int,
) -> JObject {
    let Some(id) = copy_device_id(env, dev_id) else {
        return std::ptr::null_mut();
    };
    let frame = protocol::build_poll_status(&id, seq as u8, ts as u16);
    new_jni_byte_array(env, &frame)
}

#[no_mangle]
pub unsafe extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeBuildPollLed(
    env: JNIEnv,
    _clazz: JClass,
    dev_id: JObject,
    seq: c_int,
    ts: c_int,
) -> JObject {
    let Some(id) = copy_device_id(env, dev_id) else {
        return std::ptr::null_mut();
    };
    let frame = protocol::build_poll_led(&id, seq as u8, ts as u16);
    new_jni_byte_array(env, &frame)
}

#[no_mangle]
pub unsafe extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeBuildSetPower(
    env: JNIEnv,
    _clazz: JClass,
    dev_id: JObject,
    seq: c_int,
    ts: c_int,
    on: JBoolean,
) -> JObject {
    let Some(id) = copy_device_id(env, dev_id) else {
        return std::ptr::null_mut();
    };
    let frame = protocol::build_set_power(&id, seq as u8, ts as u16, on != 0);
    new_jni_byte_array(env, &frame)
}

#[no_mangle]
pub unsafe extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeBuildSetMode(
    env: JNIEnv,
    _clazz: JClass,
    dev_id: JObject,
    seq: c_int,
    ts: c_int,
    mode: c_int,
) -> JObject {
    let Some(id) = copy_device_id(env, dev_id) else {
        return std::ptr::null_mut();
    };
    let frame = protocol::build_set_mode(&id, seq as u8, ts as u16, mode as u8);
    new_jni_byte_array(env, &frame)
}

#[no_mangle]
pub unsafe extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeBuildSetFan(
    env: JNIEnv,
    _clazz: JClass,
    dev_id: JObject,
    seq: c_int,
    ts: c_int,
    fan_pct: c_int,
) -> JObject {
    let Some(id) = copy_device_id(env, dev_id) else {
        return std::ptr::null_mut();
    };
    let frame = protocol::build_set_fan(&id, seq as u8, ts as u16, fan_pct.clamp(0, 100) as u8);
    new_jni_byte_array(env, &frame)
}

#[no_mangle]
pub unsafe extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeBuildSetLed(
    env: JNIEnv,
    _clazz: JClass,
    dev_id: JObject,
    seq: c_int,
    ts: c_int,
    brightness: c_int,
    led_mode: c_int,
    speed: c_int,
    r: c_int,
    g: c_int,
    b: c_int,
) -> JObject {
    let Some(id) = copy_device_id(env, dev_id) else {
        return std::ptr::null_mut();
    };
    let frame = protocol::build_set_led(
        &id,
        seq as u8,
        ts as u16,
        brightness.clamp(0, 100) as u8,
        led_mode as u8,
        speed as u8,
        r.clamp(0, 255) as u8,
        g.clamp(0, 255) as u8,
        b.clamp(0, 255) as u8,
    );
    new_jni_byte_array(env, &frame)
}

/// Decodes an incoming BLE notification frame into a compact `int[]`:
/// - Status (`0xB1`): `[0xB1, power(0/1), mode, tempC, fanPct, voltageDv, watts]`
/// - LED (`0xB9`): `[0xB9, brightness, ledMode, speed, r, g, b]`
/// - Ack (`0xB4..0xB7`): `[cmd, status]`
/// - Unknown/Invalid: empty `[]`
#[no_mangle]
pub unsafe extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeDecodeFrame(
    env: JNIEnv,
    _clazz: JClass,
    frame_obj: JObject,
) -> JObject {
    let mut buf = [0u8; 64];
    let len = copy_jni_byte_array(env, frame_obj, &mut buf);
    let Some(decoded) = protocol::decode_frame(&buf[..len]) else {
        return new_jni_int_array(env, &[]);
    };
    match decoded {
        protocol::DecodedFrame::Status(s) => {
            let watts = if !s.power_on {
                0
            } else if let Some(hw_watts) = s.watts {
                hw_watts as i32
            } else {
                telemetry::estimate_watts(s.power_on, s.voltage_dv, s.mode, s.fan_pct, s.temp_c)
            };
            new_jni_int_array(
                env,
                &[
                    protocol::CMD_POLL_STATUS as i32,
                    if s.power_on { 1 } else { 0 },
                    s.mode as i32,
                    s.temp_c,
                    s.fan_pct as i32,
                    s.voltage_dv as i32,
                    watts,
                ],
            )
        }
        protocol::DecodedFrame::Led(l) => new_jni_int_array(
            env,
            &[
                protocol::CMD_POLL_LED as i32,
                l.brightness as i32,
                l.led_mode as i32,
                l.speed as i32,
                l.r as i32,
                l.g as i32,
                l.b as i32,
            ],
        ),
        protocol::DecodedFrame::Ack { cmd, status } => {
            new_jni_int_array(env, &[cmd as i32, status as i32])
        }
    }
}

/// Returns `[batteryTempDc, socTempDc]` in 0.1°C units.
#[no_mangle]
pub unsafe extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeReadPhoneTemps(
    env: JNIEnv,
    _clazz: JClass,
) -> JObject {
    let batt = telemetry::read_phone_battery_temp_dc();
    let soc = telemetry::read_phone_soc_temp_dc();
    new_jni_int_array(env, &[batt, soc])
}

#[no_mangle]
pub extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativePushTempSample(
    _env: JNIEnv,
    _clazz: JClass,
    cooler_temp_c: c_int,
    phone_temp_dc: c_int,
) {
    telemetry::push_temp_sample(cooler_temp_c, phone_temp_dc);
}

#[no_mangle]
pub extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeClearTempHistory(
    _env: JNIEnv,
    _clazz: JClass,
) {
    telemetry::clear_temp_samples();
}

#[no_mangle]
pub unsafe extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeGetCoolerHistory(
    env: JNIEnv,
    _clazz: JClass,
) -> JObject {
    let hist = telemetry::snapshot_cooler_history();
    new_jni_int_array(env, &hist)
}

#[no_mangle]
pub unsafe extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeGetPhoneHistory(
    env: JNIEnv,
    _clazz: JClass,
) -> JObject {
    let hist = telemetry::snapshot_phone_history();
    new_jni_int_array(env, &hist)
}

/// Returns `[shouldApply(0/1), targetMode, targetFanPct]`.
#[no_mangle]
pub unsafe extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeEvaluateSmartControl(
    env: JNIEnv,
    _clazz: JClass,
    phone_temp_dc: c_int,
    cooler_temp_c: c_int,
    target_phone_c: c_int,
    anti_condensation: JBoolean,
    now_ms: i64,
) -> JObject {
    let d = auto_control::evaluate_smart_control(
        phone_temp_dc,
        cooler_temp_c,
        target_phone_c,
        anti_condensation != 0,
        now_ms.max(0) as u64,
    );
    new_jni_int_array(
        env,
        &[
            if d.should_apply { 1 } else { 0 },
            d.target_mode as i32,
            d.target_fan_pct as i32,
        ],
    )
}

#[no_mangle]
pub extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeResetSmartControl(
    _env: JNIEnv,
    _clazz: JClass,
) {
    auto_control::reset_smart_control();
}

#[no_mangle]
pub extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeHsvToRgb(
    _env: JNIEnv,
    _clazz: JClass,
    hue: f32,
    sat: f32,
    val: f32,
) -> c_int {
    auto_control::hsv_to_rgb(hue, sat, val) as c_int
}

#[no_mangle]
pub unsafe extern "C" fn Java_app_ruslin_cooler_core_CoolerNative_nativeRgbToHsv(
    env: JNIEnv,
    _clazz: JClass,
    r: c_int,
    g: c_int,
    b: c_int,
) -> JObject {
    let (h, s, v) = auto_control::rgb_to_hsv(r as u8, g as u8, b as u8);
    new_jni_float_array(env, &[h, s, v])
}
