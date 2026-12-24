package com.example.xproto

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class AuthTokenResult(
    val jwt: String,
    val httpCode: Int,
    val requestBodySize: Int,
    val responseSize: Int,
)

class TodusAuthClient {
    private val octetStream = "application/octet-stream".toMediaType()

    /**
     * Exact Kotlin port of `auth_token(phone, secret)` from xproto.py.
     */
    suspend fun fetchAuthToken(
        phone: String,
        secret: String,
        authUrl: String = XProtoDefaults.AUTH_URL,
        userAgent: String = XProtoDefaults.USER_AGENT,
        timeoutSec: Long = XProtoDefaults.AUTH_TIMEOUT_SEC.toLong(),
    ): AuthTokenResult = withContext(Dispatchers.IO) {
        val cleanPhone = phone.trim()
        require(cleanPhone.isNotEmpty()) { "Ingresa un número de teléfono." }
        require(secret.isNotEmpty()) { "Ingresa el secreto de autenticación." }

        val client = OkHttpClient.Builder()
            .connectTimeout(timeoutSec, TimeUnit.SECONDS)
            .readTimeout(timeoutSec, TimeUnit.SECONDS)
            .writeTimeout(timeoutSec, TimeUnit.SECONDS)
            .build()

        val bodyBytes = XProtoCodec.buildAuthBody(cleanPhone, secret)
        val request = Request.Builder()
            .url(authUrl.trim())
            .post(bodyBytes.toRequestBody(octetStream))
            .header("content-type", "application/octet-stream")
            .header("user-agent", userAgent.ifBlank { XProtoDefaults.USER_AGENT })
            .build()

        client.newCall(request).execute().use { response ->
            val rawBytes = response.body?.bytes() ?: ByteArray(0)
            if (!response.isSuccessful) {
                val snippet = rawBytes.toString(Charsets.UTF_8).take(200)
                throw IllegalStateException("auth ${response.code}: $snippet")
            }
            val jwt = XProtoCodec.extractJwt(rawBytes)
                ?: throw IllegalStateException("no jwt in auth response (${rawBytes.size} bytes)")
            AuthTokenResult(
                jwt = jwt,
                httpCode = response.code,
                requestBodySize = bodyBytes.size,
                responseSize = rawBytes.size,
            )
        }
    }
}
