import com.android.build.api.artifact.SingleArtifact
import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

// 仓库根（ime/）：Rust workspace 与随包数据都从这里取。
val repoRoot = rootDir.resolve("../..").canonicalFile
val nativeLibs = layout.buildDirectory.dir("native/jniLibs")
val bundledAssets = layout.buildDirectory.dir("bundled/assets")
val androidAbis = providers.gradleProperty("androidAbis").orElse("arm64-v8a").get()
    .split(",").map(String::trim).filter(String::isNotEmpty)
require(androidAbis.isNotEmpty() && androidAbis.all { it in setOf("arm64-v8a", "x86_64") }) {
    "androidAbis must contain arm64-v8a or x86_64"
}

// 版本号取 core/Cargo.toml；versionCode = 主*10000 + 次*100 + 修订，-dev 与正式版同号
val appVersion = rootDir.resolve("core/Cargo.toml").readLines()
    .first { it.startsWith("version = ") }
    .substringAfter('"').substringBefore('"')
fun androidVersionCode(version: String) = version.substringBefore('-').split('.').map(String::toInt)
    .let { (major, minor, patch) -> major * 10000 + minor * 100 + patch }

// 开发版的版本名接 git 短哈希（0.4.2-dev-1a2b3c4，工作区有改动加 +），与桌面安装包、「关于」页一致，
// 看得出装的是哪个提交；拿不到 git 时只写版本号，正式版不接
fun git(vararg args: String): String = providers.exec {
    commandLine("git", "-C", repoRoot.path, *args)
    isIgnoreExitValue = true
}.standardOutput.asText.get().trim()
val appVersionName = if (appVersion.endsWith("-dev")) {
    val rev = git("rev-parse", "--short", "HEAD")
    when {
        rev.isEmpty() -> appVersion
        git("status", "--porcelain").isNotEmpty() -> "$appVersion-$rev+"
        else -> "$appVersion-$rev"
    }
} else {
    appVersion
}

// 发版 CI 从 Secrets 注入，见 docs/notes/release.md
val releaseKeystore = System.getenv("QINGJIAN_ANDROID_KEYSTORE")?.takeIf { it.isNotEmpty() }
val forkVersion = providers.gradleProperty("forkRelease").orNull

