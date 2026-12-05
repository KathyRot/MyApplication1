package com.ecosuma.data

import com.ecosuma.models.*
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.notifications.SesionNotificaciones
import java.sql.ResultSet
import java.time.OffsetDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

internal class ProgramaAmbiental<T>(
    val singular: String,
    val plural: String,
    val estados: Set<String>,
    val vigencias: List<String>,
    val mapear: (ResultSet, String?) -> T
) {
    val id = "id_$singular"
}

internal val Talleres = ProgramaAmbiental(
    "taller", "talleres", setOf("BORRADOR", "PUBLICADO", "CANCELADO"),
    listOf("PROXIMO", "EN_CURSO", "FINALIZADO", "CANCELADO")
) { r, vigencia ->
    TallerDto(r.getLong("id_taller"), r.getString("titulo"), r.getString("descripcion"), r.getString("imagen_url"),
        r.getString("modalidad"), r.getString("ubicacion"), r.fecha("fecha_inicio"), r.fecha("fecha_fin"),
        r.getObject("capacidad_informativa", Int::class.javaObjectType), r.getString("url_inscripcion"), vigencia)
}

internal val Campanas = ProgramaAmbiental(
    "campana", "campanas", setOf("BORRADOR", "PUBLICADA", "CANCELADA"),
    listOf("PRÓXIMA", "VIGENTE", "FINALIZADA", "CANCELADA")
) { r, vigencia ->
    CampanaDto(r.getLong("id_campana"), r.getString("titulo"), r.getString("descripcion"),
        r.getString("objetivo_ambiental"), r.getString("imagen_url"), r.getString("ubicacion"),
        r.fecha("fecha_inicio"), r.fecha("fecha_fin"), r.getBoolean("admite_donaciones"),
        r.getString("condiciones_participacion"), vigencia)
}

internal enum class OperacionPrograma(val nombre: String) {
    CREAR("crear"), EDITAR("editar"), PUBLICAR("publicar"),
    CANCELAR("cancelar"), VINCULAR("vincular_anuncio")
}

@Serializable
internal data class ElegibilidadDonacionDto(val elegible: Boolean, val motivo: String?)

