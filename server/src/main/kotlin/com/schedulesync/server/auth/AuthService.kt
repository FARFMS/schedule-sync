package com.schedulesync.server.auth

import at.favre.lib.crypto.bcrypt.BCrypt
import com.schedulesync.server.config.AppConfig
import com.schedulesync.server.common.ApiError
import com.schedulesync.server.common.BadRequest
import com.schedulesync.server.db.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.transactions.transaction

@Serializable data class UserDto(val id: Long, val username: String, val nickname: String,
    val themeColor: String? = null, val anniversaryDate: String? = null, val anniversaryLabel: String? = null)
@Serializable data class RegisterReq(val username: String, val password: String, val nickname: String)
@Serializable data class LoginReq(val username: String, val password: String)
@Serializable data class AuthRes(val access: String, val refresh: String, val user: UserDto)

private val USERNAME_OK = Regex("^[a-z0-9_]{3,32}$")
private fun ResultRow.toUserDto() = UserDto(
    id = this[Users.id].value, username = this[Users.username], nickname = this[Users.nickname],
    themeColor = this[Users.themeColor], anniversaryDate = this[Users.anniversaryDate],
    anniversaryLabel = this[Users.anniversaryLabel])

object AuthService {
    fun register(cfg: AppConfig, req: RegisterReq): AuthRes {
        if (!USERNAME_OK.matches(req.username)) throw BadRequest("用户名须为 3-32 位小写字母/数字/下划线")
        if (req.password.length < 6) throw ApiError("weak_password", "密码至少 6 位")
        // 终审③：BCrypt 明文上界 72 字节，超限行为依库版本而异（有的截断、有的抛）——先在应用层挡下
        if (req.password.toByteArray(Charsets.UTF_8).size > 72)
            throw ApiError("weak_password", "密码不超过 72 字节")
        if (transaction { Users.selectAll().where { Users.username eq req.username }.singleOrNull() } != null)
            throw ApiError("username_taken", "用户名已被占用")
        val hash = BCrypt.withDefaults().hashToString(12, req.password.toCharArray())
        val id = transaction {
            Users.insertAndGetId {
                it[username] = req.username; it[passwordHash] = hash; it[nickname] = req.nickname.take(64)
            }.value
        }
        return tokensFor(cfg, id)
    }
    fun login(cfg: AppConfig, req: LoginReq): AuthRes {
        val row = transaction { Users.selectAll().where { Users.username eq req.username }.singleOrNull() }
            ?: throw ApiError("bad_credentials", "用户名或密码错误", io.ktor.http.HttpStatusCode.Unauthorized)
        if (!BCrypt.verifyer().verify(req.password.toCharArray(), row[Users.passwordHash]).verified)
            throw ApiError("bad_credentials", "用户名或密码错误", io.ktor.http.HttpStatusCode.Unauthorized)
        return tokensFor(cfg, row[Users.id].value)
    }
    fun userRow(id: Long): ResultRow? = transaction { Users.selectAll().where { Users.id eq id }.singleOrNull() }
    private fun tokensFor(cfg: AppConfig, uid: Long): AuthRes {
        val ts = TokenService(cfg)
        return AuthRes(ts.access(uid), ts.refresh(uid), userRow(uid)!!.toUserDto())
    }
}

internal fun ResultRow.toUserDtoPublic(): UserDto = toUserDto()
