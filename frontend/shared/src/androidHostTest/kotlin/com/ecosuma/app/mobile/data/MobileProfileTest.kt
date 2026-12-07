package com.ecosuma.app.mobile.data

import com.ecosuma.app.BASE_URL
import com.ecosuma.app.mobile.domain.AccessoryCategory
import com.ecosuma.app.mobile.domain.EcoPersonajeCatalog
import com.ecosuma.app.mobile.domain.MobileCustomization
import com.ecosuma.app.mobile.domain.MobilePasswordRecoveryValidation
import com.ecosuma.app.mobile.domain.MobileProfileUseCase
import com.ecosuma.app.mobile.domain.validateProfileFields
import com.ecosuma.app.mobile.ui.CustomizationSync
import com.ecosuma.app.mobile.ui.MobileProfileViewModel
import io.ktor.http.HttpMethod
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ACK = """{"success":true,"message":"Guardado"}"""

private fun profileJson(owner: Long = CITIZEN_ID) = """
    {"id":$owner,"nombre":"Ana","apellido":"Torres","fullName":"Ana Torres","email":"citizen@example.invalid",
    "telefono":null,"role":"CIUDADANO","fechaRegistro":"2026-10-25T09:30:00Z","colonia":"Centro"}
""".trimIndent()

private fun customizationJson(
    revision: Long = 0, character: String = "tortuga", name: String = "null",
    equipment: String = "[]", outfit: String = "null"
) = """{"personajeId":"$character","nombre":$name,"tonoId":"natural","fondoId":"bosque",
       "equipadoIds":$equipment,"conjuntoId":$outfit,"revision":$revision}"""

private class ProfileFixture(
    respond: suspend (Request) -> MobileProfileApi.HttpResponse
) : AutoCloseable {
    data class Request(val path: String, val method: HttpMethod, val body: String?)
    private val sessionsFixture = MobileFeatureFixture()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val sessions get() = sessionsFixture.sessions
    val session = sessionsFixture.signIn()
    val requests = mutableListOf<Request>()
    private val api = MobileProfileApi(send = {
        val request = Request(it.url.build().toString().removePrefix(BASE_URL), it.method, it.body as? String)
        requests += request
        respond(request)
    })
    val repository = MobileProfileRepository(api, sessions)
    val model = MobileProfileViewModel(MobileProfileUseCase(repository, session), sessions, session, scope = scope)

    fun switchAccount() = sessionsFixture.signIn(CITIZEN_ID + 1)

    override fun close() {
        sessionsFixture.close()
        scope.cancel()
        api.close()
    }
}

class MobileProfileTest {
    @Test
    fun exactProfileContractAndNullEditingSemantics(): Unit = runBlocking {
        ProfileFixture { request ->
            MobileProfileApi.HttpResponse(200, if (request.method == HttpMethod.Get) profileJson() else ACK)
        }.use { fixture ->
            val profile = assertIs<MobileCitizenResult.Success<*>>(fixture.repository.getProfile(fixture.session))
            assertEquals("Ana Torres", (profile.value as com.ecosuma.app.mobile.domain.MobileUserProfile).fullName)
            assertIs<MobileCitizenResult.Success<*>>(
                fixture.repository.updateProfile(fixture.session, " Ana ", " Torres ", " ", null)
            )
            val body = Json.parseToJsonElement(assertNotNull(fixture.requests.last().body)).jsonObject
            assertEquals(setOf("nombre", "apellido"), body.keys)
            assertEquals("Ana", body.getValue("nombre").jsonPrimitive.content)
            assertNotNull(validateProfileFields("a".repeat(101), "Torres", "", ""))
            assertNotNull(validateProfileFields("Ana", "Torres", "١٢٣٤٥٦٧٨٩٠", ""))
            assertNotNull(validateProfileFields("Ana", "Torres", "", "", "Centro"))
            assertNull(validateProfileFields("Ana", "Torres", "+521234567890", "a".repeat(150)))
            assertNotNull(validateProfileFields("Ana", "Torres", "", "a".repeat(151)))
        }
    }

    @Test
    fun acknowledgedProfileUpdatesVisibleStateAndReloadsCanonicalData() {
        var server = profileJson()
        ProfileFixture { request ->
            if (request.method == HttpMethod.Put) {
                server = server.replace("Ana", "Brenda").replace("Centro", "Sur")
                MobileProfileApi.HttpResponse(200, ACK)
            } else MobileProfileApi.HttpResponse(200, server)
        }.use { fixture ->
            val model = fixture.model
            model.loadProfile()
            model.loadProfile()
            var saved = false
            model.saveProfile("Brenda", "Torres", null, "Sur") { saved = true }
            assertTrue(saved)
            assertEquals("Brenda Torres", model.state.value.profile.content?.fullName)
            assertEquals("Sur", model.state.value.profile.content?.colonia)
            assertEquals(listOf(HttpMethod.Get, HttpMethod.Put, HttpMethod.Get), fixture.requests.map { it.method })
        }
    }

