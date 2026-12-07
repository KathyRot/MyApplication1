package com.ecosuma.app.mobile.data

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MobilePasswordRecoveryDtosTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val email = "test@example.invalid"
    private val token = "A".repeat(43)

    @Test
    fun serializesExactKeysAndPreservesInput() {
        val password = " Éxito7🌿 "
        assertEquals(
            JsonObject(mapOf("email" to JsonPrimitive(email))),
            json.parseToJsonElement(json.encodeToString(MobileForgotPasswordRequest(email)))
        )
        assertEquals(
            JsonObject(mapOf("email" to JsonPrimitive(email), "codigo" to JsonPrimitive("012345"))),
            json.parseToJsonElement(json.encodeToString(MobileVerifyCodeRequest(email, "012345")))
        )
        assertEquals(
            JsonObject(mapOf(
                "resetToken" to JsonPrimitive(token),
                "nuevaPassword" to JsonPrimitive(password),
                "confirmarPassword" to JsonPrimitive("$password ")
            )),
            json.parseToJsonElement(
                json.encodeToString(MobileResetPasswordRequest(token, password, "$password "))
            )
        )
    }

    @Test
    fun deserializesResponsesWithUnknownFields() {
        val accepted = json.decodeFromString<MobilePasswordRecoveryResponse>(
            """{"success":true,"message":"accepted","extra":42}"""
        )
        assertTrue(accepted.success)
        assertEquals("accepted", accepted.message)
        val verified = json.decodeFromString<MobileVerifyCodeResponse>(
            """{"success":true,"message":"verified","resetToken":"$token","extra":true}"""
        )
        assertTrue(verified.success)
        assertEquals("verified", verified.message)
        assertEquals(token, verified.resetToken)
    }

    @Test
    fun deserializesMissingAndExplicitNullTokens() {
        for (body in listOf(
            """{"success":false,"message":"invalid"}""",
            """{"success":false,"message":"invalid","resetToken":null}"""
        )) {
            val result = json.decodeFromString<MobileVerifyCodeResponse>(body)
            assertFalse(result.success)
            assertNull(result.resetToken)
        }
    }

    @Test
    fun rejectsIncompatibleResponses() {
        assertFailsWith<SerializationException> {
            json.decodeFromString<MobilePasswordRecoveryResponse>("""{"success":true}""")
        }
        assertFailsWith<SerializationException> {
            json.decodeFromString<MobileVerifyCodeResponse>(
                """{"success":true,"message":"verified","resetToken":{}}"""
            )
        }
    }

    @Test
    fun debuggingRepresentationsOmitSensitiveValues() {
        val code = "012345"
        val password = "Sensitive7🌿"
        val raw = """{"resetToken":"$token"}"""
        val values = listOf(
            MobileForgotPasswordRequest(email),
            MobileVerifyCodeRequest(email, code),
            MobileResetPasswordRequest(token, password, password),
            MobilePasswordRecoveryResponse(false, email),
            MobileVerifyCodeResponse(true, email, token),
            MobilePasswordRecoveryResult.CodeVerified(token),
            MobilePasswordRecoveryApi.HttpResponse(200, raw),
            MobileRecoveryApiResult.Http(200, raw)
        )
        for (value in values) {
            for (sensitive in listOf(email, code, token, password, raw)) {
                assertFalse(value.toString().contains(sensitive))
            }
        }
    }
}
