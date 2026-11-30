
package com.ecosuma.security

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object RecoverySecurityService {

    const val CODIGO_LONGITUD = 6
    const val CODIGO_VIGENCIA_MINUTOS = 10L
    const val TOKEN_VIGENCIA_MINUTOS = 10L
    const val MAXIMO_INTENTOS = 5
    const val REENVIO_SEGUNDOS = 60L

    private val secureRandom = SecureRandom()

    private val claveSecreta: ByteArray by lazy {

        val secreto = System.getenv(
            "ECOSUMA_RECOVERY_SECRET"
        ) ?: error(
            "Falta configurar ECOSUMA_RECOVERY_SECRET"
        )

        val clave = Base64.getDecoder().decode(secreto)

        require(clave.size >= 32) {
            "La clave de recuperación debe tener al menos 32 bytes"
        }

        clave
    }

    // GENERAR CODIGO DE SEIS DIGITOS
    fun generarCodigo(): String {

        return secureRandom
            .nextInt(1_000_000)
            .toString()
            .padStart(CODIGO_LONGITUD, '0')
    }

    // VALIDAR FORMATO DEL CODIGO
    fun codigoValido(codigo: String): Boolean {

        return codigo.matches(
            Regex("^[0-9]{6}$")
        )
    }

    // PROTEGER CODIGO ANTES DE GUARDARLO
    fun hashCodigo(
        usuarioId: Long,
        codigo: String
    ): String {

        require(usuarioId > 0)
        require(codigoValido(codigo))

        return generarHmac(
            "codigo:$usuarioId:$codigo"
        )
    }

    // COMPROBAR CODIGO DE RECUPERACION
    fun verificarCodigo(
        usuarioId: Long,
        codigo: String,
        hashGuardado: String
    ): Boolean {

        if (usuarioId <= 0 ||
            !codigoValido(codigo) ||
            hashGuardado.isBlank()
        ) {
            return false
        }

        val hashCalculado =
            hashCodigo(usuarioId, codigo)

        return compararHashes(
            hashCalculado,
            hashGuardado
        )
    }

    // GENERAR TOKEN SEGURO DE RESTABLECIMIENTO
    fun generarToken(): String {

        val bytes = ByteArray(32)

        secureRandom.nextBytes(bytes)

        return Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(bytes)
    }

    // VALIDAR FORMATO DEL TOKEN
    fun tokenValido(token: String): Boolean {

        return token.matches(
            Regex("^[A-Za-z0-9_-]{43}$")
        )
    }

    // PROTEGER TOKEN ANTES DE GUARDARLO
    fun hashToken(token: String): String {

        require(tokenValido(token))

        return generarHmac(
            "token:$token"
        )
    }

    // COMPROBAR TOKEN DE RESTABLECIMIENTO
    fun verificarToken(
        token: String,
        hashGuardado: String
    ): Boolean {

        if (!tokenValido(token) ||
            hashGuardado.isBlank()
        ) {
            return false
        }

        return compararHashes(
            hashToken(token),
            hashGuardado
        )
    }

    // OBTENER FECHA ACTUAL EN UTC
    fun ahora(): OffsetDateTime {

        return OffsetDateTime.now(
            ZoneOffset.UTC
        )
    }

    // CALCULAR EXPIRACION DEL CODIGO
    fun expiracionCodigo(
        fechaCreacion: OffsetDateTime = ahora()
    ): OffsetDateTime {

        return fechaCreacion.plusMinutes(
            CODIGO_VIGENCIA_MINUTOS
        )
    }

    // CALCULAR EXPIRACION DEL TOKEN
    fun expiracionToken(
        fechaCreacion: OffsetDateTime = ahora()
    ): OffsetDateTime {

        return fechaCreacion.plusMinutes(
            TOKEN_VIGENCIA_MINUTOS
        )
    }

    // COMPROBAR EXPIRACION
    fun estaExpirado(
        fechaExpiracion: OffsetDateTime
    ): Boolean {

        return !ahora().isBefore(
            fechaExpiracion
        )
    }

    // COMPROBAR LIMITE DE INTENTOS
    fun intentosAgotados(intentos: Int): Boolean {

        return intentos >= MAXIMO_INTENTOS
    }

    // COMPROBAR TIEMPO MINIMO DE REENVIO
    fun puedeReenviar(
        fechaUltimoEnvio: OffsetDateTime
    ): Boolean {

        val siguienteEnvio =
            fechaUltimoEnvio.plusSeconds(
                REENVIO_SEGUNDOS
            )

        return !ahora().isBefore(
            siguienteEnvio
        )
    }

    // GENERAR HMAC-SHA256
    private fun generarHmac(
        contenido: String
    ): String {

        val mac = Mac.getInstance("HmacSHA256")

        mac.init(
            SecretKeySpec(
                claveSecreta,
                "HmacSHA256"
            )
        )

        val resultado = mac.doFinal(
            contenido.toByteArray(
                StandardCharsets.UTF_8
            )
        )

        return Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(resultado)
    }

    // COMPARACION SEGURA DE HASHES
    private fun compararHashes(
        primero: String,
        segundo: String
    ): Boolean {

        return MessageDigest.isEqual(
            primero.toByteArray(
                StandardCharsets.UTF_8
            ),
            segundo.toByteArray(
                StandardCharsets.UTF_8
            )
        )
    }
}
