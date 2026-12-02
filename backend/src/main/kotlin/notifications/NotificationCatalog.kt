
package com.ecosuma.notifications

enum class TipoNotificacion(
    val titulo: String,
    val mensaje: String,
    val modulo: String,
    val canal: String,
    val anuncioDestacado: Boolean = false
) {

    // RECICLAJE Y ECOPUNTOS

    RECICLAJE_CONFIRMADO(
        "¡Reciclaje confirmado!",
        "Tu entrega fue validada correctamente.",
        "historial",
        "ecosuma_reciclaje"
    ),

    ECOPUNTOS_ACREDITADOS(
        "¡Has ganado EcoPuntos!",
        "Se acreditaron nuevos EcoPuntos a tu cuenta.",
        "inicio",
        "ecosuma_reciclaje"
    ),

    CANJE_REALIZADO(
        "¡Canje realizado!",
        "Tu canje fue confirmado correctamente.",
        "beneficios",
        "ecosuma_beneficios"
    ),

    RECICLAJE_RECIBIDO(
        "Entrega registrada",
        "Tu entrega fue registrada y está pendiente de validación.",
        "historial",
        "ecosuma_reciclaje"
    ),

    CANJE_CANCELADO(
        "Canje cancelado",
        "Tu canje fue cancelado y tus EcoPuntos fueron devueltos.",
        "beneficios",
        "ecosuma_beneficios"
    ),

    // CENTROS DE ACOPIO Y MATERIALES

    NUEVO_CENTRO(
        "¡Nuevo centro de acopio!",
        "Consulta los nuevos lugares donde puedes reciclar.",
        "centros_acopio",
        "ecosuma_centros"
    ),

    NUEVO_MATERIAL(
        "Nuevo material reciclable",
        "Descubre los materiales que ahora puedes reciclar.",
        "materiales",
        "ecosuma_centros"
    ),

    HORARIO_CENTRO_MODIFICADO(
        "Cambio de horario",
        "Un centro de acopio actualizó su horario de atención.",
        "centros_acopio",
        "ecosuma_centros"
    ),

    CENTRO_CIERRE_TEMPORAL(
        "Cierre temporal",
        "Consulta la disponibilidad de los centros de acopio.",
        "centros_acopio",
        "ecosuma_centros"
    ),

    // BENEFICIOS

    NUEVO_BENEFICIO(
        "¡Nueva recompensa!",
        "Descubre los nuevos beneficios disponibles en EcoSuma.",
        "beneficios",
        "ecosuma_beneficios"
    ),

    RECICLAJE_RECHAZADO(
        "Entrega no validada",
        "Tu entrega fue rechazada. Consulta los detalles.",
        "historial",
        "ecosuma_reciclaje"
    ),

    BENEFICIO_DISPONIBLE(
        "¡Beneficio disponible nuevamente!",
        "Una recompensa volvió a estar disponible.",
        "beneficios",
        "ecosuma_beneficios"
    ),

    BENEFICIO_STOCK_BAJO(
        "Últimas recompensas disponibles",
        "Uno de nuestros beneficios está próximo a agotarse.",
        "beneficios",
        "ecosuma_beneficios"
    ),

    // CAMPAÑAS Y TALLERES

    NUEVA_CAMPANA(
        "¡Nueva campaña ambiental!",
        "Conoce nuestra próxima campaña y cómo participar.",
        "campanas",
        "ecosuma_eventos",
        true
    ),

    NUEVO_TALLER(
        "¡Nuevo taller disponible!",
        "Descubre nuevas formas de cuidar el medio ambiente.",
        "talleres",
        "ecosuma_eventos",
        true
    ),

    TALLER_FECHA_MODIFICADA(
        "Cambio de fecha del taller",
        "Consulta la nueva fecha y horario del taller.",
        "talleres",
        "ecosuma_eventos"
    ),

    TALLER_CANCELADO(
        "Taller cancelado",
        "Un taller fue cancelado. Consulta la información actualizada.",
        "talleres",
        "ecosuma_eventos"
    ),

    CAMPANA_PROXIMA_FINALIZAR(
        "Una campaña está por finalizar",
        "Consulta los últimos días de participación.",
        "campanas",
        "ecosuma_eventos"
    ),

    CAMPANA_MODIFICADA_CANCELADA(
        "Actualización de campaña",
        "Una campaña ambiental ha sido modificada o cancelada.",
        "campanas",
        "ecosuma_eventos"
    ),

    BENEFICIO_PROXIMO_VENCER(
        "Beneficio próximo a vencer",
        "Consulta la vigencia de los beneficios disponibles.",
        "beneficios",
        "ecosuma_beneficios"
    ),

    // SEGURIDAD

    PASSWORD_CHANGED(
        "Contraseña actualizada",
        "Se modificó la contraseña de tu cuenta EcoSuma.",
        "perfil",
        "ecosuma_seguridad"
    ),

    NUEVO_INICIO_SESION(
        "Nuevo inicio de sesión",
        "Se detectó un acceso desde un nuevo dispositivo.",
        "perfil",
        "ecosuma_seguridad"
    ),

    DONACION_CONFIRMADA(
        "Donación confirmada",
        "Tu donación física fue confirmada.",
        "donaciones",
        "ecosuma_general"
    ),

    DONACION_RECHAZADA(
        "Donación rechazada",
        "Tu donación física fue rechazada. Consulta el motivo en el detalle.",
        "donaciones",
        "ecosuma_general"
    ),

    // INFORMACIÓN GENERAL

    AVISO_IMPORTANTE(
        "Aviso importante de EcoSuma",
        "Tenemos información importante para ti.",
        "informacion",
        "ecosuma_general"
    )
}

data class ContenidoNotificacion(
    val tipo: TipoNotificacion,
    val titulo: String,
    val mensaje: String,
    val modulo: String,
    val canal: String,
    val anuncioDestacado: Boolean,
    val referenciaId: Long? = null
) {

    fun obtenerDatosFirebase(
        notificacionId: Long
    ): Map<String, String> {

        require(notificacionId > 0)

        return buildMap {

            put(
                "notificacionId",
                notificacionId.toString()
            )

            put("tipo", tipo.name)

            put("modulo", modulo)

            put(
                "anuncioDestacado",
                anuncioDestacado.toString()
            )

            referenciaId?.let {

                put("referenciaId", it.toString())
            }
        }
    }
}

object NotificationCatalog {

    fun crear(
        tipo: TipoNotificacion,
        referenciaId: Long? = null,
        tituloPersonalizado: String? = null,
        mensajePersonalizado: String? = null
    ): ContenidoNotificacion {

        require(
            referenciaId == null || referenciaId > 0
        )

        val titulo = tituloPersonalizado
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: tipo.titulo

        val mensaje = mensajePersonalizado
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: tipo.mensaje

        return ContenidoNotificacion(
            tipo = tipo,
            titulo = titulo,
            mensaje = mensaje,
            modulo = tipo.modulo,
            canal = tipo.canal,
            anuncioDestacado = tipo.anuncioDestacado,
            referenciaId = referenciaId
        )
    }
}
