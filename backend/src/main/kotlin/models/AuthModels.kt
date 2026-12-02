
package com.ecosuma.models

import com.ecosuma.data.PostgresUser
import kotlinx.serialization.Serializable
import com.ecosuma.notifications.InstalacionRequest
import com.ecosuma.notifications.VinculacionDto

// Datos recibidos durante el inicio de sesion
@Serializable
data class AuthLoginRequest(
    val email: String,
    val password: String,
    val instalacion: InstalacionRequest? = null
)

// Informacion publica del usuario autenticado
@Serializable
data class AuthUserDto(
    val id: Long,
    val fullName: String,
    val email: String,
    val role: Role,
    val nombre: String,
    val apellido: String,
    val telefono: String? = null,
    val colonia: String? = null,
    val avatarUrl: String? = null,
    val fechaActualizacion: String? = null
)

// Respuesta del inicio de sesion
@Serializable
data class AuthLoginResponse(
    val success: Boolean,
    val message: String,
    val token: String? = null,
    val user: AuthUserDto? = null,
    val vinculacion: VinculacionDto? = null
)

// Respuesta general para operaciones de autenticacion
@Serializable
data class AuthMessageResponse(
    val success: Boolean,
    val message: String
)

// Convertir usuario PostgreSQL a un objeto seguro
fun PostgresUser.toAuthDto(): AuthUserDto {

    return AuthUserDto(
        id = id,
        fullName = fullName,
        email = email,
        role = role,
        nombre = nombre,
        apellido = apellido,
        telefono = telefono,
        colonia = colonia,
        avatarUrl = avatarUrl,
        fechaActualizacion = fechaActualizacion?.toString()
    )
}
