package com.schedulesync.server.pair

import com.schedulesync.server.common.*
import com.schedulesync.server.db.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.transactions.transaction
import java.time.Instant
import kotlin.random.Random

@Serializable data class InviteRes(val code: String, val paired: Boolean)
@Serializable data class ClaimReq(val code: String)
@Serializable data class ClaimRes(val pairId: Long, val partnerNickname: String)

private val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789" // 去易混淆字符
private fun newCode(): String = (1..8).joinToString("") { ALPHABET[Random.nextInt(ALPHABET.length)].toString() }

class NotFoundException(msg: String) : Exception(msg)
class ConflictException(msg: String) : Exception(msg)

object PairService {
    /** 成员推导：pairs 里 user_a/user_b 命中即为该 pair */
    fun pairOf(uid: Long): Long? = transaction {
        Pairs.selectAll().where { (Pairs.userA eq uid) or (Pairs.userB eq uid) }
            .singleOrNull()?.let { it[Pairs.id].value }
    }
    fun isJoined(uid: Long): Boolean = transaction {
        Pairs.selectAll().where { ((Pairs.userA eq uid) or (Pairs.userB eq uid)) and (Pairs.status eq "joined") }
            .singleOrNull() != null
    }
    fun requirePair(uid: Long): Long = if (isJoined(uid)) pairOf(uid)!! else throw NotPaired()

    fun invite(uid: Long): InviteRes = transaction {
        val existing = Pairs.selectAll().where { (Pairs.userA eq uid) or (Pairs.userB eq uid) }.singleOrNull()
        when {
            existing == null -> {
                val code = newCode()
                Pairs.insert {
                    it[inviteCode] = code; it[status] = "open"; it[userA] = uid
                    it[createdAt] = Instant.now().toString()
                }
                InviteRes(code, paired = false)
            }
            existing[Pairs.status] == "joined" -> InviteRes(existing[Pairs.inviteCode], paired = true)
            else -> InviteRes(existing[Pairs.inviteCode], paired = false) // 幂等复用 open 码
        }
    }

    fun claim(uid: Long, code: String): ClaimRes = transaction {
        val pair = Pairs.selectAll().where { Pairs.inviteCode eq code }.singleOrNull()
            ?: throw NotFoundException("邀请码不存在")
        if (pair[Pairs.userA].value == uid) throw ConflictException("cannot_claim_own: 不能配对自己")
        if (pair[Pairs.status] == "joined") throw ConflictException("code_used: 邀请码已被使用")
        // 认领者自己已在别的 pair？→ 也拒绝（防脚踏两条船）
        if (pairOf(uid) != null) throw ConflictException("already_paired: 你已处于配对中")
        val updated = Pairs.update({ (Pairs.id eq pair[Pairs.id]) and (Pairs.status eq "open") }) {
            it[status] = "joined"; it[userB] = uid
        }
        if (updated == 0) throw ConflictException("code_used: 邀请码已被使用（并发认领守卫 R27）")
        SyncMeta.insert { it[pairId] = pair[Pairs.id]; it[version] = 1L }
        val partner = Users.selectAll().where { Users.id eq pair[Pairs.userA] }.single()[Users.nickname]
        ClaimRes(pair[Pairs.id].value, partner)
    }

    fun partnerNickname(uid: Long): String? = transaction {
        val p = Pairs.selectAll().where { (Pairs.userA eq uid) or (Pairs.userB eq uid) }.singleOrNull() ?: return@transaction null
        val other: Long? = if (p[Pairs.userA].value == uid) p[Pairs.userB]?.value else p[Pairs.userA].value
        if (other == null) return@transaction null
        Users.selectAll().where { Users.id eq other }.single()[Users.nickname]
    }
}
