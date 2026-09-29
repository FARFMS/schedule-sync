package com.schedulesync.app.auth

import com.schedulesync.app.network.ApiException
import com.schedulesync.app.network.AuthApi
import com.schedulesync.app.network.LoginReq
import com.schedulesync.app.network.RegisterReq
import com.schedulesync.app.network.TokenPair
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class AuthRepository(
    private val api: AuthApi,
    private val store: TokenStore,
    scope: CoroutineScope,
) {
    private val _session = MutableStateFlow(SessionState.UNKNOWN)
    val session: StateFlow<SessionState> = _session.asStateFlow()

    private val refreshMutex = Mutex()

    suspend fun register(username: String, password: String, nickname: String? = null) {
        // D2（客户端侧兜底）：服务端 nickname 必填（契约可选化随下轮部署）——昵称空/空白一律
        // 兜底为用户名，保证字段在场且非空；否则 explicitNulls=false 下 null 整个字段被省略 → 400。
        val effectiveNickname = nickname?.trim()?.takeIf { it.isNotEmpty() } ?: username
        val res = api.register(RegisterReq(username, password, effectiveNickname))
        store.save(TokenPair(res.access, res.refresh))
        _session.value = SessionState.LOGGED_IN
    }

    suspend fun login(username: String, password: String) {
        val res = api.login(LoginReq(username, password))
        store.save(TokenPair(res.access, res.refresh))
        _session.value = SessionState.LOGGED_IN
    }

    /**
     * 条 4（退出登录 / 切换账号）：本地清退 = 清 token + session → [SessionState.LOGGED_OUT]。
     *
     * **门五语义零动**：本方法只改存储与 session 状态，回登录门由 MainActivity 既有的
     * `LaunchedEffect(session)`（LOGGED_OUT → `state.open(Overlay.Login)`）与首帧
     * `initialOverlayFor(session)` 完成——不新造绕行，`dismissGate`/`loginGateShowing`/
     * 门守卫一字未动。纯本地、不发网络请求；切换账号 = 退出后重新注册/登录
     * （§10.2：无多账号切换器）。
     */
    suspend fun logout() = expireSession()

    /**
     * 启动静默续期（spec 5.2 无感登录）。
     * P22 定型 catch（先鉴权类、再兜底类，CancellationException 直接透传）：
     * 传输层异常（CIO 离线 IOException 等）→ 保底 LOGGED_IN + 保留 token，不崩、不清。
     */
    suspend fun bootstrap() {
        // D4（冷启动 b 项优化）：安全存储首触（EncryptedSharedPreferences 文件读 + Keystore 密钥）
        // 挪到 IO 线程——原先在 LaunchedEffect(Main) 上同步读盘，恰落在首帧后的卡顿窗口；
        // 网络（api.me/refresh）与 Room 均为挂起或后台执行，本就不阻塞首帧。
        val hasAccess = withContext(Dispatchers.IO) { store.currentAccess() }
        if (hasAccess == null) {
            _session.value = SessionState.LOGGED_OUT
            return
        }
        try {
            api.me()
            _session.value = SessionState.LOGGED_IN
        } catch (_: AuthExpiredException) {
            expireSession()
        } catch (e: ApiException) {
            if (e.status != 401) {
                // 网络/5xx/400：保底按已登录处理（离线可看，spec 5.1）
                _session.value = SessionState.LOGGED_IN
                return
            }
            bootstrapRefresh()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // P22-1：me() 传输层异常（非鉴权链）→ 保底 LOGGED_IN + 保留 token
            _session.value = SessionState.LOGGED_IN
        }
    }

    /**
     * bootstrap 的 401 续期链（P22-2）：
     * 仅鉴权确认失败（doRefresh 抛 AuthExpiredException，其内部已按码清退）→ clear + LOGGED_OUT；
     * 其余一切异常（IOException/IO/其他）→ 保留 token + 保底 LOGGED_IN，不 clear。
     */
    private suspend fun bootstrapRefresh() {
        try {
            doRefresh()
        } catch (_: AuthExpiredException) {
            expireSession()
            return
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // refresh 传输/其他异常 → 保留 token + 保底 LOGGED_IN
            _session.value = SessionState.LOGGED_IN
            return
        }
        try {
            api.me()
            _session.value = SessionState.LOGGED_IN
        } catch (_: AuthExpiredException) {
            expireSession()
        } catch (e: ApiException) {
            if (e.status == 401) expireSession()          // 续期后 /me 仍 401：鉴权链确认失败
            else _session.value = SessionState.LOGGED_IN
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _session.value = SessionState.LOGGED_IN        // 重试传输失败：保留 token 保底
        }
    }

    /**
     * 401 单飞续期 + 重放（Review Focus #2）：
     * - 进锁后先比对 token——若已被并发请求换新，直接用新 token 重放，不再 refresh
     * - refresh 自身鉴权确认失败 → clear + LOGGED_OUT + AuthExpiredException，绝不循环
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
    // P22-2：仅鉴权确认失败（AuthExpired / code ∈ {bad_refresh, unauthorized}）才 clear；
    //        其余异常保留 token + 保底 LOGGED_IN。定型 catch，CancellationException 透传。
    private suspend fun doRefresh() {
        val rt = store.currentRefresh() ?: throw AuthExpiredException("no refresh token")
        try {
            val pair = api.refresh(rt)
            store.save(pair)
        } catch (e: AuthExpiredException) {
            expireSession()
            throw e
        } catch (e: ApiException) {
            if (e.code in AUTH_REJECT_CODES) {            // 鉴权确认失败
                expireSession()
                throw AuthExpiredException("refresh rejected: ${e.code}")
            }
            _session.value = SessionState.LOGGED_IN        // 非鉴权类失败：保 token 保底
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 传输层异常（离线 IOException 等）：不 clear，保 token + 保底 LOGGED_IN
            _session.value = SessionState.LOGGED_IN
            throw e
        }
    }

    /**
     * 本地清退唯一路径（P22 鉴权确认失败 + 条 4 主动退出共用）：清 token + LOGGED_OUT。
     * 门的开合始终由 MainActivity 的 session 观察者完成，本方法不碰门五语义的任何一环。
     */
    private suspend fun expireSession() {
        store.clear()
        _session.value = SessionState.LOGGED_OUT
    }

    private companion object {
        /** 鉴权确认失败的 refresh 错误码（P22 逐字）。 */
        val AUTH_REJECT_CODES = setOf("bad_refresh", "unauthorized")
    }
}
