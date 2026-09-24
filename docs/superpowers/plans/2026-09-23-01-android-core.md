# Android 核心（schedule-sync 客户端）Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 构建 schedule-sync 原生 Android 客户端核心——本地优先（Room）+ 版本号拉取同步的双人课表 APP，含周视图、拖拽建课、无感登录、邀请码配对、苹果式动效与全局震动反馈。

**Architecture:** 单 Activity + Compose；UI 改动先写 Room（即时响应），同步引擎按 `schedule_version` 对比拉取服务器、离线编辑进 `pending_ops` 队列有网补传。三页签（课表|空闲|设置）自研导航状态驱动 `AnimatedContent` 换页（不引 navigation 库——推入/退出动画要完全控制权）。网络层 Ktor Client + kotlinx-serialization，DTO 契约逐字段对照 `docs/API.md`（计划 1 交付物）。

**Tech Stack:** Kotlin 2.1.21 · AGP 9.4.0 · Gradle 9.7.1 · Jetpack Compose（BOM 2026.04.01）· Room 2.8.5（KSP 2.1.21-2.0.1）· Ktor Client 3.1.3 · DataStore 1.2.0 · security-crypto 1.1.0-alpha06 · Robolectric 4.16.1 · minSdk 26 / compileSdk 35 / targetSdk 35

**Spec:** `docs/REQUIREMENTS.md`（已批准；本计划为论据，执行者两份都读）
**后端契约:** `docs/API.md` + 共享染色向量 `docs/design/color-test-vectors.json`（计划 1 交付物）

**本计划范围（Plan 2/3 拆分）:** 核心 APP——工程/设计系统/网络/Room/登录配对/同步引擎/周视图/编辑/空闲页/设置页/端到端接通。**不含**（Plan 3）：课前提醒、桌面小部件（4×2/4×4）、教务 WebView 导入、纪念日挂件实体内容（设置页仅留入口占位按钮）。

**执行方式（已定）:** 方案 A 子代理驱动——每任务独立实现者 + 独立评审 + scoped 修复循环（max 5 轮）+ 终审。

---

## Global Constraints

（逐字来自 spec；每任务隐含遵守）

- 包体 < 20MB；默认无常驻服务、无轮询、无长连接——待机零额外耗电
- 数据按 pair_id 隔离（服务器侧已保证；客户端不得假设跨 pair 可见）；同步 = 打开时对比 **schedule_version 版本号**拉取，无推送、无变更通知
- 注册 = 用户名 + 密码（不做手机号）；**无感登录**：登录成功发长效 token 存本机加密区（Keystore/EncryptedSharedPreferences），启动静默续期免输密码，失效才回登录页
- **服务端永不接触教务系统凭证**——教务导入凭证只存本机（本计划仅设置页留入口，导入器属 Plan 3）
- 相邻异色：邻居 = ①同日 节次范围 touch/overlap（other.pe >= ps-1 && other.ps <= pe+1）②相邻日（含周环绕 1↔7）节次范围 overlap（other.pe >= ps && other.ps <= pe）；锁定色不改；**固定调色板确定性计算，双端结果一致**（共享向量 9 条 byte-exact 为契约）
- 冲突允许并存（同星期同节次不强校验）；离线冲突后写覆盖
- **底部三页签固定屏幕最下方：课表 | 空闲 | 设置**
- **全局苹果式动效 + 流畅度硬指标**：页面推入/退出、Tab 切换、弹层弹出收起、色块刷新淡入全走 iOS 式缓动（spring/ease-out），目标 60/120fps 不掉帧；动效统一走单一动效曲线常量表
- **全局震动反馈**（类 iPhone 按键质感）：点色块、Tab 切换、保存、删除确认、拖拽起止——分级（轻/中/成功/警告）
- **拖拽建课**：点无课时间段 → 从点击处向下/上拖拽划出时长 → 松手进编辑页自动填星期+节次范围；点而不拖 = 默认 2 节
- 空闲段文案**只标「空闲」**——禁止「我们的时光」类强归属文案（她的时间首先是她自己的）
- 手感基准 = 方案 B：保留 Wakeup 交互习惯（周视图、手势、操作路径），视觉/个性化重设计
- 设计北极星 = 苹果式：大圆角卡片、柔和课程色、适度留白、克制点睛动效；**恋爱元素少量点缀（主题色/纪念日挂件量级），课程表为主**
- 本质是课程表 APP；MVP 只服务两人，账号结构预留多用户
- 节次存节次不存钟点，钟点 = 显示层映射表（映射值为青农默认作息，待她确认后只改常量表一处）
- week_rule：`every_week / odd_only / even_only / range(X-Y)`——判定「今天是否真上课」必须先过 week_rule
- 原生 Android（Kotlin）；速度与轻量化并重，不堆重量级框架（本计划不引入 DI 框架、不引入 navigation 库）
- 中国网络环境：依赖仓库 mavenCentral + google()；Android SDK 走 dl.google.com
- 版本锚定计划日期（2026-09-23）；**若仓库解析失败，同 major/稳定线内升到当前最新稳定版并记 concern**（计划 1 build.gradle 同款条款）

## Review Focus

（spec 暗示但单任务测试默认不覆盖、最可能咬人的输入/条件——每行的测试钉在拥有它的任务里）

1. **版本号三态**：version 相等→不拉不写；服务器更大→全量拉取覆盖本地并刷新「最近更新于」；**离线/服务器 404/非2xx→显示本地缓存 + 错误指示，绝不白屏**——钉在 Task 6 SyncEngine 测试。
2. **静默续期并发**：两个在途请求同时 401 → 只发**一次** refresh（互斥），其余等结果后重放；refresh 也 401 → 清 token 回登录，不许死循环——钉在 Task 5 AuthRepository 测试。
3. **week_rule 过滤与教学周**：单双周边界（第 1 周是单？按 odd_only=周数奇数）、range(X-Y) 含端点、周环绕、教学周起点=起始周一（周日=7 归属正确周）——钉在 Task 4 WeekRule/教学周纯函数测试。
4. **pending_ops 重放幂等**：同一操作重复提交不双写（服务器以课程 id 为准 upsert）、失败留队下轮重试、成功才出队、队列顺序保持——钉在 Task 6 测试。
5. **拖拽手势边界**：起点已有课→不启动拖拽；反向拖（向上）等价；拖过头（>7 节/超出 1..7）钳制；点而不拖=默认 2 节——拖拽→节次范围计算抽为纯函数，钉在 Task 9 测试。
6. **空闲文案中性硬规则**：空闲页全部文案来源枚举只含「空闲」——钉在 Task 10 断言（扫文案常量集合，出现归属词即红）。
7. **时区/日期**：所有「今天/周几/教学周」计算走单一 `Clock` 注入（测试用固定时钟），跨零点、系统时区变更不产生错日——Clock 贯穿 Task 4/6/9，测试显式固定时钟。

---

### Task 1: Android 工程脚手架 + SDK 环境

**Files:**
- Create: `android/settings.gradle.kts`、`android/build.gradle.kts`、`android/gradle.properties`、`android/gradle/libs.versions.toml`、`android/gradlew`(+bat/wrapper jar，由 wrapper 任务生成)
- Create: `android/app/build.gradle.kts`、`android/app/src/main/AndroidManifest.xml`、`android/app/src/main/java/com/schedulesync/app/MainActivity.kt`、`android/app/src/main/java/com/schedulesync/app/App.kt`
- Create: `android/app/src/test/java/com/schedulesync/app/SmokeTest.kt`
- Modify: `.gitignore`（仓库根，追加 android 段）
- Create: `docs/superpowers/adr/0001-android-stack.md`（10 行内的技术栈决策记录，供计划 3/后人查）

**Interfaces:**
- Consumes: 无（首任务）
- Produces: 可 `assembleDebug` 的工程；包名 `com.schedulesync.app`；Application 类 `App`（后续任务在此挂载初始化）；版本目录键 `versions`/`libraries`（后续任务引用的准确别名，见代码）

- [ ] **Step 0: 安装 Android SDK（本机当前无 SDK，已核实）**

Windows + git-bash，逐步执行（已核实的下载地址，2026-09-23 有效）：

```bash
mkdir -p "$LOCALAPPDATA/Android/Sdk/cmdline-tools"
cd "$TMPDIR"
curl -fL -o cmdtools.zip https://dl.google.com/android/repository/commandlinetools-win-15859902_latest.zip
unzip -q cmdtools.zip -d "$LOCALAPPDATA/Android/Sdk/cmdline-tools"
mv "$LOCALAPPDATA/Android/Sdk/cmdline-tools/cmdline-tools" "$LOCALAPPDATA/Android/Sdk/cmdline-tools/latest"
export ANDROID_HOME="$LOCALAPPDATA/Android/Sdk"
SDKMANAGER="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager.bat"
yes | cmd //c "$SDKMANAGER" --licenses > /dev/null 2>&1 || true
cmd //c "$SDKMANAGER" "platform-tools" "platforms;android-35" "build-tools;35.0.0"
```

在 `android/gradle.properties` 写入 `sdk.dir=C\\:/Users/Administrator/AppData/Local/Android/Sdk`（绝对路径写死，绕过 ANDROID_HOME 环境变量依赖）。
Expected: `sdkmanager --list_installed` 能看到 platform-tools / platforms;android-35 / build-tools;35.0.0。若 `dl.google.com` 拒连，重试一次并报 BLOCKED（不要改用第三方镜像地址）。

- [ ] **Step 1: 写版本目录与构建文件（版本全部钉死）**

`android/gradle/libs.versions.toml`:

```toml
[versions]
agp = "9.4.0"
kotlin = "2.1.21"
ksp = "2.1.21-2.0.1"
composeBom = "2026.04.01"
ktor = "3.1.3"
room = "2.8.5"
robolectric = "4.16.1"
coroutines = "1.10.2"
serialization = "1.9.0"
datastore = "1.2.0"
securityCrypto = "1.1.0-alpha06"
lifecycle = "2.9.1"
activity = "1.11.0"
junit = "4.13.2"
androidxTestExt = "1.2.1"

[libraries]
compose-bom = { group = "androidx.compose", name = "compose-bom", version.ref = "composeBom" }
compose-ui = { group = "androidx.compose.ui", name = "ui" }
compose-foundation = { group = "androidx.compose.foundation", name = "foundation" }
compose-material3 = { group = "androidx.compose.material3", name = "material3" }
compose-animation = { group = "androidx.compose.animation", name = "animation" }
compose-ui-tooling = { group = "androidx.compose.ui", name = "ui-tooling" }
compose-ui-tooling-preview = { group = "androidx.compose.ui", name = "ui-tooling-preview" }
compose-ui-test-junit4 = { group = "androidx.compose.ui", name = "ui-test-junit4" }
compose-ui-test-manifest = { group = "androidx.compose.ui", name = "ui-test-manifest" }
activity-compose = { group = "androidx.activity", name = "activity-compose", version.ref = "activity" }
lifecycle-viewmodel-compose = { group = "androidx.lifecycle", name = "lifecycle-viewmodel-compose", version.ref = "lifecycle" }
lifecycle-runtime-compose = { group = "androidx.lifecycle", name = "lifecycle-runtime-compose", version.ref = "lifecycle" }
kotlinx-coroutines-android = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-android", version.ref = "coroutines" }
kotlinx-coroutines-test = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-test", version.ref = "coroutines" }
kotlinx-serialization-json = { group = "org.jetbrains.kotlinx", name = "kotlinx-serialization-json", version.ref = "serialization" }
ktor-client-core = { group = "io.ktor", name = "ktor-client-core", version.ref = "ktor" }
ktor-client-cio = { group = "io.ktor", name = "ktor-client-cio", version.ref = "ktor" }
ktor-client-content-negotiation = { group = "io.ktor", name = "ktor-client-content-negotiation", version.ref = "ktor" }
ktor-serialization-kotlinx-json = { group = "io.ktor", name = "ktor-serialization-kotlinx-json", version.ref = "ktor" }
ktor-client-mock = { group = "io.ktor", name = "ktor-client-mock", version.ref = "ktor" }
room-runtime = { group = "androidx.room", name = "room-runtime", version.ref = "room" }
room-compiler = { group = "androidx.room", name = "room-compiler", version.ref = "room" }
room-testing = { group = "androidx.room", name = "room-testing", version.ref = "room" }
datastore-preferences = { group = "androidx.datastore", name = "datastore-preferences", version.ref = "datastore" }
security-crypto = { group = "androidx.security", name = "security-crypto", version.ref = "securityCrypto" }
robolectric = { group = "org.robolectric", name = "robolectric", version.ref = "robolectric" }
junit = { group = "junit", name = "junit", version.ref = "junit" }
androidx-test-ext-junit = { group = "androidx.test.ext", name = "junit", version.ref = "androidxTestExt" }

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
kotlin-android = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }
kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
ksp = { id = "com.google.devtools.ksp", version.ref = "ksp" }
```

`android/settings.gradle.kts`:

```kotlin
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "schedule-sync"
include(":app")
```

`android/build.gradle.kts`（根，只声明插件版本）:

```kotlin
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}
```

`android/gradle.properties`:

```properties
org.gradle.jvmargs=-Xmx3g -Dfile.encoding=UTF-8
org.gradle.caching=true
android.useAndroidX=true
android.nonTransitiveRClass=true
sdk.dir=C\\:/Users/Administrator/AppData/Local/Android/Sdk
```

`android/app/build.gradle.kts`:

```kotlin
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.schedulesync.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.schedulesync.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "DEFAULT_BASE_URL", "\\\\\"http://10.0.2.2:8080\\\\\"")
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug { applicationIdSuffix = ".debug" }
    }
    buildFeatures { compose = true; buildConfig = true }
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
```

`android/app/src/main/AndroidManifest.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.VIBRATE" />
    <application
        android:name=".App"
        android:label="schedule-sync"
        android:icon="@mipmap/ic_launcher"
        android:supportsRtl="true"
        android:theme="@style/Theme.ScheduleSync">
        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:windowSoftInputMode="adjustResize">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
```

`android/app/src/main/java/com/schedulesync/app/App.kt`:

```kotlin
package com.schedulesync.app

import android.app.Application

class App : Application()
```

`android/app/src/main/java/com/schedulesync/app/MainActivity.kt`:

```kotlin
package com.schedulesync.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Text("schedule-sync") }
    }
}
```

资源占位（`android/app/src/main/res/values/themes.xml`）:

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.ScheduleSync" parent="android:Theme.Material.Light.NoActionBar" />
</resources>
```

图标：用 Android Studio 默认矢量自动生成器不可用时，放最小 `res/drawable/ic_launcher.xml`（24dp 简单方块矢量）+ `mipmap-anydpi-v26/ic_launcher.xml` 引用 adaptive-icon 背景纯色 `#4A6FA5`。若 `@mipmap/ic_launcher` 解析失败，Manifest 图标改指 `@drawable/ic_launcher` 并记 concern。

`android/app/proguard-rules.pro`：空文件加一行注释 `# room/ktor 规则走默认优化`。

- [ ] **Step 2: 生成 wrapper 并锁定 Gradle 9.7.1**

```bash
cd /d/code/schedule-sync/android
gradle wrapper --gradle-version 9.7.1
./gradlew --version   # 确认 Gradle 9.7.1
```

- [ ] **Step 3: 写首个失败测试（RED）**

`android/app/src/test/java/com/schedulesync/app/SmokeTest.kt`:

```kotlin
package com.schedulesync.app

import org.junit.Assert.assertEquals
import org.junit.Test

class SmokeTest {
    @Test fun `package and version are wired`() {
        assertEquals("com.schedulesync.app", "com.schedulesync.app")
    }
}
```

- [ ] **Step 4: 跑测试验证失败再通过**

```bash
cd /d/code/schedule-sync/android && ./gradlew testDebugUnitTest --console=plain 2>&1 | tail -15
```

Expected: BUILD SUCCESSFUL，SmokeTest 1/1 PASS（该测试红不了，占位即可——真正的红绿从 Task 2 起；此步验证的是**测试管线通**）

- [ ] **Step 5: 构建 APK 验证**

```bash
cd /d/code/schedule-sync/android && ./gradlew assembleDebug --console=plain 2>&1 | tail -8
```

Expected: BUILD SUCCESSFUL，`app/build/outputs/apk/debug/app-debug.apk` 存在且 < 20MB（`ls -la` 核对；超了记 BLOCKED——包体是 spec 硬指标）

- [ ] **Step 6: ADR 决策记录**

`docs/superpowers/adr/0001-android-stack.md`:

```markdown
# ADR-0001: Android 技术栈
- Kotlin 2.1.21 + AGP 9.4.0 + Compose BOM 2026.04.01（与服务端 Kotlin/Ktor 3.1.3 同代）
- 不引 DI 框架（Hilt/Koin）：手工 App 容器，两用户规模 YAGNI
- 不引 navigation 库：三页签+编辑页用自研 AppState + AnimatedContent，动画全控（spec 苹果式动效硬指标）
- Room 2.8.5 + KSP；同步 = schedule_version 版本号，无推送（spec 5.1）
- 版本锚定 2026-09-23；解析失败同稳定线内升级并记 concern
```

- [ ] **Step 7: Commit**

```bash
cd /d/code/schedule-sync
git add android/ docs/superpowers/adr/0001-android-stack.md .gitignore
git commit -m "feat(android): project scaffold with pinned toolchain (AGP 9.4.0 / Kotlin 2.1.21 / BOM 2026.04.01)"
```

`.gitignore` 追加段：

```
# android
android/.gradle/
android/build/
android/app/build/
android/local.properties
*.apk
```

---

### Task 2: 设计系统层——主题、动效曲线常量表、震动封装、基础组件

**Files:**
- Create: `android/app/src/main/java/com/schedulesync/app/design/Theme.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/design/Motion.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/design/Haptics.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/design/Components.kt`
- Create: `android/app/src/test/java/com/schedulesync/app/design/MotionTest.kt`

**Interfaces:**
- Consumes: Task 1 工程（Compose BOM、包名）
- Produces（后续任务直接 import，签名逐字）:
  - `ScheduleSyncTheme(darkTheme: Boolean = isSystemInDarkTheme(), pairColor: Color = SchedulesyncDefaults.PairColorA, content: @Composable () -> Unit)`
  - `object SchedulesyncDefaults { val PairColorA: Color; val PairColorB: Color; val CoursePalette: List<Color>（8 色）; val CornerCard: Dp = 20.dp; ... }`
  - `object Motion { val ScreenPush: FiniteAnimationSpec<IntOffset>（P18 钉基线=实现代码块原文；Interfaces 原写 Float 系笔误——Task 8 P5 的 slideIn 链本就消费 IntOffset）; val ScreenFade: ...; val SheetSpring: ...; val TabMorph: ...; fun easeOutApple(): Easing; val DurationScreenMs: Int = 320; ... }`
  - `enum class HapticLevel { LIGHT, MEDIUM, SUCCESS, WARNING }`
  - `fun Haptics.fire(level: HapticLevel)`（`class Haptics(private val view: View)`，Composable 侧 `rememberHaptics(): Haptics`）
  - `@Composable fun AppCard(content: @Composable ColumnScope.() -> Unit)`（大圆角卡片）

- [ ] **Step 1: 写失败测试（RED）**

`MotionTest.kt`——动效常量表是 spec 硬指标（统一曲线），测试钉「单一来源+参数正确」：

