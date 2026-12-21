#!/usr/bin/env bash
# dkv587 的独立发行包。签名材料留在仓库外，校验通过后才替换本地 APK。
set -euo pipefail
cd "$(dirname "$0")/../../.."
root="$PWD"
version=0.4.45
fingerprint=92af3a9b3e5776103aa739c6edca99399a49854577e075c226a09c747acb1622

fail() { echo "$*" >&2; exit 1; }
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
bt="$ANDROID_HOME/build-tools/36.0.0"
[[ -x "$bt/apksigner" ]] || fail "请先安装 Android Build Tools 36.0.0"
if [[ -z "${JAVA_HOME:-}" && -d /opt/homebrew/opt/openjdk@17 ]]; then
  export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
fi
export PATH="${JAVA_HOME:+$JAVA_HOME/bin:}$HOME/.cargo/bin:$PATH"
if [[ -z "${CARGO_HOME:-}" && -d "$root/target/android-local/tool-cargo/registry" ]]; then
  export CARGO_HOME="$root/target/android-local/tool-cargo"
fi

if ! tools/release/data-fetch.sh --platform android --verify; then
  tools/release/data-fetch.sh --platform android
  tools/release/data-fetch.sh --platform android --verify
fi

keydir="$HOME/.android/qingjian-dkv587"
export QINGJIAN_ANDROID_KEYSTORE="${QINGJIAN_ANDROID_KEYSTORE:-$keydir/qingjian-release.p12}"
[[ -r "$QINGJIAN_ANDROID_KEYSTORE" ]] || fail "找不到青简发布密钥库"
export QINGJIAN_ANDROID_KEY_ALIAS=qingjian
if [[ -z "${QINGJIAN_ANDROID_KEYSTORE_PASSWORD:-}" ]]; then
  QINGJIAN_ANDROID_KEYSTORE_PASSWORD="$(security find-generic-password -s io.github.dkv587.qingjian.release -a qingjian -w)" ||
    fail "请从密码管理器恢复密钥库密码"
fi
export QINGJIAN_ANDROID_KEYSTORE_PASSWORD
export QINGJIAN_ANDROID_KEY_PASSWORD="$QINGJIAN_ANDROID_KEYSTORE_PASSWORD"
cert="$(keytool -exportcert -keystore "$QINGJIAN_ANDROID_KEYSTORE" -alias qingjian \
  -storepass:env QINGJIAN_ANDROID_KEYSTORE_PASSWORD | shasum -a 256)"
[[ "${cert%% *}" == "$fingerprint" ]] || fail "签名证书与已发布版本不一致"

cd apps/android
./gradlew --no-daemon -PforkRelease="$version" -PandroidAbis=arm64-v8a testReleaseUnitTest assembleRelease
unset QINGJIAN_ANDROID_KEY_PASSWORD
pass="$QINGJIAN_ANDROID_KEYSTORE_PASSWORD"
unset QINGJIAN_ANDROID_KEYSTORE_PASSWORD
apk=app/build/outputs/apk/release/app-release.apk
signers="$("$bt/apksigner" verify --print-certs "$apk")"
grep -Fxq "Signer #1 certificate SHA-256 digest: $fingerprint" <<< "$signers" || fail "APK 签名校验失败"
"$bt/zipalign" -c -P 16 4 "$apk"
info="$("$bt/aapt" dump badging "$apk")"
grep -Fq "package: name='io.github.dkv587.qingjian' " <<< "$info" || fail "包名错误"
grep -Fq "versionName='$version'" <<< "$info" || fail "版本号错误"
IFS=. read -r major minor patch <<< "$version"
grep -Fq "versionCode='$((10#$major * 10000 + 10#$minor * 100 + 10#$patch))'" <<< "$info" || fail "版本码错误"
grep -Fxq "sdkVersion:'26'" <<< "$info" || fail "最低系统版本错误"
grep -Fq "android.permission.REQUEST_INSTALL_PACKAGES" <<< "$info" || fail "独立版缺少安装请求权限"
grep -Fxq "application-label:'青简输入法'" <<< "$info" || fail "应用名称错误"
grep -Fxq "native-code: 'arm64-v8a'" <<< "$info" || fail "ABI 错误"
if grep -q '^application-debuggable' <<< "$info"; then fail "不能发布可调试的包"; fi

out="$root/target/android/release"
mkdir -p "$out"
stage="$(mktemp -d "$out/.stage.XXXXXX")"
trap 'rm -rf "$stage"' EXIT
cp "$apk" "$stage/青简输入法.apk"
(cd "$stage" && shasum -a 256 青简输入法.apk > 青简输入法.apk.sha256)
printf '%s\n' "$pass" | python3 "$root/apps/android/scripts/update_index.py" sign "$stage" "$version"
unset pass
mv "$stage/"* "$out/"
echo "已生成 $version  $out/青简输入法.apk"
