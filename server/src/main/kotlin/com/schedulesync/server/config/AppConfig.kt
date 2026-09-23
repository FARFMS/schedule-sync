package com.schedulesync.server.config

data class AppConfig(
    val jdbcUrl: String,
    val jwtSecret: String,
    val accessTtlDays: Long = 7,
    val refreshTtlDays: Long = 30,
) {
    companion object {
        // env 缺省走内存 H2 + 开发密钥（测试/本地开发）；仅 h2:mem: 豁免——file/tcp/PG 缺 JWT_SECRET 即拒启
        // （终审②：旧写 `!startsWith("jdbc:h2")` 把 jdbc:h2:file:/tcp: 也豁免，生产用 file H2 会带 dev 密钥启动）
        fun from(env: Map<String, String?>): AppConfig {
            val jdbcUrl = env["JDBC_URL"] ?: "jdbc:h2:mem:syncdev;DB_CLOSE_DELAY=-1"
            if (!jdbcUrl.startsWith("jdbc:h2:mem:") && env["JWT_SECRET"].isNullOrBlank())
                error("JWT_SECRET 未注入：非内存 H2 配置必须显式提供，拒绝以默认密钥启动")
            return AppConfig(
                jdbcUrl = jdbcUrl,
                // takeIf：JWT_SECRET="" 空串不走 ?: 兜底分支，需显式过滤（终审②空串穿透）
                jwtSecret = env["JWT_SECRET"]?.takeIf { it.isNotBlank() } ?: "dev-secret-do-not-use-in-prod",
                accessTtlDays = env["ACCESS_TTL_DAYS"]?.toLongOrNull() ?: 7,
                refreshTtlDays = env["REFRESH_TTL_DAYS"]?.toLongOrNull() ?: 30,
            )
        }
    }
}
