package com.schedulesync.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.schedulesync.app.auth.SessionState
import com.schedulesync.app.data.TeachingWeek
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.sync.UiSyncState
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.MainScreen
import com.schedulesync.app.ui.Overlay
import com.schedulesync.app.ui.initialOverlayFor
import com.schedulesync.app.ui.settings.PairingController
import com.schedulesync.app.ui.settings.SettingsKeys
import com.schedulesync.app.ui.settings.colorHex
import com.schedulesync.app.ui.splash.StartupPrep
import com.schedulesync.app.ui.splash.StartupSplash
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // D4 打点基准：onCreate 起点（与 logcat `StartupTrace` 各段对齐）
        val startedAt = SystemClock.elapsedRealtime()
        // T-02 §3.3/§4.2：edge-to-edge 通铺（targetSdk 35 起 Android 15+ 强制，T3 根因即它）。
        // 只通铺背景，不沉浸式钻底——内容由 MainScreen 根容器 statusBarsPadding 整体下移让位（O 推荐方案）。
        enableEdgeToEdge()
        setContent {
            val auth = AppContainer.authRepo
            val session by auth.session.collectAsState()
            val prefs = AppContainer.settingsPrefs
            // 自审注记①收敛：首帧读值 + 同一 SharedPreferences 实例监听（设置页写入 → 根主题立即预览）
            val darkPref = remember {
                mutableStateOf(prefs.getString(SettingsKeys.DARK_MODE, "system")!!)
            }
            val colorAPref = remember {
                mutableStateOf(
                    prefs.getString(SettingsKeys.THEME_COLOR_A, null)
                        ?: colorHex(SchedulesyncDefaults.PairColorA)
                )
            }
            val colorBPref = remember {
                mutableStateOf(
                    prefs.getString(SettingsKeys.THEME_COLOR_B, null)
                        ?: colorHex(SchedulesyncDefaults.PairColorB)
                )
            }
            val anniPref = remember {
                mutableStateOf(prefs.getString(SettingsKeys.ANNIVERSARY_ENABLED, "false")!!.toBoolean())
            }
            // 终审 Important#1：学期起始周一进监听链（写入口=SettingsPage，写后立即重读生效）
            val termStartPref = remember {
                mutableStateOf(prefs.getString(SettingsKeys.TERM_START, null))
            }
            // listener 由 remember 持强引用（SharedPreferences 只持弱引用，否则会被 GC）
            val prefsListener = remember(prefs) {
                SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    when (key) {
                        SettingsKeys.DARK_MODE ->
                            darkPref.value = prefs.getString(key, "system")!!
                        SettingsKeys.THEME_COLOR_A ->
                            prefs.getString(key, null)?.let { colorAPref.value = it }
                        SettingsKeys.THEME_COLOR_B ->
                            prefs.getString(key, null)?.let { colorBPref.value = it }
                        SettingsKeys.ANNIVERSARY_ENABLED ->
                            anniPref.value = prefs.getString(key, "false")!!.toBoolean()
                        SettingsKeys.TERM_START ->
                            termStartPref.value = prefs.getString(key, null)
                    }
                }
            }
            DisposableEffect(prefs, prefsListener) {
                prefs.registerOnSharedPreferenceChangeListener(prefsListener)
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(prefsListener) }
            }
            val dark = when (darkPref.value) {
                "light" -> false
                "dark" -> true
                else -> isSystemInDarkTheme()
            }
            // Task 10 注入清单：根主题消费主题色 A（8 位 ARGB hex，C10① 格式）
            val pairColor = remember(colorAPref.value) {
                runCatching { Color(android.graphics.Color.parseColor("#" + colorAPref.value)) }
                    .getOrDefault(SchedulesyncDefaults.PairColorA)
            }
            // 终审 Important#3/P44：主题色 B 同链消费（secondary 此前硬编码默认 B）
            val pairColorBValue = remember(colorBPref.value) {
                runCatching { Color(android.graphics.Color.parseColor("#" + colorBPref.value)) }
                    .getOrDefault(SchedulesyncDefaults.PairColorB)
            }
            // S-01（T1 现象 B）：门先于内容就绪——session 未决窗口（UNKNOWN，bootstrap 未落定）
            // 首帧即组合 Login 门，主界面不可能可交互；
            // 修复轮 R1（评审 Important#1）：已 LOGGED_IN（含 Activity 重建：旋转/字号/系统深色）
            // 首帧免门——否则已登录用户见门闪现并播放退场滑动（观感等同被登出）。
            val state = remember { AppState(initialOverlay = initialOverlayFor(auth.session.value)) }
            val courses by AppContainer.db.courseDao().observeAll()
                .collectAsState(initial = emptyList())
            val syncState = remember { mutableStateOf<UiSyncState?>(null) }
            var partnerNickname by remember { mutableStateOf<String?>(null) }
            // 终审 Important#2：配对判定字段=pairId（partnerNickname 可空，不能作判定）
            var pairId by remember { mutableStateOf<Long?>(null) }
            // /me 重取（session 登录后 + claim 成功后的 onRefresh 都会再跑）
            val reloadMe: suspend () -> Unit = {
                val me = try {
                    AppContainer.authApi.me()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null   // 离线/失败：保持现值不崩
                }
                if (me != null) {
                    pairId = me.pairId
                    partnerNickname = me.partnerNickname
                }
            }
            // 终审 Important#4/RF#7：today 进 60s tick——跨零点不错日（与红线同节律）
            var today by remember { mutableStateOf(LocalDate.now()) }
            LaunchedEffect(Unit) {
                while (true) {
                    today = LocalDate.now()
                    delay(60_000)
                }
            }
            // 简报：termStartMonday 键 prefs_term_start，缺省=今天所在周一（自审注记③）
            val termStartMonday = remember(today, termStartPref.value) {
                termStartPref.value
                    ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    ?: TeachingWeek.mondayOf(today)
            }
            val teachingWeek = remember(today, termStartMonday) {
                TeachingWeek.weekNumberOn(today, termStartMonday)
            }
            val pairing = remember { PairingController(AppContainer.pairApi) }

            // T-02 §3.3 图标反色行：状态栏后方由根层全屏背景铺满（修复环 R1 Important#1）→
            // 图标色必须跟本 app 主题（enableEdgeToEdge 的 auto 探测跟系统深色，
            // 「系统暗·应用亮」时白底浅图标不可读）。只改图标明暗，不做沉浸式排版（§4.2 O 推荐：下移让位）。
            // 抽成文件级组合函数仅为可在 Robolectric 下断言该映射（WindowInsetsTest 补的 Minor#2）。
            StatusBarIconTint(dark = dark)

            ScheduleSyncTheme(darkTheme = dark, pairColor = pairColor, pairColorB = pairColorBValue) {
                // 修复环 R1（评审 Important#1）：根层全屏背景随应用主题通铺——状态栏带后方露出的是
                // 恒白 windowBackground（themes.xml 无 values-night 变体、主源码无人绘制全屏背景），
                // 暗色主题下 !dark=false → 白图标压白底不可读；补此背景后 §3.3 的「=!dark」映射才成立，
                // 并兑现 §4.2「enableEdgeToEdge 让背景通铺」原意。只加背景，不进任何 pointerInput 链。
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    // session 门：首帧即闭门（S-01）→ bootstrap（无感登录）；LOGGED_IN→解门；LOGGED_OUT→重申开门
                    // 自审注记②收敛：remember{side-effect} 违规写法 → LaunchedEffect(Unit)
                    // D4 打点②：首帧组合完成时刻 + 系统 TTFD 标记（`adb shell am start -W` 可读）
                    LaunchedEffect(Unit) {
                        Log.d("StartupTrace", "first composition +${SystemClock.elapsedRealtime() - startedAt}ms")
                        reportFullyDrawn()
                    }
                    // D4 打点③：bootstrap 段（含安全存储首触与静默续期）耗时
                    LaunchedEffect(Unit) {
                        val bootstrapAt = SystemClock.elapsedRealtime()
                        auth.bootstrap()
                        Log.d("StartupTrace", "bootstrap ${SystemClock.elapsedRealtime() - bootstrapAt}ms")
                    }
                    LaunchedEffect(session) {
                        if (session == SessionState.LOGGED_OUT) state.open(Overlay.Login)
                        if (session == SessionState.LOGGED_IN) {
                            state.dismissGate()   // S-01：门由 session 权威解除（登录成功/静默登录双路兜底）
                            syncState.value = AppContainer.coordinator.onAppOpen()
                            if (syncState.value?.unpaired == true) state.open(Overlay.Pairing)
                            reloadMe()
                        }
                    }
                    // 条 11 预处理：开场遮罩 + 预组装协调状态（独立于登录门的最外层；
                    // 门五语义零动——上方 AppState 构造与 session 门接线逐字保持）。
                    // 评审 I-2：仅**首次进入**显示遮罩——Activity 重建（旋转/字号/系统深色）
                    // 时 savedInstanceState 非 null → freshStart=false → prep 不放行遮罩，
                    // 重组照常（预组装逐帧推进）但开场不重播（1-2s 遮罩只属刚进入 APP 的时点）。
                    val freshStart = savedInstanceState == null
                    val prep = remember { StartupPrep(termStartMonday, maskEnabled = freshStart) }
                    // session 定案（null = bootstrap 未决）：未登录 → 跳过预组装（快速进登录门）
                    LaunchedEffect(session) {
                        prep.onSession(
                            when (session) {
                                SessionState.LOGGED_IN -> true
                                SessionState.LOGGED_OUT -> false
                                SessionState.UNKNOWN -> null
                            },
                        )
                    }
                    // 本地课表首值：复用既有 observeAll 通路取首帧真值（区分 collectAsState 的占位 initial）；
                    // 无本地课表数据 → 跳过预组装（组装空表无意义）
                    LaunchedEffect(Unit) {
                        prep.onLocalCourses(
                            AppContainer.db.courseDao().observeAll().first().isNotEmpty(),
                        )
                    }
                    MainScreen(
                        state = state,
                        preassemble = prep,
                        courses = courses,
                        teachingWeek = teachingWeek,
                        termStartMonday = termStartMonday,
                        today = today,
                        sync = syncState.value,
                        partnerNickname = partnerNickname,
                        paired = pairId != null,            // 终审 Important#2：判定改 pairId
                        pairing = pairing,
                        darkMode = darkPref.value,
                        themeColorA = colorAPref.value,
                        themeColorB = colorBPref.value,
                        anniversaryEnabled = anniPref.value,
                        onPrefChange = { k, v -> prefs.edit().putString(k, v).apply() },
                        // Task 10 C6 接线核对单：本地写 + 补传拉取（coordinator 恰一次编排）
                        onSaveCourse = { req, id ->
                            val engine = AppContainer.syncEngine
                            if (id == null) engine.createLocal(req) else engine.updateLocal(id, req)
                            syncState.value = AppContainer.coordinator.onAppOpen()
                        },
                        onDeleteCourse = { id ->
                            AppContainer.syncEngine.deleteLocal(id)
                            syncState.value = AppContainer.coordinator.onAppOpen()
                        },
                        onUpdateCourse = { id, req -> AppContainer.syncEngine.updateLocal(id, req) },
                        onAfterReset = { syncState.value = AppContainer.coordinator.onAppOpen() },
                        // 条 4 退出登录：本地清 token/session → 既有 session 门见 LOGGED_OUT 开登录门
                        onLogout = { AppContainer.authRepo.logout() },
                        // claim 成功后 PairingOverlay 走这条既有缝：sync 重编排 + /me 重取（配对态刷新）
                        onRefresh = {
                            syncState.value = AppContainer.coordinator.onAppOpen()
                            reloadMe()
                        },
                    )
                    // 条 11：开场遮罩——根 Box 最后组合（同 Box 后组合 = 后绘制在上），
                    // 盖住登录门与课表；仅消费指针事件，不写任何门状态
                    StartupSplash(prep = prep)
                }
            }
        }
    }
}

/**
 * T-02 §3.3 图标反色：状态栏后方由根层全屏背景随应用主题铺满（修复环 R1 Important#1 的前提），
 * 故图标明暗取「与 app 主题相反」——亮主题 = 深色图标（true），暗主题 = 浅色图标（false）。
 * 抽成文件级组合函数：该映射可在 Robolectric 下由 `WindowInsetsTest` 直接断言（Minor#2 补覆盖）。
 */
@Composable
internal fun StatusBarIconTint(dark: Boolean) {
    val view = LocalView.current
    val window = LocalContext.current.findActivity()?.window ?: return
    SideEffect {
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !dark
    }
}

/** 从组合上下文逐层解开包装拿宿主 Activity（生产与测试同一取法）。 */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
