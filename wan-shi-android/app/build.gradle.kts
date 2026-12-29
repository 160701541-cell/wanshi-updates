import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.ZipFile
import org.gradle.api.tasks.Exec

// 必须定义在 android{} 之前: signingConfigs 在脚本求值期就执行解码,
// 常量若定义在文件末尾此时尚未初始化为 null, Base64.decode 报 src null。
// 固定debug测试密钥(base64, 见signingConfigs注释)
// 公开仓库镜像: 固定debug密钥不进源码, 由 CI Secret WANSHI_DEBUG_KS_B64 注入;
// 未注入时回落默认debug签名(每台机器不同, 仅本地调试)。
val WANSHI_FIXED_DEBUG_KS_B64: String = System.getenv("WANSHI_DEBUG_KS_B64")?.trim().orEmpty()


plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
// Robolectric SDK35 (@Config sdk=[35]) 的 android-all-instrumented 工件:
// 版本须与 robolectric 4.16.1 DefaultSdkProvider 中 V(35) 条目一致
// (15 / 13954326 / i7), 升 Robolectric 时同步改这里, 否则离线模式报
// "no artifacts for org.robolectric:android-all-instrumented:...".
val robolectricAndroidAllVersion = "15-robolectric-13954326-i7"
// android-all 不再走 Gradle 依赖解析下载: Maven Central 对 CI 出口 IP
// 429 限流时 Gradle 无重试, 单测整批未执行即红 (2026-12-18 run
// 50217690991 实证)。改任务内多镜像轮换+退避重试下载, 已有完整
// jar 直接复用 (缓存), 校验 zip 可打开才落盘。
val robolectricJarFile = layout.buildDirectory
    .file("robolectric-deps/android-all-instrumented-$robolectricAndroidAllVersion.jar")
val copyRobolectricDeps by tasks.registering {
    inputs.property("robolectricAndroidAllVersion", robolectricAndroidAllVersion)
    outputs.file(robolectricJarFile)
    doLast {
        val out = robolectricJarFile.get().asFile
        fun validJar(f: File): Boolean =
            f.isFile && f.length() > 10_000_000L &&
                runCatching { ZipFile(f).use { it.size() > 0 } }.getOrDefault(false)
        if (validJar(out)) {
            logger.lifecycle("copyRobolectricDeps: 复用缓存 ${out.name} (${out.length()}B)")
            return@doLast
        }
        out.parentFile.mkdirs()
        val rel = "org/robolectric/android-all-instrumented/" +
            "$robolectricAndroidAllVersion/" +
            "android-all-instrumented-$robolectricAndroidAllVersion.jar"
        val mirrors = listOf(
            "https://maven-central.storage-download.googleapis.com/maven2",
            "https://repo1.maven.org/maven2",
            "https://repo.maven.apache.org/maven2",
            "https://maven.aliyun.com/repository/central"
        )
        var lastError: Exception? = null
        for (round in 1..6) {
            for (mirror in mirrors) {
                val tmp = File(out.parentFile, out.name + ".part")
                try {
                    val conn = URL("$mirror/$rel").openConnection() as HttpURLConnection
                    conn.connectTimeout = 30_000
                    conn.readTimeout = 120_000
                    conn.setRequestProperty("User-Agent", "wanshi-ci-gradle")
                    val code = conn.responseCode
                    if (code == 429 || code >= 500) {
                        val waitSec = conn.getHeaderField("Retry-After")?.toLongOrNull()
                            ?: (round * 10L)
                        logger.warn("copyRobolectricDeps: $mirror HTTP $code, 等 ${waitSec}s")
                        Thread.sleep(waitSec * 1000)
                        continue
                    }
                    check(code == 200) { "HTTP $code from $mirror" }
                    conn.inputStream.use { input ->
                        tmp.outputStream().use { input.copyTo(it, 1 shl 20) }
                    }
                    check(validJar(tmp)) { "下载文件校验失败 (${tmp.length()}B) from $mirror" }
                    tmp.renameTo(out)
                    logger.lifecycle(
                        "copyRobolectricDeps: $mirror 下载完成 ${out.length()}B (round $round)"
                    )
                    return@doLast
                } catch (e: Exception) {
                    lastError = e
                    logger.warn("copyRobolectricDeps: $mirror 失败 ${e.message}")
                    tmp.delete()
                }
            }
            Thread.sleep(round * 10_000L)
        }
        throw GradleException("android-all 多镜像重试下载失败", lastError)
    }
}

