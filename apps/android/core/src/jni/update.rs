//! 独立版的更新清单使用专用公钥，所有 Android 版本共用同一套 Ed25519 验签。
use ::jni::JNIEnv;
use ::jni::objects::{JByteArray, JObject};
use ::jni::sys::{JNI_FALSE, JNI_TRUE, jboolean};
use base64::Engine;
use base64::engine::general_purpose::STANDARD;
use ring::signature::{ED25519, UnparsedPublicKey};

const PUBLIC_KEY: &str = include_str!("../../../scripts/update-public.pem");

fn verify(index: &[u8], signature: &[u8]) -> bool {
    // OpenSSL 生成的 Ed25519 SubjectPublicKeyInfo，12 字节算法头后是 32 字节公钥。
    let Ok(der) = STANDARD.decode(PUBLIC_KEY.lines().nth(1).unwrap_or_default()) else {
        return false;
    };
    der.len() == 44
        && UnparsedPublicKey::new(&ED25519, &der[12..])
            .verify(index, signature)
            .is_ok()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_qingjian_inputmethod_core_Native_verifyUpdate(
    env: JNIEnv<'_>,
    _this: JObject<'_>,
    index: JByteArray<'_>,
    signature: JByteArray<'_>,
) -> jboolean {
    match (
        env.convert_byte_array(index),
        env.convert_byte_array(signature),
    ) {
        (Ok(bytes), Ok(sig)) if verify(&bytes, &sig) => JNI_TRUE,
        _ => JNI_FALSE,
    }
}
