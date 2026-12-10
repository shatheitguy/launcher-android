package com.shatheitguy.launcher.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import com.shatheitguy.launcher.R
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shatheitguy.launcher.data.Squircle
import kotlin.math.min

/** The same continuous-corner squircle the icons are cut to, as a Compose shape. */
object SquircleShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val s = min(size.width, size.height)
        val pts = Squircle.points(s)
        val dx = (size.width - s) / 2f
        val dy = (size.height - s) / 2f
        val path = Path().apply {
            moveTo(pts[0] + dx, pts[1] + dy)
            var i = 2
            while (i < pts.size) { lineTo(pts[i] + dx, pts[i + 1] + dy); i += 2 }
            close()
        }
        return Outline.Generic(path)
    }
}

/**
 * Rounded rectangle with smoothed corners, close to the "continuous" corners used across the design.
 * Falls back to a plain rounded rect, which is visually near-identical at small radii.
 */
fun smoothRect(radius: Dp) = androidx.compose.foundation.shape.RoundedCornerShape(radius)

data class Palette(
    val dark: Boolean,
    val glass: Color,
    val glassStrong: Color,
    val glassBorder: Color,
    val menu: Color,
    val menuText: Color,
    val menuSecondary: Color,
    val separator: Color,
    val accent: Color,
    val destructive: Color,
)

val LightPalette = Palette(
    dark = false,
    glass = Color.White.copy(alpha = 0.30f),
    glassStrong = Color.White.copy(alpha = 0.45f),
    glassBorder = Color.White.copy(alpha = 0.30f),
    menu = Color(0xF2F4F4F6),
    menuText = Color(0xFF111114),
    menuSecondary = Color(0x99111114),
    separator = Color(0x33111114),
    accent = Color(0xFF0A7AFF),
    destructive = Color(0xFFFF3B30),
)

val DarkPalette = Palette(
    dark = true,
    glass = Color.White.copy(alpha = 0.26f),
    glassStrong = Color.White.copy(alpha = 0.36f),
    glassBorder = Color.White.copy(alpha = 0.22f),
    menu = Color(0xF0262629),
    menuText = Color(0xFFF5F5F7),
    menuSecondary = Color(0x99F5F5F7),
    separator = Color(0x40FFFFFF),
    accent = Color(0xFF3B9BFF),
    destructive = Color(0xFFFF453A),
)

val LocalPalette = staticCompositionLocalOf { DarkPalette }

/**
 * The palette with the glass adjusted by the Home Screen's Glass settings: [clarity] 0 is frosted,
 * 0.5 the default, 1 nearly clear; [tint] 0 is clear white glass, 1 a dark smoky tint.
 */
fun Palette.withGlass(clarity: Float, tint: Float): Palette {
    val k = if (clarity < 0.5f) 1.7f + (1f - 1.7f) * (clarity * 2f) else 1f + (0.3f - 1f) * ((clarity - 0.5f) * 2f)
    val tone = androidx.compose.ui.graphics.lerp(Color.White, Color(0xFF1A1A1E), tint.coerceIn(0f, 1f))
    // A dark tint needs more body to read as tinted rather than dimmed.
    val boost = 1f + tint * 0.9f
    fun g(c: Color) = tone.copy(alpha = (c.alpha * k * boost).coerceIn(0.03f, 0.9f))
    return copy(glass = g(glass), glassStrong = g(glassStrong), glassBorder = glassBorder.copy(alpha = (glassBorder.alpha * (0.6f + 0.4f * k)).coerceIn(0.05f, 0.6f)))
}

/**
 * Inter (SIL Open Font License, see assets/licenses/Inter-OFL.txt): a free typeface close to the
 * system font iOS uses. It's a variable font, so each weight is the same file at a different setting.
 */
@OptIn(ExperimentalTextApi::class)
val Inter: FontFamily = FontFamily(
    listOf(FontWeight.Light, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { w ->
        Font(R.font.inter, weight = w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))
    }
)

object LauncherText {
    private val shadow = Shadow(color = Color.Black.copy(alpha = 0.32f), offset = Offset(0f, 1f), blurRadius = 4f)

    val iconLabel = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.1).sp, shadow = shadow)
    val tabletIconLabel = iconLabel.copy(fontSize = 13.sp)
    val folderTitle = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, shadow = shadow)
    val groupLabel = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, shadow = shadow)
    val sectionHeader = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp)
    val body = TextStyle(fontFamily = Inter, fontSize = 17.sp, letterSpacing = (-0.2).sp)
    val small = TextStyle(fontFamily = Inter, fontSize = 13.sp)
}

@Composable
@ReadOnlyComposable
fun palette(): Palette = LocalPalette.current

/**
 * Liquid-glass look for the dock, folders, pills and cards: a light translucent body, a soft
 * highlight across the top, an inner glow and a bright rim that fades round the edge, as if light
 * were catching a curved pane. [fill]'s alpha sets how milky the glass is.
 */
fun Modifier.glass(shape: Shape, fill: Color, border: Color): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = Path().apply { addOutline(outline) }
    val a = fill.alpha
    val w = Color.White
    val tone = fill.copy(alpha = 1f)
    val body = Brush.verticalGradient(
        0f to tone.copy(alpha = (a + 0.10f).coerceAtMost(1f)),
        0.45f to tone.copy(alpha = a),
        1f to tone.copy(alpha = (a - 0.05f).coerceAtLeast(0.04f)),
    )
    val sheen = Brush.radialGradient(
        listOf(w.copy(alpha = 0.22f), Color.Transparent),
        center = Offset(size.width * 0.3f, -size.height * 0.15f),
        radius = maxOf(size.width, size.height) * 0.75f,
    )
    val rim = Brush.linearGradient(
        0f to w.copy(alpha = 0.95f),
        0.35f to w.copy(alpha = 0.18f),
        0.65f to w.copy(alpha = 0.10f),
        1f to w.copy(alpha = 0.55f),
        start = Offset.Zero,
        end = Offset(size.width, size.height),
    )
    val stroke = 1.1.dp.toPx()
    val glow = Stroke(width = stroke * 7f)
    val edge = Stroke(width = stroke)
    // Clipping to a curved shape, wide glow strokes and gradients are costly to redraw every
    // frame (edit mode wobbles and drags redraw constantly), so the glass is painted once into
    // an image for this size and that image is reused.
    val iw = size.width.toInt()
    val ih = size.height.toInt()
    if (iw <= 0 || ih <= 0) return@drawWithCache onDrawBehind { }
    val image = ImageBitmap(iw, ih)
    CanvasDrawScope().draw(this, layoutDirection, Canvas(image), size) {
        drawPath(path, body)
        clipPath(path) {
            drawRect(sheen)
            drawPath(path, rim, alpha = 0.22f, style = glow)
        }
        drawPath(path, rim, alpha = 0.9f, style = edge)
        if (border.alpha > 0f) drawPath(path, border.copy(alpha = border.alpha * 0.25f), style = edge)
    }
    onDrawBehind { drawImage(image) }
}
