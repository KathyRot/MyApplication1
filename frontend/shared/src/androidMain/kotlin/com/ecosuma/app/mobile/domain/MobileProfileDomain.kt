package com.ecosuma.app.mobile.domain

internal data class MobileUserProfile(
    val id: Long,
    val firstName: String,
    val lastName: String,
    val fullName: String,
    val email: String,
    val phone: String?,
    val role: String,
    val registrationDate: String?,
    val colonia: String?,
    val avatarUrl: String?,
    val updatedAt: String?
)

internal fun validateProfileFields(
    firstName: String,
    lastName: String,
    phone: String,
    colonia: String,
    currentColonia: String? = null
): String? = when {
    firstName.trim().length !in 1..100 || lastName.trim().length !in 1..100 ->
        "Ingresa nombre y apellido de hasta 100 caracteres."
    phone.isNotBlank() && !Regex("\\+?[0-9]{10,15}").matches(phone.trim()) ->
        "Ingresa un teléfono de 10 a 15 dígitos, con prefijo + si corresponde."
    colonia.trim().length > 150 -> "La colonia admite hasta 150 caracteres."
    colonia.isBlank() && !currentColonia.isNullOrBlank() -> "Ingresa una colonia para cambiar la registrada."
    else -> null
}

internal data class MobileCustomization(
    val characterId: String = "tortuga",
    val name: String? = null,
    val toneId: String = "natural",
    val backgroundId: String = "bosque",
    val equippedIds: List<String> = emptyList(),
    val outfitId: String? = null,
    val revision: Long = 0
)

internal enum class AccessoryCategory(val label: String) {
    Head("Cabeza"),
    Face("Rostro"),
    Clothing("Ropa y equipo"),
    Object("Objetos")
}

internal data class CharacterItem(val id: String, val name: String, val baseColorHex: String, val isDefault: Boolean = false)
internal data class AccessoryItem(val id: String, val name: String, val category: AccessoryCategory)
internal data class BackgroundItem(val id: String, val name: String, val colorHex: String, val isDefault: Boolean = false)
internal data class OutfitItem(val id: String, val name: String, val equippedIds: List<String>)
internal data class ToneItem(val id: String, val name: String)
internal data class VisualActionItem(val id: String, val name: String)

internal object EcoPersonajeCatalog {
    val CHARACTERS = listOf(
        CharacterItem("tortuga", "Tortuga", "#80AA70", isDefault = true),
        CharacterItem("mapache", "Mapache", "#9AA6A1"),
        CharacterItem("zorro", "Zorro", "#D57942"),
        CharacterItem("ajolote", "Ajolote", "#E79AAB"),
        CharacterItem("conejo", "Conejo", "#CCB58E"),
        CharacterItem("oso", "Oso", "#AD7956"),
        CharacterItem("panda", "Panda", "#F0ECE0"),
        CharacterItem("abeja", "Abeja", "#EDBC52"),
        CharacterItem("buho", "Búho", "#B68462"),
        CharacterItem("capibara", "Capibara", "#B7825F"),
        CharacterItem("ardilla", "Ardilla", "#BD6840"),
        CharacterItem("rana", "Rana", "#82A865")
    )

    val ACCESSORIES = listOf(
        // Cabeza
        AccessoryItem("sombrero", "Sombrero", AccessoryCategory.Head),
        AccessoryItem("gorra", "Gorra", AccessoryCategory.Head),
        AccessoryItem("corona", "Corona de flores", AccessoryCategory.Head),
        AccessoryItem("casco", "Casco", AccessoryCategory.Head),

        // Rostro
        AccessoryItem("lentes", "Lentes", AccessoryCategory.Face),
        AccessoryItem("sol", "Lentes de sol", AccessoryCategory.Face),
        AccessoryItem("proteccion", "Gafas de protección", AccessoryCategory.Face),

        // Ropa y equipo
        AccessoryItem("bufanda", "Bufanda", AccessoryCategory.Clothing),
        AccessoryItem("mochila", "Mochila", AccessoryCategory.Clothing),
        AccessoryItem("camiseta", "Camiseta", AccessoryCategory.Clothing),
        AccessoryItem("guantes", "Guantes", AccessoryCategory.Clothing),
        AccessoryItem("chaleco", "Chaleco", AccessoryCategory.Clothing),
        AccessoryItem("overol", "Overol", AccessoryCategory.Clothing),
        AccessoryItem("capa", "Capa", AccessoryCategory.Clothing),
        AccessoryItem("bata", "Bata", AccessoryCategory.Clothing),
        AccessoryItem("uniforme", "Uniforme ambiental", AccessoryCategory.Clothing),
        AccessoryItem("distintivo", "Distintivo ecológico", AccessoryCategory.Clothing),

        // Objetos
        AccessoryItem("regadera", "Regadera", AccessoryCategory.Object),
        AccessoryItem("planta", "Planta", AccessoryCategory.Object),
        AccessoryItem("flor", "Flor", AccessoryCategory.Object),
        AccessoryItem("bolsa", "Bolsa reutilizable", AccessoryCategory.Object),
        AccessoryItem("contenedor", "Contenedor", AccessoryCategory.Object),
        AccessoryItem("botella", "Botella reutilizable", AccessoryCategory.Object),
        AccessoryItem("pala", "Pala de jardín", AccessoryCategory.Object),
        AccessoryItem("libro", "Libro", AccessoryCategory.Object)
    )

