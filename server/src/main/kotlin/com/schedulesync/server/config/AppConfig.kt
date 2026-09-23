package com.schedulesync.server.config

data class AppConfig(
    val jdbcUrl: String,
    val jwtSecret: String,
    val accessTtlDays: Long = 7,
    val refreshTtlDays: Long = 30,
) {
    companion object {
        // env 缺省走 H2 + 开发密钥（测试/本地开发）；非 H2 缺 JWT_SECRET 拒绝启动（R15 fail-fast，禁默认密钥上线）
        fun from(env: Map<String, String?>): AppConfig {
            val jdbcUrl = env["JDBC_URL"] ?: "jdbc:h2:mem:syncdev;DB_CLOSE_DELAY=-1"
            if (!jdbcUrl.startsWith("jdbc:h2") && env["JWT_SECRET"].isNullOrBlank())
                error("JWT_SECRET 未注入：非 H2 配置必须显式提供，拒绝以默认密钥启动")
            return AppConfig(
                jdbcUrl = jdbcUrl,
                jwtSecret = env["JWT_SECRET"] ?: "dev-secret-do-not-use-in-prod",
                accessTtlDays = env["ACCESS_TTL_DAYS"]?.toLongOrNull() ?: 7,
                refreshTtlDays = env["REFRESH_TTL_DAYS"]?.toLongOrNull() ?: 30,
            )
        }
    }
}
