package com.ecosuma.app.mobile.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp

internal enum class MobileCitizenIcon {
    Menu, Back, Chevron, Bell, Refresh, Home, Leaf, Pin, Gift, Heart, Calendar,
    Flag, Info, Person, Exit, Points, Weight, History, Search, Phone, Clock, Gps, Map, ExternalLink
}

@Composable
internal fun CitizenIcon(
    icon: MobileCitizenIcon,
    modifier: Modifier = Modifier,
    color: Color = LocalContentColor.current
) {
    Canvas(modifier.size(24.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(1.75f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun line(vararg points: Int) {
                val path = Path().apply {
                    moveTo(points[0].toFloat(), points[1].toFloat())
                    for (index in 2 until points.size step 2) {
                        lineTo(points[index].toFloat(), points[index + 1].toFloat())
                    }
                }
                drawPath(path, color, style = stroke)
            }
            fun circle(x: Int, y: Int, radius: Float) {
                drawCircle(color, radius, Offset(x.toFloat(), y.toFloat()), style = stroke)
            }
            when (icon) {
                MobileCitizenIcon.Menu -> {
                    line(4, 6, 20, 6)
                    line(4, 12, 20, 12)
                    line(4, 18, 20, 18)
                }
                MobileCitizenIcon.Back -> line(11, 5, 4, 12, 11, 19, 4, 12, 20, 12)
                MobileCitizenIcon.Chevron -> line(9, 6, 15, 12, 9, 18)
                MobileCitizenIcon.Bell -> {
                    line(3, 17, 6, 14, 6, 9, 8, 5, 12, 4, 16, 5, 18, 9, 18, 14, 21, 17, 3, 17)
                    line(10, 20, 12, 21, 14, 20)
                }
                MobileCitizenIcon.Refresh -> {
                    val arc = androidx.compose.ui.geometry.Size(16f, 16f)
                    drawArc(color, 0f, 305f, false, Offset(4f, 4f), arc, style = stroke)
                    line(20, 4, 20, 10, 14, 10)
                }
                MobileCitizenIcon.Home -> {
                    line(3, 10, 12, 3, 21, 10)
                    line(5, 9, 5, 20, 10, 20, 10, 15, 14, 15, 14, 20, 19, 20, 19, 9)
                }
                MobileCitizenIcon.Leaf -> {
                    val leaf = Path().apply {
                        moveTo(5f, 17f)
                        cubicTo(0f, 5f, 14f, 4f, 21f, 3f)
                        cubicTo(21f, 13f, 15f, 22f, 5f, 17f)
                    }
                    drawPath(leaf, color, style = stroke)
                    line(3, 21, 15, 10)
                }
                MobileCitizenIcon.Pin -> {
                    val pin = Path().apply {
                        moveTo(12f, 21f)
                        cubicTo(11f, 20f, 4f, 14f, 5f, 9f)
                        cubicTo(6f, 1f, 18f, 1f, 19f, 9f)
                        cubicTo(20f, 14f, 13f, 20f, 12f, 21f)
                    }
                    drawPath(pin, color, style = stroke)
                    circle(12, 10, 2f)
                }
                MobileCitizenIcon.Gift -> {
                    line(4, 9, 20, 9, 20, 13, 4, 13, 4, 9)
                    line(6, 13, 6, 21, 18, 21, 18, 13)
                    line(12, 21, 12, 9, 7, 8, 6, 5, 9, 4, 12, 9, 15, 4, 18, 5, 17, 8, 12, 9)
                }
                MobileCitizenIcon.Heart -> {
                    val heart = Path().apply {
                        moveTo(12f, 21f)
                        cubicTo(7f, 17f, 3f, 14f, 3f, 9f)
                        cubicTo(3f, 4f, 9f, 3f, 12f, 7f)
                        cubicTo(15f, 3f, 21f, 4f, 21f, 9f)
                        cubicTo(21f, 14f, 17f, 17f, 12f, 21f)
                    }
                    drawPath(heart, color, style = stroke)
                }
                MobileCitizenIcon.Calendar -> {
                    line(4, 6, 20, 6, 20, 20, 4, 20, 4, 6, 4, 11, 20, 11)
                    line(8, 4, 8, 8)
                    line(16, 4, 16, 8)
                }
                MobileCitizenIcon.Flag -> line(5, 21, 5, 4, 18, 4, 15, 9, 18, 14, 5, 14)
                MobileCitizenIcon.Info -> {
                    circle(12, 12, 9f)
                    line(12, 11, 12, 17)
                    drawCircle(color, 1f, Offset(12f, 7.5f))
                }
                MobileCitizenIcon.Person -> {
                    circle(12, 8, 3.5f)
                    line(5, 20, 6, 17, 9, 15, 15, 15, 18, 17, 19, 20)
                }
                MobileCitizenIcon.Exit -> {
                    line(11, 4, 4, 4, 4, 20, 11, 20)
                    line(9, 12, 21, 12, 17, 8, 21, 12, 17, 16)
                }
                MobileCitizenIcon.Points -> {
                    circle(12, 12, 9f)
                    line(12, 6, 13, 10, 18, 12, 13, 14, 12, 18, 11, 14, 6, 12, 11, 10, 12, 6)
                }
                MobileCitizenIcon.Weight -> {
                    line(8, 7, 5, 10, 3, 20, 21, 20, 19, 10, 16, 7)
                    circle(12, 7, 3f)
                }
                MobileCitizenIcon.History -> {
                    circle(12, 12, 9f)
                    line(12, 7, 12, 12, 16, 14)
                }
                MobileCitizenIcon.Search -> {
                    circle(10, 10, 6f)
                    line(15, 15, 20, 20)
                }
                MobileCitizenIcon.Phone -> {
                    line(6, 4, 9, 4, 11, 8, 9, 10, 14, 15, 16, 13, 20, 15, 20, 18, 17, 20, 11, 18, 6, 13, 4, 7, 6, 4)
                }
                MobileCitizenIcon.Clock -> {
                    circle(12, 12, 9f)
                    line(12, 7, 12, 12, 15, 14)
                }
                MobileCitizenIcon.Gps -> {
                    circle(12, 12, 5.5f)
                    drawCircle(color, 1.5f, Offset(12f, 12f))
                    line(12, 3, 12, 6)
                    line(12, 18, 12, 21)
                    line(3, 12, 6, 12)
                    line(18, 12, 21, 12)
                }
                MobileCitizenIcon.Map -> {
                    line(3, 6, 9, 4, 15, 6, 21, 4, 21, 18, 15, 20, 9, 18, 3, 20, 3, 6)
                    line(9, 4, 9, 18)
                    line(15, 6, 15, 20)
                }
                MobileCitizenIcon.ExternalLink -> {
                    line(13, 5, 19, 5, 19, 11)
                    line(12, 12, 19, 5)
                    line(18, 14, 18, 19, 5, 19, 5, 6, 10, 6)
                }
            }
        }
    }
}
