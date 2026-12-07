package com.ecosuma.app.mobile.screens

import android.content.res.Resources
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.Xml
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.ecosuma.app.mobile.domain.EcoPersonajeCatalog
import com.ecosuma.app.mobile.domain.MobileCustomization
import com.example.myapplication1.shared.R
import kotlin.math.PI
import kotlin.math.sin
import org.xmlpull.v1.XmlPullParser

internal data class EcoActionPlayback(val id: String, val sequence: Int)

@Composable
internal fun MobileEcoPersonajeArt(
    customization: MobileCustomization,
    modifier: Modifier,
    playback: EcoActionPlayback? = null,
    reducedMotion: Boolean = false,
    decorative: Boolean = false
) {
    val resources = LocalContext.current.resources
    val art = remember(resources) { EcoArt.get(resources) }
    val progress = remember(playback) { Animatable(1f) }
    LaunchedEffect(playback, reducedMotion) {
        if (playback != null && !reducedMotion) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(1600, easing = LinearEasing))
        }
    }
    val character = EcoPersonajeCatalog.CHARACTERS.first { it.id == customization.characterId }
    val label = customization.name?.takeIf(String::isNotBlank)?.let { "${character.name}, $it" } ?: character.name
    val semantics = if (decorative) Modifier else Modifier.semantics {
        role = Role.Image
        contentDescription = "EcoPersonaje. $label"
    }
    Canvas(modifier.then(semantics)) {
        drawIntoCanvas { target ->
            val scale = size.minDimension / 120f
            val canvas = target.nativeCanvas
            canvas.saved {
                translate((size.width - 120f * scale) / 2, (size.height - 120f * scale) / 2)
                scale(scale, scale)
                art.character(this, customization, Motion(playback?.id, if (reducedMotion) 1f else progress.value))
            }
        }
    }
}

@Composable
internal fun MobileEcoAccessoryArt(id: String, modifier: Modifier) {
    val resources = LocalContext.current.resources
    val art = remember(resources) { EcoArt.get(resources) }
    Canvas(modifier) {
        drawIntoCanvas {
            val bounds = when (id) {
                "mochila", "planta", "flor", "contenedor", "botella", "libro" -> RectF(72f, 61f, 118f, 107f)
                "bolsa", "regadera", "pala" -> RectF(3f, 60f, 51f, 108f)
                "sombrero", "gorra", "corona", "casco", "lentes", "sol", "proteccion" -> RectF(26f, 15f, 98f, 67f)
                else -> RectF(20f, 66f, 100f, 110f)
            }
            val scale = minOf(size.width / bounds.width(), size.height / bounds.height())
            it.nativeCanvas.saved {
                translate((size.width - bounds.width() * scale) / 2, (size.height - bounds.height() * scale) / 2)
                scale(scale, scale)
                translate(-bounds.left, -bounds.top)
                art.draw(this, "accessory", id)
            }
        }
    }
}

