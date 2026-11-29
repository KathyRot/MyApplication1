
package com.ecosuma.security

import at.favre.lib.crypto.bcrypt.BCrypt

object PasswordService {

    private const val COST = 12

    // Generar un hash seguro de la contrasena
    fun hash(password: String): String {

        require(password.isNotBlank()) {
            "La contrasena no puede estar vacia"
        }

        require(password.toByteArray(Charsets.UTF_8).size <= 72) {
            "La contrasena supera el limite permitido"
        }

        return BCrypt.with(BCrypt.Version.VERSION_2Y)
            .hashToString(COST, password.toCharArray())
    }

    // Verificar una contrasena contra su hash almacenado
    fun verify(password: String, passwordHash: String): Boolean {

        if (password.isBlank() || passwordHash.isBlank()) {
            return false
        }

        if (password.toByteArray(Charsets.UTF_8).size > 72) {
            return false
        }

        return try {

            BCrypt.verifyer()
                .verify(
                    password.toCharArray(),
                    passwordHash.toCharArray()
                )
                .verified

        } catch (e: IllegalArgumentException) {
            false
        }
    }

    // Validar los requisitos de una nueva contrasena
    fun isValidPassword(password: String): Boolean {

        return password.length >= 8 &&
                password.toByteArray(Charsets.UTF_8).size <= 72 &&
                password.any { it.isUpperCase() } &&
                password.any { it.isLowerCase() } &&
                password.any { it.isDigit() }
    }
}
