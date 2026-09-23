package com.schedulesync.server.config

data class AppConfig(
    val jdbcUrl: String,
    val jwtSecret: String,
    val accessTtlDays: Long = 7,
    val refreshTtlDays: Long = 30,
) {
    companion object {
        // env 缺省走 H2 + 开发密钥；生产必须经环境变量注入（见 .env.example）
        fun from(env: Map<String, String?>) = AppConfig(
            jdbcUrl = env["JDBC_URL"] ?: "jdbc:h2:mem:syncdev;DB_CLOSE_DELAY=-1",
            jwtSecret = env["JWT_SECRET"] ?: "dev-secret-do-not-use-in-prod",
            accessTtlDays = env["ACCESS_TTL_DAYS"]?.toLongOrNull() ?: 7,
            refreshTtlDays = env["REFRESH_TTL_DAYS"]?.toLongOrNull() ?: 30,
        )
    }
}
