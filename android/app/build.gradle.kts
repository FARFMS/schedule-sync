plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.schedulesync.app"
    compileSdk = 36 // brief pinned 35, but androidx.activity 1.11.0 requires compileSdk >= 36 (checkDebugAarMetadata)
    defaultConfig {
        applicationId = "com.schedulesync.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // 生产服务器（腾讯云）。模拟器调试时改回 http://10.0.2.2:8080
        buildConfigField("String", "DEFAULT_BASE_URL", "\"http://139.199.228.102:8080\"")
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug { applicationIdSuffix = ".debug" }
        // D6 正式形态性能测试包：release 优化（不可调试/R8/资源压缩），沿用本机 debug 签名与 .debug 包后缀，
        // 便于用户直接覆盖旧 debug 安装并保留数据；仅用于自测，不是正式发布产物。
        // 说明：AGP 9 legacy DSL（android.newDsl=false）下新构建类型必须用 create("perf") 显式创建，
        // 与既有 debug/release 块（插件预建同名 accessor）写法不同但语义一致。
        create("perf") {
            initWith(getByName("release"))
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-perf"
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions {
        // T-02：Robolectric 需要 AGP 生成的合并 manifest/资源（test_config.properties）才能启动
        // Compose 测试宿主 activity（createComposeRule() 经 ActivityScenario 解析
        // androidx.activity.ComponentActivity，其声明来自 debugImplementation ui-test-manifest）。
        unitTests { isIncludeAndroidResources = true }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.animation)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.security.crypto)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.room.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
