package com.ecosuma.app.mobile.data

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MobileAuthDtosTest {
    @Test
    fun deserializesAndMapsPopulatedFields() {
        val user = decodeUser(
            ""","telefono":"5550100","colonia":"Centro","avatarUrl":"https://example.invalid/avatar.png","fechaActualizacion":"2026-11-30T12:00:00Z""""
        ).toDomain()

        assertEquals(3_000_000_000L, user.id)
        assertEquals("5550100", user.telefono)
        assertEquals("Centro", user.colonia)
        assertEquals("https://example.invalid/avatar.png", user.avatarUrl)
        assertEquals("2026-11-30T12:00:00Z", user.fechaActualizacion)
    }

    @Test
    fun deserializesAndMapsExplicitNullFields() {
        assertOptionalFieldsAreNull(
            decodeUser(""","telefono":null,"colonia":null,"avatarUrl":null,"fechaActualizacion":null""")
        )
    }

    @Test
    fun deserializesAndMapsOmittedFields() {
        assertOptionalFieldsAreNull(decodeUser(""))
    }

    private fun assertOptionalFieldsAreNull(dto: MobileUserDto) {
        val user = dto.toDomain()
        assertNull(user.telefono)
        assertNull(user.colonia)
        assertNull(user.avatarUrl)
        assertNull(user.fechaActualizacion)
    }

    private fun decodeUser(optionalFields: String): MobileUserDto {
        val json = """
            {
              "success": true,
              "message": "Test",
              "token": "test-token",
              "user": {
                "id": 3000000000,
                "fullName": "Test User",
                "email": "test@example.invalid",
                "role": "CIUDADANO",
                "nombre": "Test",
                "apellido": "User"$optionalFields
              }
            }
        """.trimIndent()
        return requireNotNull(Json.decodeFromString<MobileLoginResponseDto>(json).user)
    }
}
