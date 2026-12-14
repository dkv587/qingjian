package app.qingjian.inputmethod.update

import android.os.Build
import app.qingjian.inputmethod.BuildConfig
import app.qingjian.inputmethod.core.Native
import org.json.JSONObject
import java.net.URL

/** 仅在验签后读取字段。下载地址由固定仓库和受限的版本号拼出，清单不能指定外部 URL。 */
internal class UpdateRelease private constructor(
    val version: String,
    val code: Int,
    val notes: String,
    val bytes: Long,
    val sha256: String,
) {
    val url = "$RELEASES/download/fork-android-v$version/qingjian-$version-arm64.apk"

    fun newerThan(installed: Int) = code > installed

    companion object {
        const val PACKAGE = "io.github.dkv587.qingjian"
        const val RELEASES = "https://github.com/dkv587/qingjian/releases"
        const val INDEX = "$RELEASES/latest/download/android-update.json"
        const val MAX_INDEX = 16 * 1024

        fun parse(data: ByteArray, signature: ByteArray): UpdateRelease {
            require(data.size in 1..MAX_INDEX && signature.size == 64 && Native.verifyUpdate(data, signature))
            val json = JSONObject(data.toString(Charsets.UTF_8))
            val version = json.getString("version")
            val code = json.getInt("versionCode")
            val bytes = json.getLong("bytes")
            val sha = json.getString("sha256")
            require(json.getInt("schema") == 1)
            return validated(
                json.getString("package"), version, code, json.getString("file"), bytes, sha,
                json.getString("notes"), json.getString("abi"), json.getInt("minSdk"),
                Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS.toList(),
            )
        }

        fun validated(
            packageName: String, version: String, code: Int, file: String, bytes: Long, sha: String,
            notes: String, abi: String, minSdk: Int, sdk: Int, abis: List<String>,
        ): UpdateRelease {
            require(packageName == PACKAGE)
            require(code == versionCode(version) && code > 0)
            require(file == "qingjian-$version-arm64.apk")
            require(bytes in 1..512L * 1024 * 1024 && sha.matches(Regex("[a-f0-9]{64}")))
            require(abi == "arm64-v8a" && abi in abis)
            require(minSdk in 26..sdk)
            return UpdateRelease(version, code, notes, bytes, sha)
        }

        fun versionCode(version: String): Int {
            require(version.matches(Regex("""[0-9]{1,5}\.[0-9]{1,2}\.[0-9]{1,2}""")))
            val (major, minor, patch) = version.split('.').map(String::toInt)
            return major * 10000 + minor * 100 + patch
        }

        fun trusted(url: URL): Boolean =
            url.protocol == "https" && url.port in listOf(-1, 443) && url.userInfo == null &&
                url.host in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

        val enabled = BuildConfig.APPLICATION_ID == PACKAGE && !BuildConfig.DEBUG
    }
}
