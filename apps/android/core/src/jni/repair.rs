//! 九键纠错。句柄只在主线程访问，后台任务只读本机数据，换字按下标确认。
use ::jni::JNIEnv;
use ::jni::objects::{JIntArray, JObject, JString};
use ::jni::sys::{jboolean, jint, jlong, jstring};

use super::{frame, with_session};
use crate::session::Session;

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_canRepair(
    _: JNIEnv,
    _: JObject,
    handle: jlong,
) -> jboolean {
    with_session(handle, |s| s.can_repair())
        .unwrap_or(false)
        .into()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_startRepair(
    _: JNIEnv,
    _: JObject,
    handle: jlong,
    same_keys: jboolean,
) -> jboolean {
    with_session(handle, |s| {
        if same_keys != 0 {
            s.start_alternatives()
        } else {
            s.start_repair()
        }
    })
    .unwrap_or(false)
    .into()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_cancelRepair(
    _: JNIEnv,
    _: JObject,
    handle: jlong,
) {
    with_session(handle, Session::cancel_repair);
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_pollRepair(
    env: JNIEnv,
    _: JObject,
    handle: jlong,
) -> jstring {
    let Some(json) = with_session(handle, |s| {
        let rows = s.poll_repair()?;
        serde_json::to_string(&(rows, s.replacement_preview())).ok()
    })
    .flatten() else {
        return std::ptr::null_mut();
    };
    env.new_string(json)
        .map(JString::into_raw)
        .unwrap_or(std::ptr::null_mut())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_selectRepair(
    env: JNIEnv,
    _: JObject,
    handle: jlong,
    index: jint,
    picks: JIntArray,
) -> jstring {
    let indices = if picks.is_null() {
        None
    } else {
        let size = env.get_array_length(&picks).unwrap_or(0).clamp(0, 48);
        let mut result = vec![0; size as usize];
        if env.get_int_array_region(&picks, 0, &mut result).is_err() {
            result.clear();
        }
        Some(result)
    };
    frame(env, handle, |s| match indices {
        None => s.select_repair(index as usize),
        Some(edits) => s.select_replacements(&edits),
    })
}