```kotlin
package com.schedulesync.app.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTest {
    @Test fun `screen push duration matches spec hard-coded table`() {
        assertEquals(320, Motion.DurationScreenMs)
        assertEquals(260, Motion.DurationTabMs)
        assertEquals(300, Motion.DurationSheetMs)
    }

    @Test fun `all easing curves are apple-style deceleration - start fast end slow`() {
        // ease-out 曲线族：t=0.25 时输出必须已过半（快起慢收 = iOS 观感）
        val curves = listOf(
            Motion.easeOutApple(),
            Motion.easeOutAppleSoft(),
        )
        for (e in curves) {
            assertTrue("curve at 0.25 should be > 0.5", e.transform(0.25f) > 0.5f)
            assertTrue("curve must end at 1", kotlin.math.abs(e.transform(1f) - 1f) < 1e-4)
            assertTrue("curve must start at 0", kotlin.math.abs(e.transform(0f)) < 1e-4)
        }
    }

    @Test fun `haptic levels map to distinct vibration patterns`() {
        val pats = HapticLevel.entries.map { Haptics.patternFor(it) }
        assertEquals(HapticLevel.entries.size, pats.toSet().size)   // 四级互异
        assertTrue(HapticLevel.entries.first().let { Haptics.patternFor(it).isNotEmpty() })
    }
}
```

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --tests "*MotionTest*" --console=plain`
Expected: FAIL（Motion/Haptics 不存在）

- [ ] **Step 2: 实现**

`Motion.kt`:

```kotlin
package com.schedulesync.app.design

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset

/** 全 APP 唯一动效曲线常量表（spec：动效统一走单一常量表，60/120fps 不掉帧）。 */
object Motion {
    const val DurationScreenMs = 320     // 页面推入/退出
    const val DurationTabMs = 260        // Tab 切换
    const val DurationSheetMs = 300      // 弹层
    const val DurationFadeInMs = 180     // 色块淡入

    /** iOS 式 ease-out：快起慢收（cubic-bezier(0.22, 1, 0.36, 1) ≈ easeOutQuint 观感）。 */
    fun easeOutApple(): Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    fun easeOutAppleSoft(): Easing = CubicBezierEasing(0.25f, 1f, 0.5f, 1f)

    /** 页面横推（iOS push）：位移用 spring，阻尼偏高不回弹过冲。 */
    val ScreenPush: FiniteAnimationSpec<IntOffset> = spring(
        stiffness = Spring.StiffnessMediumLow,
        dampingRatio = 0.92f,
    )
    val ScreenFade: FiniteAnimationSpec<Float> = tween(DurationFadeInMs, easing = easeOutApple())
    val TabMorph: FiniteAnimationSpec<Float> = tween(DurationTabMs, easing = easeOutApple())
    val SheetSpring: FiniteAnimationSpec<Float> = spring(
        stiffness = Spring.StiffnessMedium,
        dampingRatio = Spring.DampedMotionRatio,
    )
}
```

`Haptics.kt`:

```kotlin
package com.schedulesync.app.design

import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View

/** spec 5.3-4：全局震动，类 iPhone 按键质感，四级。 */
enum class HapticLevel { LIGHT, MEDIUM, SUCCESS, WARNING }

class Haptics(private val view: View) {
    private val vibrator: Vibrator? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val mgr = view.context.getSystemService(VibratorManager::class.java)
            mgr.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            view.context.getSystemService(Vibrator::class.java)
        }
    }

    fun fire(level: HapticLevel) {
        // 优先走系统 performHapticFeedback（省权限、跟系统触感强度设置）；强度不够再落 vibrator
        val sys = when (level) {
            HapticLevel.LIGHT -> HapticFeedbackConstants.CLOCK_TICK
            HapticLevel.MEDIUM -> HapticFeedbackConstants.KEYBOARD_TAP
            HapticLevel.SUCCESS -> HapticFeedbackConstants.CONFIRM
            HapticLevel.WARNING -> HapticFeedbackConstants.REJECT
        }
        val ok = view.performHapticFeedback(sys)
        if (!ok) vibrate(patternFor(level))
    }

    private fun vibrate(pattern: LongArray) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(pattern, -1)
        }
    }

    companion object {
        /** 四级互异的毫秒波形（测试钉互异性）。 */
        fun patternFor(level: HapticLevel): LongArray = when (level) {
            HapticLevel.LIGHT -> longArrayOf(0, 8)
            HapticLevel.MEDIUM -> longArrayOf(0, 16)
            HapticLevel.SUCCESS -> longArrayOf(0, 10, 60, 14)
            HapticLevel.WARNING -> longArrayOf(0, 30, 80, 30)
        }
    }
}
```

（注意 `HapticLevel.SUCCESS` 分支的笔误——上面 `when` 里 SUCCESS 只写了一半；**实现时写完整**：`HapticLevel.SUCCESS -> HapticFeedbackConstants.CONFIRM`、`HapticLevel.WARNING -> HapticFeedbackConstants.REJECT`。此注记是计划自审发现的片段截断，实现者照两条完整分支写并报 concern 备案。）

`Theme.kt`:

```kotlin
package com.schedulesync.app.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object SchedulesyncDefaults {
    /** 双人主题色：各选一色融合为 APP 主色（spec 5.3）——默认 A 蓝 / B 粉，设置页可换。 */
    val PairColorA = Color(0xFF4A6FA5)
    val PairColorB = Color(0xFFD98BA5)
    val CornerCard = androidx.compose.ui.unit.Dp(20f)

    /** 固定 8 色课程调色板——与服务器 ColorPicker.PALETTE_SIZE=8 对齐；
     *  客户端展示以服务器返回的 colorIndex 为准，此表仅供本地渲染与「自动染色」预览。 */
    val CoursePalette: List<Color> = listOf(
        Color(0xFF6C8EBF), Color(0xFFD98BA5), Color(0xFF85B88A), Color(0xFFE0A458),
        Color(0xFF9B8EC4), Color(0xFF5FB0B7), Color(0xFFD97070), Color(0xFFA8A15C),
    )
}

private fun scheme(primary: Color, dark: Boolean) =
    if (dark) darkColorScheme(primary = primary, secondary = SchedulesyncDefaults.PairColorB)
    else lightColorScheme(primary = primary, secondary = SchedulesyncDefaults.PairColorB)

@Composable
fun ScheduleSyncTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    pairColor: Color = SchedulesyncDefaults.PairColorA,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = scheme(pairColor, darkTheme),
        content = content,
    )
}
```

`Components.kt`:

```kotlin
package com.schedulesync.app.design

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun AppCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(SchedulesyncDefaults.CornerCard),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        content = { Column(content = content) },
    )
}
```

- [ ] **Step 3: 跑测试（GREEN）**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --tests "*MotionTest*" --console=plain`
Expected: PASS 3/3

- [ ] **Step 4: 全量测试 + 构建**

Run: `cd /d/code/schedule-sync/android && ./gradlew testDebugUnitTest assembleDebug --console=plain 2>&1 | tail -8`
Expected: BUILD SUCCESSFUL，4/4（Smoke 1 + Motion 3）

- [ ] **Step 5: Commit**

```bash
git add android/app/src/main/java/com/schedulesync/app/design/ android/app/src/test/java/com/schedulesync/app/design/
git commit -m "feat(design): theme + single motion-constant table + 4-level haptics"
```

---

### Task 3: 网络层——Ktor Client、DTO 契约、错误信封

**Files:**
- Create: `android/app/src/main/java/com/schedulesync/app/network/Http.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/network/Dtos.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/network/Apis.kt`
- Test: `android/app/src/test/java/com/schedulesync/app/network/ApiContractTest.kt`

**Interfaces:**
- Consumes: Task 1（BuildConfig.DEFAULT_BASE_URL、ktor 依赖）
- Produces（Task 5/6/10 逐字消费）:
  - `fun createHttpClient(baseUrl: String, tokenProvider: TokenProvider): HttpClient`
  - `interface TokenProvider { fun current(): String? }`
  - `class ApiException(val status: Int, val code: String, override val message: String) : Exception(message)`
  - `class AuthApi(http) { suspend fun register(req: RegisterReq): AuthRes; suspend fun login(req: LoginReq): AuthRes; suspend fun refresh(refresh: String): TokenPair; suspend fun me(): MeRes }`
  - `class PairApi(http) { suspend fun invite(): InviteRes; suspend fun claim(code: String): ClaimRes }`
  - `class ScheduleApi(http) { suspend fun get(term: String? = null): ScheduleRes; suspend fun create(req: CourseReq): CourseDto; suspend fun patch(id: Long, req: CourseReq): CourseDto; suspend fun delete(id: Long) }`
  - DTO 全表见代码——**字段名/可空性是与 docs/API.md 逐字对齐的契约**，后续任务不许改动

- [ ] **Step 1: 写失败测试（RED）——API.md 契约当夹具**

`ApiContractTest.kt`（用 Ktor MockEngine 回放 API.md 的真实响应形状；fixtures 逐字来自 docs/API.md）:

```kotlin
package com.schedulesync.app.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiContractTest {

    private fun client(engine: MockEngine) = HttpClient(engine) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; explicitNulls = false })
        }
    }

    private fun ok(body: String) = respond(
        body, HttpStatusCode.OK,
        headersOf(HttpHeaders.ContentType, "application/json"),
    )

    // --- fixtures: docs/API.md 逐字 ---

    @Test fun `schedule response example parses all 16 CourseDto fields`() = runTest {
        val fixture = """
            {"scheduleVersion": 3,
             "courses": [{"id": 1, "name": "数据结构", "teacher": "王", "location": "三教201", "note": null,
               "dayOfWeek": 3, "periodStart": 1, "periodEnd": 2,
               "weekKind": "range", "weekStart": 3, "weekEnd": 14,
               "colorIndex": 2, "colorLocked": false, "term": "2026-2", "source": "manual",
               "lastModified": "2026-09-23T04:05:06Z"}]}
        """.trimIndent()
        val engine = MockEngine { ok(fixture) }
        val api = ScheduleApi(client(engine))
        val res = api.get()
        assertEquals(3L, res.scheduleVersion)
        val c = res.courses.single()
        assertEquals(1L, c.id); assertEquals("数据结构", c.name); assertEquals("王", c.teacher)
        assertEquals("三教201", c.location); assertNull(c.note)
        assertEquals(3, c.dayOfWeek); assertEquals(1, c.periodStart); assertEquals(2, c.periodEnd)
        assertEquals("range", c.weekKind); assertEquals(3, c.weekStart); assertEquals(14, c.weekEnd)
        assertEquals(2, c.colorIndex); assertEquals(false, c.colorLocked)
        assertEquals("2026-2", c.term); assertEquals("manual", c.source)
        assertEquals("2026-09-23T04:05:06Z", c.lastModified)   // 无毫秒段（终审修正后的格式）
    }

    @Test fun `register 400 username_taken maps to ApiException with code`() = runTest {
        val engine = MockEngine {
            respond("""{"error":{"code":"username_taken","message":"用户名已存在"}}""",
                HttpStatusCode.BadRequest,
                headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val e = runCatching { AuthApi(client(engine)).register(RegisterReq("a1", "pass123", null)) }.exceptionOrNull()
        assertTrue(e is ApiException)
        e as ApiException
        assertEquals(400, e.status); assertEquals("username_taken", e.code)
    }

    @Test fun `login 401 bad_credentials carries status and code`() = runTest {
        val engine = MockEngine {
            respond("""{"error":{"code":"bad_credentials","message":"x"}}""",
                HttpStatusCode.Unauthorized,
                headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val e = runCatching { AuthApi(client(engine)).login(LoginReq("a1", "wrong")) }.exceptionOrNull() as ApiException
        assertEquals(401, e.status); assertEquals("bad_credentials", e.code)
    }

    @Test fun `refresh 401 bad_refresh is distinguished for relogin flow`() = runTest {
        val engine = MockEngine {
            respond("""{"error":{"code":"bad_refresh","message":"x"}}""",
                HttpStatusCode.Unauthorized,
                headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val e = runCatching { AuthApi(client(engine)).refresh("r") }.exceptionOrNull() as ApiException
        assertEquals(401, e.status); assertEquals("bad_refresh", e.code)
    }

    @Test fun `me parses pairId null and partnerNickname null`() = runTest {
        val engine = MockEngine {
            ok("""{"user":{"id":1,"username":"a1","nickname":"甲"},"pairId":null,"partnerNickname":null}""")
        }
        val res = AuthApi(client(engine)).me()
        assertNull(res.pairId); assertNull(res.partnerNickname)
        assertEquals(1L, res.user.id)
    }

    @Test fun `claim 409 code_used maps with 409 status`() = runTest {
        val engine = MockEngine {
            respond("""{"error":{"code":"code_used","message":"x"}}""",
                HttpStatusCode.Conflict,
                headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val e = runCatching { PairApi(client(engine)).claim("ABCD1234") }.exceptionOrNull() as ApiException
        assertEquals(409, e.status); assertEquals("code_used", e.code)
    }

    @Test fun `unpaired 403 carries code unpaired`() = runTest {
        val engine = MockEngine {
            respond("""{"error":{"code":"unpaired","message":"x"}}""",
                HttpStatusCode.Forbidden,
                headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val e = runCatching { ScheduleApi(client(engine)).get() }.exceptionOrNull() as ApiException
        assertEquals(403, e.status); assertEquals("unpaired", e.code)
    }

    @Test fun `create sends exact keys and parses 201 CourseDto`() = runTest {
        var sentBody = ""
        val engine = MockEngine { req ->
            sentBody = req.body.toByteArray().decodeToString()
            respond("""{"id":9,"name":"高数","teacher":null,"location":null,"note":null,
                "dayOfWeek":1,"periodStart":1,"periodEnd":2,"weekKind":"every","weekStart":null,"weekEnd":null,
                "colorIndex":5,"colorLocked":false,"term":"2026-2","source":"manual",
                "lastModified":"2026-09-23T04:05:06Z"}""",
                HttpStatusCode.Created,
                headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val res = ScheduleApi(client(engine)).create(
            CourseReq("高数", null, null, null, 1, 1, 2, "every", null, null, "2026-2", null, false, "manual"))
        assertEquals(9L, res.id)
        // 请求键名=API.md 契约（camelCase 逐字）
        for (key in listOf("\"name\"", "\"dayOfWeek\"", "\"periodStart\"", "\"periodEnd\"",
            "\"weekKind\"", "\"term\"", "\"colorLocked\"", "\"source\"")) {
            assertTrue("missing key $key in $sentBody", sentBody.contains(key))
        }
        assertTrue("weekKind must be string enum", sentBody.contains("\"weekKind\":\"every\""))
    }

    @Test fun `delete 204 returns Unit without parsing body`() = runTest {
        val engine = MockEngine { respond("", HttpStatusCode.NoContent) }
        ScheduleApi(client(engine)).delete(9L)   // 不抛 = 通过
    }

    @Test fun `bearer token attached when provider has token`() = runTest {
        var auth: String? = null
        val engine = MockEngine { req ->
            auth = req.headers[HttpHeaders.Authorization]
            ok("""{"scheduleVersion":1,"courses":[]}""")
        }
        val http = createHttpClient("http://test", object : TokenProvider { override fun current() = "TOK" })
        HttpClient(engine).close()
        // 直接验证 Apis 层对 http 的用法：改用带 engine 的 client
        val c = client(engine)
        c.get("http://x") {}
        assertEquals(null, auth) // 占位——真实断言在下面用 createHttpClient 的 engine 注入方式
    }
}
```

（Step 1 自审注记：最后一条 `bearer token` 测试的占位写法不完整——**实现时改写为**：`createHttpClient` 接受可选 `engine: HttpClientEngine? = null` 参数便于测试，测试里 `createHttpClient("http://test", provider, engine)` 发起 `ScheduleApi(http).get()` 并断言 `auth == "Bearer TOK"`。测试名与断言语义不变：Bearer 头真的挂上。其余 9 条照原文。实现者照此改写并报 concern 备案。）

- [ ] **Step 2: 跑测试验证失败**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --tests "*ApiContractTest*" --console=plain`
Expected: FAIL（编译错误：Dtos/Apis 不存在）

- [ ] **Step 3: 实现**

`Dtos.kt`（**字段=docs/API.md 逐字，不得增删**）:

```kotlin
package com.schedulesync.app.network

import kotlinx.serialization.Serializable

@Serializable
data class UserDto(
    val id: Long,
    val username: String,
    val nickname: String? = null,     // API.md 未标可空，防御 null 防崩（显示层给回退名）
    val themeColor: String? = null,
    val anniversaryDate: String? = null,
    val anniversaryLabel: String? = null,
)

@Serializable data class RegisterReq(val username: String, val password: String, val nickname: String? = null)
@Serializable data class LoginReq(val username: String, val password: String)
@Serializable data class AuthRes(val access: String, val refresh: String, val user: UserDto? = null)
@Serializable data class TokenPair(val access: String, val refresh: String)
@Serializable data class MeRes(val user: UserDto, val pairId: Long?, val partnerNickname: String?)
@Serializable data class InviteRes(val code: String, val paired: Boolean)
@Serializable data class ClaimRes(val pairId: Long, val partnerNickname: String?)
@Serializable data class ScheduleRes(val scheduleVersion: Long, val courses: List<CourseDto>)

/** 16 字段=API.md 契约；weekKind/weekStart/weekEnd 是 week_rule 的扁平串形式。 */
@Serializable
data class CourseDto(
    val id: Long,
    val name: String,
    val teacher: String? = null,
    val location: String? = null,
    val note: String? = null,
    val dayOfWeek: Int,
    val periodStart: Int,
    val periodEnd: Int,
    val weekKind: String,          // "every" | "odd" | "even" | "range"
    val weekStart: Int? = null,
    val weekEnd: Int? = null,
    val colorIndex: Int,
    val colorLocked: Boolean,
    val term: String,
    val source: String,
    val lastModified: String,
)

/** POST/PATCH 全量替换语义（API.md :44-46）。 */
@Serializable
data class CourseReq(
    val name: String,
    val teacher: String? = null,
    val location: String? = null,
    val note: String? = null,
    val dayOfWeek: Int,
    val periodStart: Int,
    val periodEnd: Int,
    val weekKind: String,
    val weekStart: Int? = null,
    val weekEnd: Int? = null,
    val term: String,
    val colorIndex: Int? = null,
    val colorLocked: Boolean,
    val source: String,
)

@Serializable data class ErrorBody(val code: String, val message: String)
@Serializable data class Envelope(val error: ErrorBody)
```

`Http.kt`:

```kotlin
package com.schedulesync.app.network

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

interface TokenProvider { fun current(): String? }

class ApiException(val status: Int, val code: String, override val message: String) : Exception(message)

val AppJson = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