android {
    namespace = "com.wanshi.game"
    compileSdk = 36 // Android 16
    defaultConfig {
        applicationId = "com.wanshi.game"
        minSdk = 26
        targetSdk = 36 // Android 16: 边到边强制/预测返回默认开/大屏方向限制忽略
        versionCode = 75
        versionName = "0.4.53"
        // P0.5 构建发布标识：CI 注入提交与 run，本地构建显示 local。
        // Debug APK 只是测试构建，不是正式 Release。
        val gitCommit = System.getenv("GITHUB_SHA")?.trim().orEmpty().ifEmpty { "local" }
        val ciRun = System.getenv("GITHUB_RUN_ID")?.trim().orEmpty().ifEmpty { "local" }
        buildConfigField("String", "GIT_COMMIT", "\"$gitCommit\"")
        buildConfigField("String", "CI_RUN_ID", "\"$ciRun\"")
    }

    // 固定debug签名(2026-12-17真机签名冲突根因: CI每台runner随机生成debug密钥,
    // 每版证书都不同无法覆盖安装)。固定测试密钥随源码分发(base64内嵌, 私有仓库),
    // 仅debug测试包用, 不是正式发布密钥; 首次装此版需卸载旧版一次, 此后可覆盖升级。
    signingConfigs {
        getByName("debug") {
            if (WANSHI_FIXED_DEBUG_KS_B64.isNotEmpty()) {
                val ksFile = layout.buildDirectory.file("wanshi-fixed-debug.keystore").get().asFile
                ksFile.parentFile.mkdirs()
                ksFile.writeBytes(Base64.getMimeDecoder().decode(WANSHI_FIXED_DEBUG_KS_B64))
                storeFile = ksFile
            }
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    lint { checkReleaseBuilds = false } // 离线环境 lint 依赖不可达，R8 本体照常
    buildTypes {
        // v0.4.1 Release 评估：R8 压缩+资源收缩。签名用 debug 密钥（本地评估包，
        // 正式发布需用户 keystore）；Baseline Profile 需真机生成，见 QA 判定。
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    packaging {
        // Android 16 16KB 页面: .so 不压缩、16KB 边界对齐打包(AGP>=8.5.1),
        // Filament 1.65 arm64/x86_64 ELF LOAD 段实测 p_align=16384。
        jniLibs { useLegacyPackaging = false }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // 民居资产交付链: assets-archive/models/house.glb.b64 (文本仓存二进制资产,
    // 连接器只能推UTF-8) 由 decodeHouseAsset 解码到 generated/houseAssets/models/
    // 并作为 assets 源目录合入 APK; 缺失/损坏直接构建失败, 不静默假绿。
    sourceSets {
        getByName("main") {
            assets.srcDir(layout.buildDirectory.dir("generated/houseAssets").get().asFile)
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions {
        unitTests {
            // Robolectric 模拟器替代验收需要真实资源与原生图形渲染。
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "1024m"
                val qaOut = System.getProperty("wanshi.qa.out")
                    ?: System.getenv("WANSHI_QA_OUT")
                if (qaOut != null) it.systemProperty("wanshi.qa.out", qaOut)
                // Roborazzi 默认 verify 模式不写图，验收门禁要真实截图。
                it.systemProperty("roborazzi.test.record", "true")
                // /tmp 是 512M tmpfs 易满，Robolectric 原生库解压改走工作区。
                it.systemProperty("java.io.tmpdir", System.getenv("WANSHI_QA_TMP") ?: "/tmp")
                // android-all 由 Gradle 预取到本地 Maven 布局后离线使用:
                // Robolectric 运行时 MavenArtifactFetcher 无重试, CI 网络抖动
                // 即 classMethod IOException 整类挂 (2026-12-18 实证 2 类)。
                it.dependsOn(copyRobolectricDeps)
                it.systemProperty("robolectric.offline", "true")
                // 失败打印完整堆栈: 无消息 AssertionError 只剩一行帧时无法定位
                // (2026-12-18 TouchPartitionQaTest flaky 实证)。
                it.testLogging {
                    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                    showExceptions = true
                    showCauses = true
                    showStackTraces = true
                }
                it.systemProperty(
                    "robolectric.dependency.dir",
                    layout.buildDirectory.dir("robolectric-deps").get().asFile.absolutePath
                )
            }
        }
    }
}
dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    // batch4 C路 ink 接入：inkle ink 的 Java 运行时（叙事/事件分支/对话固定层，
    // 不替引擎账本）。1.3.3 为 Maven Central 最新版（2026-11-16 发布，Apache-2.0，
    // 2026-12-29 核实）；桥接层 text/InkBridge.kt，脚本 assets/ink/*.ink
    // 须经 inklecate 编译为 .ink.json 后加载，缺失时手搓事件层兜底。
    implementation("com.bladecoder.ink:blade-ink:1.3.3")
    // T11 真3D垂直切片: Filament 实时PBR渲染(民居GLB样板)
    implementation("com.google.android.filament:filament-android:1.65.0")
    implementation("com.google.android.filament:gltfio-android:1.65.0")
    implementation("com.google.android.filament:filament-utils-android:1.65.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    // 模拟器替代验收：Robolectric 原生渲染 + Roborazzi 截图 + Compose 点按。
    // 4.16.1 起支持 targetSdk 36(Android 16); 4.14.1 maxSdk 35, 升 target 后
    // Robolectric 验收 8 测 Method not mocked。测试仍 @Config(sdk=[35]) 走 JDK17。
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.41.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.41.0")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test:core-ktx:1.6.1")
    testImplementation("androidx.test.ext:junit:1.2.1")
}

// Filament 版本说明：1.82.0 三件套 AAR 元数据要求 compileSdk>=37，与本工程
// AGP 8.11.1 + compileSdk 36 仍不兼容(需37)，故本批用 1.65.0（UiHelper 等所用 API 一致）。
// 后续整批升级 AGP+compileSdk 37 后再升回新版。

// CI 编译错误具名通道: Kotlin e: file:line:col msg -> GitHub annotation
// (日志 API 需 admin, annotations 公开可读; 仅打印 add-matcher, 不改编译语义)
tasks.configureEach {
    if (name.contains("Kotlin") && name.startsWith("compile")) {
        doFirst {
            println("::add-matcher::.github/matchers/kotlin.json")
            println("::add-matcher::wan-shi-android/.github/matchers/kotlin.json")
        }
    }
}


// ---- 资产交付链 (民居垂直切片落仓) ----
val houseArchiveB64 = layout.projectDirectory.file("../assets-archive/models/house.glb.b64")
val houseGeneratedDir = layout.buildDirectory.dir("generated/houseAssets")
val strayGeneratedHouse = layout.projectDirectory.file("src/main/assets/models/house.glb")
val decodeHouseAsset by tasks.registering {
    inputs.file(houseArchiveB64)
    outputs.dir(houseGeneratedDir)
    doLast {
        // 模拟器workflow旧gen_house_glb步会往src assets写同名house.glb(未入git),
        // 与generated源目录duplicate merge失败且sha与manifest不符; 以归档解码版为准删除stray。
        val stray = strayGeneratedHouse.asFile
        if (stray.isFile) {
            stray.delete()
            logger.lifecycle("decodeHouseAsset: 删除stray generated house.glb, 以assets-archive解码版为准")
        }
        val src = houseArchiveB64.asFile
        check(src.isFile) { "民居资产归档缺失: $src (必需资产, 阻断构建)" }
        val bytes = Base64.getMimeDecoder().decode(src.readText())
        check(bytes.size > 100_000) { "house.glb 过小 ${bytes.size}B, 疑占位/损坏" }
        check(String(bytes, 0, 4) == "glTF") { "house.glb magic 不是 glTF" }
        val out = houseGeneratedDir.get().file("models/house.glb").asFile
        out.parentFile.mkdirs()
        out.writeBytes(bytes)
        val sha = MessageDigest.getInstance("SHA-256")
            .digest(bytes).joinToString("") { "%02x".format(it) }
        logger.lifecycle("decodeHouseAsset: models/house.glb ${bytes.size}B sha256=$sha")
    }
}
tasks.configureEach {
    if (name.startsWith("merge") && name.contains("Assets")) dependsOn(decodeHouseAsset)
    if (name == "preBuild") dependsOn(decodeHouseAsset)
}
// ---- 书房可交互切片资产 (同民居链: assets-archive/models/study_*.glb.b64 文本仓存,
// 解码进同一 generated/houseAssets/models/, 缺失/损坏阻断构建不静默) ----
val studyArchiveDir = layout.projectDirectory.dir("../assets-archive/models").asFile
val studyModelNames = listOf(
    "study_room", "study_desk", "study_drawer", "study_chair", "study_teapot",
    "study_cup", "study_vase", "study_book", "study_openbook", "study_lamp"
)
val decodeStudyAssets by tasks.registering {
    inputs.dir(studyArchiveDir)
    outputs.dir(houseGeneratedDir)
    doLast {
        for (name in studyModelNames) {
            val src = File(studyArchiveDir, "$name.glb.b64")
            check(src.isFile) { "书房资产归档缺失: $src (必需资产, 阻断构建)" }
            val bytes = Base64.getMimeDecoder().decode(src.readText())
            check(bytes.size > 5_000) { "$name.glb 过小 ${bytes.size}B, 疑占位/损坏" }
            check(String(bytes, 0, 4) == "glTF") { "$name.glb magic 不是 glTF" }
            val out = houseGeneratedDir.get().file("models/$name.glb").asFile
            out.parentFile.mkdirs()
            out.writeBytes(bytes)
            logger.lifecycle("decodeStudyAssets: models/$name.glb ${bytes.size}B")
        }
    }
}
tasks.configureEach {
    if (name.startsWith("merge") && name.contains("Assets")) dependsOn(decodeStudyAssets)
    if (name == "preBuild") dependsOn(decodeStudyAssets)
}
// ---- code63 蒙皮人物资产 (同书房链: assets-archive/models/person_*_core7.glb.b64
// 文本仓存, 解码进同一 generated/houseAssets/models/, 缺失/损坏阻断构建不静默) ----
val personModelNames = listOf("person_male_core7", "person_female_core7")
val decodePersonAssets by tasks.registering {
    inputs.dir(studyArchiveDir)
    outputs.dir(houseGeneratedDir)
    doLast {
        for (name in personModelNames) {
            val src = File(studyArchiveDir, "$name.glb.b64")
            check(src.isFile) { "人物资产归档缺失: $src (必需资产, 阻断构建)" }
            val bytes = Base64.getMimeDecoder().decode(src.readText())
            check(bytes.size > 100_000) { "$name.glb 过小 ${bytes.size}B, 疑占位/损坏" }
            check(String(bytes, 0, 4) == "glTF") { "$name.glb magic 不是 glTF" }
            val out = houseGeneratedDir.get().file("models/$name.glb").asFile
            out.parentFile.mkdirs()
            out.writeBytes(bytes)
            logger.lifecycle("decodePersonAssets: models/$name.glb ${bytes.size}B")
        }
    }
}
tasks.configureEach {
    if (name.startsWith("merge") && name.contains("Assets")) dependsOn(decodePersonAssets)
    if (name == "preBuild") dependsOn(decodePersonAssets)
}
// ---- code67 HD-2D 精灵资产 (同民居链: assets-archive/hd2d/*.webp.b64 文本仓存,
// 解码进同一 generated/houseAssets/hd2d/, sha256 逐张校验, 缺失/损坏阻断构建) ----
val hd2dArchiveDir = layout.projectDirectory.dir("../assets-archive/hd2d").asFile
val hd2dSpriteSha = mapOf(
    "cow" to "cc0ff292e72389fec3da9c703e3eeed8ed0cebf1ebc378915ed5e2655805958a",
    "dog" to "d122ba299d28dbaed088bd5684f7af39c982ea46b9ff98c4cdd445f9cf760444",
    "house_mid" to "68face1f8743de082243e7115fe84a7cc17ba6045e1a1aecf1d13a21704b7d3c",
    "house_poor" to "c90644bc6ec29aa05eeaba4cbaa435a5fe84bd700cc03bb0c3965355c53e2a91",
    "house_rich" to "37bf4cdfbd9f934c32d00be10e7e0da453d9187db74ffd4f40c106a24f498ac1",
    "person_e" to "9dfa05e89d7f6b5b31803742538d6c27e1b50d929c0b8b6d5f188ea61712a160",
    "person_n" to "cbb82897f16a6d624d0e7a8546fb5a7957c387b0664f533537181c5a8b93f23f",
    "person_s" to "e8a9bba274c4b4ea1e6ad5a7f8917650d2eacf186ab445ec6e24874acdf5ab25",
    "person_w" to "737c2edf8c4c6281b11eb6f876d914560d1c75f8cf00fef0b16c3cfe7094d4e9",
    "tile_dirt" to "c4cebebfd0869827e01c07c373a5a4f152eea7acd0922192dada35d69e357ef4",
    "tile_grass" to "9fe41687aed68d40610307dc8a7db6602d3c31fed614a6bf44a649ac59954af4",
    "tile_road" to "f13f1b10e7e9be687b2a3d74c4e17ccb972a6fba4f0d62efe83e2325770f813a",
    "tile_water" to "49da0125cb5e3131c45b2c7d4cee9ebb9d8c25109fe7037b9a99af12caf2ddb1",
)
val decodeHd2dAssets by tasks.registering {
    inputs.dir(hd2dArchiveDir)
    outputs.dir(houseGeneratedDir)
    doLast {
        for ((name, expectSha) in hd2dSpriteSha) {
            val src = File(hd2dArchiveDir, "$name.webp.b64")
            check(src.isFile) { "HD-2D 精灵归档缺失: $src (必需资产, 阻断构建)" }
            val bytes = Base64.getMimeDecoder().decode(src.readText())
            check(bytes.size > 1_000) { "$name.webp 过小 ${bytes.size}B, 疑占位/损坏" }
            check(String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WEBP") {
                "$name.webp magic 不是 WebP"
            }
            val sha = MessageDigest.getInstance("SHA-256")
                .digest(bytes).joinToString("") { "%02x".format(it) }
            check(sha == expectSha) { "$name.webp sha256 不符: $sha != $expectSha" }
            val out = houseGeneratedDir.get().file("hd2d/$name.webp").asFile
            out.parentFile.mkdirs()
            out.writeBytes(bytes)
            logger.lifecycle("decodeHd2dAssets: hd2d/$name.webp ${bytes.size}B sha256=$sha")
        }
    }
}
tasks.configureEach {
    if (name.startsWith("merge") && name.contains("Assets")) dependsOn(decodeHd2dAssets)
    if (name == "preBuild") dependsOn(decodeHd2dAssets)
}
// APK 资产完整性门禁: assembleDebug 后对真实 APK 跑 asset_gate.py,
// 必需资产 (models/house.glb) 缺失/损坏直接构建失败。
val verifyAssetGate by tasks.registering(Exec::class) {
    dependsOn(decodeHouseAsset)
    workingDir = layout.projectDirectory.dir("..").asFile
    commandLine(
        "python3", "tools/asset_gate.py",
        "--manifest", "app/src/main/assets/manifest.json",
        "--apk", "app/build/outputs/apk/debug/app-debug.apk",
        "--scene-refs", "tools/scene-refs.json"
    )
}
tasks.matching { it.name == "assembleDebug" }.configureEach { finalizedBy(verifyAssetGate) }