private class EcoArt(
    private val layers: Map<Pair<String, String>, ArtNode>,
    private val anchors: Map<String, Map<String, Anchor>>
) {
    private val paints = Paint(Paint.ANTI_ALIAS_FLAG)

    fun character(canvas: AndroidCanvas, value: MobileCustomization, motion: Motion) {
        val background = EcoPersonajeCatalog.BACKGROUNDS.first { it.id == value.backgroundId }
        val color = AndroidColor.parseColor(background.colorHex)
        paints.color = color
        paints.style = Paint.Style.FILL
        paints.colorFilter = null
        canvas.drawCircle(60f, 60f, 57f, paints)
        draw(canvas, "scene", "background", value = value)
        val behind = value.equippedIds.filter { it == "mochila" || it == "capa" }
        canvas.saved {
            motion.rig(this)
            behind.forEach { accessory(this, value, it, motion) }
            draw(this, "species", value.characterId, value, motion, tones[value.toneId])
            (value.equippedIds - behind.toSet()).forEach { accessory(this, value, it, motion) }
        }
        if (motion.active("alegre")) draw(canvas, "scene", "celebration", value, motion)
    }

    private fun accessory(canvas: AndroidCanvas, value: MobileCustomization, id: String, motion: Motion) {
        val anchor = when (id) {
            "sombrero", "gorra", "corona", "casco" -> "sombrero"
            "lentes", "sol", "proteccion" -> "gafas"
            "mochila", "capa" -> "espalda"
            "bolsa", "regadera", "pala" -> "agarre-i"
            "botella", "libro", "planta", "flor", "contenedor" -> "agarre-d"
            else -> "traje"
        }
        val (x, y) = when (anchor) {
            "sombrero" -> 60f to 39f
            "gafas" -> 60f to 54f
            "espalda" -> 60f to 84f
            "agarre-i" -> 35f to 90f
            "agarre-d" -> 94f to 91f
            else -> 60f to if (id == "guantes") 91f else 88f
        }
        canvas.saved {
            if (anchor == "sombrero" || anchor == "gafas") motion.head(this)
            anchors[value.characterId]?.get(anchor)?.apply(this, x, y)
            val garment = id == "camiseta" || id == "overol" || id == "chaleco" || id == "bata" || id == "uniforme"
            if (garment) draw(this, "clothing", "$id/${value.characterId}", value, motion)
            else draw(this, "accessory", id, value, motion)
            if (id == "regadera" && motion.active("regar")) draw(this, "scene", "water", value, motion)
            if (id == "contenedor" && motion.active("reciclar")) draw(this, "scene", "recycle", value, motion)
        }
    }

    fun draw(
        canvas: AndroidCanvas,
        type: String,
        id: String,
        value: MobileCustomization = MobileCustomization(),
        motion: Motion = Motion(null, 1f),
        colorFilter: ColorMatrixColorFilter? = null
    ) {
        layers.getValue(type to id).draw(canvas, paints, value, motion, colorFilter)
    }

    companion object {
        @Volatile private var cached: EcoArt? = null

        fun get(resources: Resources): EcoArt = cached ?: synchronized(this) {
            cached ?: resources.openRawResource(R.raw.eco_personaje_art).use { stream ->
                val parser = Xml.newPullParser()
                parser.setInput(stream, "UTF-8")
                val layers = mutableMapOf<Pair<String, String>, ArtNode>()
                val anchors = mutableMapOf<String, Map<String, Anchor>>()
                while (parser.next() != XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType != XmlPullParser.START_TAG || parser.depth != 2) continue
                    val type = parser.name
                    val id = requireNotNull(parser.attr("id"))
                    if (type == "anchors") {
                        anchors[id] = (0 until parser.attributeCount).mapNotNull { index ->
                            val name = parser.getAttributeName(index)
                            if (name == "id") null else {
                                val (dx, dy, sx, sy) = parser.getAttributeValue(index).split(' ').map(String::toFloat)
                                name to Anchor(dx, dy, sx, sy)
                            }
                        }.toMap()
                    } else {
                        layers[type to id] = parser.readNode(ArtStyle())
                    }
                }
                EcoArt(layers, anchors).also { cached = it }
            }
        }

        private val tones = mapOf(
            "calido" to ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                1.01f, .2f, .06f, 0f, 0f,
                .09f, .88f, .03f, 0f, 0f,
                .07f, .16f, .73f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            ))),
            "frio" to ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                .8f, -.12f, .32f, 0f, 0f,
                .12f, .98f, -.1f, 0f, 0f,
                -.28f, .38f, .9f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )))
        )
    }
}

private data class Anchor(val dx: Float, val dy: Float, val sx: Float, val sy: Float) {
    fun apply(canvas: AndroidCanvas, x: Float, y: Float) {
        canvas.translate(dx, dy)
        canvas.scale(sx, sy, x, y)
    }
}

private data class ArtStyle(
    val fill: Int? = AndroidColor.BLACK,
    val stroke: Int? = null,
    val width: Float = 1f,
    val opacity: Float = 1f,
    val fillOpacity: Float = 1f,
    val strokeOpacity: Float = 1f,
    val roundCap: Boolean = false,
    val roundJoin: Boolean = false,
    val dash: DashPathEffect? = null
)