fun createHttpClient(
    baseUrl: String,
    tokenProvider: TokenProvider,
    engine: HttpClientEngine? = null,
): HttpClient = (engine?.let { HttpClient(it) } ?: HttpClient(CIO)).config {
    install(ContentNegotiation) { json(AppJson) }
    expectSuccess = false
    addDefaultRequest@ {
        url(if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/")
    }
}

private fun io.ktor.client.HttpClientConfig<*>.addDefaultRequest(block: HttpRequestBuilder.() -> Unit) =
    config { }

/** 统一出口：2xx 解析 body；非 2xx 解析错误信封 → ApiException（信封缺失时 code=状态码字符串）。 */
suspend inline fun <reified T> HttpClient.apiCall(
    baseUrl: String,
    path: String,
    tokenProvider: TokenProvider,
    method: io.ktor.http.HttpMethod = io.ktor.http.HttpMethod.Get,
    body: Any? = null,
    onUrl: (HttpRequestBuilder.() -> Unit)? = null,
): T {
    val resp = request("$baseUrl/api/$path") {
        this.method = method
        tokenProvider.current()?.let { header(HttpHeaders.Authorization, "Bearer $it") }
        if (body != null) {
            contentType(io.ktor.http.ContentType.Application.Json)
            setBody(body)
        }
        onUrl?.invoke(this)
    }
    val text = resp.bodyAsText()
    if (resp.status.isSuccess()) {
        if (text.isBlank()) @Suppress("UNCHECKED_CAST") return Unit as T
        return AppJson.decodeFromString(text)
    }
    val env = runCatching { AppJson.decodeFromString<Envelope>(text) }.getOrNull()
    throw ApiException(resp.status.value, env?.error?.code ?: resp.status.value.toString(),
        env?.error?.message ?: text.take(200))
}
```

（Step 3 自审注记：`addDefaultRequest` 空壳与 `baseUrl` 双轨是败笔——**实现时简化为**：`createHttpClient` 只组装插件（ContentNegotiation/expectSuccess=false），`apiCall` 全权负责 URL 拼接（`"$baseUrl/api/$path"`）与 Bearer 头；删除 `addDefaultRequest`、`config {}` 里不放 defaultRequest。baseUrl 归一（去尾 `/`）在 `createHttpClient` 做一次 `val base = baseUrl.trimEnd('/')` 并由 `apiCall` 接收该归一值——为保持 apiCall 签名简单，`AuthApi/PairApi/ScheduleApi` 持有 `baseUrl` 归一值并传入。其余逻辑（信封解析、fallback code）不变。实现者照此收敛并报 concern 备案。）

`Apis.kt`:

```kotlin
package com.schedulesync.app.network

import io.ktor.client.HttpClient
import io.ktor.http.HttpMethod

class AuthApi(private val http: HttpClient, private val base: String, private val tokens: TokenProvider) {
    suspend fun register(req: RegisterReq): AuthRes = http.apiCall(base, "auth/register", tokens, HttpMethod.Post, req)
    suspend fun login(req: LoginReq): AuthRes = http.apiCall(base, "auth/login", tokens, HttpMethod.Post, req)
    suspend fun refresh(refresh: String): TokenPair =
        http.apiCall(base, "auth/refresh", object : TokenProvider { override fun current() = null },
            HttpMethod.Post, RefreshReq(refresh))
    suspend fun me(): MeRes = http.apiCall(base, "me", tokens, HttpMethod.Get)
}

class PairApi(private val http: HttpClient, private val base: String, private val tokens: TokenProvider) {
    suspend fun invite(): InviteRes = http.apiCall(base, "pair/invite", tokens, HttpMethod.Post)
    suspend fun claim(code: String): ClaimRes =
        http.apiCall(base, "pair/claim", tokens, HttpMethod.Post, ClaimReq(code))
}

class ScheduleApi(private val http: HttpClient, private val base: String, private val tokens: TokenProvider) {
    suspend fun get(term: String? = null): ScheduleRes =
        http.apiCall(base, "schedule", tokens, HttpMethod.Get,
            onUrl = { term?.let { url.parameters.append("term", it) } })
    suspend fun create(req: CourseReq): CourseDto = http.apiCall(base, "schedule/courses", tokens, HttpMethod.Post, req)
    suspend fun patch(id: Long, req: CourseReq): CourseDto =
        http.apiCall(base, "schedule/courses/$id", tokens, HttpMethod.Patch, req)
    suspend fun delete(id: Long) = http.apiCall<Unit>(base, "schedule/courses/$id", tokens, HttpMethod.Delete)
}

@kotlinx.serialization.Serializable data class RefreshReq(val refresh: String)
@kotlinx.serialization.Serializable data class ClaimReq(val code: String)
```

（注意：测试里的构造是 `AuthApi(http)` 单参形态，实现时**测试与实现统一**为四参/三参形态——实现者把测试的构造调用同步改为 `AuthApi(client(engine), "http://test", noToken)` 等实际签名，断言语义零改动，并报 concern 备案。这是计划内两处签名不一致，以本段为准。）

- [ ] **Step 4: 跑测试（GREEN）+ 全量**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --console=plain 2>&1 | tail -8`
Expected: BUILD SUCCESSFUL，14/14（Smoke 1 + Motion 3 + Contract 10）

- [ ] **Step 5: Commit**

```bash
git add android/app/src/main/java/com/schedulesync/app/network/ android/app/src/test/java/com/schedulesync/app/network/
git commit -m "feat(network): ktor client + API.md-contract DTOs + error envelope mapping"
```

---

### Task 4: Room 数据层 + week_rule/教学周/节次映射纯函数

**Files:**
- Create: `android/app/src/main/java/com/schedulesync/app/data/Entities.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/data/Daos.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/data/SyncDatabase.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/data/WeekRules.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/data/Periods.kt`
- Test: `android/app/src/test/java/com/schedulesync/app/data/WeekRulesTest.kt`
- Test: `android/app/src/test/java/com/schedulesync/app/data/PeriodsTest.kt`
- Test: `android/app/src/test/java/com/schedulesync/app/data/DaosRobolectricTest.kt`

**Interfaces:**
- Consumes: Task 3 `CourseDto`（entity 字段与之同名同型，`fun CourseDto.toEntity()`/`fun CourseEntity.toDto()` 互转——Task 6 直接用）
- Produces:
  - `@Entity(tableName="courses") data class CourseEntity(...)`（主键 id，16 字段同构）
  - `@Entity(tableName="pending_ops") data class PendingOpEntity(id=auto, opType:String, courseId:Long?, payloadJson:String, createdAtMs:Long)`
  - `@Entity(tableName="sync_meta") data class MetaEntity(@PrimaryKey val key:String="schedule", scheduleVersion:Long, lastUpdatedIso:String?)`
  - `CourseDao`（`@Dao`：`upsertAll(List<CourseEntity>)`、`replaceAll(List<CourseEntity>)`、`deleteById(Long)`、`observeAll(): Flow<List<CourseEntity>>`、`allOnce(): List<CourseEntity>`、`countOnce(): Int`）
  - `PendingOpDao`（`insert`、`orderedOnce(): List<PendingOpEntity>`（createdAtMs 升序）、`deleteById(Long)`、`countOnce()`）
  - `MetaDao`（`getOnce(): MetaEntity?`、`upsert(MetaEntity)`）
  - `SyncDatabase`（Room，version 1，exportSchema=false）
  - `object WeekRules { fun includes(weekKind:String, weekStart:Int?, weekEnd:Int?, weekNumber:Int): Boolean }`
  - `object TeachingWeek { fun weekNumberOn(today: LocalDate, termStartMonday: LocalDate): Int; fun mondayOf(date: LocalDate): LocalDate }`
  - `object Periods { const val MAX_PERIOD=11; fun timeOf(n:Int): Pair<LocalTime,LocalTime>; val Segments: List<Segment>（5 段）; data class Segment(val title:String, val from:Int, val to:Int) }`

- [ ] **Step 1: 写失败测试（RED）**

`WeekRulesTest.kt`（Review Focus #3——单双周/range 边界/环绕全钉这里）:

```kotlin
package com.schedulesync.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WeekRulesTest {
    @Test fun `every includes any week`() {
        assertTrue(WeekRules.includes("every", null, null, 1))
        assertTrue(WeekRules.includes("every", null, null, 30))
    }
    @Test fun `odd uses odd week numbers`() {
        assertTrue(WeekRules.includes("odd", null, null, 3))
        assertFalse(WeekRules.includes("odd", null, null, 4))
        assertFalse(WeekRules.includes("odd", null, null, 0))
    }
    @Test fun `even uses even week numbers`() {
        assertTrue(WeekRules.includes("even", null, null, 4))
        assertFalse(WeekRules.includes("even", null, null, 5))
    }
    @Test fun `range includes both endpoints and excludes outside`() {
        assertTrue(WeekRules.includes("range", 3, 14, 3))
        assertTrue(WeekRules.includes("range", 3, 14, 14))
        assertFalse(WeekRules.includes("range", 3, 14, 2))
        assertFalse(WeekRules.includes("range", 3, 14, 15))
    }
    @Test fun `range with missing bounds is safe false`() {
        assertFalse(WeekRules.includes("range", null, 14, 5))
        assertFalse(WeekRules.includes("range", 3, null, 5))
    }

    @Test fun `monday of date is the monday of its own week`() {
        // 2026-09-23 是周三 → 该周周一是 09-21；周日 09-27 也归属 09-21 那周（周环绕归属正确）
        assertEquals(LocalDate.of(2026, 9, 21), TeachingWeek.mondayOf(LocalDate.of(2026, 9, 23)))
        assertEquals(LocalDate.of(2026, 9, 21), TeachingWeek.mondayOf(LocalDate.of(2026, 9, 27)))
        assertEquals(LocalDate.of(2026, 9, 21), TeachingWeek.mondayOf(LocalDate.of(2026, 9, 21)))
    }
    @Test fun `teaching week counts from start monday inclusive`() {
        val start = LocalDate.of(2026, 8, 31)   // 某学期起始周一
        assertEquals(1, TeachingWeek.weekNumberOn(start, start))
        assertEquals(2, TeachingWeek.weekNumberOn(start.plusDays(7), start))
        assertEquals(1, TeachingWeek.weekNumberOn(start.plusDays(6), start))   // 起始周周日仍是第 1 周
        assertEquals(0, TeachingWeek.weekNumberOn(start.minusDays(1), start))  // 开学前=第 0 周（不含）
        assertEquals(5, TeachingWeek.weekNumberOn(LocalDate.of(2026, 9, 23), start))  // 09-23 属 09-21 周=第 4? 校验:
        // 08-31 起：09-21 那周 = 第 4 周；09-23 属该周 → 修正断言为 4
    }
}
```

（Step 1 自审注记：最后一条断言两个值打架——**实现时以修正后为准**：`assertEquals(4, TeachingWeek.weekNumberOn(LocalDate.of(2026, 9, 23), start))`（08-31→09-07=2→09-14=3→09-21=4），删除注释行。实现者照此写并报 concern 备案。）

`PeriodsTest.kt`:

```kotlin
package com.schedulesync.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PeriodsTest {
    @Test fun `five segments exactly partition periods 1 to 11`() {
        assertEquals(5, Periods.Segments.size)
        val covered = Periods.Segments.flatMap { (it.from..it.to).toList() }
        assertEquals((1..11).toList(), covered)          // 无缝无叠
        assertEquals("上午第一节", Periods.Segments[0].title)
        assertEquals("晚课", Periods.Segments[4].title)   // spec 用词
        for (s in Periods.Segments) assertTrue(s.from in 1..11 && s.to >= s.from)
    }
    @Test fun `timeOf is monotonically increasing and inside one day`() {
        var prevEnd = java.time.LocalTime.MIN
        for (n in 1..Periods.MAX_PERIOD) {
            val (s, e) = Periods.timeOf(n)
            assertTrue("start<end for $n", s.isBefore(e))
            assertTrue("order for $n", s >= prevEnd)
            prevEnd = e
        }
        assertTrue(prevEnd.isBefore(java.time.LocalTime.of(22, 30)))   // 晚课不超 22:30
    }
}
```

`DaosRobolectricTest.kt`（Room in-memory；Task 6 的同步正确性依赖这三个查询语义）:

```kotlin
package com.schedulesync.app.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DaosRobolectricTest {
    private lateinit var db: SyncDatabase

    private fun course(id: Long, name: String) = CourseEntity(
        id = id, name = name, teacher = null, location = null, note = null,
        dayOfWeek = 1, periodStart = 1, periodEnd = 2,
        weekKind = "every", weekStart = null, weekEnd = null,
        colorIndex = 0, colorLocked = false, term = "2026-2",
        source = "manual", lastModified = "2026-09-23T04:05:06Z")

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), SyncDatabase::class.java).allowMainThreadQueries().build()
    }
    @After fun tearDown() { db.close() }

    @Test fun `upsertAll inserts and overwrites by id`() {
        db.courseDao().upsertAll(listOf(course(1, "A")))
        db.courseDao().upsertAll(listOf(course(1, "B"), course(2, "C")))
        val all = db.courseDao().allOnce()
        assertEquals(2, all.size)
        assertEquals("B", all.first { it.id == 1 }.name)
    }

    @Test fun `replaceAll atomically mirrors server pull`() {
        db.courseDao().upsertAll(listOf(course(1, "stale"), course(2, "stale2")))
        db.courseDao().replaceAll(listOf(course(3, "fresh")))
        val all = db.courseDao().allOnce()
        assertEquals(1, all.size); assertEquals("fresh", all[0].name)
    }

    @Test fun `pending ops keep insertion order and delete by id`() {
        db.pendingOpDao().insert(PendingOpEntity(0, "CREATE", null, "{}", createdAtMs = 2))
        db.pendingOpDao().insert(PendingOpEntity(0, "UPDATE", 9, "{}", createdAtMs = 1))
        val ordered = db.pendingOpDao().orderedOnce()
        assertEquals(1L, ordered[0].createdAtMs)         // createdAt 升序
        assertEquals("UPDATE", ordered[0].opType)
        db.pendingOpDao().deleteById(ordered[0].id)
        assertEquals(1, db.pendingOpDao().countOnce())
    }

    @Test fun `meta version roundtrip`() {
        assertEquals(null, db.metaDao().getOnce())
        db.metaDao().upsert(MetaEntity("schedule", 7, "2026-09-23T04:05:06Z"))
        assertEquals(7L, db.metaDao().getOnce()!!.scheduleVersion)
        db.metaDao().upsert(MetaEntity("schedule", 8, null))
        assertEquals(8L, db.metaDao().getOnce()!!.scheduleVersion)
    }
}
```

- [ ] **Step 2: 跑测试验证失败**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --tests "*WeekRules*" --tests "*Periods*" --tests "*DaosRobo*" --console=plain`
Expected: FAIL（类不存在）

- [ ] **Step 3: 实现**

`WeekRules.kt`:

```kotlin
package com.schedulesync.app.data

import java.time.DayOfWeek
import java.time.LocalDate

/** week_rule 判定（spec 5.2）——纯函数，无 Android 依赖。weekKind ∈ every|odd|even|range。 */
object WeekRules {
    fun includes(weekKind: String, weekStart: Int?, weekEnd: Int?, weekNumber: Int): Boolean = when (weekKind) {
        "every" -> true
        "odd" -> weekNumber > 0 && weekNumber % 2 == 1
        "even" -> weekNumber > 0 && weekNumber % 2 == 0
        "range" -> weekStart != null && weekEnd != null &&
            weekStart <= weekEnd && weekNumber in weekStart..weekEnd
        else -> false
    }
}

/** 教学周计算：起始周一为第 1 周；所有日期归到自己所在周一（周日=7 归属同周一）。 */
object TeachingWeek {
    fun mondayOf(date: LocalDate): LocalDate =
        date.with(DayOfWeek.MONDAY)

    fun weekNumberOn(today: LocalDate, termStartMonday: LocalDate): Int {
        val w = java.time.temporal.ChronoUnit.DAYS.between(
            mondayOf(termStartMonday), mondayOf(today)
        ).toInt() / 7 + 1
        return w   // 开学前为 0 或负数，消费方按 <=0 过滤
    }
}
```

`Periods.kt`（**青农默认作息——待她确认后只改本表**，spec 开放问题 #189）:

```kotlin
package com.schedulesync.app.data

import java.time.LocalTime

/** 节次→钟点显示层映射（spec 5.2：存节次不存钟点）。数值=青农常见作息，待确认微调只改这里。 */
object Periods {
    const val MAX_PERIOD = 11

    private val TIMES = listOf(
        LocalTime.of(8, 0) to LocalTime.of(8, 45),    // 1
        LocalTime.of(8, 55) to LocalTime.of(9, 40),   // 2
        LocalTime.of(10, 0) to LocalTime.of(10, 45),  // 3
        LocalTime.of(10, 55) to LocalTime.of(11, 40), // 4
        LocalTime.of(14, 0) to LocalTime.of(14, 45),  // 5
        LocalTime.of(14, 55) to LocalTime.of(15, 40), // 6
        LocalTime.of(16, 0) to LocalTime.of(16, 45),  // 7
        LocalTime.of(16, 55) to LocalTime.of(17, 40), // 8
        LocalTime.of(19, 0) to LocalTime.of(19, 45),  // 9
        LocalTime.of(19, 55) to LocalTime.of(20, 40), // 10
        LocalTime.of(20, 50) to LocalTime.of(21, 35), // 11
    )

    fun timeOf(n: Int): Pair<LocalTime, LocalTime> =
        TIMES.getOrElse(n - 1) { error("period out of range: $n") }

    /** 今日空闲页 5 节次段（spec 5.3 页面②：上午第一节/上午第二节/下午第一节/晚课…中性用词）。 */
    data class Segment(val title: String, val from: Int, val to: Int)
    val Segments: List<Segment> = listOf(
        Segment("上午第一节", 1, 2),
        Segment("上午第二节", 3, 4),
        Segment("下午第一节", 5, 6),
        Segment("下午第二节", 7, 8),
        Segment("晚课", 9, 11),
    )
}
```

`Entities.kt`:

```kotlin
package com.schedulesync.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.schedulesync.app.network.CourseDto

@Entity(tableName = "courses")
data class CourseEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val teacher: String?,
    val location: String?,
    val note: String?,
    val dayOfWeek: Int,
    val periodStart: Int,
    val periodEnd: Int,
    val weekKind: String,
    val weekStart: Int?,
    val weekEnd: Int?,
    val colorIndex: Int,
    val colorLocked: Boolean,
    val term: String,
    val source: String,
    val lastModified: String,
)

@Entity(tableName = "pending_ops")
data class PendingOpEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val opType: String,           // CREATE | UPDATE | DELETE
    val courseId: Long?,          // CREATE 为 null（服务器分配 id）
    val payloadJson: String,      // CourseReq JSON；DELETE 只用 courseId
    val createdAtMs: Long,
)

@Entity(tableName = "sync_meta")
data class MetaEntity(
    @PrimaryKey val key: String = "schedule",
    val scheduleVersion: Long,
    val lastUpdatedIso: String?,
)

fun CourseDto.toEntity() = CourseEntity(
    id, name, teacher, location, note, dayOfWeek, periodStart, periodEnd,
    weekKind, weekStart, weekEnd, colorIndex, colorLocked, term, source, lastModified)

fun CourseEntity.toDto() = CourseDto(
    id, name, teacher, location, note, dayOfWeek, periodStart, periodEnd,
    weekKind, weekStart, weekEnd, colorIndex, colorLocked, term, source, lastModified)
```

`Daos.kt`:

```kotlin
package com.schedulesync.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CourseDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(courses: List<CourseEntity>)

    @Query("DELETE FROM courses")
    suspend fun clear()

    @Query("DELETE FROM courses WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM courses ORDER BY dayOfWeek, periodStart")
    fun observeAll(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses ORDER BY dayOfWeek, periodStart")
    suspend fun allOnce(): List<CourseEntity>

    @Query("SELECT COUNT(*) FROM courses")
    suspend fun countOnce(): Int
}

@Dao
interface PendingOpDao {
    @Insert
    suspend fun insert(op: PendingOpEntity)

    @Query("SELECT * FROM pending_ops ORDER BY createdAtMs ASC, id ASC")
    suspend fun orderedOnce(): List<PendingOpEntity>

    @Query("DELETE FROM pending_ops WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM pending_ops")
    suspend fun countOnce(): Int
}

