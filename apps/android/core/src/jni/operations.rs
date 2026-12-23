//! 返回一帧的出口：每个对应 [`Session`] 的一个操作。

use ::jni::JNIEnv;
use ::jni::objects::{JObject, JString};
use ::jni::sys::{jboolean, jint, jlong, jstring};
use qingjian_core::nine_key::Keypad;

use super::frame;
use crate::session::Session;

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_setPriority<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    index: jint,
    value: jint,
) -> jstring {
    let (Ok(index), Ok(value)) = (usize::try_from(index), i8::try_from(value)) else {
        return std::ptr::null_mut();
    };
    frame(env, handle, |session| session.set_priority(index, value))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_verifyNineContext<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    before: JString<'local>,
) {
    let before = env
        .get_string(&before)
        .map(String::from)
        .unwrap_or_default();
    super::with_session(handle, |s| s.verify_nine_context(&before));
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_retryDeletedWord<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    word: JString<'local>,
    keys: JString<'local>,
    erased: jint,
) {
    let (Ok(word), Ok(keys), Ok(erased)) = (
        env.get_string(&word).map(String::from),
        env.get_string(&keys).map(String::from),
        usize::try_from(erased),
    ) else {
        return;
    };
    super::with_session(handle, |s| s.retry_deleted_word(&word, &keys, erased));
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_retryKeys<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    keys: JString<'local>,
) -> jstring {
    let Ok(keys) = env.get_string(&keys).map(String::from) else {
        return std::ptr::null_mut();
    };
    frame(env, handle, |session| session.retry_keys(&keys))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_push<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    code_point: jint,
) -> jstring {
    let Some(c) = u32::try_from(code_point).ok().and_then(char::from_u32) else {
        return std::ptr::null_mut();
    };
    frame(env, handle, |session| session.push(c))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_backspace<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    repeat: jboolean,
) -> jstring {
    frame(env, handle, |session| session.backspace(repeat != 0))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_select<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    index: jint,
) -> jstring {
    let Ok(index) = usize::try_from(index) else {
        return std::ptr::null_mut();
    };
    frame(env, handle, |session| session.select(index))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_selectEnglish<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    index: jint,
    before: JString<'local>,
) -> jstring {
    let Ok(index) = usize::try_from(index) else {
        return std::ptr::null_mut();
    };
    let before = env
        .get_string(&before)
        .map(String::from)
        .unwrap_or_default();
    frame(env, handle, |session| {
        session.select_english(index, &before)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_toggleSingleChars<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
) -> jstring {
    frame(env, handle, Session::toggle_single_chars)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_moveCaret<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    index: jint,
) -> jstring {
    let Ok(index) = usize::try_from(index) else {
        return std::ptr::null_mut();
    };
    frame(env, handle, |session| session.move_caret(index))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_selectTranslation<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    index: jint,
    sense: jint,
) -> jstring {
    let (Ok(index), Ok(sense)) = (usize::try_from(index), usize::try_from(sense)) else {
        return std::ptr::null_mut();
    };
    frame(env, handle, |session| {
        session.select_translation(index, sense)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_forget<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    index: jint,
) -> jstring {
    let Ok(index) = usize::try_from(index) else {
        return std::ptr::null_mut();
    };
    frame(env, handle, |session| session.forget(index))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_commitRaw<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
) -> jstring {
    frame(env, handle, Session::commit_raw)
}

/// 删除键上划清掉了光标前的 `text`（壳已经删了）：帧里放一个「撤销」。
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_cleared<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    text: JString<'local>,
) -> jstring {
    let Ok(text) = env.get_string(&text).map(String::from) else {
        return std::ptr::null_mut();
    };
    frame(env, handle, |session| session.cleared(&text))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_clear<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
) -> jstring {
    frame(env, handle, Session::clear)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_setNineKey<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    on: jboolean,
    fourteen: jboolean,
) -> jstring {
    let keypad = match (on != 0, fourteen != 0) {
        (false, _) => None,
        (true, false) => Some(Keypad::Nine),
        (true, true) => Some(Keypad::Fourteen),
    };
    frame(env, handle, |session| session.set_nine_key(keypad))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_pin<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    alternative: JString<'local>,
) -> jstring {
    let Ok(alternative) = env.get_string(&alternative).map(String::from) else {
        return std::ptr::null_mut();
    };
    frame(env, handle, |session| session.pin(&alternative))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_setEnglishMode<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    on: jboolean,
) -> jstring {
    frame(env, handle, |session| session.set_english_mode(on != 0))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_suggestEnglish<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    typed: JString<'local>,
) -> jstring {
    let Ok(typed) = env.get_string(&typed).map(String::from) else {
        return std::ptr::null_mut();
    };
    frame(env, handle, |session| session.suggest_english(&typed))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_complete<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    before_cursor: JString<'local>,
    deleted: jboolean,
) -> jstring {
    let Ok(before_cursor) = env.get_string(&before_cursor).map(String::from) else {
        return std::ptr::null_mut();
    };
    frame(env, handle, |session| {
        session.complete_at_cursor(&before_cursor, deleted != 0)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_setZhuyin<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    on: jboolean,
) -> jstring {
    frame(env, handle, |session| session.set_zhuyin(on != 0))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_space<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
) -> jstring {
    frame(env, handle, Session::space)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_setJapanese<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    on: jboolean,
) -> jstring {
    frame(env, handle, |session| session.set_japanese(on != 0))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_setTraditional<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    on: jboolean,
) -> jstring {
    frame(env, handle, |session| session.set_traditional(on != 0))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_setShuangpin<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    scheme: JString<'local>,
    raw_preedit: jboolean,
) -> jstring {
    let Ok(scheme) = env.get_string(&scheme).map(String::from) else {
        return std::ptr::null_mut();
    };
    frame(env, handle, |session| {
        session.set_shuangpin(&scheme, raw_preedit != 0)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_setWubi<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    on: jboolean,
    mixed: jboolean,
    clear_on_empty: jboolean,
) -> jstring {
    frame(env, handle, |session| {
        session.set_wubi(on != 0, mixed != 0, clear_on_empty != 0)
    })
}
