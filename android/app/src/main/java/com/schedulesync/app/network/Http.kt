package com.schedulesync.app.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

interface TokenProvider { fun current(): String? }

/** createHttpClient/Api 类 tokens 参数的默认值：无 token 源。 */
object EmptyToken : TokenProvider { override fun current(): String? = null }

class ApiException(val status: Int, val code: String, override val message: String) : Exception(message)

val AppJson = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

/**
 * P1 收敛：只组装插件（ContentNegotiation / expectSuccess=false）——
 * URL 拼接与 Bearer 头全权由 [apiCall] 负责（brief Step 3 自审注记）。
 * baseUrl/tokenProvider 保留在签名里（brief Produces 契约），归一与挂载在 Api 类/apiCall 完成。
 */
fun createHttpClient(
    baseUrl: String,
    tokenProvider: TokenProvider,
    engine: HttpClientEngine? = null,
): HttpClient = (engine?.let { HttpClient(it) } ?: HttpClient(CIO)).config {
    install(ContentNegotiation) { json(AppJson) }
    install(HttpTimeout) {
        requestTimeoutMillis = 15_000
        connectTimeoutMillis = 5_000
    }
    expectSuccess = false
}

/** 统一出口：2xx 解析 body；非 2xx 解析错误信封 → ApiException（信封缺失时 code=状态码字符串）。 */
suspend inline fun <reified T> HttpClient.apiCall(
    baseUrl: String,
    path: String,
    tokenProvider: TokenProvider,
    method: io.ktor.http.HttpMethod = io.ktor.http.HttpMethod.Get,
    body: Any? = null,
    noinline onUrl: (HttpRequestBuilder.() -> Unit)? = null,
): T {
    val resp = request(baseUrl.trimEnd('/') + "/api/" + path) {
        this.method = method
        tokenProvider.current()?.let { header(HttpHeaders.Authorization, "Bearer $it") }
        if (body != null) {
            contentType(io.ktor.http.ContentType.Application.Json)
            setBody(body)
        }
        onUrl?.invoke(this)
    }
    val text = resp.bodyAsText()
    if (resp.status.isSuccess()) {
        if (text.isBlank()) @Suppress("UNCHECKED_CAST") return Unit as T
        return AppJson.decodeFromString(text)
    }
    val env = runCatching { AppJson.decodeFromString<Envelope>(text) }.getOrNull()
    throw ApiException(resp.status.value, env?.error?.code ?: resp.status.value.toString(),
        env?.error?.message ?: text.take(200))
}
