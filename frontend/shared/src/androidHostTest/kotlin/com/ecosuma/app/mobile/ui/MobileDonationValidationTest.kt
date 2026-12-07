package com.ecosuma.app.mobile.ui

import com.ecosuma.app.mobile.domain.MobileDonationUnit
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MobileDonationValidationTest {

    @Test
    fun validatesEmptyOrInvalidNumber() {
        assertNotNull(validateDonationQuantity("", MobileDonationUnit.Piece))
        assertNotNull(validateDonationQuantity("   ", MobileDonationUnit.Piece))
        assertNotNull(validateDonationQuantity("abc", MobileDonationUnit.Piece))
    }

    @Test
    fun validatesZeroOrNegativeQuantity() {
        assertNotNull(validateDonationQuantity("0", MobileDonationUnit.Piece))
        assertNotNull(validateDonationQuantity("-1.5", MobileDonationUnit.Kg))
    }

    @Test
    fun validatesMaximumQuantityLimit() {
        assertNotNull(validateDonationQuantity("100000000.00", MobileDonationUnit.Kg))
        assertNull(validateDonationQuantity("99999999.99", MobileDonationUnit.Kg))
    }

    @Test
    fun enforcesIntegerForPieceAndPair() {
        assertNull(validateDonationQuantity("5", MobileDonationUnit.Piece))
        assertNull(validateDonationQuantity("10.00", MobileDonationUnit.Pair))

        val pieceError = validateDonationQuantity("5.25", MobileDonationUnit.Piece)
        assertNotNull(pieceError)
        assertTrue("enteros" in pieceError)

        val pairError = validateDonationQuantity("2.1", MobileDonationUnit.Pair)
        assertNotNull(pairError)
        assertTrue("enteros" in pairError)
    }

    @Test
    fun enforcesMaxTwoDecimalsForKg() {
        assertNull(validateDonationQuantity("15", MobileDonationUnit.Kg))
        assertNull(validateDonationQuantity("15.5", MobileDonationUnit.Kg))
        assertNull(validateDonationQuantity("15.55", MobileDonationUnit.Kg))
        assertNotNull(validateDonationQuantity("15.550", MobileDonationUnit.Kg))

        val kgError = validateDonationQuantity("15.555", MobileDonationUnit.Kg)
        assertNotNull(kgError)
        assertTrue("2 decimales" in kgError)
    }
}
