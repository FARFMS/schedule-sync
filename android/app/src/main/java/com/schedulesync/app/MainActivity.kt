package com.schedulesync.app

import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.schedulesync.app.auth.SessionState
import com.schedulesync.app.data.TeachingWeek
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.sync.UiSyncState
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.MainScreen
import com.schedulesync.app.ui.Overlay
import com.schedulesync.app.ui.settings.PairingController
import com.schedulesync.app.ui.settings.SettingsKeys
import com.schedulesync.app.ui.settings.colorHex
import kotlinx.coroutines.CancellationException
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            val state = remember { AppState() }
            val courses by AppContainer.db.courseDao().observeAll()
                .collectAsState(initial = emptyList())
            val syncState = remember { mutableStateOf<UiSyncState?>(null) }
            var partnerNickname by remember { mutableStateOf<String?>(null) }
            val today = remember { LocalDate.now() }
            // 简报：termStartMonday 键 prefs_term_start，缺省=今天所在周一（自审注记③）
            val termStartMonday = remember(today) {
                prefs.getString("prefs_term_start", null)
                    ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    ?: TeachingWeek.mondayOf(today)
            }
            val teachingWeek = remember(today, termStartMonday) {
                TeachingWeek.weekNumberOn(today, termStartMonday)
            }
            val pairing = remember { PairingController(AppContainer.pairApi) }

            ScheduleSyncTheme(darkTheme = dark, pairColor = pairColor) {
                // session 门：UNKNOWN→bootstrap（无感登录）LOGGED_OUT→Login overlay
                // 自审注记②收敛：remember{side-effect} 违规写法 → LaunchedEffect(Unit)
                LaunchedEffect(Unit) { auth.bootstrap() }
                LaunchedEffect(session) {
                    if (session == SessionState.LOGGED_OUT) state.open(Overlay.Login)
                    if (session == SessionState.LOGGED_IN) {
                        syncState.value = AppContainer.coordinator.onAppOpen()
                        if (syncState.value?.unpaired == true) state.open(Overlay.Pairing)
                        partnerNickname = try {
                            AppContainer.authApi.me().partnerNickname
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null   // 离线/失败：设置页按未配对占位，不崩
                        }
                    }
                }
                MainScreen(
                    state = state,
                    courses = courses,
                    teachingWeek = teachingWeek,
                    termStartMonday = termStartMonday,
                    today = today,
                    sync = syncState.value,
                    partnerNickname = partnerNickname,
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
                    onRefresh = { syncState.value = AppContainer.coordinator.onAppOpen() },
                )
            }
        }
    }
}
