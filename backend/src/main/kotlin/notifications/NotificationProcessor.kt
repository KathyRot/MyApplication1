
package com.ecosuma.notifications

import kotlinx.coroutines.CancellationException

data class DispositivoNotificacion(
    val id: Long,
    val usuarioId: Long,
    val token: String
)

data class NotificacionPendiente(
    val id: Long,
    val usuarioId: Long,
    val contenido: ContenidoNotificacion
)

enum class EstadoEnvioNotificacion {

    ACEPTADO_FCM,
    TOKEN_INVALIDO,
    ERROR_TEMPORAL,
    ERROR_PERMANENTE,
    OMITIDO
}

data class ResultadoEnvioDispositivo(
    val dispositivoId: Long,
    val estado: EstadoEnvioNotificacion,
    val mensajeId: String? = null,
    val codigoError: String? = null
)

data class ResultadoProcesamiento(
    val notificacionId: Long,
    val resultados: List<ResultadoEnvioDispositivo>
) {

    val aceptados: Int
        get() = resultados.count {
            it.estado ==
                    EstadoEnvioNotificacion.ACEPTADO_FCM
        }

    val tokensInvalidos: Int
        get() = resultados.count {
            it.estado ==
                    EstadoEnvioNotificacion.TOKEN_INVALIDO
        }

    val pendientesReintento: Int
        get() = resultados.count {
            it.estado ==
                    EstadoEnvioNotificacion.ERROR_TEMPORAL
        }

    val erroresPermanentes: Int
        get() = resultados.count {
            it.estado ==
                    EstadoEnvioNotificacion.ERROR_PERMANENTE
        }
}

object NotificationProcessor {

    suspend fun procesar(
        notificacion: NotificacionPendiente,
        dispositivos: List<DispositivoNotificacion>
    ): ResultadoProcesamiento {

        require(notificacion.id > 0)
        require(notificacion.usuarioId > 0)

        val contenido = notificacion.contenido

        val datosFirebase =
            contenido.obtenerDatosFirebase(
                notificacion.id
            )

        val resultados =
            mutableListOf<ResultadoEnvioDispositivo>()

        val tokensProcesados =
            mutableSetOf<String>()

        for (dispositivo in dispositivos) {

            // Impedir envíos a dispositivos de otro usuario
            if (dispositivo.usuarioId !=
                notificacion.usuarioId
            ) {

                resultados.add(
                    ResultadoEnvioDispositivo(
                        dispositivoId = dispositivo.id,
                        estado =
                            EstadoEnvioNotificacion.OMITIDO,
                        codigoError = "USUARIO_NO_COINCIDE"
                    )
                )

                continue
            }

            val token = dispositivo.token.trim()

            if (token.isBlank()) {

                resultados.add(
                    ResultadoEnvioDispositivo(
                        dispositivoId = dispositivo.id,
                        estado =
                            EstadoEnvioNotificacion.TOKEN_INVALIDO,
                        codigoError = "TOKEN_VACIO"
                    )
                )

                continue
            }

            // Evitar envíos repetidos al mismo token
            if (!tokensProcesados.add(token)) {

                resultados.add(
                    ResultadoEnvioDispositivo(
                        dispositivoId = dispositivo.id,
                        estado =
                            EstadoEnvioNotificacion.OMITIDO,
                        codigoError = "TOKEN_DUPLICADO"
                    )
                )

                continue
            }

            val resultado = try {

                val envio =
                    FirebaseService.enviarNotificacion(
                        token = token,
                        titulo = contenido.titulo,
                        mensaje = contenido.mensaje,
                        datos = datosFirebase,
                        canal = contenido.canal
                    )

                val estado = when {

                    envio.enviada ->
                        EstadoEnvioNotificacion.ACEPTADO_FCM

                    envio.tokenInvalido ->
                        EstadoEnvioNotificacion.TOKEN_INVALIDO

                    envio.reintentar ->
                        EstadoEnvioNotificacion.ERROR_TEMPORAL

                    else ->
                        EstadoEnvioNotificacion.ERROR_PERMANENTE
                }

                ResultadoEnvioDispositivo(
                    dispositivoId = dispositivo.id,
                    estado = estado,
                    mensajeId = envio.mensajeId,
                    codigoError = envio.codigoError
                )

            } catch (e: CancellationException) {

                throw e

            } catch (e: Exception) {

                ResultadoEnvioDispositivo(
                    dispositivoId = dispositivo.id,
                    estado =
                        EstadoEnvioNotificacion.ERROR_TEMPORAL,
                    codigoError = "ERROR_PROCESAMIENTO"
                )
            }

            resultados.add(resultado)
        }

        return ResultadoProcesamiento(
            notificacionId = notificacion.id,
            resultados = resultados.toList()
        )
    }
}