    val BACKGROUNDS = listOf(
        BackgroundItem("bosque", "Bosque", "#E7EFDC", isDefault = true),
        BackgroundItem("arena", "Beige", "#F5E8CE"),
        BackgroundItem("cielo", "Azul pastel", "#DCECF3"),
        BackgroundItem("lavanda", "Lavanda", "#ECE3F3"),
        BackgroundItem("jardin", "Jardín", "#F0EABF"),
        BackgroundItem("huerto", "Huerto", "#DFD6B2"),
        BackgroundItem("reciclaje", "Centro de reciclaje", "#BFDCCE"),
        BackgroundItem("paisaje", "Paisaje natural", "#C9E5E4"),
        BackgroundItem("pastel", "Verde pastel", "#CEE2BD"),
        BackgroundItem("rosa", "Rosa pastel", "#F2DCE4")
    )

    val OUTFITS = listOf(
        OutfitItem("jardinero", "Jardinero", listOf("sombrero", "overol", "regadera")),
        OutfitItem("reciclador", "Reciclador", listOf("gorra", "chaleco", "contenedor")),
        OutfitItem("explorador", "Explorador", listOf("mochila", "sombrero", "lentes", "botella")),
        OutfitItem("cientifico", "Científico", listOf("bata", "proteccion", "libro")),
        OutfitItem("ecoheroe", "EcoHéroe", listOf("capa", "sol", "contenedor")),
        OutfitItem("naturalista", "Naturalista", listOf("corona", "bufanda", "flor"))
    )

    val TONES = listOf(
        ToneItem("natural", "Natural"),
        ToneItem("calido", "Luz cálida"),
        ToneItem("frio", "Luz fría")
    )

    val ACTIONS = listOf(
        VisualActionItem("saludo", "Saludo"),
        VisualActionItem("respirar", "Respiración"),
        VisualActionItem("parpadeo", "Parpadeo"),
        VisualActionItem("orejas", "Orejas o apéndices"),
        VisualActionItem("cola", "Cola"),
        VisualActionItem("alas", "Alas"),
        VisualActionItem("alegre", "Celebración"),
        VisualActionItem("salto", "Salto"),
        VisualActionItem("baile", "Baile"),
        VisualActionItem("inclinar", "Inclinación"),
        VisualActionItem("sorpresa", "Sorpresa"),
        VisualActionItem("descanso", "Descanso"),
        VisualActionItem("objetos", "Mover objeto"),
        VisualActionItem("regar", "Regar plantas"),
        VisualActionItem("reciclar", "Reciclar")
    )

    val DEFAULT_CUSTOMIZATION = MobileCustomization(
        characterId = "tortuga",
        name = null,
        toneId = "natural",
        backgroundId = "bosque",
        equippedIds = emptyList(),
        outfitId = null,
        revision = 0
    )

    private val ACCESSORY_MAP = ACCESSORIES.associateBy { it.id }
    private val CHARACTER_MAP = CHARACTERS.associateBy { it.id }
    private val BACKGROUND_MAP = BACKGROUNDS.associateBy { it.id }
    private val TONE_MAP = TONES.associateBy { it.id }
    private val OUTFIT_MAP = OUTFITS.associateBy { it.id }

    fun isCharacterValid(id: String): Boolean = id in CHARACTER_MAP
    fun isBackgroundValid(id: String): Boolean = id in BACKGROUND_MAP
    fun isToneValid(id: String): Boolean = id in TONE_MAP
    fun isOutfitValid(id: String): Boolean = id in OUTFIT_MAP

    fun accessoryCategory(id: String): AccessoryCategory? = ACCESSORY_MAP[id]?.category

    fun isEquipmentValid(ids: List<String>): Boolean {
        val categories = ids.map(::accessoryCategory)
        return ids.size <= AccessoryCategory.entries.size &&
            categories.none { it == null } && categories.distinct().size == ids.size
    }

    fun applyOutfit(outfitId: String): List<String> = OUTFIT_MAP[outfitId]?.equippedIds.orEmpty()

    fun actionAvailable(id: String, customization: MobileCustomization): Boolean = when (id) {
        "orejas" -> customization.characterId in setOf("mapache", "ajolote", "conejo", "abeja", "ardilla")
        "cola" -> customization.characterId in setOf("zorro", "mapache", "ardilla")
        "alas" -> customization.characterId in setOf("abeja", "buho")
        "regar" -> "regadera" in customization.equippedIds
        "reciclar" -> "contenedor" in customization.equippedIds
        else -> ACTIONS.any { it.id == id }
    }
}