    @Test
    fun passwordRulesPreserveExactBytesAndRequireAConfirmedAcknowledgement(): Unit = runBlocking {
        val value = " Aa1   x "
        assertTrue(MobilePasswordRecoveryValidation.validatePassword(value, value).isValid)
        assertFalse(MobilePasswordRecoveryValidation.validatePassword(value, value.trim()).isValid)
        val max = "Aa1" + "é".repeat(34) + "a"
        assertTrue(MobilePasswordRecoveryValidation.validatePassword(max, max).isValid)
        assertFalse(MobilePasswordRecoveryValidation.validatePassword(max + "a", max + "a").isValid)
        var response = MobileProfileApi.HttpResponse(200, """{"success":false,"message":"Sin confirmación"}""")
        ProfileFixture { response }.use { fixture ->
            val model = fixture.model
            model.changePassword(" anterior ", value, value)
            assertNotNull(fixture.sessions.credentialsForRequest())
            assertFalse(model.state.value.passwordChanged)
            val body = Json.parseToJsonElement(assertNotNull(fixture.requests.single().body)).jsonObject
            assertEquals(" anterior ", body.getValue("passwordActual").jsonPrimitive.content)
            assertEquals(value, body.getValue("nuevaPassword").jsonPrimitive.content)
            assertEquals(value, body.getValue("confirmarPassword").jsonPrimitive.content)
            assertEquals("/api/perfil/password", fixture.requests.single().path)
            response = MobileProfileApi.HttpResponse(200, ACK)
            model.changePassword(" anterior ", value, value)
            assertNull(fixture.sessions.credentialsForRequest())
            assertNull(model.state.value.passwordMessage)
        }
    }

