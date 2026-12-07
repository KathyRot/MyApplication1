package com.ecosuma.app.mobile.data

import java.io.File
import java.math.BigDecimal
import javax.crypto.AEADBadTagException
import javax.crypto.spec.SecretKeySpec
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MobilePendingOperationsTest {
    @Test
    fun redemptionUuidPersistsPerAccountAndBenefit() {
        val folder = createTempDirectory().toFile()
        try {
            val first = open(folder)
            val original = first.prepareRedemption(1, 10)
            val reopened = open(folder)
            assertEquals(original, reopened.prepareRedemption(1, 10))
            assertNotEquals(original, reopened.prepareRedemption(1, 11))
            assertNotEquals(original, reopened.prepareRedemption(2, 10))
            reopened.finishRedemption(1, 10, "incorrect")
            assertEquals(original, reopened.redemption(1, 10))
            reopened.finishRedemption(1, 10, original)
            assertNull(open(folder).redemption(1, 10))
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun pendingDonationIsEncryptedAndBoundToAccountAndOriginalPayload() {
        val folder = createTempDirectory().toFile()
        try {
            val description = "Descripción de prueba privada"
            val quantity = BigDecimal("12.50")
            val original = assertNotNull(open(folder).prepareDonation(1, 2, 3, 4, description, quantity))
            assertEquals(original, open(folder).donation(1))
            assertNull(open(folder).donation(2))
            assertNull(open(folder).prepareDonation(1, 2, 3, 4, "Otra", quantity))
            assertNull(open(folder).prepareDonation(1, 2, 3, 4, description, BigDecimal("12.5")))
            val disk = File(folder, "donation_1")
            assertFalse(disk.readBytes().decodeToString().contains(description))
            disk.copyTo(File(folder, "donation_2"))
            assertFailsWith<AEADBadTagException> { open(folder).donation(2) }
            open(folder).finishDonation(1, original.claveIdempotencia)
            assertNull(open(folder).donation(1))
        } finally {
            folder.deleteRecursively()
        }
    }

    private fun open(folder: File) = MobilePendingOperations(folder, { SecretKeySpec(ByteArray(32) { 4 }, "AES") })
}