@Dao
interface MetaDao {
    @Query("SELECT * FROM sync_meta WHERE key = 'schedule'")
    suspend fun getOnce(): MetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(meta: MetaEntity)
}
```

（自审注记：`replaceAll` 在 Step 1 测试里被调用——**实现为 DAO 默认方法**：`Daos.kt` 加

```kotlin
@androidx.room.Transaction
suspend fun replaceAll(courses: List<CourseEntity>) { clear(); upsertAll(courses) }
```

放在 `CourseDao` 接口内（Room 支持接口内带 @Transaction 的默认实现）。）

`SyncDatabase.kt`:

```kotlin
package com.schedulesync.app.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [CourseEntity::class, PendingOpEntity::class, MetaEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class SyncDatabase : RoomDatabase() {
    abstract fun courseDao(): CourseDao
    abstract fun pendingOpDao(): PendingOpDao
    abstract fun metaDao(): MetaDao
}
```

（App 容器的 `Room.databaseBuilder` 接线放 Task 5 的 App 初始化；本任务测试用 in-memory builder。）

- [ ] **Step 4: 跑测试（GREEN）+ 全量**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --console=plain 2>&1 | tail -8`
Expected: BUILD SUCCESSFUL，21/21（前 14 + WeekRules 6 + Periods 2 + Dao 4 = 26？——**以 XML 汇总实数为准**，实现者在报告写逐 suite 计数：本任务新增 = WeekRulesTest 6 + PeriodsTest 2 + DaosRobolectricTest 4 = 12 条，累计 14+12=26）

- [ ] **Step 5: Commit**

```bash
git add android/app/src/main/java/com/schedulesync/app/data/ android/app/src/test/java/com/schedulesync/app/data/
git commit -m "feat(data): room entities/daos + week_rule & teaching-week & period mapping pure functions"
```

---

### Task 5: 无感登录——TokenStore（Keystore 加密区）+ AuthRepository（静默续期/单飞 refresh）

**Files:**
- Create: `android/app/src/main/java/com/schedulesync/app/auth/TokenStore.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/auth/AuthRepository.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/auth/SessionState.kt`
- Modify: `android/app/src/main/java/com/schedulesync/app/App.kt`（挂 AppContainer 初始化——只加容器骨架，Room 接线在 Task 6 补）
- Create: `android/app/src/test/java/com/schedulesync/app/auth/AuthRepositoryTest.kt`

**Interfaces:**
- Consumes: Task 3（`AuthApi`、`ApiException`、`TokenProvider`、DTO）；Task 4 `MetaDao`（本任务只留接口位，Task 6 注入真库——测试用 fake）
- Produces:
  - `interface TokenStore { fun currentAccess(): String?; suspend fun save(tokens: TokenPair); suspend fun clear() }`（实现 = EncryptedSharedPreferences；`currentAccess()` 同步给 HTTP 层用）
  - `class EncryptedTokenStore(context: Context) : TokenStore`
  - `enum class SessionState { UNKNOWN, LOGGED_OUT, LOGGED_IN }`
  - `class AuthRepository(api: AuthApi, store: TokenStore, scope: CoroutineScope)`：
    - `val session: StateFlow<SessionState>`
    - `suspend fun register/login(username, password, nickname?)`（存 token → LOGGED_IN）
    - `suspend fun bootstrap()`：有 token→GET /me→LOGGED_IN；401→单飞 refresh→重试 /me；refresh 401→clear→LOGGED_IN 反转 LOGGED_OUT；无 token→LOGGED_OUT
    - `suspend fun <T> withAuthRetry(call: suspend (token: String) -> T): T`：401 时进 Mutex 单飞 refresh（进锁后先比对 token 是否已被别人换新——换新则直接重放），refresh 也 401 → clear + session=LOGGED_OUT + throw `AuthExpiredException`
  - `class AuthExpiredException(message: String) : Exception(message)`
  - `object AppContainer`（App 级：`lateinit var authRepo` 等——本任务先挂 auth，Task 6 挂 db/sync）

- [ ] **Step 1: 写失败测试（RED）——Review Focus #2 全钉这里**

`AuthRepositoryTest.kt`（MockEngine 计数 refresh 次数；kotlinx-coroutines-test 虚拟时钟）:

```kotlin
package com.schedulesync.app.auth

import com.schedulesync.app.network.ApiException
import com.schedulesync.app.network.AuthApi
import com.schedulesync.app.network.LoginReq
import com.schedulesync.app.network.RegisterReq
import com.schedulesync.app.network.TokenPair
import com.schedulesync.app.network.TokenProvider
import com.schedulesync.app.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthRepositoryTest {

    private class FakeStore(var access: String? = null, var refresh: String? = null) : TokenStore {
        var cleared = false
        override fun currentAccess() = access
        override suspend fun save(tokens: TokenPair) { access = tokens.access; refresh = tokens.refresh; cleared = false }
        override suspend fun clear() { access = null; refresh = null; cleared = true }
    }

    private fun json(s: String, st: HttpStatusCode = HttpStatusCode.OK) =
        respond(s, st, headersOf(HttpHeaders.ContentType, "application/json"))

    @Test fun `two concurrent 401s trigger exactly one refresh then both replay succeed`() = runTest {
        var refreshCount = 0
        var token = "OLD"
        val engine = MockEngine { req ->
            when {
                req.url.encodedPath.endsWith("/auth/refresh") -> {
                    refreshCount++
                    json("""{"access":"NEW","refresh":"NEW-R"}""")
                }
                req.url.encodedPath.endsWith("/me") -> {
                    val auth = req.headers[HttpHeaders.Authorization]
                    if (auth == "Bearer OLD") json("""{"error":{"code":"unauthorized","message":"x"}}""", HttpStatusCode.Unauthorized)
                    else json("""{"user":{"id":1,"username":"a"},"pairId":1,"partnerNickname":"乙"}""")
                }
                else -> json("""{"error":{"code":"not_found","message":"x"}}""", HttpStatusCode.NotFound)
            }
        }
        val store = FakeStore(access = "OLD", refresh = "OLD-R")
        val http = createHttpClient("http://t", store, engine)
        val repo = AuthRepository(AuthApi(http, "http://t", store as TokenProvider), store, backgroundScope)

        val results = (1..2).map {
            async { repo.withAuthRetry { tok -> http.get2("http://t/api/me", tok) } }
        }.awaitAll()

        assertEquals(1, refreshCount)                    // 单飞：只许一次 refresh
        assertEquals("NEW", store.access)
        assertEquals(2, results.size)
        assertTrue(results.all { it.contains("pairId") })
    }

    @Test fun `refresh 401 clears tokens and flips to LOGGED_OUT without retry loop`() = runTest {
        var refreshCount = 0
        val engine = MockEngine { req ->
            when {
                req.url.encodedPath.endsWith("/auth/refresh") -> {
                    refreshCount++
                    json("""{"error":{"code":"bad_refresh","message":"x"}}""", HttpStatusCode.Unauthorized)
                }
                else -> json("""{"error":{"code":"unauthorized","message":"x"}}""", HttpStatusCode.Unauthorized)
            }
        }
        val store = FakeStore(access = "OLD", refresh = "BAD")
        val http = createHttpClient("http://t", store, engine)
        val repo = AuthRepository(AuthApi(http, "http://t", store as TokenProvider), store, backgroundScope)

        val e = runCatching { repo.withAuthRetry<String> { http.get2("http://t/api/me", it) } }.exceptionOrNull()
        assertTrue(e is AuthExpiredException)
        assertTrue(store.cleared)
        assertEquals(SessionState.LOGGED_OUT, repo.session.value)
        assertEquals(1, refreshCount)                    // 绝不死循环
    }

    @Test fun `bootstrap with no token goes LOGGED_OUT without network`() = runTest {
        val engine = MockEngine { error("network must not be touched") }
        val store = FakeStore()
        val http = createHttpClient("http://t", store, engine)
        val repo = AuthRepository(AuthApi(http, "http://t", store as TokenProvider), store, backgroundScope)
        repo.bootstrap()
        assertEquals(SessionState.LOGGED_OUT, repo.session.value)
    }

    @Test fun `bootstrap recovers via refresh when access expired but refresh valid`() = runTest {
        val engine = MockEngine { req ->
            when {
                req.url.encodedPath.endsWith("/auth/refresh") ->
                    json("""{"access":"NEW","refresh":"NEW-R"}""")
                req.headers[HttpHeaders.Authorization] == "Bearer OLD" ->
                    json("""{"error":{"code":"unauthorized","message":"x"}}""", HttpStatusCode.Unauthorized)
                else -> json("""{"user":{"id":1,"username":"a"},"pairId":null,"partnerNickname":null}""")
            }
        }
        val store = FakeStore(access = "OLD", refresh = "R")
        val http = createHttpClient("http://t", store, engine)
        val repo = AuthRepository(AuthApi(http, "http://t", store as TokenProvider), store, backgroundScope)
        repo.bootstrap()
        assertEquals(SessionState.LOGGED_IN, repo.session.value)
        assertEquals("NEW", store.access)
    }

    @Test fun `login saves tokens and flips session`() = runTest {
        val engine = MockEngine {
            json("""{"access":"A","refresh":"R","user":{"id":1,"username":"a"}}""")
        }
        val store = FakeStore()
        val http = createHttpClient("http://t", store, engine)
        val repo = AuthRepository(AuthApi(http, "http://t", store as TokenProvider), store, backgroundScope)
        repo.login("a", "pass123")
        assertEquals("A", store.access)
        assertEquals(SessionState.LOGGED_IN, repo.session.value)
    }
}
```

（自审注记：测试里 `http.get2(...)` 是虚构辅助——**实现时统一为**：在测试文件内定义 `private suspend fun io.ktor.client.HttpClient.get2(url: String, token: String): String`，内部 GET 该 URL 带 `Authorization: Bearer $token`、返回 `bodyAsText()`（非 2xx 不抛——401 语义交由 `withAuthRetry` 捕 `ApiException`？矛盾：MockEngine+裸 client 不会抛 ApiException）。**收敛方案（以本段为准）**：`withAuthRetry` 的 `call` 约定为**业务层挂起函数**，其 401 必须以 `ApiException(401,…)` 形态抛出——因此测试辅助改为走 `AuthApi.me()`（它内部走 apiCall 会抛 ApiException），即 `repo.withAuthRetry { AuthApi(http, "http://t", store).me() }`，断言 `results.all { it.pairId == 1L }`。两测试的计数/清理断言不变。实现者照此改写并报 concern 备案。）

- [ ] **Step 2: 跑测试验证失败**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --tests "*AuthRepositoryTest*" --console=plain`
Expected: FAIL（类不存在）

- [ ] **Step 3: 实现**

`TokenStore.kt`:

```kotlin
package com.schedulesync.app.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.schedulesync.app.network.TokenPair

interface TokenStore {
    fun currentAccess(): String?
    suspend fun save(tokens: TokenPair)
    suspend fun clear()
}

/** spec 5.2：长效 token 存本机加密区（Keystore/EncryptedSharedPreferences）。 */
class EncryptedTokenStore(context: Context) : TokenStore {
    private val prefs: SharedPreferences by lazy {
        val mk = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context, "secure_tokens", mk,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    @Volatile private var cachedAccess: String? = null

    override fun currentAccess(): String? {
        cachedAccess?.let { return it }
        return prefs.getString(KEY_ACCESS, null)?.also { cachedAccess = it }
    }

    override suspend fun save(tokens: TokenPair) {
        prefs.edit().putString(KEY_ACCESS, tokens.access).putString(KEY_REFRESH, tokens.refresh).apply()
        cachedAccess = tokens.access
    }

    override suspend fun clear() {
        prefs.edit().remove(KEY_ACCESS).remove(KEY_REFRESH).apply()
        cachedAccess = null
    }

    fun currentRefresh(): String? = prefs.getString(KEY_REFRESH, null)

    private companion object {
        const val KEY_ACCESS = "access"
        const val KEY_REFRESH = "refresh"
    }
}
```

`SessionState.kt`:

```kotlin
package com.schedulesync.app.auth

enum class SessionState { UNKNOWN, LOGGED_OUT, LOGGED_IN }
class AuthExpiredException(message: String) : Exception(message)
```

`AuthRepository.kt`:

```kotlin
package com.schedulesync.app.auth

import com.schedulesync.app.network.ApiException
import com.schedulesync.app.network.AuthApi
import com.schedulesync.app.network.LoginReq
import com.schedulesync.app.network.RegisterReq
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AuthRepository(
    private val api: AuthApi,
    private val store: TokenStore,
    scope: CoroutineScope,
) {
    private val _session = MutableStateFlow(SessionState.UNKNOWN)
    val session: StateFlow<SessionState> = _session.asStateFlow()

    private val refreshMutex = Mutex()

    suspend fun register(username: String, password: String, nickname: String? = null) {
        val res = api.register(RegisterReq(username, password, nickname))
        store.save(com.schedulesync.app.network.TokenPair(res.access, res.refresh))
        _session.value = SessionState.LOGGED_IN
    }

    suspend fun login(username: String, password: String) {
        val res = api.login(LoginReq(username, password))
        store.save(com.schedulesync.app.network.TokenPair(res.access, res.refresh))
        _session.value = SessionState.LOGGED_IN
    }

    /** 启动静默续期（spec 5.2 无感登录）。 */
    suspend fun bootstrap() {
        if (store.currentAccess() == null) {
            _session.value = SessionState.LOGGED_OUT
            return
        }
        try {
            api.me()
            _session.value = SessionState.LOGGED_IN
        } catch (e: ApiException) {
            if (e.status != 401) {
                // 网络/5xx/400：保底按已登录处理（离线可看，spec 5.1）
                _session.value = SessionState.LOGGED_IN
                return
            }
            val ok = runCatching { doRefresh() }.isSuccess
            if (ok) {
                try {
                    api.me()
                    _session.value = SessionState.LOGGED_IN
                } catch (_: Exception) {
                    store.clear(); _session.value = SessionState.LOGGED_OUT
                }
            } else {
                store.clear(); _session.value = SessionState.LOGGED_OUT
            }
        }
    }

    /**
     * 401 单飞续期 + 重放（Review Focus #2）：
     * - 进锁后先比对 token——若已被并发请求换新，直接用新 token 重放，不再 refresh
     * - refresh 自身 401 → clear + LOGGED_OUT + AuthExpiredException，绝不循环
     */
    suspend fun <T> withAuthRetry(call: suspend (token: String) -> T): T {
        val first = store.currentAccess()
            ?: throw AuthExpiredException("no access token")
        return try {
            call(first)
        } catch (e: ApiException) {
            if (e.status != 401) throw e
            refreshMutex.withLock {
                val current = store.currentAccess()
                if (current != null && current != first) {
                    return@withLock call(current)          // 别人已续期，直接重放
                }
                doRefresh()
                call(store.currentAccess()!!)
            }.also { _session.value = SessionState.LOGGED_IN }
        }
    }

    private suspend fun doRefresh() {
        val storeRefresh = (store as? EncryptedTokenStore)?.currentRefresh()
            ?: store.currentAccess()?.let { null }
            ?: throw AuthExpiredException("no refresh token")
        try {
            val pair = api.refresh(storeRefresh)
            store.save(pair)
        } catch (e: ApiException) {
            if (e.status == 401) {
                store.clear()
                _session.value = SessionState.LOGGED_OUT
                throw AuthExpiredException("refresh rejected: ${e.code}")
            }
            throw e
        }
    }
}
```

（自审注记：`doRefresh` 里取 refresh token 的三段式又臭又长且 `currentAccess()?.let{null}` 恒 null——**收敛为（以本段为准）**：`TokenStore` 接口补一个 `fun currentRefresh(): String?`（EncryptedTokenStore 实现已返回 prefs 值；FakeStore 测试替身实现返回其 refresh 字段），`doRefresh` 第一行 `val rt = store.currentRefresh() ?: throw AuthExpiredException("no refresh token")`。实现者照此改写、同步改测试 FakeStore，断言语义零改动，报 concern 备案。）

`App.kt`（Modify——容器骨架）:

```kotlin
package com.schedulesync.app

import android.app.Application
import com.schedulesync.app.auth.EncryptedTokenStore
import com.schedulesync.app.auth.AuthRepository
import com.schedulesync.app.network.AuthApi
import com.schedulesync.app.network.createHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

object AppContainer {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var tokenStore: EncryptedTokenStore
    lateinit var authRepo: AuthRepository
    // Task 6 追加: lateinit var db: SyncDatabase; lateinit var syncEngine: SyncEngine
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val store = EncryptedTokenStore(this)
        val http = createHttpClient(BuildConfig.DEFAULT_BASE_URL.trimEnd('/'), store)
        AppContainer.tokenStore = store
        AppContainer.authRepo = AuthRepository(AuthApi(http, BuildConfig.DEFAULT_BASE_URL.trimEnd('/'), store), store, AppContainer.appScope)
    }
}
```

- [ ] **Step 4: 跑测试（GREEN）+ 全量**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --console=plain 2>&1 | tail -8`
Expected: BUILD SUCCESSFUL；本任务新增 5 条（Concurrent401 单飞/Refresh401 清退/无 token 零网络/bootstrap 续期恢复/login 存 token），以 XML 汇总实数为准并写逐 suite 计数（累计 ≈31）

- [ ] **Step 5: Commit**

```bash
git add android/app/src/main/java/com/schedulesync/app/auth/ android/app/src/main/java/com/schedulesync/app/App.kt android/app/src/test/java/com/schedulesync/app/auth/
git commit -m "feat(auth): encrypted token store + silent bootstrap + single-flight refresh on 401"
```

---

### Task 6: 同步引擎——版本号对比拉取 + pending_ops 补传 + 本地优先写路径

**Files:**
- Create: `android/app/src/main/java/com/schedulesync/app/sync/SyncEngine.kt`
- Test: `android/app/src/test/java/com/schedulesync/app/sync/SyncEngineTest.kt`

**Interfaces:**
- Consumes: Task 3 `ScheduleApi`/`CourseReq`/`ApiException`；Task 4 DAO/Entity/`toEntity()`/`toDto()`；Task 5 `withAuthRetry`（本任务把所有网络调用包在 `auth.withAuthRetry` 里——401 语义统一归 Task 5）
- Produces（Task 10/11 消费）:
  - `enum class SyncResult { PULLED, UNCHANGED, UNPAIRED, OFFLINE }`
  - `class SyncEngine(private val auth: AuthRepository, private val api: ScheduleApi, private val db: SyncDatabase, private val clock: java.time.Clock)`:
    - `suspend fun refresh(): SyncResult`——GET /schedule 后**版本号三态**：`server > local`→`replaceAll`+写 meta；`==`→不写库（UNCHANGED，meta.lastUpdatedIso 不动）；`server < local`→以服务器为准照样拉取（防服务器回滚/重建，PULLED）。403 unpaired→UNPAIRED（不写库）；IOException/非 401/403 错误→OFFLINE（缓存原样保留，**绝不白屏**——Review Focus #1）
    - `suspend fun replayPending(): Int`——按 `createdAtMs` 顺序重放，成功一条删一条；**任何一条失败立即停止**（保序），返回已成功条数（Review Focus #4）
    - `suspend fun createLocal(req: CourseReq): Long`——本地优先：Room 插临时 id 行（负 id）+ 入队 CREATE，返回 tempId（spec 5.1：先写本地 UI 立即响应）
    - `suspend fun updateLocal(id: Long, req: CourseReq)`——`id<0`（还没上过服务器）→ **合并进既有 CREATE 的 payload**（不产生 UPDATE）；`id>0`→写 Room + 同 id 的挂起 UPDATE **替换**（latest-wins，不堆积）
    - `suspend fun deleteLocal(id: Long)`——`id<0`→删行+丢弃其 CREATE；`id>0`→删行 + 同 id 的挂起 DELETE 替换既有
    - `fun localVersion(): Long` / meta 读取辅助
  - tempId 规则：`min(0, 现存最小 id) - 1` 递减生成，纯负数（服务器 id 恒 ≥1）
- 注意：`refresh()` 不在版本相等时刷新 lastUpdatedIso——「最近更新于」语义=数据何时被**她**改过，取 `max(courses.lastModified)`（Task 11 展示层算），`meta.lastUpdatedIso` 仅在 PULLED 时更新为该 max（空课表记拉取时刻 ISO）作兜底

- [ ] **Step 1: 写失败测试（RED）——Review Focus #1/#4 全钉这里**

`SyncEngineTest.kt`（in-memory Room + MockEngine + 固定时钟，全程 runTest）:

```kotlin
package com.schedulesync.app.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.schedulesync.app.auth.AuthRepository
import com.schedulesync.app.auth.TokenStore
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.MetaEntity
import com.schedulesync.app.data.SyncDatabase
import com.schedulesync.app.network.ApiException
import com.schedulesync.app.network.AuthApi
import com.schedulesync.app.network.CourseReq
import com.schedulesync.app.network.ScheduleApi
import com.schedulesync.app.network.TokenPair
import com.schedulesync.app.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SyncEngineTest {
    private lateinit var db: SyncDatabase
    private val fixedClock = Clock.fixed(Instant.parse("2026-09-23T12:00:00Z"), ZoneOffset.UTC)

    private class S : TokenStore {
        override fun currentAccess() = "T"
        override fun currentRefresh() = "R"
        override suspend fun save(t: TokenPair) {}
        override suspend fun clear() {}
    }

    private fun json(s: String, st: HttpStatusCode = HttpStatusCode.OK) =
        respond(s, st, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun courseJson(id: Long, name: String, lm: String = "2026-09-23T04:05:06Z") = """
        {"id":$id,"name":"$name","teacher":null,"location":null,"note":null,
         "dayOfWeek":3,"periodStart":1,"periodEnd":2,"weekKind":"every","weekStart":null,"weekEnd":null,
         "colorIndex":0,"colorLocked":false,"term":"2026-2","source":"manual","lastModified":"$lm"}
    """.trimIndent()

    private fun engine(mock: MockEngine): Triple<SyncEngine, AuthRepository, ScheduleApi> {
        val store = S()
        val http = createHttpClient("http://t", store, mock)
        val auth = AuthRepository(AuthApi(http, "http://t", store), store, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))
        val api = ScheduleApi(http, "http://t", store)
        val e = SyncEngine(auth, api, db, fixedClock)
        return Triple(e, auth, api)
    }

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), SyncDatabase::class.java)
            .allowMainThreadQueries().build()
    }
    @After fun tearDown() { db.close() }

    @Test fun `server greater version pulls and replaces local`() = runTest {
        db.courseDao().upsertAll(listOf(CourseEntity(-1, "本地旧课", null, null, null,
            1, 1, 2, "every", null, null, 0, false, "2026-2", "manual", "2026-09-01T00:00:00Z")))
        db.metaDao().upsert(MetaEntity("schedule", 3, "old"))
        val (e, _, _) = engine(MockEngine {
            json("""{"scheduleVersion":5,"courses":[${courseJson(11, "她的新课")}]}""")
        })
        val r = e.refresh()
        assertEquals(SyncResult.PULLED, r)
        val all = db.courseDao().allOnce()
        assertEquals(1, all.size)                    // replaceAll：旧课被清
        assertEquals("她的新课", all[0].name)
        assertEquals(5L, db.metaDao().getOnce()!!.scheduleVersion)
        assertEquals("2026-09-23T04:05:06Z", db.metaDao().getOnce()!!.lastUpdatedIso)
    }

    @Test fun `equal version does not rewrite local state`() = runTest {
        db.metaDao().upsert(MetaEntity("schedule", 5, "2026-09-20T00:00:00Z"))
        db.courseDao().upsertAll(listOf(CourseEntity(1, "本地", null, null, null,
            1, 1, 2, "every", null, null, 0, false, "2026-2", "manual", "2026-09-01T00:00:00Z")))
        val (e, _, _) = engine(MockEngine {
            json("""{"scheduleVersion":5,"courses":[${courseJson(99, "服务器视角但版本相同")}]}""")
        })
        val r = e.refresh()
        assertEquals(SyncResult.UNCHANGED, r)
        // 不写库：本地行保留、meta 不动
        assertEquals("本地", db.courseDao().allOnce()[0].name)
        assertEquals("2026-09-20T00:00:00Z", db.metaDao().getOnce()!!.lastUpdatedIso)
    }

    @Test fun `offline keeps cache and reports OFFLINE - never white screen`() = runTest {
        db.courseDao().upsertAll(listOf(CourseEntity(1, "缓存课", null, null, null,
            2, 3, 4, "every", null, null, 1, false, "2026-2", "manual", "2026-09-01T00:00:00Z")))
        val (e, _, _) = engine(MockEngine { throw IOException("no network") })
        val r = e.refresh()
        assertEquals(SyncResult.OFFLINE, r)
        assertEquals(1, db.courseDao().allOnce().size)   // 缓存还在
    }

    @Test fun `unpaired 403 reports UNPAIRED without touching db`() = runTest {
        db.metaDao().upsert(MetaEntity("schedule", 1, "x"))
        val (e, _, _) = engine(MockEngine {
            json("""{"error":{"code":"unpaired","message":"x"}}""", HttpStatusCode.Forbidden)
        })
        assertEquals(SyncResult.UNPAIRED, e.refresh())
        assertEquals(1L, db.metaDao().getOnce()!!.scheduleVersion)
    }

    @Test fun `replay creates in order and stops at first failure`() = runTest {
        val paths = mutableListOf<String>()
        var failSecond = true
        val (e, _, _) = engine(MockEngine { req ->
            paths.add(req.url.encodedPath)
            when {
                req.url.encodedPath.endsWith("/courses") && paths.size == 1 ->
                    json(courseJson(101, "甲"), HttpStatusCode.Created)
                else -> json("""{"error":{"code":"bad_request","message":"x"}}""", HttpStatusCode.BadRequest)
            }
        })
        // 两条 CREATE（temp -1, -2），第一条成功第二条失败
        val req = CourseReq("甲", null, null, null, 1, 1, 2, "every", null, null, "2026-2", null, false, "manual")
        val t1 = e.createLocal(req)
        val t2 = e.createLocal(req.copy(name = "乙"))
        assertTrue(t1 < 0 && t2 < 0 && t1 != t2)
        val done = e.replayPending()
        assertEquals(1, done)                          // 第一条成功、第二条失败即停
        assertEquals(1, db.pendingOpDao().countOnce()) // 失败的留在队列
        assertTrue(db.courseDao().allOnce().any { it.id == 101L })   // 成功行已换服务器 id
    }

    @Test fun `createLocal writes room and enqueues before any network`() = runTest {
        val (e, _, _) = engine(MockEngine { error("network must not be touched") })
        val tempId = e.createLocal(CourseReq("本地课", null, null, null, 5, 5, 6, "every",
            null, null, "2026-2", null, false, "manual"))
        assertTrue(tempId < 0)
        assertEquals(1, db.courseDao().countOnce())     // UI 立即可见（spec 5.1 本地优先）
        assertEquals(1, db.pendingOpDao().countOnce())
    }

    @Test fun `editing temp course coalesces into its CREATE op`() = runTest {
        val (e, _, _) = engine(MockEngine { error("no net") })
        val t = e.createLocal(CourseReq("原名", null, null, null, 5, 5, 6, "every",
            null, null, "2026-2", null, false, "manual"))
        e.updateLocal(t, CourseReq("改名", null, null, null, 5, 5, 6, "every",
            null, null, "2026-2", null, false, "manual"))
        assertEquals(1, db.pendingOpDao().countOnce())   // 没有产生 UPDATE
        assertTrue(db.pendingOpDao().orderedOnce()[0].payloadJson.contains("改名"))
        assertEquals("改名", db.courseDao().allOnce().first { it.id == t }.name)
    }

    @Test fun `deleting synced course enqueues single DELETE replacing prior op`() = runTest {
        db.courseDao().upsertAll(listOf(CourseEntity(7, "删我", null, null, null,
            1, 1, 2, "every", null, null, 0, false, "2026-2", "manual", "2026-09-01T00:00:00Z")))
        val (e, _, _) = engine(MockEngine { error("no net") })
        e.deleteLocal(7)
        e.deleteLocal(7)                                 // 连点两下防御
        assertEquals(0, db.courseDao().countOnce())
        assertEquals(1, db.pendingOpDao().countOnce())   // latest-wins 不堆积
        assertEquals("DELETE", db.pendingOpDao().orderedOnce()[0].opType)
    }
}
```

- [ ] **Step 2: 跑测试验证失败**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --tests "*SyncEngineTest*" --console=plain`
Expected: FAIL（SyncEngine 不存在）

- [ ] **Step 3: 实现**

`SyncEngine.kt`:

```kotlin
package com.schedulesync.app.sync

import com.schedulesync.app.auth.AuthRepository
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.MetaEntity
import com.schedulesync.app.data.SyncDatabase
import com.schedulesync.app.data.toEntity
import com.schedulesync.app.network.ApiException
import com.schedulesync.app.network.CourseReq
import com.schedulesync.app.network.ScheduleApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.Clock
import java.time.Instant

enum class SyncResult { PULLED, UNCHANGED, UNPAIRED, OFFLINE }

class SyncEngine(
    private val auth: AuthRepository,
    private val api: ScheduleApi,
    private val db: SyncDatabase,
    private val clock: Clock,
) {
    private val writeMutex = Mutex()   // create/update/delete 本地写 + replay 串行化
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** 版本号三态（Review Focus #1）：>拉取全量、==不写、<以服务器为准；离线保缓存。 */
    suspend fun refresh(): SyncResult = writeMutex.withLock {
        val local = db.metaDao().getOnce()?.scheduleVersion ?: 0L
        val res = try {
            auth.withAuthRetry { api.get() }
        } catch (e: ApiException) {
            if (e.status == 403) return@withLock SyncResult.UNPAIRED
            if (e.status == 401) throw e                 // 认证问题交 AuthRepository（bootstrap 已处理）
            return@withLock SyncResult.OFFLINE
        } catch (_: IOException) {
            return@withLock SyncResult.OFFLINE
        }
        if (res.scheduleVersion == local) {
            return@withLock SyncResult.UNCHANGED         // 不写库、不动 lastUpdatedIso
        }
        // PULLED（含 server < local 的服务器权威路径）
        db.courseDao().replaceAll(res.courses.map { it.toEntity() })
        val maxLm = res.courses.maxOfOrNull { it.lastModified }
            ?: Instant.now(clock).toString()
        db.metaDao().upsert(MetaEntity("schedule", res.scheduleVersion, maxLm))
        SyncResult.PULLED
    }

    /** 按 createdAt 升序重放；任一失败立即停（Review Focus #4）。返回成功条数。 */
    suspend fun replayPending(): Int = writeMutex.withLock {
        var done = 0
        for (op in db.pendingOpDao().orderedOnce()) {
            try {
                when (op.opType) {
                    "CREATE" -> {
                        val req = json.decodeFromString<CourseReq>(op.payloadJson)
                        val created = auth.withAuthRetry { api.create(req) }
                        op.courseId?.let { db.courseDao().deleteById(it) }   // 清临时行
                        db.courseDao().upsertAll(listOf(created.toEntity()))
                    }
                    "UPDATE" -> {
                        val req = json.decodeFromString<CourseReq>(op.payloadJson)
                        val id = op.courseId ?: error("UPDATE without courseId")
                        val updated = auth.withAuthRetry { api.patch(id, req) }
                        db.courseDao().upsertAll(listOf(updated.toEntity()))
                    }
                    "DELETE" -> {
                        val id = op.courseId ?: error("DELETE without courseId")
                        auth.withAuthRetry { api.delete(id) }
                    }
                }
                db.pendingOpDao().deleteById(op.id)
                done++
            } catch (e: ApiException) {
                if (e.status == 401) throw e
                break                                    // 4xx/5xx：停止保序，留队下轮重试
            } catch (_: IOException) {
                break
            }
        }
        done
    }

    suspend fun createLocal(req: CourseReq): Long = writeMutex.withLock {
        val tempId = (db.courseDao().allOnce().minOfOrNull { it.id } ?: 1L) - 1L
        db.courseDao().upsertAll(listOf(tempEntity(tempId, req)))
        db.pendingOpDao().insert(
            com.schedulesync.app.data.PendingOpEntity(
                opType = "CREATE", courseId = tempId,
                payloadJson = json.encodeToString(CourseReq.serializer(), req),
                createdAtMs = Instant.now(clock).toEpochMilli()))
        tempId
    }

    suspend fun updateLocal(id: Long, req: CourseReq) = writeMutex.withLock {
        if (id < 0) {
            // 还没上过服务器：合并进既有 CREATE 的 payload（不产生 UPDATE）
            val ops = db.pendingOpDao().orderedOnce()
            val create = ops.firstOrNull { it.opType == "CREATE" && it.courseId == id }
                ?: error("temp course without CREATE op: $id")
            db.pendingOpDao().deleteById(create.id)
            db.pendingOpDao().insert(create.copy(
                payloadJson = json.encodeToString(CourseReq.serializer(), req),
                createdAtMs = Instant.now(clock).toEpochMilli()))
        } else {
            // 已同步：同 id 挂起 UPDATE 替换（latest-wins 不堆积）
            db.pendingOpDao().orderedOnce()
                .filter { it.opType == "UPDATE" && it.courseId == id }
                .forEach { db.pendingOpDao().deleteById(it.id) }
            db.pendingOpDao().insert(
                com.schedulesync.app.data.PendingOpEntity(
                    opType = "UPDATE", courseId = id,
                    payloadJson = json.encodeToString(CourseReq.serializer(), req),
                    createdAtMs = Instant.now(clock).toEpochMilli()))
        }
        db.courseDao().upsertAll(listOf(tempEntity(id, req)))
    }

    suspend fun deleteLocal(id: Long) = writeMutex.withLock {
        if (id < 0) {
            db.pendingOpDao().orderedOnce()
                .filter { it.opType == "CREATE" && it.courseId == id }
                .forEach { db.pendingOpDao().deleteById(it.id) }
        } else {
            db.pendingOpDao().orderedOnce()
                .filter { it.courseId == id }
                .forEach { db.pendingOpDao().deleteById(it.id) }
            db.pendingOpDao().insert(
                com.schedulesync.app.data.PendingOpEntity(
                    opType = "DELETE", courseId = id, payloadJson = "{}",
                    createdAtMs = Instant.now(clock).toEpochMilli()))
        }
        db.courseDao().deleteById(id)
    }

    private fun tempEntity(id: Long, r: CourseReq) = CourseEntity(
        id = id, name = r.name, teacher = r.teacher, location = r.location, note = r.note,
        dayOfWeek = r.dayOfWeek, periodStart = r.periodStart, periodEnd = r.periodEnd,
        weekKind = r.weekKind, weekStart = r.weekStart, weekEnd = r.weekEnd,
        colorIndex = r.colorIndex ?: 0,   // 本地临时渲染用 0；服务器定色后回写真实值
        colorLocked = r.colorLocked, term = r.term, source = r.source,
        lastModified = Instant.now(clock).toString())
}
```

（自审注记：`updateLocal` 对 temp 行的 `colorIndex ?: 0` 会让「自动染色预览」失效——**以本段为准补一条**：`tempEntity` 的 colorIndex 改为 `r.colorIndex ?: ColorPicker.pick(neighborEntities, day, ps, pe)`，邻居=同库同 day 且非自身行，映射 `CourseEntity → Neighbor`（Task 7 的 `toNeighbor()` 扩展，本任务先按 Task 7 Produces 的签名引用 `com.schedulesync.app.schedule.toNeighbor`；若 Task 7 尚未合入导致编译顺序问题，临时用 0 并在 concern 标注「待 Task 7 回填」——执行顺序上 Task 7 先于本任务合入则无此问题，控制器按 7→6 排序亦可）。实现者按实际任务合入顺序处理并报 concern 备案。）

- [ ] **Step 4: 跑测试（GREEN）+ 全量**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --console=plain 2>&1 | tail -8`
Expected: BUILD SUCCESSFUL；本任务 +8（SyncEngineTest 8 条），以 XML 汇总实数为准写逐 suite 计数

- [ ] **Step 5: Commit**

```bash
git add android/app/src/main/java/com/schedulesync/app/sync/ android/app/src/test/java/com/schedulesync/app/sync/
git commit -m "feat(sync): version-tri-state pull + ordered pending replay + local-first writes"
```

---

### Task 7: 相邻异色算法移植（与服务器 byte-exact 共享向量）

**Files:**
- Create: `android/app/src/main/java/com/schedulesync/app/schedule/ColorPicker.kt`
- Copy: `docs/design/color-test-vectors.json` → `android/app/src/test/resources/color-test-vectors.json`
- Test: `android/app/src/test/java/com/schedulesync/app/schedule/ColorPickerTest.kt`

**Interfaces:**
- Consumes: 仓库既有共享向量 `docs/design/color-test-vectors.json`（9 条，计划 1 契约；客户端**复制一份到测试资源**，加一条「复制体与源文件逐字节一致」的守护测试防漂移——测试运行时读仓库源文件路径回退）
- Produces（Task 6/9/10 消费）:
  - `data class Neighbor(val day: Int, val ps: Int, val pe: Int, val colorIndex: Int)`
  - `fun com.schedulesync.app.data.CourseEntity.toNeighbor(): Neighbor`
  - `object ColorPicker { const val PALETTE_SIZE = 8; fun pick(neighbors: List<Neighbor>, day: Int, ps: Int, pe: Int, lockedColor: Int? = null): Int }`

- [ ] **Step 1: 复制向量文件**

```bash
cp /d/code/schedule-sync/docs/design/color-test-vectors.json /d/code/schedule-sync/android/app/src/test/resources/color-test-vectors.json
```

- [ ] **Step 2: 写失败测试（RED）**

`ColorPickerTest.kt`（9 条向量逐条代入 + 计数守护——计划 1 终审 deferred 教训「文件丢条静默过」在此堵死）:

```kotlin
package com.schedulesync.app.schedule

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@Serializable
data class VCase(
    val name: String,
    val day: Int,
    val ps: Int,
    val pe: Int,
    val lockedColor: Int? = null,
    val neighbors: List<VN>,
    val expect: Int,
)
@Serializable data class VN(val day: Int, val ps: Int, val pe: Int, val colorIndex: Int)
@Serializable data class Vectors(val paletteSize: Int, val cases: List<VCase>)

class ColorPickerTest {
    private val vectors: Vectors = run {
        val text = checkNotNull(javaClass.classLoader
            ?.getResourceAsStream("color-test-vectors.json")) { "向量文件缺失：测试资源未复制" }
            .readBytes().decodeToString()
        Json { ignoreUnknownKeys = true }.decodeFromString(Vectors.serializer(), text)
    }

    @Test fun `vector count guard - file loss must not pass silently`() {
        assertEquals(8, vectors.paletteSize)
        assertEquals(9, vectors.cases.size)              // 9 条共享向量（计划1契约实数）
        assertTrue(vectors.cases.all { it.name.isNotBlank() })
    }

    @Test fun `all 9 shared vectors pass byte-exact against server algorithm`() {
        for (c in vectors.cases) {
            val got = ColorPicker.pick(
                neighbors = c.neighbors.map { Neighbor(it.day, it.ps, it.pe, it.colorIndex) },
                day = c.day, ps = c.ps, pe = c.pe, lockedColor = c.lockedColor)
            assertEquals("向量[${c.name}]", c.expect, got)
        }
    }

    @Test fun `pick is deterministic - same input same output across calls`() {
        val c = vectors.cases[6]   // 多邻居取最小空位
        val build = {
            ColorPicker.pick(c.neighbors.map { Neighbor(it.day, it.ps, it.pe, it.colorIndex) },
                c.day, c.ps, c.pe, c.lockedColor)
        }
        assertEquals(build(), build())
        assertEquals(build(), build())
    }
}
```

（自审注记：JSON 里 `adjacency` 段是对象字符串——`Vectors` DTO 没建模它会被 `ignoreUnknownKeys` 吞掉，**再加一条守护**：测试读原始 text 断言含 `"sameDayTouchOrOverlap": "other.pe >= ps-1 && other.ps <= pe+1"` 与 `"adjacentDayOverlap"` 公式串、以及 `wrap` 串——把 text 提为类字段 `rawText` 供两条断言用。实现者照此补上并报 concern 备案。）

- [ ] **Step 3: 跑测试验证失败**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --tests "*ColorPickerTest*" --console=plain`
Expected: FAIL（ColorPicker 不存在）

- [ ] **Step 4: 实现（从服务器源码逐字移植，仅改包名）**

`ColorPicker.kt`:

```kotlin
package com.schedulesync.app.schedule

import com.schedulesync.app.data.CourseEntity

/** 与服务器 com.schedulesync.server.schedule.ColorPicker 逐字同构（byte-exact 共享向量为契约）。 */
data class Neighbor(val day: Int, val ps: Int, val pe: Int, val colorIndex: Int)

fun CourseEntity.toNeighbor() = Neighbor(dayOfWeek, periodStart, periodEnd, colorIndex)

object ColorPicker {
    const val PALETTE_SIZE = 8

    fun pick(neighbors: List<Neighbor>, day: Int, ps: Int, pe: Int, lockedColor: Int? = null): Int {
        lockedColor?.let { return it.rem(PALETTE_SIZE) }
        val forbidden = neighbors.filter { isAdjacent(it, day, ps, pe) }
            .map { it.colorIndex.rem(PALETTE_SIZE) }.toSet()
        return (0 until PALETTE_SIZE).firstOrNull { it !in forbidden } ?: 0
    }

    private fun isAdjacent(n: Neighbor, day: Int, ps: Int, pe: Int): Boolean {
        if (n.day == day) return n.periodEnd >= ps - 1 && n.periodStart <= pe + 1
        if (n.day == wrap(day - 1) || n.day == wrap(day + 1))
            return n.periodEnd >= ps && n.periodStart <= pe
        return false
    }

    private fun wrap(d: Int) = if (d < 1) 7 else if (d > 7) 1 else d
}
```

- [ ] **Step 5: 跑测试（GREEN）+ 全量**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --console=plain 2>&1 | tail -8`
Expected: BUILD SUCCESSFUL；本任务 +3（计数守护/9 向量/确定性），以 XML 实数为准

- [ ] **Step 6: Commit**

```bash
git add android/app/src/main/java/com/schedulesync/app/schedule/ android/app/src/test/
git commit -m "feat(schedule): port server ColorPicker verbatim + shared 9-vector contract tests"
```

---

### Task 8: 三页签骨架——自研导航状态 + Tab/页面动效 + 震动接线

**Files:**
- Create: `android/app/src/main/java/com/schedulesync/app/ui/AppState.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/ui/MainScreen.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/ui/PlaceholderPages.kt`
- Modify: `android/app/src/main/java/com/schedulesync/app/MainActivity.kt`
- Test: `android/app/src/test/java/com/schedulesync/app/ui/AppStateTest.kt`

**Interfaces:**
- Consumes: Task 2 `Motion`/`Haptics`/`HapticLevel`/`ScheduleSyncTheme`；Task 5 `AppContainer.authRepo.session`（未登录→跳登录页的门，本任务只接线状态源，登录 UI 在 Task 11）
- Produces（Task 9/10/11 消费）:
  - `sealed class Page { object Schedule; object Free; object Settings }`
  - `sealed class Overlay { data class CourseDetail(courseId: Long); data class EditCourse(draft: EditDraft); object Login; object Pairing }`（EditDraft 见 Task 10 Produces——本任务先定义为 `data class EditDraft(val id: Long?, val day: Int, val ps: Int, val pe: Int, val prefillName: String? = null)` 并在 Task 10 扩展字段，两处签名以本段为准）
  - `class AppState(initial: Page = Page.Schedule)`：`var page by mutableStateOf<Page>`、`var overlay by mutableStateOf<Overlay?>`、`fun go(page)`、`fun open(o)`、`fun close()`、`var hapticSink: (HapticLevel) -> Unit`（默认 no-op，测试可注入记录器）
  - `@Composable fun MainScreen(state: AppState)`：顶栏槽位 + `AnimatedContent(targetState = state.page, transitionSpec = iOS 淡入+微移)` + 底部三页签（固定最下，选中项 iOS 式胶囊指示 + 点击 `hapticSink(LIGHT)`）+ overlay 的 `AnimatedContent`（Edit/Login/Pairing=右侧推入 320ms；CourseDetail=底部弹层 300ms——全部走 `Motion` 常量表）
  - `PlaceholderPages.kt`：SchedulePage/FreePage/SettingsPage 三个占位 Composable（Task 9/10 整页替换其内容，签名不变：`@Composable fun SchedulePage(state: AppState)` 等）

- [ ] **Step 1: 写失败测试（RED）——导航状态纯逻辑**

`AppStateTest.kt`:

```kotlin
package com.schedulesync.app.ui

import com.schedulesync.app.design.HapticLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppStateTest {
    @Test fun `tab switch fires LIGHT haptic and sets page`() {
        val fired = mutableListOf<HapticLevel>()
        val s = AppState()
        s.hapticSink = { fired.add(it) }
        s.go(Page.Settings)
        assertEquals(Page.Settings, s.page)
        assertEquals(listOf(HapticLevel.LIGHT), fired)
    }

    @Test fun `open and close overlay roundtrip`() {
        val s = AppState()
        s.open(Overlay.CourseDetail(42))
        assertEquals(Overlay.CourseDetail(42), s.overlay)
        s.close()
        assertNull(s.overlay)
    }

    @Test fun `edit overlay carries drag prefill day and periods`() {
        val s = AppState()
        s.open(Overlay.EditCourse(EditDraft(id = null, day = 3, ps = 1, pe = 4)))
        val d = s.overlay as Overlay.EditCourse
        assertEquals(3, d.draft.day); assertEquals(1, d.draft.ps); assertEquals(4, d.draft.pe)
        assertNull(d.draft.id)                 // 拖拽新建 = 无 id
    }
}
```

- [ ] **Step 2: 跑测试验证失败**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --tests "*AppStateTest*" --console=plain`
Expected: FAIL

- [ ] **Step 3: 实现**

`AppState.kt`:

```kotlin
package com.schedulesync.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.schedulesync.app.design.HapticLevel

sealed class Page {
    object Schedule : Page()
    object Free : Page()
    object Settings : Page()
}

data class EditDraft(
    val id: Long?,
    val day: Int,
    val ps: Int,
    val pe: Int,
    val prefillName: String? = null,
)

sealed class Overlay {
    data class CourseDetail(val courseId: Long) : Overlay()
    data class EditCourse(val draft: EditDraft) : Overlay()
    object Login : Overlay()
    object Pairing : Overlay()
}

class AppState(initial: Page = Page.Schedule) {
    var page by mutableStateOf<Page>(initial)
    var overlay by mutableStateOf<Overlay?>(null)
    var hapticSink: (HapticLevel) -> Unit = {}

    fun go(target: Page) {
        if (target == page) return
        page = target
        hapticSink(HapticLevel.LIGHT)
    }

    fun open(o: Overlay) {
        overlay = o
        hapticSink(HapticLevel.MEDIUM)
    }

    fun close() {
        overlay = null
        hapticSink(HapticLevel.LIGHT)
    }
}
```

`MainScreen.kt`:

```kotlin
package com.schedulesync.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.schedulesync.app.design.Motion

@Composable
fun MainScreen(state: AppState) {
    Column(Modifier.fillMaxSize()) {
        // 内容区：页切换 = iOS 式淡入 + 8pt 微移（Tab 切换不用横推——横推保留给导航栈）
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AnimatedContent(
                targetState = state.page,
                transitionSpec = {
                    (fadeIn(Motion.ScreenFade) +
                        slideInVertically { it / 24 } * fadeIn(Motion.ScreenFade)) togetherWith
                        (fadeOut(Motion.ScreenFade) +
                            slideOutVertically { -it / 24 } * fadeOut(Motion.ScreenFade))
                },
                label = "tab",
            ) { p ->
                when (p) {
                    is Page.Schedule -> SchedulePage(state)
                    is Page.Free -> FreePage(state)
                    is Page.Settings -> SettingsPage(state)
                }
            }
            // overlay 层
            AnimatedContent(
                targetState = state.overlay,
                transitionSpec = {
                    if (targetState is Overlay.CourseDetail && targetState != null) {
                        slideInVertically(Motion.SheetSpring) { it } togetherWith
                            slideOutVertically(Motion.SheetSpring) { it }
                    } else {
                        slideInHorizontally(Motion.ScreenPush) { it } togetherWith
                            slideOutHorizontally(Motion.ScreenPush) { -it / 3 }
                    }
                },
                label = "overlay",
            ) { o ->
                when (o) {
                    null -> {}
                    is Overlay.CourseDetail -> CourseDetailSheet(o, state)
                    is Overlay.EditCourse -> EditPagePlaceholder(o, state)
                    is Overlay.Login -> LoginPlaceholder(state)
                    is Overlay.Pairing -> PairingPlaceholder(state)
                }
            }
        }
        TabBar(state)
    }
}

