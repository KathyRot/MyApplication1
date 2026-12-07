package com.ecosuma.app.mobile.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MobilePasswordRecoveryValidationTest {
    private val validator = MobilePasswordRecoveryValidation

    @Test
    fun acceptsEmailAndTrimsOnlyOuterWhitespaceWithoutChangingCase() {
        val email = "Citizen.Name+tag@Example.invalid"
        val plain = validator.validateEmail(email)
        val padded = validator.validateEmail(" \t$email\n ")
        assertTrue(plain.isValid)
        assertEquals(email, plain.normalizedEmail)
        assertTrue(padded.isValid)
        assertEquals(email, padded.normalizedEmail)
    }

    @Test
    fun rejectsMissingOrMalformedEmails() {
        for (email in listOf("", "   ", "\t\n")) {
            val result = validator.validateEmail(email)
            assertFalse(result.isValid)
            assertEquals("Ingresa tu correo electrónico.", result.error)
        }
        for (email in listOf("missing-at.invalid", "@example.invalid", "user@", "user@example", "u ser@example.invalid", "u@@example.invalid")) {
            val result = validator.validateEmail(email)
            assertFalse(result.isValid)
            assertEquals("Ingresa un correo electrónico válido.", result.error)
        }
    }

    @Test
    fun enforcesTheEmailLengthAfterTrimming() {
        val suffix = "@example.invalid"
        val atLimit = "x".repeat(150 - suffix.length) + suffix
        val overLimit = "x$atLimit"
        assertEquals(150, atLimit.length)
        assertEquals(151, overLimit.length)
        val accepted = validator.validateEmail(" $atLimit ")
        assertTrue(accepted.isValid)
        assertEquals(atLimit, accepted.normalizedEmail)
        val rejected = validator.validateEmail(overLimit)
        assertFalse(rejected.isValid)
        assertEquals("El correo no puede superar los 150 caracteres.", rejected.error)
    }

    @Test
    fun acceptsExactlySixAsciiDigitsIncludingLeadingZeroes() {
        val leadingZero = "012345"
        assertTrue(validator.validateCode(leadingZero).isValid)
        assertTrue(validator.validateCode("123456").isValid)
        assertTrue(validator.validateCode("000000").isValid)
        for (invalid in listOf("", "12345", "0123456", "01234a", "012 45", " 012345", "012345 ", "01234!", "０１２３４５", "٠١٢٣٤٥")) {
            assertFalse(validator.validateCode(invalid).isValid)
            assertNotNull(validator.validateCode(invalid).error)
        }
    }

    @Test
    fun countsUtf16UnitsInsteadOfUnicodeCodePoints() {
        val eight = "Aa1😀😀x"
        val seven = "Aa1😀😀"
        assertEquals(8, eight.length)
        assertEquals(6, eight.codePointCount(0, eight.length))
        assertEquals(7, seven.length)
        assertTrue(validator.validatePassword(eight, eight).isValid)
        val short = validator.passwordRequirements(seven)
        assertFalse(short.minimumLength)
        assertFalse(short.isMet)
    }

    @Test
    fun reportsEachMissingCharacterCategoryIndependently() {
        val noUpper = validator.passwordRequirements("abcdef12")
        assertFalse(noUpper.uppercase)
        assertTrue(noUpper.lowercase && noUpper.digit)
        val noLower = validator.passwordRequirements("ABCDEF12")
        assertFalse(noLower.lowercase)
        assertTrue(noLower.uppercase && noLower.digit)
        val noDigit = validator.passwordRequirements("Abcdefgh")
        assertFalse(noDigit.digit)
        assertTrue(noDigit.uppercase && noDigit.lowercase)
        for (result in listOf(noUpper, noLower, noDigit)) {
            assertTrue(result.minimumLength && result.withinByteLimit)
            assertFalse(result.isMet)
        }
    }

    @Test
    fun appliesKtorCharPredicatesToUnicode() {
        for (password in listOf("Árbol2026", "Ñandú123", "Ááñtree2026", "EcoSuma１２３", "EcoSuma١٢٣")) {
            assertTrue(validator.validatePassword(password, password).isValid)
        }
        val supplementaryLetters = validator.passwordRequirements("𐐀𐐨123456")
        assertFalse(supplementaryLetters.uppercase)
        assertFalse(supplementaryLetters.lowercase)
        assertFalse(supplementaryLetters.isMet)
    }

    @Test
    fun enforcesExactly72Utf8BytesForAsciiAndMultibytePasswords() {
        val atLimit = listOf("Aa1" + "x".repeat(69), "Aa1" + "é".repeat(34) + "x")
        val overLimit = listOf("Aa1" + "x".repeat(70), "Aa1" + "é".repeat(35))
        for (password in atLimit) {
            assertEquals(72, password.toByteArray(Charsets.UTF_8).size)
            assertTrue(validator.validatePassword(password, password).isValid)
        }
        for (password in overLimit) {
            assertEquals(73, password.toByteArray(Charsets.UTF_8).size)
            assertFalse(validator.passwordRequirements(password).withinByteLimit)
            assertFalse(validator.validatePassword(password, password).isValid)
        }
    }

    @Test
    fun requiresExactConfirmationWithoutChangingWhitespaceCaseOrNormalization() {
        val password = " Éxito7🌿 "
        assertTrue(validator.validatePassword("Plain123", "Plain123").isValid)
        assertTrue(validator.validatePassword(password, password).isValid)
        assertTrue(validator.validatePassword(" Aa1bc def ", " Aa1bc def ").isValid)
        assertNotNull(validator.validatePassword("", "").passwordError)
        assertEquals("Confirma la nueva contraseña.", validator.validatePassword(password, "").confirmationError)
        for (different in listOf("Éxito7🌿 ", " Éxito7🌿", " éxito7🌿 ", " E\u0301xito7🌿 ")) {
            val result = validator.validatePassword(password, different)
            assertEquals("Las contraseñas no coinciden.", result.confirmationError)
            assertFalse(result.isValid)
        }
    }

    @Test
    fun globalRequirementsMatchAllFiveConfirmedKtorExpressions() {
        val examples = listOf(
            "", "Aa1", "Aa1😀😀x", "Ñandú123", " EcoSuma2026 ", "EcoSuma１２３", "EcoSuma١٢٣",
            "Aa1" + "é".repeat(34) + "x", "Aa1" + "é".repeat(35), "𐐀𐐨123456",
            "abcdef12", "ABCDEF12", "Abcdefgh"
        )
        for (password in examples) {
            val ktor = password.length >= 8 &&
                password.toByteArray(Charsets.UTF_8).size <= 72 &&
                password.any { it.isUpperCase() } &&
                password.any { it.isLowerCase() } &&
                password.any { it.isDigit() }
            assertEquals(ktor, validator.passwordRequirements(password).isMet)
            assertEquals(ktor, validator.validatePassword(password, password).isValid)
        }
    }

    @Test
    fun validationRepresentationsOmitOriginalInputs() {
        val email = "Sensitive.Person@example.invalid"
        val password = " Secret123🌿 "
        val confirmation = " Secret456🌿 "
        val code = "012345"
        val results = listOf(
            validator.validateEmail(" $email "),
            validator.validateEmail("$email! "),
            validator.validateCode(code),
            validator.validatePassword(password, password),
            validator.validatePassword(password, confirmation)
        )
        for (result in results) {
            for (secret in listOf(email, password, password.trim(), confirmation, confirmation.trim(), code)) {
                assertFalse(result.toString().contains(secret))
            }
        }
    }
}