private class ArtNode(
    private val path: Path?,
    private val style: ArtStyle,
    private val classes: Set<String>,
    private val rotation: List<Float>?,
    private val children: List<ArtNode>
) {
    private val bounds: RectF = RectF().also { target ->
        path?.computeBounds(target, true)
        children.forEach { target.union(it.bounds) }
    }

    fun draw(
        canvas: AndroidCanvas,
        paint: Paint,
        customization: MobileCustomization,
        motion: Motion,
        colorFilter: ColorMatrixColorFilter?
    ) {
        fun contains(name: String) = name in classes
        if (contains("eco-paisaje-bosque") && customization.backgroundId != "bosque" ||
            contains("eco-paisaje-jardin") && customization.backgroundId != "jardin" ||
            contains("eco-paisaje-huerto") && customization.backgroundId != "huerto" ||
            contains("eco-paisaje-natural") && customization.backgroundId != "paisaje" ||
            contains("eco-sombrero-general") && customization.characterId == "conejo" ||
            contains("eco-sombrero-conejo") && customization.characterId != "conejo"
        ) return
        canvas.saved {
            rotation?.let { (angle, x, y) -> rotate(angle, x, y) }
            motion.node(this, classes, bounds, customization.characterId)
            if (path != null) {
                val effectOpacity = when {
                    contains("eco-avatar-efecto") || contains("eco-personaje-destellos") -> motion.pulse
                    else -> 1f
                }
                paint.colorFilter = colorFilter
                style.fill?.let {
                    paint.style = Paint.Style.FILL
                    paint.color = it
                    paint.alpha = (255 * style.opacity * style.fillOpacity * effectOpacity).toInt()
                    drawPath(path, paint)
                }
                style.stroke?.let {
                    paint.style = Paint.Style.STROKE
                    paint.color = it
                    paint.alpha = (255 * style.opacity * style.strokeOpacity * effectOpacity).toInt()
                    paint.strokeWidth = style.width
                    paint.strokeCap = if (style.roundCap) Paint.Cap.ROUND else Paint.Cap.BUTT
                    paint.strokeJoin = if (style.roundJoin) Paint.Join.ROUND else Paint.Join.MITER
                    paint.pathEffect = style.dash
                    drawPath(path, paint)
                    paint.pathEffect = null
                }
            }
            children.forEach { it.draw(this, paint, customization, motion, colorFilter) }
        }
    }
}

private fun XmlPullParser.attr(name: String): String? = getAttributeValue(null, name)
private fun XmlPullParser.number(name: String, fallback: Float = 0f): Float = attr(name)?.toFloat() ?: fallback
private fun XmlPullParser.color(name: String, fallback: Int?): Int? = when (val value = attr(name)) {
    null -> fallback
    "none" -> null
    else -> AndroidColor.parseColor(value)
}

private fun XmlPullParser.readNode(parent: ArtStyle): ArtNode {
    val style = ArtStyle(
        fill = color("fill", parent.fill),
        stroke = color("stroke", parent.stroke),
        width = number("stroke-width", parent.width),
        opacity = parent.opacity * number("opacity", 1f),
        fillOpacity = number("fill-opacity", parent.fillOpacity),
        strokeOpacity = number("stroke-opacity", parent.strokeOpacity),
        roundCap = attr("stroke-linecap")?.let { it == "round" } ?: parent.roundCap,
        roundJoin = attr("stroke-linejoin")?.let { it == "round" } ?: parent.roundJoin,
        dash = attr("stroke-dasharray")?.let { DashPathEffect(it.split(' ').map(String::toFloat).toFloatArray(), 0f) }
            ?: parent.dash
    )
    val classes = attr("class")?.split(' ')?.toSet().orEmpty()
    val rotation = attr("transform")?.removePrefix("rotate(")?.removeSuffix(")")?.split(' ')?.map(String::toFloat)
    val path = when (name) {
        "path" -> PathParser().parsePathString(requireNotNull(attr("d"))).toPath().asAndroidPath()
        "circle", "ellipse" -> Path().apply {
            val x = number("cx")
            val y = number("cy")
            val rx = number("rx", number("r"))
            val ry = number("ry", number("r"))
            addOval(x - rx, y - ry, x + rx, y + ry, Path.Direction.CW)
        }
        "rect" -> Path().apply {
            val x = number("x")
            val y = number("y")
            val radius = number("rx")
            addRoundRect(x, y, x + number("width"), y + number("height"), radius, radius, Path.Direction.CW)
        }
        else -> null
    }
    val children = mutableListOf<ArtNode>()
    while (next() != XmlPullParser.END_TAG) {
        if (eventType == XmlPullParser.START_TAG) children += readNode(style)
        if (eventType == XmlPullParser.END_DOCUMENT) error("Recurso de EcoPersonajes incompleto")
    }
    return ArtNode(path, style, classes, rotation, children)
}

