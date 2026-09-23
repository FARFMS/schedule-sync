package com.schedulesync.app.auth

import com.schedulesync.app.network.ApiException
import com.schedulesync.app.network.AuthApi
import com.schedulesync.app.network.LoginReq
import com.schedulesync.app.network.RegisterReq
import com.schedulesync.app.network.TokenPair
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
        store.save(TokenPair(res.access, res.refresh))
        _session.value = SessionState.LOGGED_IN
    }

    suspend fun login(username: String, password: String) {
        val res = api.login(LoginReq(username, password))
        store.save(TokenPair(res.access, res.refresh))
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

    // P3 收敛：refresh token 直取 store.currentRefresh()（接口补齐），废弃简报三段式恒 null 支路
    private suspend fun doRefresh() {
        val rt = store.currentRefresh() ?: throw AuthExpiredException("no refresh token")
        try {
            val pair = api.refresh(rt)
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