internal class ProgramasAmbientalesRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    suspend fun <T> visibles(p: ProgramaAmbiental<T>, s: SesionNotificaciones,
                             inicio: OffsetDateTime?, id: Long?, limite: Int) =
        jdbc.operacion("""
            SELECT * FROM ecosuma_operacion.listar_${p.plural}_visibles(?, ?, ?::timestamptz, ?::bigint, ?)
            ORDER BY fecha_inicio, ${p.id}
            """.trimIndent(), s.version, s.usuario, inicio, id, limite) { p.mapear(it, it.getString("vigencia")) }

    suspend fun <T> visible(p: ProgramaAmbiental<T>, s: SesionNotificaciones, id: Long) =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.obtener_${p.singular}_visible(?, ?, ?)",
            s.version, s.usuario, id) { p.mapear(it, it.getString("vigencia")) }.single()

    suspend fun <T> gestion(p: ProgramaAmbiental<T>, s: SesionNotificaciones, estado: String?,
                            actualizacion: OffsetDateTime?, id: Long?, limite: Int) =
        jdbc.operacion("""
            SELECT g.*, statement_timestamp() AS ahora
            FROM ecosuma_operacion.listar_${p.plural}_gestion(?, ?, ?::text, ?::timestamptz, ?::bigint, ?) g
            ORDER BY fecha_actualizacion DESC, ${p.id} DESC
            """.trimIndent(), s.version, s.usuario, estado, actualizacion, id, limite) { gestion(p, it) }

    suspend fun <T> detalleGestion(p: ProgramaAmbiental<T>, s: SesionNotificaciones, id: Long) =
        jdbc.operacion("""
            SELECT g.*, statement_timestamp() AS ahora FROM ecosuma_operacion.obtener_${p.singular}_gestion(?, ?, ?) g
            """.trimIndent(), s.version, s.usuario, id) { gestion(p, it) }.single()

    suspend fun auditoria(p: ProgramaAmbiental<*>, s: SesionNotificaciones, id: Long, antes: Long?, limite: Int) =
        jdbc.operacion("""
            SELECT revision, id_administrador_actor, operacion, fecha_operacion, datos_anteriores, datos_nuevos
            FROM ecosuma_operacion.listar_auditoria_${p.singular}(?, ?, ?, ?::bigint, ?) ORDER BY revision DESC
            """.trimIndent(), s.version, s.usuario, id, antes, limite) {
            AuditoriaProgramaDto(it.getLong("revision"), it.getLong("id_administrador_actor"),
                it.getString("operacion"), requireNotNull(it.fecha("fecha_operacion")),
                it.getString("datos_anteriores")?.let { json -> Json.parseToJsonElement(json).jsonObject },
                Json.parseToJsonElement(it.getString("datos_nuevos")).jsonObject)
        }

    suspend fun <T> mutar(p: ProgramaAmbiental<T>, s: SesionNotificaciones,
                          operacion: OperacionPrograma, datos: List<Any?>): CambioProgramaDto<T> {
        val argumentos = listOf(s.version, s.usuario) + datos
        val marcadores = List(argumentos.size) { "?" }.joinToString(", ")
        return jdbc.operacion("""
            SELECT (m.${p.singular}).*, m.aplicado, statement_timestamp() AS ahora
            FROM ecosuma_operacion.${operacion.nombre}_${p.singular}($marcadores) m
            """.trimIndent(), *argumentos.toTypedArray(), transaction = true) {
            CambioProgramaDto(gestion(p, it), it.getBoolean("aplicado"))
        }.single()
    }

    suspend fun centros(s: SesionNotificaciones, id: Long) =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.listar_centros_campana(?, ?, ?) ORDER BY id_centro",
            s.version, s.usuario, id) {
            CentroProgramaDto(it.getLong("id_centro"), it.getString("nombre"),
                it.getBoolean("participacion_activa"), it.getBoolean("centro_activo"))
        }

    suspend fun porCentro(s: SesionNotificaciones, centro: Long, inicio: OffsetDateTime?, id: Long?, limite: Int) =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.listar_campanas_por_centro(?, ?, ?, ?::timestamptz, ?::bigint, ?)",
            s.usuario, s.version, centro, inicio, id, limite) { Campanas.mapear(it, it.getString("vigencia")) }

    suspend fun elegibilidad(s: SesionNotificaciones, campana: Long, centro: Long): ElegibilidadDonacionDto =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.verificar_elegibilidad_donacion_campana(?, ?, ?, ?)",
            s.usuario, s.version, campana, centro) {
            ElegibilidadDonacionDto(it.getBoolean("elegible"), it.getString("motivo"))
        }.single()

    suspend fun cambiarCentro(s: SesionNotificaciones, id: Long, revision: Long, centro: Long, asignar: Boolean): CambioCentroProgramaDto {
        val funcion = if (asignar) "asignar_centro_a_campana" else "desactivar_centro_de_campana"
        return jdbc.operacion("""
            SELECT (m.campana).*, m.aplicado, statement_timestamp() AS ahora, (m.participacion).id_centro AS centro,
                   (m.participacion).activo AS centro_asignado,
                   (m.participacion).fecha_asignacion, (m.participacion).fecha_desactivacion,
                   (m.participacion).id_administrador_actualizacion AS actor_centro
            FROM ecosuma_operacion.$funcion(?, ?, ?, ?, ?) m
            """.trimIndent(), s.version, s.usuario, id, revision, centro, transaction = true) {
            val participacion = ParticipacionCentroDto(it.getLong("centro"), it.getBoolean("centro_asignado"),
                requireNotNull(it.fecha("fecha_asignacion")), it.fecha("fecha_desactivacion"), it.getLong("actor_centro"))
            CambioCentroProgramaDto(gestion(Campanas, it), it.getBoolean("aplicado"), participacion)
        }.single()
    }
}

private fun ResultSet.instante(columna: String) = getObject(columna, OffsetDateTime::class.java)
private fun ResultSet.fecha(columna: String) = instante(columna)?.toString()

private fun <T> gestion(p: ProgramaAmbiental<T>, r: ResultSet): GestionProgramaDto<T> {
    val estado = r.getString("estado")
    val publicacion = r.fecha("fecha_publicacion")
    val ahora = requireNotNull(r.instante("ahora"))
    val (proximo, enCurso, finalizado, cancelado) = p.vigencias
    val vigencia = when {
        estado == cancelado -> cancelado
        publicacion == null -> null
        !ahora.isBefore(requireNotNull(r.instante("fecha_fin"))) -> finalizado
        !ahora.isBefore(requireNotNull(r.instante("fecha_inicio"))) -> enCurso
        else -> proximo
    }
    return GestionProgramaDto(p.mapear(r, vigencia), estado, r.getLong("revision"),
        requireNotNull(r.fecha("fecha_creacion")), requireNotNull(r.fecha("fecha_actualizacion")),
        publicacion, r.fecha("fecha_cancelacion"), r.getString("motivo_cancelacion"),
        r.fecha("fecha_fin_aviso_cancelacion"), r.getObject("id_anuncio", Long::class.javaObjectType))
}
