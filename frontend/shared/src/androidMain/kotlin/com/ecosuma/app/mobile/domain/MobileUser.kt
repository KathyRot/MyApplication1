
package com.ecosuma.app.mobile.domain

/**
 * Representa al ciudadano autenticado en EcoSuma Android.
 */
data class MobileUser(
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
) {

    val isCiudadano: Boolean
        get() = role == "CIUDADANO"
}
