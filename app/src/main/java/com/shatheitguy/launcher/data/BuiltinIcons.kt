package com.shatheitguy.launcher.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.shatheitguy.launcher.core.IconRole
import java.util.Calendar
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * Home's own icon set for common system apps: bright gradient tiles with simple white glyphs.
 * Every shape here is drawn from scratch; none is traced from another platform's artwork.
 *
 * Dark icons sit on a near-black tile, with the symbol taking the light tile's colours.
 */
object BuiltinIcons {

    /** Tile colours of dark icons, top to bottom. */
    const val DARK_TOP = 0xFF2C2C30.toInt()
    const val DARK_BOTTOM = 0xFF141416.toInt()

    /** Roles whose symbol keeps its own colours on a dark tile (white faces, coloured details). */
    private val keepsInk = setOf(IconRole.CLOCK, IconRole.CALCULATOR, IconRole.CALENDAR, IconRole.NOTES, IconRole.BROWSER, IconRole.WEATHER)

    fun render(role: IconRole, sizePx: Int, dark: Boolean = false): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = sizePx.toFloat()
        c.clipPath(Squircle.androidPath(s))
        val (top, bottom) = background(role)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = if (dark) LinearGradient(0f, 0f, 0f, s, DARK_TOP, DARK_BOTTOM, Shader.TileMode.CLAMP)
            else LinearGradient(0f, 0f, 0f, s, top, bottom, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, s, s, bg)
        val tinted = dark && role !in keepsInk
        val inkShader = if (tinted) LinearGradient(0f, 0.15f * s, 0f, 0.85f * s, top, bottom, Shader.TileMode.CLAMP) else null
        Glyphs(c, s, dark, inkShader).draw(role)
        return bmp
    }

    private fun background(role: IconRole): Pair<Int, Int> = when (role) {
        IconRole.PHONE -> 0xFF62E27E.toInt() to 0xFF1DB64A.toInt()
        IconRole.MESSAGES -> 0xFF6BEA7F.toInt() to 0xFF17B941.toInt()
        IconRole.CAMERA -> 0xFFE4E6EA.toInt() to 0xFFA7ACB4.toInt()
        IconRole.SETTINGS -> 0xFFB4B9C1.toInt() to 0xFF6C717A.toInt()
        IconRole.CLOCK -> 0xFF2A2A2E.toInt() to 0xFF0B0B0D.toInt()
        IconRole.CALENDAR -> 0xFFFFFFFF.toInt() to 0xFFF1F1F4.toInt()
        IconRole.PHOTOS -> 0xFFFFB25B.toInt() to 0xFFF2547D.toInt()
        IconRole.MAIL -> 0xFF4FB4FF.toInt() to 0xFF1667EE.toInt()
        IconRole.MAPS -> 0xFF8BE3A6.toInt() to 0xFF2FB68A.toInt()
        IconRole.WEATHER -> 0xFF5BB0FA.toInt() to 0xFF1D5FD4.toInt()
        IconRole.BROWSER -> 0xFFFFFFFF.toInt() to 0xFFE6EEF9.toInt()
        IconRole.CONTACTS -> 0xFFC9CDD4.toInt() to 0xFF8D939C.toInt()
        IconRole.CALCULATOR -> 0xFF3A3A3E.toInt() to 0xFF1A1A1C.toInt()
        IconRole.FILES -> 0xFF59B7FF.toInt() to 0xFF2475F0.toInt()
        IconRole.NOTES -> 0xFFFFFFFF.toInt() to 0xFFF6F3EA.toInt()
        IconRole.MUSIC -> 0xFFFF6E86.toInt() to 0xFFF0284A.toInt()
    }

    private class Glyphs(val c: Canvas, val s: Float, val dark: Boolean, val inkShader: Shader?) {
        /** The symbol's main colour: white on a coloured tile, the tile's colours on a dark one. */
        val white = fill(Color.WHITE).apply { shader = inkShader }
        val pureWhite = fill(Color.WHITE)
        val tile = fill(DARK_BOTTOM)
        fun inkStroke(w: Float) = stroke(Color.WHITE, w).apply { shader = inkShader }
        fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
        fun stroke(color: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.STROKE; strokeWidth = w * s; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        fun r(l: Float, t: Float, rr: Float, b: Float) = RectF(l * s, t * s, rr * s, b * s)
        fun circle(x: Float, y: Float, rad: Float, p: Paint) = c.drawCircle(x * s, y * s, rad * s, p)
        fun round(l: Float, t: Float, rr: Float, b: Float, rad: Float, p: Paint) = c.drawRoundRect(r(l, t, rr, b), rad * s, rad * s, p)

        fun draw(role: IconRole) = when (role) {
            IconRole.PHONE -> phone()
            IconRole.MESSAGES -> messages()
            IconRole.CAMERA -> camera()
            IconRole.SETTINGS -> gear()
            IconRole.CLOCK -> clock()
            IconRole.CALENDAR -> calendar()
            IconRole.PHOTOS -> photos()
            IconRole.MAIL -> mail()
            IconRole.MAPS -> maps()
            IconRole.WEATHER -> weather()
            IconRole.BROWSER -> globe()
            IconRole.CONTACTS -> contacts()
            IconRole.CALCULATOR -> calculator()
            IconRole.FILES -> files()
            IconRole.NOTES -> notes()
            IconRole.MUSIC -> music()
        }

        /**
         * A handset as one smooth silhouette: a curved grip whose inner edge swells into an
         * earpiece and a mouthpiece, with softly rounded corners, earpiece upper left.
         */
        private fun phone() {
            // Drawn shrunk by [round], then stroked [round] wide with round joins: that grows it
            // back with every outer corner rounded.
            val round = 0.04f
            val px = floatArrayOf(0.51f, 0.23f, 0.23f, 0.51f)
            val py = floatArrayOf(0.23f, 0.30f, 0.70f, 0.77f)
            val grip = 0.13f
            val pad = 0.08f
            val padLen = 0.12f
            val n = 120
            val outer = ArrayList<Pair<Float, Float>>(n + 1)
            val inner = ArrayList<Pair<Float, Float>>(n + 1)
            for (i in 0..n) {
                val t = i / n.toFloat()
                val u = 1 - t
                val x = u * u * u * px[0] + 3 * u * u * t * px[1] + 3 * u * t * t * px[2] + t * t * t * px[3]
                val y = u * u * u * py[0] + 3 * u * u * t * py[1] + 3 * u * t * t * py[2] + t * t * t * py[3]
                val dx = 3 * u * u * (px[1] - px[0]) + 6 * u * t * (px[2] - px[1]) + 3 * t * t * (px[3] - px[2])
                val dy = 3 * u * u * (py[1] - py[0]) + 6 * u * t * (py[2] - py[1]) + 3 * t * t * (py[3] - py[2])
                val len = kotlin.math.hypot(dx, dy)
                val nx = dy / len
                val ny = -dx / len
                val e = minOf(t, 1 - t)
                val k = ((e - padLen) / 0.12f).coerceIn(0f, 1f)
                val bump = pad * (1 - k * k * (3 - 2 * k))
                outer += (x - nx * (grip / 2 - round)) to (y - ny * (grip / 2 - round))
                inner += (x + nx * (grip / 2 + bump - round)) to (y + ny * (grip / 2 + bump - round))
            }
            val path = Path()
            (outer + inner.asReversed()).forEachIndexed { i, (x, y) ->
                if (i == 0) path.moveTo(x * s, y * s) else path.lineTo(x * s, y * s)
            }
            path.close()
            val paint = Paint(white).apply {
                style = Paint.Style.FILL_AND_STROKE; strokeWidth = 2 * round * s
                strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
            }
            c.save()
            c.translate(0.035f * s, 0f)
            c.rotate(-40f, s / 2, s / 2)
            c.drawPath(path, paint)
            c.restore()
        }

        /** A rounded speech balloon with a short tail at the lower left. */
        private fun messages() {
            c.drawOval(r(0.18f, 0.22f, 0.82f, 0.70f), white)
            val tail = Path().apply {
                moveTo(0.30f * s, 0.60f * s)
                quadTo(0.28f * s, 0.74f * s, 0.20f * s, 0.80f * s)
                quadTo(0.38f * s, 0.78f * s, 0.46f * s, 0.67f * s)
                close()
            }
            c.drawPath(tail, white)
        }

        private fun camera() {
            val body = if (dark) white else fill(0xFF2A2C31.toInt())
            round(0.16f, 0.32f, 0.84f, 0.76f, 0.08f, body)
            round(0.36f, 0.24f, 0.56f, 0.36f, 0.04f, body)
            circle(0.50f, 0.54f, 0.16f, if (dark) tile else fill(0xFFE9EBEE.toInt()))
            circle(0.50f, 0.54f, 0.115f, body)
            circle(0.50f, 0.54f, 0.06f, fill(0xFF4E6A8E.toInt()))
            circle(0.74f, 0.40f, 0.025f, fill(0xFFFFC94A.toInt()))
        }

        private fun gear() {
            val cx = 0.5f * s
            val cy = 0.5f * s
            val teeth = 10
            val outer = 0.36f * s
            val inner = 0.29f * s
            val path = Path()
            for (i in 0 until teeth * 2) {
                val a = Math.PI * i / teeth
                val rad = if (i % 2 == 0) outer else inner
                val a1 = a - Math.PI / (teeth * 2) * 0.55
                val a2 = a + Math.PI / (teeth * 2) * 0.55
                val x1 = cx + rad * cos(a1).toFloat(); val y1 = cy + rad * sin(a1).toFloat()
                val x2 = cx + rad * cos(a2).toFloat(); val y2 = cy + rad * sin(a2).toFloat()
                if (i == 0) path.moveTo(x1, y1) else path.lineTo(x1, y1)
                path.lineTo(x2, y2)
            }
            path.close()
            val metal = if (dark) white else fill(0xFFF2F3F5.toInt())
            c.drawPath(path, metal)
            circle(0.5f, 0.5f, 0.17f, if (dark) tile else fill(0xFF7D828B.toInt()))
            circle(0.5f, 0.5f, 0.08f, metal)
        }

        private fun clock() {
            circle(0.5f, 0.5f, 0.37f, white)
            val tick = stroke(0xFF1C1C1E.toInt(), 0.022f)
            for (i in 0 until 12) {
                val a = Math.PI * 2 * i / 12
                val r1 = if (i % 3 == 0) 0.27f else 0.30f
                c.drawLine(
                    (0.5f + r1 * sin(a).toFloat()) * s, (0.5f - r1 * cos(a).toFloat()) * s,
                    (0.5f + 0.33f * sin(a).toFloat()) * s, (0.5f - 0.33f * cos(a).toFloat()) * s, tick,
                )
            }
            // A still icon, so it shows a classic ten-past-ten rather than a stale time.
            val hour = (10 + 9 / 60f) / 12f * 360f
            val minute = 9 / 60f * 360f
            hand(hour, 0.17f, stroke(0xFF1C1C1E.toInt(), 0.04f))
            hand(minute, 0.26f, stroke(0xFF1C1C1E.toInt(), 0.03f))
            hand(minute + 140f, 0.29f, stroke(0xFFFF8A00.toInt(), 0.014f))
            circle(0.5f, 0.5f, 0.025f, fill(0xFFFF8A00.toInt()))
        }

        private fun hand(deg: Float, len: Float, p: Paint) {
            val a = Math.toRadians(deg.toDouble())
            c.drawLine(0.5f * s, 0.5f * s, (0.5f + len * sin(a).toFloat()) * s, (0.5f - len * cos(a).toFloat()) * s, p)
        }

        /** Today's weekday on a red band and the date below, redrawn whenever icons refresh. */
        private fun calendar() {
            val now = Calendar.getInstance()
            if (!dark) c.drawRect(0f, 0f, s, 0.30f * s, fill(0xFFFF3B30.toInt()))
            val day = now.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, Locale.getDefault())?.uppercase() ?: ""
            val t1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (dark) 0xFFFF453A.toInt() else Color.WHITE; textSize = 0.15f * s; textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            c.drawText(day, 0.5f * s, 0.215f * s, t1)
            val t2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (dark) Color.WHITE else 0xFF1C1C1E.toInt(); textSize = 0.48f * s; textAlign = Paint.Align.CENTER
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            }
            c.drawText(now.get(Calendar.DAY_OF_MONTH).toString(), 0.5f * s, 0.80f * s, t2)
        }

        /** A sun over two hills. */
        private fun photos() {
            circle(0.66f, 0.34f, 0.09f, white)
            val hills = Path().apply {
                moveTo(0.14f * s, 0.78f * s)
                lineTo(0.38f * s, 0.46f * s)
                lineTo(0.54f * s, 0.64f * s)
                lineTo(0.64f * s, 0.54f * s)
                lineTo(0.86f * s, 0.78f * s)
                close()
            }
            c.drawPath(hills, white)
        }

        private fun mail() {
            round(0.16f, 0.28f, 0.84f, 0.72f, 0.06f, white)
            val flap = Path().apply {
                moveTo(0.19f * s, 0.32f * s)
                lineTo(0.50f * s, 0.54f * s)
                lineTo(0.81f * s, 0.32f * s)
            }
            c.drawPath(flap, stroke(if (dark) DARK_BOTTOM else 0xFF2A7EF4.toInt(), 0.035f))
        }

        /** A winding white road with a red location pin. */
        private fun maps() {
            val road = Path().apply {
                moveTo(-0.05f * s, 0.85f * s)
                cubicTo(0.30f * s, 0.60f * s, 0.55f * s, 0.95f * s, 1.05f * s, 0.45f * s)
            }
            c.drawPath(road, inkStroke(0.10f))
            c.drawPath(road, stroke(0xFFFFD84A.toInt(), 0.015f))
            val pin = Path().apply {
                moveTo(0.50f * s, 0.66f * s)
                cubicTo(0.36f * s, 0.48f * s, 0.32f * s, 0.40f * s, 0.32f * s, 0.34f * s)
                cubicTo(0.32f * s, 0.23f * s, 0.40f * s, 0.16f * s, 0.50f * s, 0.16f * s)
                cubicTo(0.60f * s, 0.16f * s, 0.68f * s, 0.23f * s, 0.68f * s, 0.34f * s)
                cubicTo(0.68f * s, 0.40f * s, 0.64f * s, 0.48f * s, 0.50f * s, 0.66f * s)
                close()
            }
            c.drawPath(pin, fill(0xFFFF4B3E.toInt()))
            circle(0.50f, 0.34f, 0.065f, pureWhite)
        }

        private fun weather() {
            circle(0.38f, 0.38f, 0.15f, fill(0xFFFFD43B.toInt()))
            circle(0.46f, 0.60f, 0.13f, white)
            circle(0.62f, 0.54f, 0.16f, white)
            circle(0.32f, 0.66f, 0.09f, white)
            round(0.24f, 0.62f, 0.80f, 0.75f, 0.065f, white)
        }

        private fun globe() {
            val blue = 0xFF1F7AF0.toInt()
            circle(0.5f, 0.5f, 0.33f, fill(blue))
            val line = stroke(Color.WHITE, 0.022f)
            c.drawOval(r(0.36f, 0.17f, 0.64f, 0.83f), line)
            c.drawLine(0.5f * s, 0.17f * s, 0.5f * s, 0.83f * s, line)
            c.drawLine(0.17f * s, 0.5f * s, 0.83f * s, 0.5f * s, line)
            c.drawArc(r(0.17f, 0.30f, 0.83f, 0.60f), 200f, 140f, false, line)
            c.drawArc(r(0.17f, 0.40f, 0.83f, 0.70f), 20f, 140f, false, line)
        }

        private fun contacts() {
            circle(0.5f, 0.38f, 0.14f, white)
            c.drawArc(r(0.22f, 0.56f, 0.78f, 1.02f), 180f, 180f, true, white)
        }

        private fun calculator() {
            val gray = fill(0xFF6B6B70.toInt())
            val orange = fill(0xFFFF9F0A.toInt())
            val mark = stroke(Color.WHITE, 0.03f)
            val cells = listOf(0.32f to 0.32f, 0.68f to 0.32f, 0.32f to 0.68f, 0.68f to 0.68f)
            cells.forEachIndexed { i, (x, y) -> circle(x, y, 0.15f, if (i == 3) orange else gray) }
            c.drawLine(0.25f * s, 0.32f * s, 0.39f * s, 0.32f * s, mark) // minus
            c.drawLine(0.61f * s, 0.32f * s, 0.75f * s, 0.32f * s, mark) // plus
            c.drawLine(0.68f * s, 0.25f * s, 0.68f * s, 0.39f * s, mark)
            c.drawLine(0.27f * s, 0.63f * s, 0.37f * s, 0.73f * s, mark) // times
            c.drawLine(0.37f * s, 0.63f * s, 0.27f * s, 0.73f * s, mark)
            c.drawLine(0.61f * s, 0.65f * s, 0.75f * s, 0.65f * s, mark) // equals
            c.drawLine(0.61f * s, 0.71f * s, 0.75f * s, 0.71f * s, mark)
        }

        private fun files() {
            round(0.16f, 0.28f, 0.48f, 0.42f, 0.04f, fill(if (dark) 0xFF2F5F9E.toInt() else 0xFFDCEEFF.toInt()))
            round(0.16f, 0.34f, 0.84f, 0.74f, 0.05f, white)
        }

        private fun notes() {
            c.drawRect(0f, 0f, s, 0.26f * s, fill(0xFFFFCC33.toInt()))
            val line = stroke(if (dark) 0xFF4A4A4E.toInt() else 0xFFD3D0C8.toInt(), 0.012f)
            for (y in listOf(0.42f, 0.54f, 0.66f, 0.78f)) c.drawLine(0.16f * s, y * s, 0.84f * s, y * s, line)
        }

        /** Two beamed notes. */
        private fun music() {
            circle(0.34f, 0.70f, 0.085f, white)
            circle(0.64f, 0.64f, 0.085f, white)
            round(0.395f, 0.26f, 0.435f, 0.71f, 0.01f, white)
            round(0.695f, 0.20f, 0.735f, 0.65f, 0.01f, white)
            val beam = Path().apply {
                moveTo(0.395f * s, 0.26f * s); lineTo(0.735f * s, 0.20f * s)
                lineTo(0.735f * s, 0.30f * s); lineTo(0.395f * s, 0.36f * s); close()
            }
            c.drawPath(beam, white)
        }
    }
}
