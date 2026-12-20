package org.cinemaplayer.remote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

class PairingStore(context: Context) {
    private val prefs = context.getSharedPreferences("remote_pairing", Context.MODE_PRIVATE)
    private val alias = "cinema_remote_pairing"
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(value: String) = Base64.decode(value, Base64.NO_WRAP)
    private var last: Pairing? = null
    fun save(pairing: Pairing) {
        if (last == pairing) return
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val plain = JSONObject().put("origin", pairing.origin).put("token", pairing.token).toString()
        prefs.edit().putString("iv", encode(cipher.iv))
            .putString("data", encode(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))).apply()
        last = pairing
    }
    fun load(): Pairing? = try {
        val iv = prefs.getString("iv", null)
        val data = prefs.getString("data", null)
        if (iv == null || data == null) null else {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, decode(iv)))
            val json = JSONObject(String(cipher.doFinal(decode(data)), Charsets.UTF_8))
            Pairing(json.getString("origin"), json.getString("token")).also { last = it }
        }
    } catch (_: Exception) { null }
}