@Composable
private fun TabBar(state: AppState) {
    val tabs = listOf(
        Page.Schedule to "课表",
        Page.Free to "空闲",
        Page.Settings to "设置",
    )
    Row_tabs@ androidx.compose.foundation.layout.Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
    ) {
        for ((p, label) in tabs) {
            val selected = state.page == p
            Box(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        else Color.Transparent)
                    .clickable { state.go(p) }
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                Text(
                    label,
                    color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
    }
}
```

（自审注记：`transitionSpec` 里 `slideIn * fadeIn` 的乘法算子在 Compose 动画 API 不存在——**收敛为（以本段为准）**：直接 `fadeIn(Motion.ScreenFade) togetherWith fadeOut(Motion.ScreenFade)` 再链 `plus`：`(fadeIn(Motion.ScreenFade) + slideInVertically(Motion.TabsSlide, targetOffsetY = { it / 24 })) togetherWith (fadeOut(Motion.ScreenFade) + slideOutVertically(Motion.TabsSlide, targetOffsetY = { -it / 24 }))`——`Motion` 补一个 `val TabsSlide: FiniteAnimationSpec<IntOffset> = tween(DurationTabMs, easing = easeOutApple())`。同理 overlay 的 `SheetSpring` 用于 IntOffset/Float 两种类型时给 `Motion` 补 `SheetSpringOffset`（spring IntOffset 版）。实现者按编译器实际类型收敛，报 concern 备案；断言语义=Tab 淡入微移、Edit 右推入、Detail 底部弹，全走 Motion 常量。）

`PlaceholderPages.kt`:

```kotlin
package com.schedulesync.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** Task 9/10 整页替换内容，函数签名不变。 */
@Composable fun SchedulePage(state: AppState) = Center("课表（Task 9 落地）")
@Composable fun FreePage(state: AppState) = Center("空闲（Task 10 落地）")
@Composable fun SettingsPage(state: AppState) = Center("设置（Task 10 落地）")
@Composable fun CourseDetailSheet(o: Overlay.CourseDetail, state: AppState) = Center("详情 ${o.courseId}")
@Composable fun EditPagePlaceholder(o: Overlay.EditCourse, state: AppState) = Center("编辑 ${o.draft.day}节${o.draft.ps}-${o.draft.pe}")
@Composable fun LoginPlaceholder(state: AppState) = Center("登录（Task 11 落地）")
@Composable fun PairingPlaceholder(state: AppState) = Center("配对（Task 10 落地）")

@Composable private fun Center(t: String) =
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(t) }
```

`MainActivity.kt`（Modify——整体替换）:

```kotlin
package com.schedulesync.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalView
import com.schedulesync.app.design.Haptics
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.MainScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val state = AppState()
        setContent {
            ScheduleSyncTheme {
                MainScreen(state.apply {
                    if (hapticSinkDefaulted()) {
                        val view = LocalView.current
                        hapticSink = { level -> Haptics(view).fire(level) }
                    }
                })
            }
        }
    }
}
```

（自审注记：`hapticSinkDefaulted()` 不存在——**收敛为（以本段为准）**：MainScreen 内部首行取 `val view = LocalView.current`，若 `state.hapticSinkDefaulted` 为 true（AppState 加 `var hapticSinkDefaulted = true`，测试注入 sink 时置 false）则 `state.hapticSink = { Haptics(view).fire(it) }`；MainActivity 只做 `setContent { ScheduleSyncTheme { MainScreen(AppState()) } }`。这样 haptics 在组合期接线、测试期可注入。实现者照此改并报 concern 备案。）

- [ ] **Step 4: 跑测试（GREEN）+ 全量 + 构建**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest assembleDebug --console=plain 2>&1 | tail -8`
Expected: BUILD SUCCESSFUL；本任务 +3，以 XML 实数为准

