package com.ecosuma.app.mobile.domain

internal object MobilePasswordRecoveryValidation {
    private val emailPattern = Regex("""[^\s@]+@[^\s@.]+(?:\.[^\s@.]+)+""")
    private val codePattern = Regex("[0-9]{6}")

    class EmailValidation(val normalizedEmail: String, val error: String?) {
        val isValid: Boolean get() = error == null
    }

    data class CodeValidation(val error: String?) {
        val isValid: Boolean get() = error == null
    }

    data class PasswordRequirements(
        val minimumLength: Boolean,
        val withinByteLimit: Boolean,
        val uppercase: Boolean,
        val lowercase: Boolean,
        val digit: Boolean
    ) {
        val isMet: Boolean get() = minimumLength && withinByteLimit && uppercase && lowercase && digit
    }

    data class PasswordValidation(
        val requirements: PasswordRequirements,
        val passwordError: String?,
        val confirmationError: String?
    ) {
        val isValid: Boolean get() = requirements.isMet && passwordError == null && confirmationError == null
    }

    fun validateEmail(value: String): EmailValidation {
        val email = value.trim()
        val error = when {
            email.isEmpty() -> "Ingresa tu correo electrónico."
            email.length > 150 -> "El correo no puede superar los 150 caracteres."
            !emailPattern.matches(email) -> "Ingresa un correo electrónico válido."
            else -> null
        }
        return EmailValidation(email, error)
    }

    fun validateCode(code: String): CodeValidation = CodeValidation(
        if (codePattern.matches(code)) null else "Ingresa el código de seis dígitos."
    )

    // Mirrors PasswordService.isValidPassword() at ee428e9.
    fun passwordRequirements(password: String): PasswordRequirements = PasswordRequirements(
        minimumLength = password.length >= 8,
        withinByteLimit = password.toByteArray(Charsets.UTF_8).size <= 72,
        uppercase = password.any { it.isUpperCase() },
        lowercase = password.any { it.isLowerCase() },
        digit = password.any { it.isDigit() }
    )

    fun validatePassword(password: String, confirmation: String): PasswordValidation {
        val requirements = passwordRequirements(password)
        return PasswordValidation(
            requirements = requirements,
            passwordError = when {
                password.isEmpty() -> "Ingresa la nueva contraseña."
                !requirements.withinByteLimit -> "La contraseña no puede superar los 72 bytes UTF-8."
                !requirements.isMet -> "Usa al menos ocho caracteres, una mayúscula, una minúscula y un número."
                else -> null
            },
            confirmationError = when {
                confirmation.isEmpty() -> "Confirma la nueva contraseña."
                confirmation != password -> "Las contraseñas no coinciden."
                else -> null
            }
        )
    }
}
