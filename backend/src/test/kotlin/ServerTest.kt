package com.ecosuma

import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class ServerTest {
    @Test
    fun `test root endpoint`() = testApplication {
        configure()
        assertEquals(HttpStatusCode.OK, client.get("/").status)
    }

    @Test
    fun `catalogos pendientes no se publican`() = testApplication {
        configure()
        for (path in listOf("/api/centros-acopio", "/api/centros-acopio/cercanos", "/api/materiales")) {
            assertEquals(HttpStatusCode.NotFound, client.get(path).status)
        }
    }
}