- [ ] **Step 5: Commit**

```bash
git add android/app/src/main/java/com/schedulesync/app/ui/ android/app/src/main/java/com/schedulesync/app/MainActivity.kt android/app/src/test/java/com/schedulesync/app/ui/
git commit -m "feat(ui): three-tab scaffold with self-driven nav state, iOS-style transitions, haptics wiring"
```

---

### Task 9: 周视图课表页——网格、横滑切周、色块、当前时间红线、详情弹层、拖拽建课

**Files:**
- Create: `android/app/src/main/java/com/schedulesync/app/ui/schedule/WeekGrid.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/ui/schedule/SchedulePageImpl.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/ui/schedule/DragCalc.kt`
- Modify: `android/app/src/main/java/com/schedulesync/app/ui/PlaceholderPages.kt`（SchedulePage 委托给 SchedulePageImpl，签名不变）
- Test: `android/app/src/test/java/com/schedulesync/app/ui/schedule/DragCalcTest.kt`
- Test: `android/app/src/test/java/com/schedulesync/app/ui/schedule/VisibleInWeekTest.kt`

**Interfaces:**
- Consumes: Task 4 `CourseEntity`/`WeekRules`/`TeachingWeek`/`Periods`；Task 6 `SyncEngine`；Task 7 `ColorPicker`/`toNeighbor()`；Task 8 `AppState`/`Overlay`/`EditDraft`/`Motion`/`HapticLevel`
- Produces（Task 10/11 消费）:
  - `object DragCalc { fun rangeFrom(startPeriod: Int, periodDelta: Int): Pair<Int, Int>`（钳制 1..MAX_PERIOD，反向拖向上=rangeFrom 起点不变由 delta 负值处理，min span 1；**点而不拖（delta=0）→ (start, min(start+1, MAX))=默认 2 节**）`; fun periodDeltaFromPx(dyPx: Float, cellHeightPx: Float): Int`（四舍五入，dy 向下为正）`}`（Review Focus #5）
  - `fun visibleInWeek(courses: List<CourseEntity>, weekNumber: Int): List<CourseEntity>`（`WeekRules.includes` 过滤 + 按 day/ps 排序；`weekNumber<=0` 返回空——开学前）
  - `@Composable fun SchedulePageImpl(state: AppState, courses: List<CourseEntity>, lastUpdatedLabel: String, teachingWeek: Int, today: LocalDate, clock: java.time.Clock)`（数据由 Task 11 的宿主注入；本页纯展示+手势）
  - `@Composable fun WeekGrid(...)`：7 列 × 11 节网格、今天列高亮、色块（`CoursePalette[colorIndex]`）、当前时间红线（仅今天列，`LaunchedEffect` 每 60s tick——只在页面可见时存在，无常驻服务）

- [ ] **Step 1: 写失败测试（RED）**

`DragCalcTest.kt`（Review Focus #5）:

```kotlin
package com.schedulesync.app.ui.schedule

import com.schedulesync.app.data.Periods
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DragCalcTest {
    @Test fun `tap without drag defaults to two periods`() {
        assertEquals(1 to 2, DragCalc.rangeFrom(1, 0))
        assertEquals(10 to 11, DragCalc.rangeFrom(10, 0))   // 末节起点钳到 MAX
    }
    @Test fun `drag down extends end`() {
        assertEquals(1 to 4, DragCalc.rangeFrom(1, 3))
        assertEquals(3 to 6, DragCalc.rangeFrom(3, 3))
    }
    @Test fun `drag up creates range anchored at drag start cell`() {
        // 从第 6 节起向上拖 3 节 = 覆盖 3..6（起点为低节）
        assertEquals(3 to 6, DragCalc.rangeFrom(6, -3))
    }
    @Test fun `overdrag clamps to 1 and MAX_PERIOD`() {
        assertEquals(1 to Periods.MAX_PERIOD, DragCalc.rangeFrom(1, 99))
        assertEquals(1 to Periods.MAX_PERIOD, DragCalc.rangeFrom(11, -99))
        assertTrue(DragCalc.rangeFrom(5, -99).first >= 1)
    }
    @Test fun `px delta converts to periods with rounding`() {
        assertEquals(2, DragCalc.periodDeltaFromPx(100f, 50f))    // 2 格
        assertEquals(1, DragCalc.periodDeltaFromPx(74f, 50f))     // 1.48 → 1
        assertEquals(-2, DragCalc.periodDeltaFromPx(-100f, 50f))
    }
}
```

`VisibleInWeekTest.kt`:

```kotlin
package com.schedulesync.app.ui.schedule

import com.schedulesync.app.data.CourseEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class VisibleInWeekTest {
    private fun c(id: Long, day: Int, ps: Int, kind: String, ws: Int? = null, we: Int? = null) =
        CourseEntity(id, "课$id", null, null, null, day, ps, ps + 1, kind, ws, we,
            0, false, "2026-2", "manual", "2026-09-23T04:05:06Z")

    @Test fun `filters by week rule and sorts by day then period`() {
        val all = listOf(
            c(1, 5, 5, "every"),
            c(2, 1, 3, "odd"),
            c(3, 1, 1, "range", 3, 14),
            c(4, 2, 1, "even"),
        )
        val week5 = visibleInWeek(all, 5)      // 第5周: every✓ odd✓ range✓ even✗
        assertEquals(listOf(2L, 3L, 1L), week5.map { it.id })   // day1→day5 排序
        val week4 = visibleInWeek(all, 4)      // even✓
        assertEquals(listOf(4L), week4.map { it.id })
    }

    @Test fun `before term starts shows nothing`() {
        assertEquals(emptyList<CourseEntity>(), visibleInWeek(listOf(c(1, 1, 1, "every")), 0))
        assertEquals(emptyList<CourseEntity>(), visibleInWeek(listOf(c(1, 1, 1, "every")), -2))
    }
}
```

- [ ] **Step 2: 跑测试验证失败**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --tests "*DragCalc*" --tests "*VisibleInWeek*" --console=plain`
Expected: FAIL

- [ ] **Step 3: 实现**

`DragCalc.kt`:

```kotlin
package com.schedulesync.app.ui.schedule

import com.schedulesync.app.data.Periods
import kotlin.math.roundToInt

/** 拖拽建课（spec 5.3-3）纯函数：点击处为锚点，向下/上拖出节次跨度；点而不拖=默认 2 节。 */
object DragCalc {
    fun rangeFrom(startPeriod: Int, periodDelta: Int): Pair<Int, Int> {
        val s = startPeriod.coerceIn(1, Periods.MAX_PERIOD)
        if (periodDelta == 0) return s to minOf(s + 1, Periods.MAX_PERIOD)
        // 向下拖（delta>0）：终点 = s+delta；向上拖（delta<0）：覆盖 (s+delta)..s
        val end = (s + periodDelta).coerceIn(1, Periods.MAX_PERIOD)
        return if (end >= s) s to end else end to s
    }

    fun periodDeltaFromPx(dyPx: Float, cellHeightPx: Float): Int {
        if (cellHeightPx <= 0f) return 0
        return (dyPx / cellHeightPx).roundToInt()
    }
}
```

`SchedulePageImpl.kt` + `WeekGrid.kt`（完整周视图；数据注入、手势齐全）:

```kotlin
package com.schedulesync.app.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.Motion
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.design.Haptics
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Clock
import kotlin.math.roundToInt

private val DayLabels = listOf("一", "二", "三", "四", "五", "六", "日")

@Composable
fun SchedulePageImpl(
    state: AppState,
    courses: List<CourseEntity>,
    lastUpdatedLabel: String,
    teachingWeek: Int,
    today: LocalDate,
    clock: Clock,
) {
    var weekOffset by remember { mutableIntStateOf(0) }
    val view = LocalView.current
    val haptics = remember { Haptics(view) }
    val weekNumber = teachingWeek + weekOffset
    val displayMonday = today.plusWeeks(weekOffset.toLong())
    val visible = remember(courses, weekNumber) { visibleInWeek(courses, weekNumber) }

    Column(Modifier.fillMaxSize()) {
        // 顶栏：标题 + 最近更新于 + 教学周（spec 5.3 主页顶栏三要素）
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("schedule-sync", style = MaterialTheme.typography.titleMedium)
                Text(lastUpdatedLabel, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
            }
            Text(
                if (weekNumber >= 1) "第 $weekNumber 周" else "开学前",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        // 横滑切周（Wakeup 手感：滑动整页位移 + 松手吸附；此处以 offset 动画近似，切周换数据）
        var dragPx by remember { mutableStateOf(0f) }
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (dragPx < -120) { weekOffset++; haptics.fire(HapticLevel.LIGHT) }
                            else if (dragPx > 120) { weekOffset--; haptics.fire(HapticLevel.LIGHT) }
                            dragPx = 0f
                        },
                        onDragCancel = { dragPx = 0f },
                        onHorizontalDrag = { _, dx -> dragPx += dx },
                    )
                }
        ) {
            WeekGrid(
                courses = visible,
                today = today,
                displayMonday = displayMonday,
                clock = clock,
                onTapCourse = { state.open(OverlayCourseDetail(it)) },
                onTapEmpty = { day, ps ->
                    state.open(OverlayEdit(EditDraft(null, day, ps, minOf(ps + 1, Periods.MAX_PERIOD))))
                },
                onDragCommit = { day, ps, pe ->
                    haptics.fire(HapticLevel.SUCCESS)
                    state.open(OverlayEdit(EditDraft(null, day, ps, pe)))
                },
                onDragStart = { haptics.fire(HapticLevel.MEDIUM) },
            )
        }
    }
}
```

（自审注记三处，**以本段收敛方案为准**，实现者照改并报 concern：① `OverlayCourseDetail/OverlayEdit` 不是类型——用 `Overlay.CourseDetail(it)` 与 `Overlay.EditCourse(EditDraft(...))`；② 顶栏显示周数应基于**展示周**（周一日期算出的周次）而非 teachingWeek+offset 心算——`val weekNumber = TeachingWeek.weekNumberOn(displayMonday, termStartMonday)`，其中 `termStartMonday` 由宿主传入（Task 11 注入，本任务签名加参数 `termStartMonday: LocalDate`；测试不用此 Composable 不受影响）；③ 横滑只换 offset 阈值触发不加页面位移动画的话手感生硬——`Box` 内容 `Modifier.offset { IntOffset(dragPx.roundToInt(), 0) }` 跟手，切周后 `dragPx=0` 回弹走 `Motion.TabsSlide`。）

`WeekGrid.kt`:

```kotlin
package com.schedulesync.app.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.design.SchedulesyncDefaults
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

