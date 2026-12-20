package org.cinemaplayer.remote

import android.net.Uri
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
            val uri = Uri.parse(raw.trim())
            require(uri.scheme == "http" || uri.scheme == "https")
            require(!uri.host.isNullOrBlank() && uri.userInfo == null)
            val token = uri.getQueryParameter("token").orEmpty()
            // The existing server also supports QR URLs without a token.
            return Pairing("${uri.scheme}://${uri.encodedAuthority}", token)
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
            val request = Request.Builder().url(pairing.origin + path)
                .header("X-Cinema-Token", pairing.token).method(method, body).build()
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
