
package com.ecosuma.models

import kotlinx.serialization.Serializable

// SOLICITUD DE RECUPERACION DE CONTRASENA

@Serializable
data class ForgotPasswordRequest(
    val email: String
)

// SOLICITUD DE VERIFICACION DEL CODIGO

@Serializable
data class VerifyRecoveryCodeRequest(
    val email: String,
    val codigo: String
)

// RESPUESTA DE VERIFICACION DEL CODIGO

@Serializable
data class VerifyRecoveryCodeResponse(
    val success: Boolean,
    val message: String,
    val resetToken: String? = null
)

// SOLICITUD DE RESTABLECIMIENTO DE CONTRASENA

@Serializable
data class ResetPasswordRequest(
    val resetToken: String,
    val nuevaPassword: String,
    val confirmarPassword: String
)

// RESPUESTA GENERAL DE RECUPERACION

@Serializable
data class RecoveryMessageResponse(
    val success: Boolean,
    val message: String
)
