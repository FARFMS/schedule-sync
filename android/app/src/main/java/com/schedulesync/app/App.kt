package com.schedulesync.app

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import androidx.room.Room
import com.schedulesync.app.auth.EncryptedTokenStore
import com.schedulesync.app.auth.AuthRepository
import com.schedulesync.app.data.SyncDatabase
import com.schedulesync.app.network.AuthApi
import com.schedulesync.app.network.PairApi
import com.schedulesync.app.network.ScheduleApi
import com.schedulesync.app.network.createHttpClient
import com.schedulesync.app.sync.SyncCoordinator
import com.schedulesync.app.sync.SyncEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.time.Clock

/** D4 冷启动打点：阶段耗时统一 tag（真机 `adb logcat -s StartupTrace` 直读）。 */
private const val StartupTraceTag = "StartupTrace"

object AppContainer {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var tokenStore: EncryptedTokenStore
    lateinit var authRepo: AuthRepository
    // Task 11 追加（简报 AppContainer fence）: db / syncEngine / coordinator / settingsPrefs
    lateinit var context: Context                    // settingsPrefs lazy 的 Context 源（onCreate 首行注入）
    lateinit var db: SyncDatabase
    lateinit var syncEngine: SyncEngine
    lateinit var coordinator: SyncCoordinator
    lateinit var authApi: AuthApi                    // 配对状态（/me partnerNickname）取用
    lateinit var pairApi: PairApi                    // PairingController 注入源（P19 显式 base+tokens）
    val settingsPrefs: SharedPreferences by lazy {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)   // 主题色/深色键
    }
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val containerStartedAt = SystemClock.elapsedRealtime()
        AppContainer.context = this
        val base = BuildConfig.DEFAULT_BASE_URL.trimEnd('/')
        val store = EncryptedTokenStore(this)
        val http = createHttpClient(base, store)
        AppContainer.tokenStore = store
        // P19：生产构造必须显式传 base + tokens（单参默认 base="" 仅限 MockEngine 测试）
        val authApi = AuthApi(http, base, store)
        AppContainer.authApi = authApi
        AppContainer.authRepo = AuthRepository(authApi, store, AppContainer.appScope)
        // Task 11（简报：在 auth 之后挂 db + syncEngine + coordinator）
        AppContainer.db = Room.databaseBuilder(this, SyncDatabase::class.java, "schedule-sync.db").build()
        AppContainer.syncEngine = SyncEngine(
            AppContainer.authRepo,
            ScheduleApi(http, base, store),
            AppContainer.db,
            Clock.systemDefaultZone(),
        )
        AppContainer.coordinator = SyncCoordinator(AppContainer.syncEngine)
        AppContainer.pairApi = PairApi(http, base, store)
        // D4 打点①：容器构造（同步、跑在主线程）耗时——定位 a/b/c 的第一段
        Log.d(StartupTraceTag, "AppContainer init ${SystemClock.elapsedRealtime() - containerStartedAt}ms")
    }
}
