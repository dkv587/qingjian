//! 输入习惯管理由主线程串行调用，操作期间句柄不会被释放。
use std::panic::catch_unwind;
use std::path::Path;

use ::jni::JNIEnv;
use ::jni::objects::{JObject, JString};
use ::jni::sys::{jint, jlong, jstring};

use super::{frame, with_session};
use crate::session::Session;

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_manageHabits<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    dir: JString<'local>,
    cmd: JString<'local>,
) -> jstring {
    let (Ok(dir), Ok(cmd)) = (
        env.get_string(&dir).map(String::from),
        env.get_string(&cmd).map(String::from),
    ) else {
        return std::ptr::null_mut();
    };
    let result = catch_unwind(|| {
        let command = serde_json::from_str(&cmd).ok()?;
        let response = if handle == 0 {
            Session::stored_habits(Path::new(&dir), command)?
        } else {
            with_session(handle, |s| s.manage_habits(command))??
        };
        serde_json::to_string(&response).ok()
    })
    .ok()
    .flatten();
    result
        .and_then(|s| env.new_string(s).ok())
        .map(JString::into_raw)
        .unwrap_or(std::ptr::null_mut())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_blockCandidate<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    index: jint,
) -> jstring {
    let Ok(index) = usize::try_from(index) else {
        return std::ptr::null_mut();
    };
    frame(env, handle, |s| s.block_candidate(index))
}
