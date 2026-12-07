package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.domain.EcoPersonajeCatalog
import com.ecosuma.app.mobile.domain.MobileCustomization
import com.ecosuma.app.mobile.domain.MobileUserProfile
import kotlinx.serialization.Serializable

@Serializable
internal class MobileProfileDto(
    val id: Long,
    val nombre: String,
    val apellido: String,
    val fullName: String,
    val email: String,
    val telefono: String?,
    val role: String,
    val fechaRegistro: String,
    val colonia: String? = null,
    val avatarUrl: String? = null,
    val fechaActualizacion: String? = null
) {
    fun toDomainOrNull(): MobileUserProfile? {
        val cleanName = nombre.trim()
        val cleanLastName = apellido.trim()
        val cleanEmail = email.trim()
        if (id <= 0 || cleanName.isEmpty() || cleanLastName.isEmpty() || cleanEmail.isEmpty()) return null
        if (fullName.isBlank() || role != "CIUDADANO" || fechaRegistro.isBlank()) return null
        return MobileUserProfile(
            id = id,
            firstName = cleanName,
            lastName = cleanLastName,
            fullName = fullName,
            email = cleanEmail,
            phone = telefono?.trim()?.takeIf(String::isNotEmpty),
            role = role,
            registrationDate = fechaRegistro,
            colonia = colonia?.trim()?.takeIf(String::isNotEmpty),
            avatarUrl = avatarUrl?.trim()?.takeIf(String::isNotEmpty),
            updatedAt = fechaActualizacion?.trim()?.takeIf(String::isNotEmpty)
        )
    }
}

@Serializable
internal class MobileProfileMessageDto(val success: Boolean, val message: String)

@Serializable
internal class MobileUpdateProfileRequestDto(
    val nombre: String,
    val apellido: String,
    val telefono: String? = null,
    val colonia: String? = null
)

@Serializable
internal class MobileChangePasswordRequestDto(
    val passwordActual: String,
    val nuevaPassword: String,
    val confirmarPassword: String
)

@Serializable
internal class MobileCustomizationDto(
    val personajeId: String,
    val nombre: String?,
    val tonoId: String,
    val fondoId: String,
    val equipadoIds: List<String>,
    val conjuntoId: String?,
    val revision: Long
) {
    fun toDomainOrNull(): MobileCustomization? {
        if (revision < 0 ||
            !EcoPersonajeCatalog.isCharacterValid(personajeId) ||
            !EcoPersonajeCatalog.isToneValid(tonoId) ||
            !EcoPersonajeCatalog.isBackgroundValid(fondoId) ||
            !EcoPersonajeCatalog.isEquipmentValid(equipadoIds) ||
            (conjuntoId != null && !EcoPersonajeCatalog.isOutfitValid(conjuntoId)) ||
            (nombre != null && nombre.codePointCount(0, nombre.length) > 28)
        ) return null
        return MobileCustomization(personajeId, nombre, tonoId, fondoId, equipadoIds, conjuntoId, revision)
    }
}

@Serializable
internal class MobileUpdateCustomizationRequestDto(
    val personajeId: String,
    val nombre: String?,
    val tonoId: String,
    val fondoId: String,
    val equipadoIds: List<String>,
    val conjuntoId: String?,
    val revisionEsperada: Long
)
