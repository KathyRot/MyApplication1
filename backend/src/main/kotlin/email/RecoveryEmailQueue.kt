
package com.ecosuma.email

import com.ecosuma.data.RecoveryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

class RecoveryEmailQueue(
    scope: CoroutineScope
) {

    companion object {

        private const val CAPACIDAD_COLA = 50

        private const val NUMERO_TRABAJADORES = 2
    }

    private val logger =
        LoggerFactory.getLogger(
            RecoveryEmailQueue::class.java
        )

    private val repository =
        RecoveryRepository()

    private val solicitudes =
        Channel<String>(
            capacity = CAPACIDAD_COLA
        )

    private val trabajadores: List<Job> =
        List(NUMERO_TRABAJADORES) {

            scope.launch(Dispatchers.IO) {

                for (correo in solicitudes) {

                    try {

                        procesarSolicitud(correo)

                    } catch (error: CancellationException) {

                        throw error

                    } catch (error: Exception) {

                        logger.warn(
                            "No fue posible procesar una solicitud de recuperacion."
                        )
                    }
                }
            }
        }

    // AGREGAR SOLICITUD A LA COLA

    fun encolar(correo: String): Boolean {

        return solicitudes
            .trySend(correo)
            .isSuccess
    }

    // PROCESAR SOLICITUD EN SEGUNDO PLANO

    private suspend fun procesarSolicitud(
        correo: String
    ) {

        val solicitud =
            repository.crearSolicitud(correo)
                ?: return

        val enviado = try {

            EmailService.enviarCodigoRecuperacion(
                destinatario = solicitud.correo,
                codigo = solicitud.codigo
            )

        } catch (error: CancellationException) {

            throw error

        } catch (error: Exception) {

            false
        }

        if (!enviado) {

            repository.invalidarPorErrorCorreo(
                solicitud.id
            )

            logger.warn(
                "No fue posible enviar un correo de recuperacion."
            )
        }
    }

    // DETENER PROCESAMIENTO

    fun cerrar() {

        solicitudes.cancel()

        trabajadores.forEach { trabajador ->

            trabajador.cancel()
        }
    }
}