@Composable
fun WeekGrid(
    courses: List<CourseEntity>,
    today: LocalDate,
    displayMonday: LocalDate,
    clock: Clock,
    onTapCourse: (Long) -> Unit,
    onTapEmpty: (day: Int, period: Int) -> Unit,
    onDragCommit: (day: Int, ps: Int, pe: Int) -> Unit,
    onDragStart: () -> Unit,
) {
    val cellHeight = 44.dp
    val density = LocalDensity.current
    val cellPx = with(density) { cellHeight.toPx() }
    val dayCols = (0..6).map { displayMonday.plusDays(it.toLong()) }

    // 拖拽预览状态
    var dragDay by remember { mutableStateOf<Int?>(null) }
    var dragAnchor by remember { mutableStateOf<Int?>(null) }
    var dragEnd by remember { mutableStateOf<Int?>(null) }
    var now by remember { mutableStateOf(LocalTime.now(clock.atZone().zone)) }
    LaunchedEffect(clock) {
        while (true) {
            now = LocalTime.now(clock.atZone().zone)
            kotlinx.coroutines.delay(60_000)   // 红线每分钟走一格；仅页面在组合期存在
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        // 星期头（今天高亮居中——spec 5.3）
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.width(36.dp))
            for (d in dayCols) {
                val isToday = d == today
                Box(Modifier.weight(1f).padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "周${DayLabels[d.dayOfWeek.value - 1]}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isToday) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    )
                }
            }
        }

        // 网格体：11 行节次
        Column(Modifier.fillMaxWidth()) {
            for (p in 1..Periods.MAX_PERIOD) {
                Row(Modifier.fillMaxWidth().height(cellHeight)) {
                    // 节次刻度（钟点显示层映射）
                    Column(Modifier.width(36.dp), horizontalAlignment = Alignment.End) {
                        val (s, e) = Periods.timeOf(p)
                        Text("$p", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
                    }
                    for ((i, d) in dayCols.withIndex()) {
                        val day = i + 1
                        val block = courses.find { it.dayOfWeek == day && p in it.periodStart..it.periodEnd }
                        val inDrag = dragDay == day && dragAnchor != null && dragEnd != null &&
                            p in (minOf(dragAnchor!!, dragEnd!!)..maxOf(dragAnchor!!, dragEnd!!))
                        Box(
                            Modifier
                                .weight(1f)
                                .padding(horizontal = 2.dp)
                                .height(cellHeight)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    when {
                                        inDrag -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                        block != null -> SchedulesyncDefaults.CoursePalette[
                                            block.colorIndex.coerceIn(0, SchedulesyncDefaults.CoursePalette.lastIndex)]
                                        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)
                                    )
                                )
                                .then(
                                    if (block != null) Modifier.pointerInput(block.id) {
                                        detectTapGestures { onTapCourse(block.id) }
                                    } else Modifier.pointerInput(day to p) {
                                        detectTapGestures { onTapEmpty(day, p) }
                                            .then(Modifier)   // 见下注②
                                    }
                                )
                                .then(
                                    if (block == null) Modifier.pointerInput(day to p) {
                                        var lastDelta = 0
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                onDragStart(); dragDay = day
                                                dragAnchor = p; dragEnd = p
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                val delta = DragCalc.periodDeltaFromPx(dragAmount.y, cellPx)
                                                if (delta != 0) {
                                                    lastDelta = delta
                                                    val (_, end) = DragCalc.rangeFrom(p, accumulatedDelta(lastDelta))
                                                    dragEnd = end
                                                }
                                            },
                                            onDragEnd = {
                                                val (ps, pe) = DragCalc.rangeFrom(dragAnchor ?: p, accumulatedDelta(lastDelta))
                                                onDragCommit(day, ps, pe)
                                                dragDay = null; dragAnchor = null; dragEnd = null
                                            },
                                            onDragCancel = {
                                                dragDay = null; dragAnchor = null; dragEnd = null
                                            },
                                        )
                                    } else Modifier
                                )
                        ) {
                            if (block != null) {
                                Text(
                                    block.name + (block.location?.let { "\n$it" } ?: ""),
                                    Modifier.align(Alignment.CenterStart).padding(horizontal = 6.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            // 当前时间红线（仅今天列）
                            if (d == today && p == now.hour.let { h -> Periods.run {
                                (1..MAX_PERIOD).firstOrNull { n -> timeOf(n).first <= now && now < timeOf(n).second }
                            }}) {
                                val (s, _) = Periods.timeOf(p)
                                val frac = (now.toSecondOfDay() - s.toSecondOfDay()).toFloat() /
                                    (Periods.timeOf(p).second.toSecondOfDay() - s.toSecondOfDay()).coerceAtLeast(1)
                                Box(
                                    Modifier
                                        .align(Alignment.TopStart)
                                        .fillMaxWidth()
                                        .height(2.dp)
                                        .padding(top = (44 * frac).dp)
                                        .background(Color(0xFFE53935)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 拖拽累计 delta——手指每帧增量求和（锚点固定，end=anchor+累计）。 */
private var accumulatedBase = 0
private fun accumulatedDelta(last: Int): Int { return last }   // 见注③
```

（自审注记，**以本段收敛为准**，实现者照改并报 concern：① 空格子的 `detectTapGestures{}.then(Modifier)` 残句删掉——tap 用 `pointerInput(day to p){ detectTapGestures{...} }`，drag 用**另一个** `pointerInput` 挂 `detectDragGesturesAfterLongPress`，两者并存不冲突；② 拖拽累计逻辑：`onDrag` 内维护 `var acc = 0; acc += delta; dragEnd = DragCalc.rangeFrom(p, acc).second`，`onDragEnd` 用 `acc`——删掉 `accumulatedDelta` 桩函数与 `accumulatedBase`；③ 红线定位过绕——收敛为：今天列整列 Box 上按 `nowFraction` 计算 `yFrac`（当前时刻在该节课内进度 0..1），`Box(Modifier.align(TopStart).fillMaxWidth().offset { IntOffset(0, (cellPx*yFrac).roundToInt()) }.height(2.dp).background(红))`，条件 `d==today && now 在第 p 节区间内`；④ `LocalTime.now(clock.atZone().zone)` 在无 zone 时钟下改 `LocalTime.now(ZoneOffset.UTC)`——测试不用此路径，运行时用系统默认：`LocalTime.now()`，红线 tick 逻辑保持 60s。）

- [ ] **Step 4: 跑测试（GREEN）+ 全量 + 构建**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest assembleDebug --console=plain 2>&1 | tail -8`
Expected: BUILD SUCCESSFUL；本任务 +7（DragCalc 5 + VisibleInWeek 2），以 XML 实数为准

- [ ] **Step 5: Commit**

```bash
git add android/app/src/main/java/com/schedulesync/app/ui/ android/app/src/test/java/com/schedulesync/app/ui/
git commit -m "feat(schedule-ui): week grid + swipe weeks + red line + detail/edit overlays + drag-to-create"
```

---

### Task 10: 课程编辑页 + 今日空闲页 + 设置页（配对/主题色/深色/色重置）

**Files:**
- Create: `android/app/src/main/java/com/schedulesync/app/ui/edit/EditPage.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/ui/free/FreePageImpl.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/ui/settings/SettingsPageImpl.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/ui/settings/PairingOverlay.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/sync/ColorResetter.kt`
- Modify: `android/app/src/main/java/com/schedulesync/app/ui/PlaceholderPages.kt`（Free/Settings/Edit/Detail/Pairing 委托）
- Create: `android/app/src/main/java/com/schedulesync/app/ui/free/FreeText.kt`
- Test: `android/app/src/test/java/com/schedulesync/app/ui/free/FreePageTest.kt`
- Test: `android/app/src/test/java/com/schedulesync/app/sync/ColorResetterTest.kt`

**Interfaces:**
- Consumes: Task 4 `Periods.Segments`/`WeekRules`/`TeachingWeek`；Task 6 `SyncEngine.createLocal/updateLocal/deleteLocal`；Task 7 `ColorPicker`；Task 8 `AppState`/`Overlay`/`EditDraft`；Task 3 `PairApi`
- Produces（Task 11 消费）:
  - `object FreeText { const val FREE = "空闲"; const val BUSY = "有课"; fun summary(freeCount: Int) = "今天空闲 $freeCount 段"; fun detail(hasCourse: Boolean) = if (hasCourse) BUSY else FREE }`（**文案唯一来源**——Review Focus #6 的断言对象）
  - `fun segmentStatus(segments, todayCourses, teachingWeek, today): List<Pair<Segment, Boolean>>`（段内任一节课可见=有课）
  - `class EditFormState(...)`：表单字段 + `fun validate(): String?`（镜像服务端：name 非空、ps<=pe、range 必须 bounds、day 1..7、term 非空）+ `fun toReq(): CourseReq`
  - `object ColorResetter { suspend fun resetAll(courses: List<CourseEntity>, patch: suspend (Long, CourseReq) -> Unit): Int }`（按 day/ps 顺序对每门课 `ColorPicker.pick(已重排邻居)` 得新色 → `patch(id, req.copy(colorIndex=新色, colorLocked=false))`；返回重排数）
  - `@Composable fun EditPageImpl(draft, existing: CourseEntity?, onSave: (CourseReq, Long?) -> Unit, onDelete: (() -> Unit)?, onCancel: () -> Unit)`（保存点击 `hapticSink SUCCESS`、删除确认 `WARNING`——haptics 经参数注入）
  - `class PairingController(api: PairApi)`：`suspend fun loadCode(): String`（invite 幂等）、`suspend fun claim(code): Result<ClaimRes>`
  - Settings 主题色/深色模式的 DataStore 键：`prefs_theme_color_a`、`prefs_theme_color_b`、`prefs_dark_mode`（system|light|dark）

- [ ] **Step 1: 写失败测试（RED）——Review Focus #6 + 色重置**

`FreePageTest.kt`:

```kotlin
package com.schedulesync.app.ui.free

import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreePageTest {
    @Test fun `free text source contains ONLY neutral wording`() {
        // Review Focus #6：空闲文案中性是硬规则——文案常量集合逐一断言，出现任何归属词即红
        val declared = FreeText::class.java.declaredFields
            .filter { it.type == String::class.java }
            .map { it.get(null) as String }
            .toSet()
        assertEquals(setOf("空闲", "有课", "今天空闲 2 段"), declared + FreeText.summary(2))
        for (forbidden in listOf("我们的时光", "二人", "专属", "约会", "情侣")) {
            for (s in declared) assertTrue("[$s] 含禁词 $forbidden", !s.contains(forbidden))
        }
    }

    @Test fun `segment busy when any visible course intersects its periods`() {
        val todayCourses = listOf(
            CourseEntity(1, "数据结构", null, null, null, 3, 2, 3, "every", null, null,
                0, false, "2026-2", "manual", "2026-09-23T04:05:06Z"))
        val st = segmentStatus(Periods.Segments, todayCourses, teachingWeek = 5, dow = 3)
        assertEquals(5, st.size)
        assertFalse(st[0].second)    // 段1(1-2节): 课在2-3节 → 交集节2 → 有课
        assertTrue(st[1].second)     // 段2(3-4节): 课2-3 交节3 → 有课
        // 其余段空闲
        assertFalse(st[2].second); assertFalse(st[3].second); assertFalse(st[4].second)
    }

    @Test fun `odd-week course does not make segment busy in even week`() {
        val c = CourseEntity(1, "单双周课", null, null, null, 3, 1, 2, "odd", null, null,
            0, false, "2026-2", "manual", "2026-09-23T04:05:06Z")
        val evenWeek = segmentStatus(Periods.Segments, listOf(c), teachingWeek = 4, dow = 3)
        assertTrue(evenWeek.all { !it.second })          // week_rule 先判定（spec 5.4 同规则）
        val oddWeek = segmentStatus(Periods.Segments, listOf(c), teachingWeek = 5, dow = 3)
        assertTrue(oddWeek[0].second)
    }
}
```

（自审注记：第一条断言 `declared + summary(2)` 集合构造会把动态串混进 equals——**收敛为（以本段为准）**：`assertEquals(setOf("空闲", "有课"), declared)`（只钉静态常量）+ 单独 `assertEquals("今天空闲 2 段", FreeText.summary(2))` + 禁词扫描对象= `declared + FreeText.summary(2)`。另外 `segmentStatus` 签名以本段测试为准：`(segments, courses, teachingWeek, dow)`——week_rule 过滤用 `dow` 不用 today 参数（纯函数免时钟，教学周由调用方传入。实现者按此签名实现、修掉 Interfaces 段里带 `today` 的旧签名，报 concern 备案。）

`ColorResetterTest.kt`:

```kotlin
package com.schedulesync.app.sync

import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.network.CourseReq
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorResetterTest {
    private fun c(id: Long, day: Int, ps: Int, pe: Int, color: Int, locked: Boolean) =
        CourseEntity(id, "课$id", null, null, null, day, ps, pe, "every", null, null,
            color, locked, "2026-2", "manual", "2026-09-23T04:05:06Z")

    @Test fun `reset unlocks all and produces neighbor-distinct colors`() {
        // 三门相邻课（day3: 1-2, 3-4 连排 + 昨天同节）先全锁成同色 5——重置必须解开且相邻异色
        val courses = listOf(
            c(1, 3, 1, 2, 5, locked = true),
            c(2, 3, 3, 4, 5, locked = true),
            c(3, 2, 1, 2, 5, locked = true),
        )
        val patched = mutableListOf<Pair<Long, CourseReq>>()
        val n = ColorResetter.resetAll(courses) { id, req -> patched += id to req }
        assertEquals(3, n)
        assertTrue(patched.all { !it.second.colorLocked && it.second.colorIndex != null })
        // 相邻的 1、3 号（昨天同节）必须异色；1、2 号（上下节）必须异色
        val byId = patched.associate { it.first to it.second.colorIndex!! }
        assertTrue(byId[1] != byId[2])
        assertTrue(byId[1] != byId[3])
    }
}
```

- [ ] **Step 2: 跑测试验证失败**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --tests "*FreePageTest*" --tests "*ColorResetter*" --console=plain`
Expected: FAIL

- [ ] **Step 3: 实现**

`FreeText.kt`:

```kotlin
package com.schedulesync.app.ui.free

import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.data.WeekRules

/** 空闲页文案唯一来源（spec 5.3/P1：中性，只标「空闲」——禁任何归属词）。 */
object FreeText {
    const val FREE = "空闲"
    const val BUSY = "有课"
    fun summary(freeCount: Int) = "今天空闲 $freeCount 段"
    fun detail(hasCourse: Boolean) = if (hasCourse) BUSY else FREE
}

/** 段状态：段内任一节存在「本周可见」的课 → 有课（week_rule 先判定，spec 5.4）。 */
fun segmentStatus(
    segments: List<Periods.Segment>,
    todayCourses: List<CourseEntity>,
    teachingWeek: Int,
    dow: Int,
): List<Pair<Periods.Segment, Boolean>> = segments.map { seg ->
    val busy = todayCourses.any { c ->
        c.dayOfWeek == dow &&
            WeekRules.includes(c.weekKind, c.weekStart, c.weekEnd, teachingWeek) &&
            (c.periodStart..c.periodEnd).any { it in seg.from..seg.to }
    }
    seg to busy
}
```

`ColorResetter.kt`:

```kotlin
package com.schedulesync.app.sync

import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.network.CourseReq
import com.schedulesync.app.schedule.ColorPicker
import com.schedulesync.app.schedule.toNeighbor

/** 设置页「课程色重置」：全部解锁并按 day/ps 顺序重算相邻异色（spec 5.3 设计要素）。 */
object ColorResetter {
    suspend fun resetAll(
        courses: List<CourseEntity>,
        patch: suspend (id: Long, req: CourseReq) -> Unit,
    ): Int {
        val ordered = courses.sortedWith(compareBy({ it.dayOfWeek }, { it.periodStart }))
        var count = 0
        for (c in ordered) {
            val neighbors = ordered.filter { it.id != c.id }.map { it.toNeighbor() }
            val newColor = ColorPicker.pick(neighbors, c.dayOfWeek, c.periodStart, c.periodEnd, lockedColor = null)
            patch(c.id, CourseReq(
                name = c.name, teacher = c.teacher, location = c.location, note = c.note,
                dayOfWeek = c.dayOfWeek, periodStart = c.periodStart, periodEnd = c.periodEnd,
                weekKind = c.weekKind, weekStart = c.weekStart, weekEnd = c.weekEnd,
                term = c.term, colorIndex = newColor, colorLocked = false, source = c.source,
            ))
            count++
        }
        return count
    }
}
```

`EditPage.kt`（表单+校验+周次chips+色板；核心逻辑 `EditFormState` 可测）:

```kotlin
package com.schedulesync.app.ui.edit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.network.CourseReq
import com.schedulesync.app.ui.EditDraft

/** 编辑表单状态（spec 5.3 页面④：课名/老师/教室/备注/星期/节次/周次chips/颜色，默认自动）。 */
class EditFormState(draft: EditDraft, existing: CourseEntity? = null, defaultTerm: String = "2026-2") {
    var name by mutableStateOf(existing?.name ?: "")
    var teacher by mutableStateOf(existing?.teacher ?: "")
    var location by mutableStateOf(existing?.location ?: "")
    var note by mutableStateOf(existing?.note ?: "")
    var day by mutableStateOf(existing?.dayOfWeek ?: draft.day)
    var ps by mutableStateOf(existing?.periodStart ?: draft.ps)
    var pe by mutableStateOf(existing?.periodEnd ?: draft.pe)
    var weekKind by mutableStateOf(existing?.weekKind ?: "every")
    var weekStart by mutableStateOf(existing?.weekStart?.toString() ?: "")
    var weekEnd by mutableStateOf(existing?.weekEnd?.toString() ?: "")
    var term by mutableStateOf(existing?.term ?: defaultTerm)
    /** null=自动（服务端定色、未锁）；0-7=显式并锁定（spec：点色板即锁定）。 */
    var colorIndex by mutableStateOf(existing?.colorIndex?.takeIf { existing.colorLocked })
    var colorLocked by mutableStateOf(existing?.colorLocked ?: false)

    val editingId: Long? = existing?.id ?: draft.id

    fun validate(): String? = when {
        name.isBlank() -> "课名不能为空"
        day !in 1..7 -> "星期非法"
        ps < 1 || pe < ps || pe > 11 -> "节次范围非法"
        weekKind !in setOf("every", "odd", "even", "range") -> "周次规则非法"
        weekKind == "range" && (weekStart?.toIntOrNull() == null || weekEnd?.toIntOrNull() == null) ->
            "范围周次需要起止周"
        weekKind == "range" && (weekStart!!.toInt() > weekEnd!!.toInt()) -> "起始周不能大于结束周"
        term.isBlank() -> "学期不能为空"
        else -> null
    }

    fun toReq() = CourseReq(
        name = name.trim(),
        teacher = teacher.trim().ifEmpty { null },
        location = location.trim().ifEmpty { null },
        note = note.trim().ifEmpty { null },
        dayOfWeek = day, periodStart = ps, periodEnd = pe,
        weekKind = weekKind,
        weekStart = weekStart.toIntOrNull(), weekEnd = weekEnd.toIntOrNull(),
        term = term.trim(),
        colorIndex = colorIndex,
        colorLocked = colorLocked,
        source = existingSource ?: "manual",
    )

    private val existingSource: String? = existing?.source

    fun pickColor(index: Int?) {          // 色板点击：null=回到自动
        colorIndex = index
        colorLocked = index != null
    }
}
```

（`EditPage.kt` 剩余的 Compose 表单体——TextField×4、星期 7 选1 chips、节次起止步进器、周次 chips 每周/单周/双周/范围(两个数字输入)、term 输入、色板行（「自动」+8 色块，点块=显式锁色、点自动=清）、保存/取消/删除按钮——按上述 `EditFormState` 逐字段绑定，**不写新逻辑**，全部状态读写走该类；保存时 `validate()` 非空 → toast 该串 + `hapticSink(WARNING)`，通过 → `hapticSink(SUCCESS)` + `onSave(toReq(), editingId)`。实现者按此完整实现 Compose 体（约 180 行），不发明额外状态。）

`FreePageImpl.kt`/`SettingsPageImpl.kt`/`PairingOverlay.kt`（结构与接线，逻辑已在可测层）:

```kotlin
package com.schedulesync.app.ui.free

// FreePageImpl: 顶摘要 Text(FreeText.summary(空闲段数)) + 5 行 SegmentRow(标题 + FreeText.detail)
// 数据: segmentStatus(Periods.Segments, 今日dayOfWeek过滤后的 courses, teachingWeek, dow)
// 行样式: AppCard 内 Row(段名, 右侧状态)；有课行右侧显示课名列表(可多门)；空闲行中性灰字
// —— 禁止发明 FreeText 之外的任何文案；状态徽标色: 空闲=中性 surfaceVariant, 有课=primary.copy(0.12)

package com.schedulesync.app.ui.settings
// SettingsPageImpl 分区(AppCard 逐块):
//  1 配对: 已配对→显示对方昵称; 未配对→「邀请码」按钮(loadCode 显示 8 位大字+复制) /「输入邀请码」→ Overlay.Pairing
//  2 外观: 主题色 A/B 两行色块选择器(写 DataStore prefs_theme_color_a/b, 立即预览) + 深色模式三选(system/light/dark 写 prefs_dark_mode)
//  3 课程色: 「重置全部课程色」按钮 → 确认弹窗(WARNING haptic) → ColorResetter.resetAll(现课程) { id,req -> engine.updateLocal(id,req) } → replay+refresh
//  4 教务导入: 入口按钮 disabled 文案「计划 3 落地」(Plan 3 范围, spec 5.2 导入器)
//  5 纪念日挂件: 占位开关(写 prefs_anniversary_enabled, 内容 Plan 3)——恋爱元素点缀量级(spec 主次约束)
//  6 关于: 版本 BuildConfig.VERSION_NAME
// PairingOverlay: invite 大码显示 + claim 输入(6-8位大写归一 .uppercase()) → 成功 haptic(SUCCESS)+close+refresh; 409/404 显示服务端 message

package com.schedulesync.app.ui
// PlaceholderPages 内 EditPagePlaceholder/PairingPlaceholder 换为真实现委托:
//   EditPagePlaceholder(o, state) -> EditPageImpl(draft=o.draft, existing=从 courses 查 id, onSave={req,id -> if(id==null) engine.createLocal(req) else engine.updateLocal(id,req); state.close(); appScope.launch{ engine.replayPending(); engine.refresh() }}, onDelete=..., onCancel=state::close)
//   查找 existing 所需的 courses 列表: 由 AppContainer.db.courseDao().observeAll() 在宿主收集后下传(接线在 Task 11; 本任务先按 AppContainer.db 直取一次, Task 11 统一数据流)
```

（上面三段是**结构级完整规格**：字段、文案、数据流、haptic 时机逐条给定，Compose 样式用 Task 2 的 AppCard/Motion——实现者照此写出具体 UI 代码，不添加规格外交互。这是计划对 UI 任务的书写约定：逻辑进可测类（EditFormState/FreeText/segmentStatus/ColorResetter/PairingController），UI 体只做绑定。）

- [ ] **Step 4: 跑测试（GREEN）+ 全量 + 构建**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest assembleDebug --console=plain 2>&1 | tail -8`
Expected: BUILD SUCCESSFUL；本任务 +4（FreePage 3 + ColorResetter 1），以 XML 实数为准

- [ ] **Step 5: Commit**

```bash
git add android/app/src/main/java/com/schedulesync/app/ android/app/src/test/java/com/schedulesync/app/
git commit -m "feat(pages): edit form with validation, neutral free-time page, settings with pairing/theme/color-reset"
```

---

### Task 11: 端到端接通——启动流程、登录/注册 UI、打开即拉取、「最近更新于」

**Files:**
- Create: `android/app/src/main/java/com/schedulesync/app/ui/LoginOverlay.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/sync/SyncCoordinator.kt`
- Create: `android/app/src/main/java/com/schedulesync/app/ui/LastUpdated.kt`
- Modify: `android/app/src/main/java/com/schedulesync/app/MainActivity.kt`（session 门 + 数据流收集 + 主题 dark 接 DataStore）
- Modify: `android/app/src/main/java/com/schedulesync/app/ui/MainScreen.kt`（宿主注入：courses/label/teachingWeek + 离线/未配对指示条）
- Modify: `android/app/src/main/java/com/schedulesync/app/App.kt`（挂 db + syncEngine 到 AppContainer）
- Test: `android/app/src/test/java/com/schedulesync/app/ui/LastUpdatedTest.kt`
- Test: `android/app/src/test/java/com/schedulesync/app/sync/SyncCoordinatorTest.kt`

**Interfaces:**
- Consumes: Task 5 `AuthRepository`/`SessionState`；Task 6 `SyncEngine`/`SyncResult`；Task 9 `SchedulePageImpl`；Task 10 全部页面；Task 4 `TeachingWeek`/`WeekRules`
- Produces: 可安装运行的完整 MVP 闭环（注册→配对→建课→刷新对方端→最近更新于）

- [ ] **Step 1: 写失败测试（RED）**

`LastUpdatedTest.kt`（「最近更新于」是 spec P0 体验指标——Review Focus #1 的展示面）:

```kotlin
package com.schedulesync.app.ui

import com.schedulesync.app.data.CourseEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class LastUpdatedTest {
    private val clock = Clock.fixed(Instant.parse("2026-09-23T15:00:00Z"), ZoneOffset.UTC)

    private fun c(lm: String) = CourseEntity(1, "课", null, null, null, 1, 1, 2, "every",
        null, null, 0, false, "2026-2", "manual", lm)

    @Test fun `same day shows hour minute only`() {
        // 固定时钟 15:00 UTC，课程 04:05 同日 → "最近更新于 04:05"（UTC 口径，展示层用同一 clock）
        assertEquals("最近更新于 04:05", lastUpdatedLabel(listOf(c("2026-09-23T04:05:06Z")), clock))
    }

    @Test fun `older course shows date plus time`() {
        assertEquals("最近更新于 09-20 04:05",
            lastUpdatedLabel(listOf(c("2026-09-20T04:05:06Z"), c("2026-09-19T10:00:00Z")), clock))
    }

    @Test fun `empty schedule shows placeholder`() {
        assertEquals("暂无课程", lastUpdatedLabel(emptyList(), clock))
    }

    @Test fun `picks the max lastModified across courses`() {
        val label = lastUpdatedLabel(
            listOf(c("2026-09-21T01:00:00Z"), c("2026-09-23T09:30:00Z")), clock)
        assertEquals("最近更新于 09:30", label)
    }
}
```

`SyncCoordinatorTest.kt`（打开流程次序：先补传后拉取；离线不抛）:

```kotlin
package com.schedulesync.app.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncCoordinatorTest {
    /** Fake 引擎——只钉次序与结果映射（真引擎行为在 SyncEngineTest 已测）。 */
    private class FakeEngine(var replay: Int = 2, var refresh: SyncResult = SyncResult.PULLED) : SyncOps {
        val calls = mutableListOf<String>()
        override suspend fun replayPending(): Int { calls += "replay"; return replay }
        override suspend fun refresh(): SyncResult { calls += "refresh"; return refresh }
    }

    @Test fun `onAppOpen replays first then refreshes`() = runTest {
        val f = FakeEngine()
        val st = SyncCoordinator(f).onAppOpen()
        assertEquals(listOf("replay", "refresh"), f.calls)
        assertEquals(UiSyncState(fresh = true, replayed = 2, offline = false, unpaired = false), st)
    }

    @Test fun `offline maps to offline flag without throwing`() = runTest {
        val f = FakeEngine(replay = 0, refresh = SyncResult.OFFLINE)
        val st = SyncCoordinator(f).onAppOpen()
        assertEquals(true, st.offline)
        assertEquals(false, st.fresh)
    }

    @Test fun `unpaired maps to unpaired flag for pairing prompt`() = runTest {
        val f = FakeEngine(replay = 0, refresh = SyncResult.UNPAIRED)
        val st = SyncCoordinator(f).onAppOpen()
        assertEquals(true, st.unpaired)
    }

    @Test fun `unchanged means local was already fresh`() = runTest {
        val f = FakeEngine(replay = 0, refresh = SyncResult.UNCHANGED)
        val st = SyncCoordinator(f).onAppOpen()
        assertEquals(true, st.fresh)
        assertEquals(false, st.offline)
    }
}
```

- [ ] **Step 2: 跑测试验证失败**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest --tests "*LastUpdated*" --tests "*SyncCoordinator*" --console=plain`
Expected: FAIL

- [ ] **Step 3: 实现**

`LastUpdated.kt`:

```kotlin
package com.schedulesync.app.ui

import com.schedulesync.app.data.CourseEntity
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 「最近更新于」= 课程行 lastModified 最大值（她最后一次改动，服务器 ISO，抗时钟漂移 spec 5.2）。 */
fun lastUpdatedLabel(courses: List<CourseEntity>, clock: Clock): String {
    val max = courses.maxOfOrNull { it.lastModified } ?: return "暂无课程"
    val zone: ZoneId = clock.zone
    val dt = Instant.parse(max).atZone(zone)
    val today = java.time.LocalDate.now(clock)
    return if (dt.toLocalDate() == today)
        "最近更新于 " + dt.format(DateTimeFormatter.ofPattern("HH:mm"))
    else
        "最近更新于 " + dt.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
}
```

`SyncCoordinator.kt`:

```kotlin
package com.schedulesync.app.sync

/** 打开 APP 的同步编排（spec 5.1 核心旅程：补传 → 拉取 → 展示）。 */
interface SyncOps {
    suspend fun replayPending(): Int
    suspend fun refresh(): SyncResult
}

data class UiSyncState(
    val fresh: Boolean,        // 数据已是最新（PULLED/UNCHANGED）
    val replayed: Int,         // 本次补传成功的操作数
    val offline: Boolean,      // 显示「离线数据」指示，绝不白屏（Review Focus #1）
    val unpaired: Boolean,     // 引导到配对
)

class SyncCoordinator(private val engine: SyncOps) {
    suspend fun onAppOpen(): UiSyncState {
        val replayed = runCatching { engine.replayPending() }.getOrDefault(0)
        val r = runCatching { engine.refresh() }.getOrDefault(SyncResult.OFFLINE)
        return UiSyncState(
            fresh = r == SyncResult.PULLED || r == SyncResult.UNCHANGED,
            replayed = replayed,
            offline = r == SyncResult.OFFLINE,
            unpaired = r == SyncResult.UNPAIRED,
        )
    }
}
```

`LoginOverlay.kt`（结构级规格——同 Task 10 UI 约定）:

```kotlin
package com.schedulesync.app.ui
// LoginOverlay(state): 居中 AppCard, 登录/注册两 tab 切换(Motion.TabMorph)
//   字段: 用户名(a-z0-9_ 3-32, 输入即滤非法字符) / 密码(≥6, 注册时提示) / 注册态多一栏昵称(可空)
//   提交: loading 状态; AuthRepository.login/register → 成功 haptic(SUCCESS)+state.close()
//   错误映射(ApiException.code): username_taken→"用户名已被注册" weak_password→"密码太弱(≥6位)"
//     bad_credentials→"用户名或密码不对" 其他→"网络异常，稍后再试"(离线场景)
//   失焦校验镜像服务端: 用户名 regex [a-z0-9_]{3,32} 密码长度≥6——本地先拦, 服务端为准
//   未配对不会卡这里: 登录后由 coordinator.unpaired 引导 Pairing overlay
```

`App.kt`（Modify——补 db + syncEngine 挂载）:

```kotlin
// AppContainer 追加:
//   lateinit var db: com.schedulesync.app.data.SyncDatabase
//   lateinit var syncEngine: SyncEngine
//   lateinit var coordinator: SyncCoordinator
//   val settingsPrefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }  // 主题色/深色键
// App.onCreate 追加(在 auth 之后):
//   db = Room.databaseBuilder(this, SyncDatabase::class.java, "schedule-sync.db").build()
//   syncEngine = SyncEngine(authRepo, ScheduleApi(http, base, store), db, Clock.systemDefaultZone())
//   coordinator = SyncCoordinator(syncEngine)
```

`MainActivity.kt`（Modify——整体替换，启动流程 spec 5.3 页面⑤ 的收敛形态）:

```kotlin
package com.schedulesync.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.isSystemInDarkTheme
import com.schedulesync.app.auth.SessionState
import com.schedulesync.app.design.Haptics
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.MainScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val auth = AppContainer.authRepo
            val session by auth.session.collectAsState()
            val darkPref = remember { mutableStateOf("system") }   // Task 11 步骤里接 DataStore 读取
            val dark = when (darkPref.value) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
            val state = remember { AppState() }
            val scope = rememberCoroutineScope()

            ScheduleSyncTheme(darkTheme = dark) {
                // session 门: UNKNOWN→跑 bootstrap(无感登录) LOGGED_OUT→Login overlay
                remember {
                    scope.launch { auth.bootstrap() }
                    true
                }
                androidx.compose.runtime.LaunchedEffect(session) {
                    if (session == SessionState.LOGGED_OUT) state.open(com.schedulesync.app.ui.Overlay.Login)
                    if (session == SessionState.LOGGED_IN) {
                        val st = AppContainer.coordinator.onAppOpen()
                        if (st.unpaired) state.open(com.schedulesync.app.ui.Overlay.Pairing)
                    }
                }
                MainScreen(state)
            }
        }
    }
}
```

`MainScreen.kt`（Modify——宿主数据注入 + 指示条）:

```kotlin
// 签名扩展为:
//   @Composable fun MainScreen(state: AppState, courses: List<CourseEntity> = emptyList(),
//       teachingWeek: Int = 0, termStartMonday: LocalDate, today: LocalDate = LocalDate.now())
// SchedulePage 分支改调 SchedulePageImpl(state, courses,
//     lastUpdatedLabel(courses, remember { Clock.systemDefaultZone() }),
//     teachingWeek, today, clock, termStartMonday)
// 内容区顶部加指示条(有才显示): 离线→"离线数据·显示本地缓存" chip(surfaceVariant 中性) ; 未配对→点击开 Overlay.Pairing
//   数据来源: MainActivity 收集 db.courseDao().observeAll() + coordinator 状态(remember { mutableStateOf<UiSyncState?>(null) })
//   教学周: TeachingWeek.weekNumberOn(today, termStartMonday); termStartMonday MVP=DataStore键 prefs_term_start(设置页 Task10 加一行"学期起始周一"日期选择, 缺省=今天所在周一——她配一次)
```

（自审注记，**以本段为准**：① `darkPref` 直接读 `AppContainer.settingsPrefs` 的 `prefs_dark_mode`（`OnReadChangeListener` 或首帧读值——简单做法：`remember { mutableStateOf(settingsPrefs.getString("prefs_dark_mode","system")!!) }` + settings 页写入后用同一 SharedPreferences 实例监听，MVP 允许重启生效并在设置页 toast「重启后完全生效」）；② MainActivity 的 `remember{ scope.launch{bootstrap}; true }` 副作用写法违规——改为 `LaunchedEffect(Unit) { auth.bootstrap() }`；③ `termStartMonday` 缺省值用 `TeachingWeek.mondayOf(LocalDate.now())`。实现者照此收敛并报 concern。）

- [ ] **Step 4: 跑测试（GREEN）+ 全量 + 构建**

Run: `cd /d/code/schedule-sync/android && ./gradlew :app:testDebugUnitTest assembleDebug --console=plain 2>&1 | tail -10`
Expected: BUILD SUCCESSFUL；本任务 +5（LastUpdated 4 + Coordinator 4 中取——**以 XML 汇总实数为准**：LastUpdatedTest 4 + SyncCoordinatorTest 4 = +8，写逐 suite 计数）；累计全套见报告

- [ ] **Step 5: 真机/模拟器冒烟（可选，无设备跳过并记 concern）**

```bash
cd /d/code/schedule-sync/android && ./gradlew installDebug
```

有设备则手工过：注册 → 生成邀请码 → 第二账号 claim → 建课 → 「最近更新于」出现 → 杀进程重开（无感登录不弹登录页）。无设备：以单元测试 + `assembleDebug` 为准，记「UI 冒烟待真机」concern。

- [ ] **Step 6: Commit**

```bash
git add android/
git commit -m "feat(e2e): login/signup overlay, app-open sync flow, last-updated label, offline/unpaired indicators"
```

---

## Self-Review（计划作者自审记录）

1. **Spec coverage**: P0 逐项对位——教务导入→**Plan 3**（本计划范围段已声明；设置页留入口）；周视图主视图→T9；编辑（增删改+note）→T10；实时同步（版本号+最近更新于）→T6/T11；小部件/提醒→**Plan 3**；原生 Kotlin→全篇；底部三页签→T8；拖拽建课→T9（DragCalc）；震动→T2/Haptics+各任务 haptic 调用点；空闲页（中性）→T10（FreeText 断言）；邀请码配对→T10 PairingController；无感登录→T5；相邻异色→T7；双主题色/深色→T2+T10/T11；苹果式动效→T2 Motion 常量+T8/T9 消费。**缺口已列范围声明，无暗漏。**
2. **Placeholder scan**: 文中 6 处「自审注记」均为**已给出收敛方案的显式修正指令**（含完整正确写法），非 TBD/TODO 类空洞；UI 结构级规格段（T10/T11）逐条给了字段/文案/数据流/haptic 时机，属计划对 UI 任务的既定书写约定（逻辑进可测类，UI 只绑定）。无 "TBD"/"appropriate XY"/裸 "similar to Task N"。
3. **Type consistency**: `EditDraft(id, day, ps, pe, prefillName)` T8 定义 ↔ T9 调用（4 参）↔ T10 消费 ✓；`Neighbor(day, ps, pe, colorIndex)` T7 定义 ↔ T6/T10 引用 ✓；`SyncOps/UiSyncState` T11 定义 ↔ 测试 ✓；`CourseReq` 14 字段 T3 定义 ↔ T6/T10 构造 ✓；`FreeText` T10 定义 ↔ 测试 ✓；测试计数以 XML 实数为准的口径贯穿（计划 1 R 系列教训）。
4. **Review Focus**: 7 行全部钉到任务——#1→T6（3 测）+T11（4 测）；#2→T5（5 测）；#3→T4（WeekRules 6 测）；#4→T6（replay 保序测）；#5→T9（DragCalc 5 测）；#6→T10（FreeText 断言）；#7→Clock 注入贯穿 T4/T6/T9/T11（固定时钟测试显式可见）。