android {
    namespace = "app.qingjian.inputmethod"
    compileSdk = 36
    ndkVersion = "29.0.13599879"

    defaultConfig {
        applicationId = "app.qingjian.inputmethod"
        minSdk = 26
        targetSdk = 36
        versionCode = androidVersionCode(appVersion)
        versionName = appVersionName
        ndk { abiFilters += androidAbis }
    }

    if (releaseKeystore != null) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("QINGJIAN_ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("QINGJIAN_ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("QINGJIAN_ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        debug {
            // 并排安装时用独立包名，桌面与输入法列表的名称由 sideBySide 资源提供。
            if (project.hasProperty("sideBySide")) {
                applicationIdSuffix = ".dev"
                versionNameSuffix = "-test"
            }
        }
        release {
            isMinifyEnabled = false
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets["main"].apply {
        jniLibs.srcDir(nativeLibs)
        assets.srcDir(bundledAssets)
        assets.srcDir(layout.buildDirectory.dir("speech/assets"))
    }
    if (project.hasProperty("sideBySide")) sourceSets["debug"].res.srcDir("src/sideBySide/res")
    if (forkVersion != null) sourceSets["release"].res.srcDir("src/sideBySide/res")
    if (forkVersion != null) sourceSets["release"].manifest.srcFile("src/fork/AndroidManifest.xml")
}

// 本地独立发版沿用首次签名包的包名，普通构建与上游 CI 保持原样。
if (forkVersion != null) {
    require(releaseKeystore != null) { "Missing release keystore" }
    require(forkVersion.matches(Regex("""[0-9]+\.[0-9]{1,2}\.[0-9]{1,2}""")))
    androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
        variant.applicationId.set("io.github.dkv587.qingjian")
        variant.outputs.forEach {
            it.versionName.set(forkVersion)
            it.versionCode.set(androidVersionCode(forkVersion))
        }
    }
}

if (project.hasProperty("sideBySide")) {
    androidComponents.onVariants(androidComponents.selector().withBuildType("debug")) { variant ->
        val apkDir = variant.artifacts.get(SingleArtifact.APK)
        val exportApk = tasks.register<Copy>("exportSideBySideApk") {
            from(apkDir) { include("*.apk") }
            into(repoRoot.resolve("target/android"))
            rename { "青简输入法.apk" }
        }
        tasks.matching { it.name == "assembleDebug" }.configureEach { dependsOn(exportApk) }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

// Rust 侧：cargo ndk 编出 libqingjian_android.so，放进 jniLibs 源目录。要先 `cargo install cargo-ndk`。
val cargoNdk by tasks.registering(Exec::class) {
    group = "qingjian"
    description = "cargo ndk 编译 qingjian-android（${androidAbis.joinToString()}，release）"
    workingDir = repoRoot
    val ndkDir = android.sdkDirectory.resolve("ndk/${android.ndkVersion}")
    environment("ANDROID_NDK_HOME", ndkDir.absolutePath)
    commandLine(
        "cargo", "ndk",
        *androidAbis.flatMap { listOf("-t", it) }.toTypedArray(),
        "--platform", "26",
        "-o", nativeLibs.get().asFile.absolutePath,
        "build", "-p", "qingjian-android", "--release", "--locked",
    )
    // 增量交给 cargo 判断，这里每次都跑
    outputs.upToDateWhen { false }
}

// 随包数据：data/generated/ 的产品数据优先，没有就退回 assets/sample/ 样例（与 mac 的 bundle.sh 同一规矩）。
val stageData by tasks.registering(Sync::class) {
    group = "qingjian"
    description = "把随包数据放进 assets/data/"
    val generated = repoRoot.resolve("data/generated")
    val hasGenerated = generated.resolve("dict.qj").isFile
    into(bundledAssets.map { it.dir("data") })
    if (hasGenerated) {
        // 随包词库按 tools/release/dicts.lock 从词库仓库取，语言模型（含章·章句轻量版 zhangju-lite.qjm）按 models.lock 取（data-fetch.sh 解到 data/generated/）；安卓没有越南语输入，不带越南语两本。
        // 其他释义表与领域词库在设置里下载
        from(generated) { include("dict.qj", "zhangju-lite.qjm", "glossary-en.qj", "glossary-zh.qj", "english.qj", "dicts/idioms.qj", "dicts/general.qj") }
        // 五笔码表（形码方案用，与 PC 随包的同一本），放在数据目录顶层
        from(generated.resolve("schemes")) { include("wubi86.qj") }
    } else {
        from(repoRoot.resolve("assets/sample")) { include("dict.tsv", "glossary-en.tsv", "english.tsv") }
    }
    from(repoRoot.resolve("assets/emoji")) { include("emoji-zh.tsv", "emoji-en.tsv") }
    // 词汇等级表（英语 CEFR、日语 JLPT），生词本按级筛与统计页按级分用
    from(repoRoot.resolve("assets/levels")) { include("levels-*.tsv") }
}

tasks.named("preBuild") {
    dependsOn(cargoNdk, stageData, "stageVoice")
}

dependencies {
    implementation("org.apache.commons:commons-compress:1.28.0")
    implementation("androidx.autofill:autofill:1.3.0")
    implementation("androidx.core:core:1.13.1")
    testImplementation("junit:junit:4.13.2")
}

// 只在构建时下载，按 SHA-256 固定版本。手机端直接从 APK 读取普通话模型。
fun verifiedDownload(taskName: String, url: String, sha256: String): TaskProvider<Task> {
    val target = rootDir.resolve(".gradle/voice/$sha256/${url.substringAfterLast('/')}")
    return tasks.register(taskName) {
        inputs.property("url", url)
        inputs.property("sha256", sha256)
        outputs.file(target)
        doLast {
            fun matches(file: File): Boolean {
                val digest = MessageDigest.getInstance("SHA-256")
                file.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
                return digest.digest().joinToString("") { "%02x".format(it) } == sha256
            }
            if (target.isFile && matches(target)) return@doLast
            check(!gradle.startParameter.isOffline) { "Missing verified asset: $target" }
            val temp = File.createTempFile("voice-", ".part", target.parentFile)
            try {
                val connection = URI(url).toURL().openConnection()
                connection.connectTimeout = 30_000
                connection.readTimeout = 90_000
                connection.getInputStream().use { input -> temp.outputStream().use { input.copyTo(it) } }
                check(matches(temp)) { "SHA-256 mismatch for $url" }
                check(temp.renameTo(target)) { "Cannot install $target" }
            } finally {
                temp.delete()
            }
        }
    }
}

val releases = "https://github.com/k2-fsa/sherpa-onnx/releases/download"
val speechRuntime = verifiedDownload(
    "fetchSpeechRuntime", "$releases/v1.13.2/sherpa-onnx-static-link-onnxruntime-1.13.2.aar",
    "9b2a290b8c7f31bd0aba35abb4628e87fe8d0eb71796a98aa12f3acd089ceaed",
)
dependencies.add("implementation", files(speechRuntime))

val model = verifiedDownload(
    "fetchSpeechModel", "$releases/asr-models/sherpa-onnx-streaming-zipformer-small-ctc-zh-int8-2025-04-01.tar.bz2",
    "b3b309f7ce4a737195fcc6963ea19b0653a7d3401580af5ae0d3e284cbb71f0b",
)
val ort = "https://raw.githubusercontent.com/microsoft/onnxruntime/v1.24.3"
val licenses = listOf(
    verifiedDownload(
        "fetchSherpaLicense", "https://raw.githubusercontent.com/k2-fsa/sherpa-onnx/v1.13.2/LICENSE",
        "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30",
    ),
    verifiedDownload(
        "fetchOrtLicense", "$ort/LICENSE",
        "2f07c72751aed99790b8a4869cf2311df85a860b22ded05fa22803587a48922c",
    ),
    verifiedDownload(
        "fetchOrtNotices", "$ort/ThirdPartyNotices.txt",
        "0e07b95f3a8d6230037707c5c4a2b554d12c4cb67369669ac255635528ffcee2",
    ),
)

tasks.register<Sync>("stageVoice") {
    into(layout.buildDirectory.dir("speech/assets/voice"))
    dependsOn(model)
    from(tarTree(resources.bzip2(files(model).singleFile))) {
        include("*/tokens.txt", "*/*.int8.onnx")
        includeEmptyDirs = false
        eachFile { path = name }
    }
    from("src/main/voice/NOTICE.txt") { into("licenses") }
    licenses.forEach { source ->
        from(files(source)) {
            into("licenses")
            rename { "${source.name}.txt" }
        }
    }
}
