package com.ecosuma.app.mobile.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.system.Os
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.io.encoding.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal class MobileInstallation(val id: String, val credential: String, val binding: MobileStoredBinding? = null) {
    fun withBinding(value: MobileStoredBinding?) = MobileInstallation(id, credential, value)

    fun request(token: String, transfer: Boolean): MobileInstallationRequest {
        val expected = binding?.takeIf { transfer }
        return MobileInstallationRequest(id, credential, token, expected?.id, expected?.version, transfer)
    }
}

@Serializable
internal class MobileStoredBinding(val owner: Long, val id: Long, val version: Long, val token: String)

internal class MobileInstallationStore(
    private val file: File,
    private val key: () -> SecretKey,
    private val replaceFile: (File, File) -> Unit
) {
    @Synchronized
    fun load(): MobileInstallation {
        if (!file.exists()) {
            val bytes = ByteArray(32).also(SecureRandom()::nextBytes)
            return try {
                MobileInstallation(UUID.randomUUID().toString(), encoding.encode(bytes)).also(::save)
            } finally { bytes.fill(0) }
        }
        val stored = file.readBytes()
        check(stored.size > 13 && stored[0] == 1.toByte())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, stored, 1, 12))
        cipher.updateAAD(aad)
        val plain = cipher.doFinal(stored, 13, stored.size - 13)
        return try { Json.decodeFromString<MobileInstallation>(plain.decodeToString()) }
        finally { plain.fill(0) }
    }

    @Synchronized
    fun save(installation: MobileInstallation) {
        val plain = Json.encodeToString(installation).encodeToByteArray()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val stored = try {
            cipher.init(Cipher.ENCRYPT_MODE, key())
            check(cipher.iv.size == 12)
            cipher.updateAAD(aad)
            byteArrayOf(1) + cipher.iv + cipher.doFinal(plain)
        } finally { plain.fill(0) }
        val temporary = File.createTempFile("installation-", ".tmp", file.parentFile)
        try {
            FileOutputStream(temporary).use { output ->
                output.write(stored)
                output.fd.sync()
            }
            replaceFile(temporary, file)
        } finally { temporary.delete() }
    }

    companion object {
        private val encoding = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
        private val aad = "EcoSuma:installation:1".encodeToByteArray()
        private const val ALIAS = "ecosuma_installation_v1"
        private var instance: MobileInstallationStore? = null

        @Synchronized
        fun forApp(context: Context): MobileInstallationStore =
            instance ?: MobileInstallationStore(
                File(context.noBackupFilesDir, "ecosuma_installation"), ::keystoreKey
            ) { temporary, destination -> Os.rename(temporary.path, destination.path) }
                .also { instance = it }

        @Synchronized
        private fun keystoreKey(): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            return store.getKey(ALIAS, null) as? SecretKey ?: KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
            ).apply {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build())
            }.generateKey()
        }
    }
}
