//! 进程内所有输入和设置窗口共用的隐私开关，启动时在日志和引擎之前设置。

use std::sync::atomic::{AtomicBool, Ordering};

use ::jni::JNIEnv;
use ::jni::objects::JObject;
use ::jni::sys::{JNI_FALSE, jboolean};

static ACTIVE: AtomicBool = AtomicBool::new(false);

pub(super) fn active() -> bool {
    ACTIVE.load(Ordering::Acquire)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_setPrivacyMode<'local>(
    _env: JNIEnv<'local>,
    _this: JObject<'local>,
    on: jboolean,
) {
    let active = on != JNI_FALSE;
    ACTIVE.store(active, Ordering::Release);
    qingjian_predict::set_cloud_blocked(active);
}
