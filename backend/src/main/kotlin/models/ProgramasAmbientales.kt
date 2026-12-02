package com.ecosuma.models

import com.ecosuma.notifications.validar007
import java.time.OffsetDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
internal data class TallerRequest(
    val titulo: String,
    val descripcion: String,
    val imagenUrl: String? = null,
    val modalidad: String? = null,
    val ubicacion: String? = null,
    val fechaInicio: String? = null,
    val fechaFin: String? = null,
    val capacidadInformativa: Int? = null,
    val urlInscripcion: String? = null
) {
    fun argumentos(fecha: (String) -> OffsetDateTime): List<Any?> {
        validarDatosComunes(titulo, descripcion, imagenUrl, ubicacion)
        validar007(modalidad == null || modalidad in setOf("PRESENCIAL", "VIRTUAL"))
        validar007(capacidadInformativa == null || capacidadInformativa > 0)
        validar007(urlInscripcion == null || enlaceForms.matches(urlInscripcion))
        val inicio = fechaInicio?.let(fecha)
        val fin = fechaFin?.let(fecha)
        validarFechas(inicio, fin)
        return listOf(titulo, descripcion, imagenUrl, modalidad, ubicacion, inicio, fin, capacidadInformativa, urlInscripcion)
    }
}

@Serializable
internal data class CampanaRequest(
    val titulo: String,
    val descripcion: String,
    val objetivoAmbiental: String,
    val imagenUrl: String? = null,
    val ubicacion: String? = null,
    val fechaInicio: String? = null,
    val fechaFin: String? = null,
    val admiteDonaciones: Boolean = false,
    val condicionesParticipacion: String? = null
) {
    fun argumentos(fecha: (String) -> OffsetDateTime): List<Any?> {
        validarDatosComunes(titulo, descripcion, imagenUrl, ubicacion)
        validar007(objetivoAmbiental.isNotBlank())
        validar007(condicionesParticipacion == null || condicionesParticipacion.isNotBlank())
        val inicio = fechaInicio?.let(fecha)
        val fin = fechaFin?.let(fecha)
        validarFechas(inicio, fin)
        return listOf(titulo, descripcion, objetivoAmbiental, imagenUrl, ubicacion, inicio, fin,
            admiteDonaciones, condicionesParticipacion)
    }
}

private val imagenHttps = Regex("""(?U)^https://[a-z0-9][a-z0-9.-]*(:[0-9]+)?([/?#][^\s\p{Cntrl}]*)?$""",
    RegexOption.IGNORE_CASE)
private val enlaceForms = Regex("""(?U)^https://(forms[.]gle/[^\s\p{Cntrl}/]+|docs[.]google[.]com/forms/[^\s\p{Cntrl}]+)$""",
    RegexOption.IGNORE_CASE)

private fun validarDatosComunes(titulo: String, descripcion: String, imagen: String?, ubicacion: String?) {
    validar007(titulo.isNotBlank() && titulo.codePointCount(0, titulo.length) <= 150 && descripcion.isNotBlank())
    validar007(ubicacion == null || (ubicacion.isNotBlank() && ubicacion.codePointCount(0, ubicacion.length) <= 300))
    validar007(imagen == null || imagenHttps.matches(imagen))
}

private fun validarFechas(inicio: OffsetDateTime?, fin: OffsetDateTime?) =
    validar007(inicio == null || fin == null || fin.isAfter(inicio))

@Serializable
internal data class TallerDto(
    val idTaller: Long,
    val titulo: String,
    val descripcion: String,
    val imagenUrl: String?,
    val modalidad: String?,
    val ubicacion: String?,
    val fechaInicio: String?,
    val fechaFin: String?,
    val capacidadInformativa: Int?,
    val urlInscripcion: String?,
    val vigencia: String?
)

@Serializable
internal data class CampanaDto(
    val idCampana: Long,
    val titulo: String,
    val descripcion: String,
    val objetivoAmbiental: String,
    val imagenUrl: String?,
    val ubicacion: String?,
    val fechaInicio: String?,
    val fechaFin: String?,
    val admiteDonaciones: Boolean,
    val condicionesParticipacion: String?,
    val vigencia: String?
)

@Serializable
internal data class GestionProgramaDto<T>(
    val datos: T,
    val estado: String,
    val revision: Long,
    val fechaCreacion: String,
    val fechaActualizacion: String,
    val fechaPublicacion: String?,
    val fechaCancelacion: String?,
    val motivoCancelacion: String?,
    val fechaFinAvisoCancelacion: String?,
    val idAnuncio: Long?
)

@Serializable
internal data class AuditoriaProgramaDto(
    val revision: Long,
    val idAdministradorActor: Long,
    val operacion: String,
    val fechaOperacion: String,
    val datosAnteriores: JsonObject?,
    val datosNuevos: JsonObject
)

@Serializable
internal data class CambioProgramaDto<T>(val programa: GestionProgramaDto<T>, val aplicado: Boolean)

@Serializable
internal data class CentroProgramaDto(
    val idCentro: Long, val nombre: String, val participacionActiva: Boolean, val centroActivo: Boolean
)

@Serializable
internal data class CambioCentroProgramaDto(
    val programa: GestionProgramaDto<CampanaDto>,
    val aplicado: Boolean,
    val participacion: ParticipacionCentroDto
)

@Serializable
internal data class ParticipacionCentroDto(
    val idCentro: Long,
    val activo: Boolean,
    val fechaAsignacion: String,
    val fechaDesactivacion: String?,
    val idAdministradorActualizacion: Long
)
