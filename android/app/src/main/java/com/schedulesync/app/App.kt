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
        // P19：生产构造必须显式传 base + tokens（单参默认 base="" 仅限 MockEngine 测试）
        AppContainer.authRepo = AuthRepository(
            AuthApi(http, BuildConfig.DEFAULT_BASE_URL.trimEnd('/'), store),
            store,
            AppContainer.appScope,
        )
    }
}
