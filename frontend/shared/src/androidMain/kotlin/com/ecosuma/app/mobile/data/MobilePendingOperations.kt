package com.ecosuma.app.mobile.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.json.Json

/** Pending mutations are written to disk before the first HTTP request. */
internal class MobilePendingOperations(
    private val directory: File,
    private val encryptionKey: () -> SecretKey,
    private val nextKey: () -> UUID = UUID::randomUUID
) {
    @Synchronized
    fun redemption(account: Long, benefit: Long): String? {
        val file = redemptionFile(account, benefit)
        return if (file.exists()) file.readText().also { check(isUuid(it)) } else null
    }

    @Synchronized
    fun redemptions(account: Long): Set<Long> {
        if (!directory.exists()) return emptySet()
        val prefix = "redemption_${account}_"
        val names = directory.list() ?: throw IOException("Almacenamiento local no disponible")
        return names.mapNotNull { file ->
            file.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)?.toLongOrNull()
        }.toSet()
    }

    @Synchronized
    fun prepareRedemption(account: Long, benefit: Long): String =
        redemption(account, benefit) ?: nextKey().toString().also {
            write(redemptionFile(account, benefit), it.encodeToByteArray())
        }

    @Synchronized
    fun finishRedemption(account: Long, benefit: Long, key: String) {
        if (redemption(account, benefit) == key) delete(redemptionFile(account, benefit))
    }

    @Synchronized
    fun donation(account: Long): MobileCreateDonationRequestDto? {
        val file = donationFile(account)
        if (!file.exists()) return null
        val stored = file.readBytes()
        check(stored.size > IV_LENGTH && stored[0] == VERSION)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, encryptionKey(), GCMParameterSpec(128, stored, 1, IV_LENGTH))
        cipher.updateAAD(donationScope(account))
        val plain = cipher.doFinal(stored, 1 + IV_LENGTH, stored.size - 1 - IV_LENGTH)
        return try {
            Json.decodeFromString<MobileCreateDonationRequestDto>(plain.decodeToString())
                .also { check(isUuid(it.claveIdempotencia)) }
        } finally {
            plain.fill(0)
        }
    }

    @Synchronized
    fun prepareDonation(
        account: Long,
        type: Long,
        center: Long,
        campaign: Long?,
        description: String,
        amount: java.math.BigDecimal
    ): MobileCreateDonationRequestDto? {
        val previous = donation(account)
        if (previous != null) {
            return previous.takeIf {
                it.idTipoDonacion == type && it.idCentro == center && it.idCampana == campaign &&
                    it.descripcion == description && it.cantidad == amount
            }
        }
        val request = MobileCreateDonationRequestDto(type, center, campaign, description, amount, nextKey().toString())
        val plain = Json.encodeToString(MobileCreateDonationRequestDto.serializer(), request).encodeToByteArray()
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, encryptionKey())
            check(cipher.iv.size == IV_LENGTH)
            cipher.updateAAD(donationScope(account))
            write(donationFile(account), byteArrayOf(VERSION) + cipher.iv + cipher.doFinal(plain))
        } finally {
            plain.fill(0)
        }
        return request
    }

    @Synchronized
    fun finishDonation(account: Long, key: String) {
        if (donation(account)?.claveIdempotencia == key) delete(donationFile(account))
    }

    private fun redemptionFile(account: Long, benefit: Long) = File(directory, "redemption_${account}_$benefit")
    private fun donationFile(account: Long) = File(directory, "donation_$account")
    private fun donationScope(account: Long) = "EcoSuma:donation:1:$account".encodeToByteArray()

    private fun write(file: File, content: ByteArray) {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Almacenamiento local no disponible")
        val temporary = File.createTempFile("pending-", ".tmp", directory)
        try {
            FileOutputStream(temporary).use {
                it.write(content)
                it.fd.sync()
            }
            if (!temporary.renameTo(file)) throw IOException("No se pudo guardar la solicitud")
        } finally {
            temporary.delete()
        }
    }

    private fun delete(file: File) {
        if (file.exists() && !file.delete()) throw IOException("No se pudo eliminar la solicitud")
    }

    companion object {
        private const val ALIAS = "ecosuma_pending_donations_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_LENGTH = 12
        private const val VERSION: Byte = 1
        private var appStore: MobilePendingOperations? = null

        @Synchronized
        fun forApplication(context: Context): MobilePendingOperations = appStore ?: MobilePendingOperations(
            File(context.noBackupFilesDir, "ecosuma_pending"), ::androidKey
        ).also { appStore = it }

        fun isUuid(value: String): Boolean =
            runCatching { UUID.fromString(value).toString().equals(value, ignoreCase = true) }.getOrDefault(false)

        @Synchronized
        private fun androidKey(): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            return store.getKey(ALIAS, null) as? SecretKey ?: KeyGenerator
                .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                .apply {
                    init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build())
                }.generateKey()
        }
    }
}
