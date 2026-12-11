package com.tvplayer.poc

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small secrets (the Cineo account token). Private app storage that no other app can read (MODE_PRIVATE; the manifest
 * has allowBackup="false", so it is not in Android backups either), with the value additionally encrypted by an AES-GCM
 * key that lives in the Android Keystore (the key never leaves it). Some TV boxes have a broken Keystore: then the
 * value falls back to the private storage without encryption (still app-private) rather than losing the login.
 * Values are never logged.
 */
object SecretStore : SecretVault {
    private const val ALIAS = "cineo_account_v1"
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) prefs = context.getSharedPreferences("cineo_account", Context.MODE_PRIVATE)
    }

    override fun get(name: String): String? {
        val raw = prefs?.getString(name, null) ?: return null
        return when {
            raw.startsWith("k1:") -> runCatching { decrypt(raw.removePrefix("k1:")) }.getOrNull()
            raw.startsWith("p1:") -> raw.removePrefix("p1:")
            else -> null
        }
    }

    override fun put(name: String, value: String) {
        val stored = runCatching { "k1:" + encrypt(value) }.getOrElse {
            Log.w(PythonBridge.TAG, "SecretStore: Keystore unavailable, storing app-private without encryption")
            "p1:$value"
        }
        prefs?.edit()?.putString(name, stored)?.apply()
    }

    override fun putStrict(name: String, value: String): Boolean {
        val p = prefs ?: return false
        val enc = runCatching { "k1:" + encrypt(value) }.getOrNull() ?: return false
        return p.edit().putString(name, enc).commit() && get(name) == value
    }

    override fun remove(name: String) { prefs?.edit()?.remove(name)?.apply() }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(value: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val all = Base64.decode(value, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all.copyOfRange(0, 12))) }
        return String(c.doFinal(all, 12, all.size - 12), Charsets.UTF_8)
    }
}
