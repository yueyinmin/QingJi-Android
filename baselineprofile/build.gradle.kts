// ============================================================
// Baseline Profile 生成器模块（v1.5.6 D批性能P1）
// ------------------------------------------------------------
// 这是 Android 官方 Baseline Profile Generator 的标准形态：
// 一个 com.android.test 模块，targetProjectPath 指向 :app，
// 在真机/模拟器上跑 BaselineProfileGenerator 的关键旅程，
// 把实际执行到的类/方法记录成 baseline-prof.txt 写回 app 源码。
//
// 它只在手动跑 generateBaselineProfile 时构建，assembleRelease /
// 单元测试都不会把它的代码打进正式包。生成方法与注意事项见
// 本目录 README.md。当前状态：BLOCKED——生成需要 API 28+ 设备
// （API 33+ 免 root），本批无真机/emulator，未实测生成。
// ============================================================
plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.androidx.baselineprofile)
}

android {
    namespace = "com.qingji.app.baselineprofile"
    compileSdk = 36

    defaultConfig {
        // Baseline Profile 生成要求设备 API 28+；生成器模块按官方模板取 28。
        minSdk = 28
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    targetProjectPath = ":app"

    experimentalProperties["android.experimental.self-instrumenting"] = true

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
}

baselineProfile {
    // 用 USB/Wi-Fi 连着的真机生成（mulin 本机），不自动拉托管模拟器：
    // 托管设备要下载系统镜像、且与真我真机热点分布可能不同。
    useConnectedDevices = true
}