    @Test
    fun catalogIsCompleteAndEquipmentAndOutfitsAreIndependent() {
        val c = EcoPersonajeCatalog
        assertEquals(listOf("tortuga", "mapache", "zorro", "ajolote", "conejo", "oso", "panda", "abeja", "buho", "capibara", "ardilla", "rana"),
            c.CHARACTERS.map { it.id })
        assertEquals(listOf(4, 3, 10, 8), AccessoryCategory.entries.map { category -> c.ACCESSORIES.count { it.category == category } })
        assertEquals(25, c.ACCESSORIES.map { it.id }.toSet().size)
        assertEquals(10, c.BACKGROUNDS.map { it.id }.toSet().size)
        assertEquals(3, c.TONES.map { it.id }.toSet().size)
        assertEquals(6, c.OUTFITS.map { it.id }.toSet().size)
        assertEquals(15, c.ACTIONS.map { it.id }.toSet().size)
        assertEquals(listOf("mochila", "sombrero", "lentes", "botella"), c.applyOutfit("explorador"))
        assertFalse(c.isEquipmentValid(listOf("sombrero", "gorra")))
        assertFalse(c.isEquipmentValid(listOf("pala", "pala")))
        assertFalse(c.isEquipmentValid(listOf("inexistente")))
        assertFalse(c.isEquipmentValid(listOf("gorra", "lentes", "bata", "pala", "libro")))
        assertTrue(c.isEquipmentValid(listOf("gorra", "lentes", "bata", "pala")))
        assertFalse(c.isCharacterValid(" Tortuga "))
        assertTrue(c.actionAvailable("regar", MobileCustomization(equippedIds = listOf("regadera"))))
        assertFalse(c.actionAvailable("regar", MobileCustomization()))
        val mismatched = customizationJson(equipment = """["libro"]""", outfit = """"explorador"""")
        val saved = assertNotNull(Json.decodeFromString<MobileCustomizationDto>(mismatched).toDomainOrNull())
        assertEquals(listOf("libro"), saved.equippedIds)
        assertEquals("explorador", saved.outfitId)
    }

    @Test
    fun defaultCustomizationAndUnicodeValidationMatchTheResponse() {
        assertEquals(EcoPersonajeCatalog.DEFAULT_CUSTOMIZATION,
            Json.decodeFromString<MobileCustomizationDto>(customizationJson()).toDomainOrNull())
        val unicode = "🌱".repeat(28)
        assertNotNull(Json.decodeFromString<MobileCustomizationDto>(customizationJson(name = "\"$unicode\"")).toDomainOrNull())
        assertNull(Json.decodeFromString<MobileCustomizationDto>(customizationJson(name = "\"$unicode🌱\"")).toDomainOrNull())
        for (body in listOf(
            customizationJson(character = "inexistente"), customizationJson(revision = -1),
            customizationJson(equipment = """["gorra","casco"]"""), customizationJson(outfit = """"inexistente"""")
        )) {
            assertNull(Json.decodeFromString<MobileCustomizationDto>(body).toDomainOrNull())
        }
    }

    @Test
    fun draftAndWardrobeOnlyPersistWhenSavedAndResetKeepsRevision() {
        var response = customizationJson(7, "rana")
        ProfileFixture { request ->
            if (request.method == HttpMethod.Put) response = customizationJson(8)
            MobileProfileApi.HttpResponse(200, response)
        }.use { fixture ->
            val vm = fixture.model
            vm.loadCustomization()
            vm.beginWardrobe()
            vm.equip(AccessoryCategory.Head, "gorra")
            vm.equip(AccessoryCategory.Head, "sombrero")
            assertEquals(listOf("sombrero"), vm.state.value.draft?.equippedIds)
            assertEquals(emptyList(), vm.state.value.customization.content?.equippedIds)
            vm.endWardrobe()
            assertEquals(emptyList(), vm.state.value.draft?.equippedIds)
            vm.restoreDefaults()
            assertEquals(7L, vm.state.value.draft?.revision)
            assertEquals(1, fixture.requests.size)
            vm.saveCustomization()
            val body = Json.parseToJsonElement(assertNotNull(fixture.requests.last().body)).jsonObject
            assertEquals("7", body.getValue("revisionEsperada").jsonPrimitive.content)
            assertFalse("revision" in body)
            assertEquals(JsonNull, body.getValue("nombre"))
            assertEquals(8L, vm.state.value.customization.content?.revision)
        }
    }

    @Test
    fun conflictPreservesDraftAndRequiresExplicitConfirmationAgainstNewRevision() {
        var saved = customizationJson(2)
        var writes = 0
        ProfileFixture { request ->
            if (request.method == HttpMethod.Get) MobileProfileApi.HttpResponse(200, saved)
            else if (++writes == 1) {
                saved = customizationJson(3, "rana")
                MobileProfileApi.HttpResponse(409)
            } else MobileProfileApi.HttpResponse(200, customizationJson(4, "conejo"))
        }.use { fixture ->
            val vm = fixture.model
            vm.loadCustomization()
            vm.edit { it.copy(characterId = "conejo") }
            vm.saveCustomization()
            assertEquals(CustomizationSync.ReviewConflict, vm.state.value.customizationSync)
            assertEquals("rana", vm.state.value.customization.content?.characterId)
            assertEquals("conejo", vm.state.value.draft?.characterId)
            vm.saveCustomization()
            assertEquals(1, writes)
            vm.saveCustomization(confirmReviewed = true)
            assertEquals(2, writes)
            val body = Json.parseToJsonElement(assertNotNull(fixture.requests.last().body)).jsonObject
            assertEquals("3", body.getValue("revisionEsperada").jsonPrimitive.content)
            assertEquals(4L, vm.state.value.customization.content?.revision)
        }
    }

    @Test
    fun uncertainSaveBlocksAnotherPutUntilGetAndConfirmsMatchedRevision() {
        var saved = customizationJson(2)
        var checkingFails = false
        ProfileFixture { request ->
            if (request.method == HttpMethod.Put) {
                saved = customizationJson(3, "panda")
                checkingFails = true
                throw IOException()
            }
            if (checkingFails) MobileProfileApi.HttpResponse(503)
            else MobileProfileApi.HttpResponse(200, saved)
        }.use { fixture ->
            val vm = fixture.model
            vm.loadCustomization()
            vm.edit { it.copy(characterId = "panda") }
            vm.saveCustomization()
            assertEquals(CustomizationSync.CheckingSave, vm.state.value.customizationSync)
            assertEquals("tortuga", vm.state.value.customization.content?.characterId)
            vm.saveCustomization(confirmReviewed = true)
            assertEquals(1, fixture.requests.count { it.method == HttpMethod.Put })
            checkingFails = false
            vm.loadCustomization(force = true)
            assertEquals(CustomizationSync.Ready, vm.state.value.customizationSync)
            assertEquals("panda", vm.state.value.customization.content?.characterId)
            assertEquals(3L, vm.state.value.draft?.revision)
        }
    }

    @Test
    fun oldAccountStateIsClearedAndLateResponseCannotRepopulateIt() {
        val delayed = CompletableDeferred<MobileProfileApi.HttpResponse>()
        ProfileFixture { request ->
            if (request.path.endsWith("/personalizacion")) MobileProfileApi.HttpResponse(200, customizationJson())
            else delayed.await()
        }.use { fixture ->
            val vm = fixture.model
            vm.loadCustomization()
            vm.edit { it.copy(name = "Privado") }
            vm.loadProfile()
            assertTrue(vm.state.value.profile.loading)
            fixture.switchAccount()
            delayed.complete(MobileProfileApi.HttpResponse(200, profileJson()))
            assertNull(vm.state.value.draft)
            assertNull(vm.state.value.profile.content)
            assertNull(vm.state.value.customization.content)
        }
    }
}
