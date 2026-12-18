import java.util.Base64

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
val robolectricAndroidAll by configurations.creating
val copyRobolectricDeps by tasks.registering(Copy::class) {
    from(robolectricAndroidAll)
    into(
        layout.buildDirectory.dir(
            "robolectric-deps/org/robolectric/android-all-instrumented/" +
                robolectricAndroidAllVersion
        )
    )
    rename { "android-all-instrumented-$robolectricAndroidAllVersion.jar" }
}

android {
    namespace = "com.wanshi.game"
    compileSdk = 36 // Android 16
    defaultConfig {
        applicationId = "com.wanshi.game"
        minSdk = 26
        targetSdk = 36 // Android 16: 边到边强制/预测返回默认开/大屏方向限制忽略
        versionCode = 43
        versionName = "0.4.21"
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
                it.systemProperty(
                    "robolectric.dependency.dir",
                    layout.buildDirectory.dir("robolectric-deps").get().asFile.absolutePath
                )
            }
        }
    }
}
dependencies {
    robolectricAndroidAll(
        "org.robolectric:android-all-instrumented:$robolectricAndroidAllVersion"
    )
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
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

