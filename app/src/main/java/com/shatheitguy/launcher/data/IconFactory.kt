package com.shatheitguy.launcher.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.UserHandle
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sign

/** Continuous-corner rounded square (a superellipse), the shape every icon is cut to. */
object Squircle {
    private const val EXPONENT = 5.0
    private const val STEPS = 160

    /** Outline points for a [size] x [size] squircle, as x,y pairs. */
    fun points(size: Float): FloatArray {
        val r = size / 2f
        val out = FloatArray(STEPS * 2)
        for (i in 0 until STEPS) {
            val t = 2.0 * Math.PI * i / STEPS
            val c = cos(t)
            val s = sin(t)
            out[i * 2] = (r + r * sign(c) * abs(c).pow(2.0 / EXPONENT)).toFloat()
            out[i * 2 + 1] = (r + r * sign(s) * abs(s).pow(2.0 / EXPONENT)).toFloat()
        }
        return out
    }

    fun androidPath(size: Float): Path {
        val p = points(size)
        return Path().apply {
            moveTo(p[0], p[1])
            var i = 2
            while (i < p.size) { lineTo(p[i], p[i + 1]); i += 2 }
            close()
        }
    }
}

/** Turns any app icon into a same-size squircle bitmap, the way the home screen shows it. */
class IconFactory(private val context: Context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /**
     * In dark mode an adaptive icon's background is darkened and its foreground (the logo) kept;
     * a shaped legacy icon sits on a dark tile instead of a white one.
     */
    @Volatile var dark = false

    fun create(icon: Drawable?, sizePx: Int, user: UserHandle? = null): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val clip = Squircle.androidPath(sizePx.toFloat())
        canvas.save()
        canvas.clipPath(clip)
        when {
            icon is AdaptiveIconDrawable -> drawAdaptive(canvas, icon, sizePx)
            icon == null -> canvas.drawColor(Color.LTGRAY)
            else -> drawLegacy(canvas, icon, sizePx)
        }
        canvas.restore()
        // Dark icons work on the finished picture, so adaptive, legacy and icon-pack icons all
        // get the same treatment: the backing turns dark and the logo takes the brand colour.
        if (dark && icon != null) darkSwap(bmp)
        if (user != null && user != Process.myUserHandle()) {
            return badge(bmp, user)
        }
        return bmp
    }

    private fun drawAdaptive(canvas: Canvas, icon: AdaptiveIconDrawable, size: Int) {
        // Layers are 108 units with the visible area in the middle 72: draw them 1.5x and centred.
        val inset = size / 4
        val l = -inset
        val r = size + inset
        val fg = icon.foreground?.let { d ->
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { b -> d.setBounds(l, l, r, r); d.draw(Canvas(b)) }
        }
        val disc = fg?.let { roundLogo(it) }
        if (disc != null) {
            // A round logo on a white tile (Facebook's style on Android): fill the tile with the
            // logo's colour and enlarge the logo so it reads like a full-colour iOS icon.
            canvas.drawColor(disc.first)
            val k = (size * 0.74f / disc.second).coerceIn(1f, 2.2f)
            canvas.save()
            canvas.scale(k, k, size / 2f, size / 2f)
            canvas.drawBitmap(fg, 0f, 0f, paint)
            canvas.restore()
        } else {
            icon.background?.let { it.setBounds(l, l, r, r); it.draw(canvas) } ?: canvas.drawColor(Color.WHITE)
            fg?.let { canvas.drawBitmap(it, 0f, 0f, paint) }
        }
        fg?.recycle()
    }

    /**
     * A foreground that is one solid-coloured disc (with the logo cut into it) and nothing around
     * it. Returns the disc's colour and radius in pixels, or null.
     */
    private fun roundLogo(fg: Bitmap): Pair<Int, Float>? {
        val n = fg.width
        val c = n / 2f
        fun ring(rad: Float): List<Int> = (0 until 72).map { a ->
            val t = a * Math.PI * 2 / 72
            val x = (c + rad * cos(t)).toInt().coerceIn(0, n - 1)
            val y = (c + rad * sin(t)).toInt().coerceIn(0, n - 1)
            fg.getPixel(x, y)
        }
        var best: Pair<Int, Float>? = null
        var rad = n * 0.47f
        while (rad >= n * 0.26f) {
            val px = ring(rad)
            val opaque = px.filter { Color.alpha(it) > 230 }
            if (opaque.size >= 66) {
                val col = median(opaque)
                val same = opaque.count { dist(it, col) < 40 }
                if (same >= 64 && saturation(col) > 0.35f) {
                    // Just outside must be empty, or it's a full-bleed foreground, not a disc.
                    val out = ring((rad + n * 0.035f).coerceAtMost(n * 0.495f))
                    if (out.count { Color.alpha(it) < 40 } >= 60) best = col to rad
                    break
                }
            }
            rad -= n * 0.01f
        }
        return best
    }

    /**
     * Dark mode, like iOS: the backing (the uniform area reaching the tile's edge) becomes the dark
     * tile; when the backing was a colour, white parts of the logo take that colour instead.
     */
    private fun darkSwap(b: Bitmap) {
        val w = b.width
        val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        val m = (w * 0.06f).toInt().coerceAtLeast(1)
        val seeds = ArrayList<Int>()
        for (i in m until w - m step 2) {
            seeds += m * w + i; seeds += (h - 1 - m) * w + i; seeds += i * w + m; seeds += i * w + (w - 1 - m)
        }
        val ringPx = seeds.map { px[it] }.filter { Color.alpha(it) > 200 }
        if (ringPx.size < seeds.size / 2) return
        val base = median(ringPx)
        if (ringPx.count { dist(it, base) < 60 } < ringPx.size * 0.7f) return // a picture, not a backing
        if (luma(base) < 70) return // already dark
        val seen = BooleanArray(w * h)
        val stack = IntArray(w * h)
        var top = 0
        for (j in seeds) if (!seen[j] && Color.alpha(px[j]) > 8 && dist(px[j], base) < 60) { seen[j] = true; stack[top++] = j }
        var filled = 0
        var sr = 0L; var sg = 0L; var sb = 0L
        while (top > 0) {
            val j = stack[--top]
            filled++
            sr += Color.red(px[j]); sg += Color.green(px[j]); sb += Color.blue(px[j])
            val x = j % w
            val y = j / w
            fun go(q: Int) {
                if (seen[q] || Color.alpha(px[q]) < 8) return
                // Follow smooth shading (gradients), stop at the logo's edge.
                if (dist(px[q], px[j]) < 22 && dist(px[q], base) < 110) { seen[q] = true; stack[top++] = q }
            }
            if (x > 0) go(j - 1)
            if (x < w - 1) go(j + 1)
            if (y > 0) go(j - w)
            if (y < h - 1) go(j + w)
        }
        if (filled < w * h / 5) return
        val brand = Color.rgb((sr / filled).toInt(), (sg / filled).toInt(), (sb / filled).toInt())
        val tintLogo = saturation(brand) > 0.3f && luma(brand) < 225
        for (j in px.indices) {
            val a = px[j] ushr 24
            if (a < 8) continue
            val y = j / w
            if (seen[j]) {
                px[j] = (blend(BuiltinIcons.DARK_TOP, BuiltinIcons.DARK_BOTTOM, y.toFloat() / h) and 0x00FFFFFF) or (a shl 24)
                continue
            }
            val x = j % w
            val near = (x > 0 && seen[j - 1]) || (x < w - 1 && seen[j + 1]) || (j >= w && seen[j - w]) || (j + w < px.size && seen[j + w])
            val bg = blend(BuiltinIcons.DARK_TOP, BuiltinIcons.DARK_BOTTOM, y.toFloat() / h)
            if (tintLogo) {
                // How white the pixel is decides how much brand colour it takes; anti-aliased
                // edges (part backing colour) blend toward the dark tile.
                // White, grey or black parts of the logo all take the brand colour (iOS keeps
                // e.g. noon's ring yellow and Facebook's "f" blue); coloured parts stay as they are.
                val neutral = (1f - saturation(px[j]) / 0.25f).coerceIn(0f, 1f)
                val fromBase = (1f - dist(px[j], base) / 160f).coerceIn(0f, 1f)
                var c = blend(px[j], brand, neutral)
                c = blend(c, bg, fromBase)
                px[j] = (c and 0x00FFFFFF) or (a shl 24)
            } else if (saturation(px[j]) < 0.18f && luma(px[j]) < 150f && luma(base) > 200f) {
                // A black or grey logo on what was a white tile would vanish on the dark one:
                // flip it light, as iOS does.
                val l = luma(px[j])
                val v = (255 - l * 0.55f).toInt().coerceIn(0, 255)
                val c = blend(Color.rgb(v, v, v), bg, (1f - dist(px[j], base) / 160f).coerceIn(0f, 0.9f))
                px[j] = (c and 0x00FFFFFF) or (a shl 24)
            } else if (near) {
                // Soften the seam between the logo and the new dark backing.
                val t = (1f - dist(px[j], base) / 160f).coerceIn(0f, 0.9f)
                px[j] = (blend(px[j], bg, t) and 0x00FFFFFF) or (a shl 24)
            }
        }
        b.setPixels(px, 0, w, 0, 0, w, h)
    }

    private fun dist(a: Int, b: Int): Float {
        val dr = Color.red(a) - Color.red(b); val dg = Color.green(a) - Color.green(b); val db = Color.blue(a) - Color.blue(b)
        return kotlin.math.sqrt((dr * dr + dg * dg + db * db).toFloat())
    }

    private fun luma(c: Int) = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)

    private fun saturation(c: Int): Float {
        val hi = maxOf(Color.red(c), Color.green(c), Color.blue(c))
        val lo = minOf(Color.red(c), Color.green(c), Color.blue(c))
        return if (hi == 0) 0f else (hi - lo) / hi.toFloat()
    }

    private fun median(cols: List<Int>): Int {
        fun mid(f: (Int) -> Int) = cols.map(f).sorted()[cols.size / 2]
        return Color.rgb(mid(Color::red), mid(Color::green), mid(Color::blue))
    }

    private fun drawLegacy(canvas: Canvas, icon: Drawable, size: Int) {
        val raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(raw).also { c -> icon.setBounds(0, 0, size, size); icon.draw(c) }
        if (isFullBleed(raw)) {
            canvas.drawBitmap(raw, 0f, 0f, paint)
        } else {
            // A shaped legacy icon sits on a white tile, slightly smaller.
            canvas.drawColor(if (dark) BuiltinIcons.DARK_TOP else Color.WHITE)
            val pad = size * 0.14f
            canvas.save()
            canvas.translate(pad, pad)
            val s = (size - 2 * pad) / size
            canvas.scale(s, s)
            canvas.drawBitmap(raw, 0f, 0f, paint)
            canvas.restore()
        }
        raw.recycle()
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(x: Int, y: Int) = (x + (y - x) * t).toInt().coerceIn(0, 255)
        return Color.argb(255, ch(Color.red(a), Color.red(b)), ch(Color.green(a), Color.green(b)), ch(Color.blue(a), Color.blue(b)))
    }

    /** True when the icon already covers its corners (a square picture), so it can be clipped as is. */
    private fun isFullBleed(b: Bitmap): Boolean {
        val m = (b.width * 0.08f).toInt().coerceAtLeast(1)
        val pts = listOf(m to m, b.width - 1 - m to m, m to b.height - 1 - m, b.width - 1 - m to b.height - 1 - m)
        return pts.all { (x, y) -> Color.alpha(b.getPixel(x, y)) > 200 }
    }

    /** Adds the work-profile badge when [user] isn't the main user. */
    fun badgeIfNeeded(bmp: Bitmap, user: UserHandle?): Bitmap =
        if (user != null && user != Process.myUserHandle()) badge(bmp, user) else bmp

    private fun badge(bmp: Bitmap, user: UserHandle): Bitmap {
        val badged = context.packageManager.getUserBadgedIcon(BitmapDrawable(context.resources, bmp), user)
        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        badged.setBounds(0, 0, bmp.width, bmp.height)
        badged.draw(Canvas(out))
        return out
    }
}
