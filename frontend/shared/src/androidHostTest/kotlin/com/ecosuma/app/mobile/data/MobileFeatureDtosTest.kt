package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.domain.MobileCampaignStatus
import com.ecosuma.app.mobile.domain.MobileDonationStatus
import com.ecosuma.app.mobile.domain.MobileDonationUnit
import com.ecosuma.app.mobile.domain.MobileRedemptionStatus
import com.ecosuma.app.mobile.domain.MobileWorkshopModality
import com.ecosuma.app.mobile.domain.MobileWorkshopStatus
import java.math.BigDecimal
import java.time.Instant
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MobileFeatureDtosTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun deserializesBenefitDtoAndMapsToDomain() {
        val domain = assertNotNull(json.decodeFromString<MobileBenefitDto>(benefitJson(stock = 15)).toDomainOrNull())
        assertEquals(10L, domain.id)
        assertEquals("Bolsa Ecológica", domain.name)
        assertEquals("Bolsa de tela de algodón", domain.description)
        assertEquals(BigDecimal("50.25"), domain.pointsRequired)
        assertEquals(15, domain.stock)
        assertTrue(domain.available)
    }

    @Test
    fun rejectsInvalidBenefit() {
        assertNull(json.decodeFromString<MobileBenefitDto>(benefitJson(id = 0, name = "")).toDomainOrNull())
        assertFailsWith<SerializationException> {
            json.decodeFromString<MobileBenefitDto>("""{"id":10,"nombre":"Bolsa"}""")
        }
    }

    @Test
    fun deserializesRedemptionDtoAndMapsStatus() {
        val domain = assertNotNull(json.decodeFromString<MobileRedemptionDto>(redemptionJson()).toDomainOrNull())
        assertEquals(101L, domain.id)
        assertEquals(10L, domain.benefitId)
        assertEquals("Bolsa Ecológica", domain.benefitName)
        assertEquals(BigDecimal("50.25"), domain.pointsUsed)
        assertEquals(MobileRedemptionStatus.Confirmed, domain.status)
        assertEquals(CITIZEN_ID, domain.citizenId)
        assertEquals(FEATURE_DATE, domain.confirmationDate)
        assertNull(domain.cancellationDate)
        assertNull(json.decodeFromString<MobileRedemptionDto>(redemptionJson(status = "VALIDADO")).toDomainOrNull())
        assertFailsWith<SerializationException> {
            json.decodeFromString<MobileRedemptionDto>(redemptionJson().replace("beneficioId", "idBeneficio"))
        }
        assertEquals(MobileRedemptionStatus.Pending,
            json.decodeFromString<MobileRedemptionDto>(redemptionJson(status = "PENDIENTE")).toDomainOrNull()?.status)
    }

    @Test
    fun deserializesWorkshopDtoAndMapsModalityAndStatus() {
        val domain = assertNotNull(json.decodeFromString<MobileWorkshopDto>(workshopJson(5)).toDomainOrNull())
        assertEquals(5L, domain.id)
        assertEquals("Composta Casera", domain.title)
        assertEquals(MobileWorkshopModality.InPerson, domain.modality)
        assertEquals(MobileWorkshopStatus.Upcoming, domain.status)
        assertEquals("https://forms.gle/abc", domain.registrationUrl)
        assertEquals(30, domain.capacity)
    }

    @Test
    fun validatesWorkshopUriAndUpcomingDate() {
        val upcoming = assertNotNull(json.decodeFromString<MobileWorkshopDto>(workshopJson()).toDomainOrNull())
        val start = Instant.parse(FEATURE_DATE).toEpochMilli()
        assertEquals(upcoming.registrationUrl, upcoming.registrationLink(start - 1))
        assertNull(upcoming.registrationLink(start))
        assertNull(upcoming.copy(status = MobileWorkshopStatus.InProgress).registrationLink(start - 1))
        assertNull(upcoming.copy(status = MobileWorkshopStatus.Canceled).registrationLink(start - 1))
        assertNull(upcoming.copy(startDate = "2026-13-32T14:00:00Z").registrationLink(start - 1))
        for (url in listOf("https://", "https:///path", "https://bad_host.test", "https://good.test@other.test", "http://forms.gle/id")) {
            assertNull(upcoming.copy(registrationUrl = url).registrationLink(start - 1), url)
        }
    }

    @Test
    fun deserializesCampaignDtoAndMapsGoalAndDonationsFlag() {
        val domain = assertNotNull(json.decodeFromString<MobileCampaignDto>(campaignJson(8)).toDomainOrNull())
        assertEquals(8L, domain.id)
        assertEquals("Reforestación", domain.title)
        assertEquals("Plantar 1000 árboles", domain.environmentalGoal)
        assertTrue(domain.allowsDonations)
        assertEquals(MobileCampaignStatus.Active, domain.status)
        assertEquals("https://ecosuma.example.invalid/foto.jpg", domain.imageUrl)
        assertEquals("Centro Norte", domain.location)
        assertEquals(MobileCampaignStatus.Canceled,
            json.decodeFromString<MobileCampaignDto>(campaignJson(status = "CANCELADA")).toDomainOrNull()?.status)
        assertNull(json.decodeFromString<MobileCampaignDto>(campaignJson(status = "PROXIMA")).toDomainOrNull())
    }

    @Test
    fun deserializesDonationTypeAndDonationDto() {
        val type = assertNotNull(json.decodeFromString<MobileDonationTypeDto>(typeJson(3, "Ropa y Textiles", "KG")).toDomainOrNull())
        assertEquals(3L, type.id)
        assertEquals(MobileDonationUnit.Kg, type.unit)
        val dto = json.decodeFromString<MobileDonationDto>(donationJson(id = 50, type = 3, unit = "KG", quantity = "12.50"))
        val donation = assertNotNull(dto.toDomainOrNull())
        assertEquals(50L, donation.id)
        assertEquals(BigDecimal("12.50"), donation.quantity)
        assertEquals(MobileDonationUnit.Kg, donation.unit)
        assertEquals(MobileDonationStatus.Pending, donation.status)
        assertEquals(CITIZEN_ID, donation.citizenId)
        assertNull(donation.applied)
    }
}
