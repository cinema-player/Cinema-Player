package org.cinemaplayer.remote

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Pairing(val origin: String, val token: String) {
    companion object {
        fun parse(raw: String): Pairing {
            val url = raw.trim().toHttpUrlOrNull()
                ?: throw IllegalArgumentException("Ungültige HTTP-Adresse")
            require(url.username.isEmpty() && url.password.isEmpty())
            val token = url.queryParameter("token").orEmpty()
            val origin = url.newBuilder().encodedPath("/").query(null).fragment(null).build()
                .toString().removeSuffix("/")
            return Pairing(origin, token)
        }
    }
}

class RemoteApi(private val pairing: Pairing) {
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(5, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS).build()

    suspend fun request(path: String = "/api/status", method: String = "GET", data: JSONObject? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val body = if (method == "GET") null else (data?.toString() ?: "{}")
                .toRequestBody("application/json".toMediaType())
            val url = (pairing.origin + path).toHttpUrlOrNull()
                ?: throw IllegalArgumentException("API-Adresse ungültig")
            val builder = Request.Builder().url(url)
            if (pairing.token.isNotEmpty()) {
                try {
                    builder.header("X-Cinema-Token", pairing.token)
                } catch (_: IllegalArgumentException) {
                    builder.header("X-Cinema-Token-Base64", android.util.Base64.encodeToString(pairing.token.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP))
                }
            }
            val request = try {
                builder.method(method, body).build()
            } catch (_: IllegalArgumentException) {
                throw IllegalArgumentException("HTTP-Anfrage konnte nicht erstellt werden")
            }
            client.newCall(request).execute().use { response ->
                if (response.code == 401) throw SecurityException("Koppelung ungültig")
                val result = JSONObject(response.body?.string() ?: "{}")
                check(response.isSuccessful && result.optBoolean("ok", true)) {
                    result.optString("error", "HTTP ${response.code}")
                }
                result
            }
        }
}