private class Motion(private val action: String?, private val position: Float) {
    val pulse = sin(PI * position).toFloat().coerceIn(0f, 1f)
    private fun wave(cycles: Int) = sin(2 * PI * cycles * position).toFloat() * pulse

    fun active(id: String) = action == id && position < 1f

    fun rig(canvas: AndroidCanvas) = with(canvas) {
        if (position >= 1f) return@with
        when (action) {
            "respirar" -> scale(1f + .02f * pulse, 1f + .045f * pulse, 60f, 99f)
            "saludo", "alegre", "salto" -> {
                val lift = if (action == "salto") sin(PI * (position / .53f).coerceAtMost(1f)).toFloat() else pulse
                translate(0f, -9f * lift)
                scale(1f + .03f * wave(2), 1f + .03f * lift, 60f, 99f)
            }
            "baile" -> {
                translate(0f, -3f * kotlin.math.abs(wave(2)))
                rotate(-6f * wave(2), 60f, 99f)
            }
            "sorpresa" -> {
                translate(0f, -2f * pulse)
                scale(1f - .05f * wave(1), 1f + .09f * wave(1), 60f, 99f)
            }
            "descanso" -> scale(1f, 1f - .07f * pulse, 60f, 99f)
            "objetos", "regar", "reciclar" -> {
                translate(-2f * pulse, 0f)
                rotate(-8f * pulse, 60f, 99f)
            }
        }
    }

    fun head(canvas: AndroidCanvas) {
        if (active("inclinar")) canvas.rotate(-8f * pulse, 60f, 68f)
    }

    fun node(canvas: AndroidCanvas, classes: Set<String>, bounds: RectF, species: String) = with(canvas) {
        if (position >= 1f) return@with
        when {
            "eco-avatar-cabeza" in classes -> head(this)
            "eco-avatar-ojos" in classes && (action == "parpadeo" || action == "descanso") -> {
                val blink = if (action == "descanso") pulse else kotlin.math.abs(wave(2))
                scale(1f, 1f - .87f * blink, bounds.centerX(), bounds.centerY())
            }
            action == "saludo" && "eco-pata-saludo" in classes -> rotate(30f * wave(2), 42f, 76f)
            action == "cola" && "eco-avatar-cola" in classes -> {
                val x = if (species == "ardilla") bounds.left + .2f * bounds.width() else bounds.centerX()
                val y = if (species == "ardilla") bounds.top + .85f * bounds.height() else bounds.centerY()
                rotate(9f * wave(3), x, y)
            }
            action == "alas" && "eco-avatar-alas" in classes -> {
                if (species == "abeja") scale(1f - .2f * kotlin.math.abs(wave(6)), 1f, bounds.centerX(), bounds.centerY())
                rotate(9f * wave(if (species == "abeja") 6 else 3), bounds.centerX(), bounds.centerY())
            }
            action == "orejas" && ("eco-avatar-orejas" in classes || "eco-apendice" in classes) ->
                rotate(9f * wave(3), bounds.centerX(), bounds.centerY())
        }
    }
}

private inline fun AndroidCanvas.saved(block: AndroidCanvas.() -> Unit) {
    val count = save()
    try {
        block()
    } finally {
        restoreToCount(count)
    }
}
