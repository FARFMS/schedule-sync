package com.schedulesync.app.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.schedulesync.app.network.TokenPair
import com.schedulesync.app.network.TokenProvider

/**
 * spec 5.2：长效 token 存本机加密区（Keystore/EncryptedSharedPreferences）。
 * P3 收敛：接口补 currentRefresh()；并继承 TokenProvider（current() = currentAccess()），
 * 使 AuthApi / createHttpClient 的 tokens 参数可直接挂 store（P19 显式传 base+tokens）。
 */
interface TokenStore : TokenProvider {
    fun currentAccess(): String?
    fun currentRefresh(): String?
    suspend fun save(tokens: TokenPair)
    suspend fun clear()
    override fun current(): String? = currentAccess()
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

    override fun currentRefresh(): String? = prefs.getString(KEY_REFRESH, null)

    override suspend fun save(tokens: TokenPair) {
        prefs.edit().putString(KEY_ACCESS, tokens.access).putString(KEY_REFRESH, tokens.refresh).apply()
        cachedAccess = tokens.access
    }

    override suspend fun clear() {
        prefs.edit().remove(KEY_ACCESS).remove(KEY_REFRESH).apply()
        cachedAccess = null
    }

    private companion object {
        const val KEY_ACCESS = "access"
        const val KEY_REFRESH = "refresh"
    }
}
