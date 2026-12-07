
package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.domain.MobileUser
import kotlinx.serialization.Serializable

/**
 * Datos enviados al backend durante el inicio de sesión.
 */
@Serializable
data class MobileLoginRequestDto(
    val email: String,
    val password: String,
    val instalacion: MobileInstallationRequest? = null
)

/**
 * Información pública del usuario autenticado.
 */
@Serializable
data class MobileUserDto(
    val id: Long,
    val fullName: String,
    val email: String,
    val role: String,
    val nombre: String,
    val apellido: String,
    val telefono: String? = null,
    val colonia: String? = null,
    val avatarUrl: String? = null,
    val fechaActualizacion: String? = null
)

/**
 * Respuesta del backend al iniciar sesión.
 */
@Serializable
data class MobileLoginResponseDto(
    val success: Boolean,
    val message: String,
    val token: String? = null,
    val user: MobileUserDto? = null,
    val vinculacion: MobileDeviceBindingDto? = null
)

/**
 * Respuesta general de las operaciones de autenticación.
 */
@Serializable
data class MobileAuthMessageDto(
    val success: Boolean,
    val message: String
)

/**
 * Convierte los datos recibidos del backend
 * en un usuario del dominio móvil.
 */
fun MobileUserDto.toDomain(): MobileUser {
    return MobileUser(
        id = id,
        fullName = fullName,
        email = email,
        role = role,
        nombre = nombre,
        apellido = apellido,
        telefono = telefono,
        colonia = colonia,
        avatarUrl = avatarUrl,
        fechaActualizacion = fechaActualizacion
    )
}