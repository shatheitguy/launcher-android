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
        if (dark && icon != null) darkenWhiteBacking(bmp)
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
        val plain = dark && (icon.background == null || hasLogo(icon.foreground, size))
        if (plain) {
            // Like iOS, every background becomes the same dark tile and the logo stays on top.
            canvas.drawPaint(Paint().apply {
                shader = android.graphics.LinearGradient(0f, 0f, 0f, size.toFloat(), BuiltinIcons.DARK_TOP, BuiltinIcons.DARK_BOTTOM, android.graphics.Shader.TileMode.CLAMP)
            })
        } else {
            icon.background?.let { it.setBounds(l, l, r, r); it.draw(canvas) } ?: canvas.drawColor(Color.WHITE)
            // The logo lives in the background layer itself: darken it rather than replace it.
            if (dark) canvas.drawColor(0xD6141416.toInt())
        }
        icon.foreground?.let { it.setBounds(l, l, r, r); it.draw(canvas) }
    }

    /** True when the foreground layer holds the logo (enough of it is opaque), not an empty layer. */
    private fun hasLogo(fg: Drawable?, size: Int): Boolean {
        if (fg == null) return false
        val n = 24
        val probe = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val inset = size / 4
        Canvas(probe).apply { scale(n.toFloat() / size, n.toFloat() / size); fg.setBounds(-inset, -inset, size + inset, size + inset); fg.draw(this) }
        val px = IntArray(n * n).also { probe.getPixels(it, 0, n, 0, 0, n, n) }
        probe.recycle()
        return px.count { Color.alpha(it) > 128 } >= n * n / 25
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

    /**
     * Some icons (Play Store among them) carry their white backing inside the logo layer, or are
     * one flat picture. Any near-white area that reaches the tile's edge is the backing: it turns
     * dark, while white inside the logo stays white.
     */
    private fun darkenWhiteBacking(b: Bitmap) {
        val w = b.width
        val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        fun light(c: Int): Boolean {
            if (Color.alpha(c) < 8) return false
            val r = Color.red(c); val g = Color.green(c); val bl = Color.blue(c)
            return minOf(r, g, bl) > 205 && maxOf(r, g, bl) - minOf(r, g, bl) < 30
        }
        val seen = BooleanArray(w * h)
        val stack = IntArray(w * h)
        var top = 0
        // Seeds: a ring just inside the tile's edge (the squircle's corners are transparent).
        val m = (w * 0.05f).toInt().coerceAtLeast(1)
        for (i in m until w - m) {
            for (j in intArrayOf(m * w + i, (h - 1 - m) * w + i, i * w + m, i * w + (w - 1 - m))) {
                if (!seen[j] && light(px[j])) { seen[j] = true; stack[top++] = j }
            }
        }
        if (top == 0) return
        var filled = 0
        while (top > 0) {
            val j = stack[--top]
            filled++
            val x = j % w
            val y = j / w
            val t = y.toFloat() / h
            px[j] = (blend(BuiltinIcons.DARK_TOP, BuiltinIcons.DARK_BOTTOM, t) and 0x00FFFFFF) or (px[j] and 0xFF000000.toInt())
            if (x > 0) push(px, seen, stack, j - 1, ::light).let { if (it) stack[top++] = j - 1 }
            if (x < w - 1) push(px, seen, stack, j + 1, ::light).let { if (it) stack[top++] = j + 1 }
            if (y > 0) push(px, seen, stack, j - w, ::light).let { if (it) stack[top++] = j - w }
            if (y < h - 1) push(px, seen, stack, j + w, ::light).let { if (it) stack[top++] = j + w }
        }
        // Soften the seam: pixels next to the new backing that are still light-ish fade halfway.
        for (j in px.indices) {
            if (seen[j] || Color.alpha(px[j]) < 8) continue
            val x = j % w
            val near = (x > 0 && seen[j - 1]) || (x < w - 1 && seen[j + 1]) || (j >= w && seen[j - w]) || (j + w < px.size && seen[j + w])
            val y = j / w
            val edge = x < m * 2 || x >= w - m * 2 || y < m * 2 || y >= h - m * 2
            val lo = minOf(Color.red(px[j]), Color.green(px[j]), Color.blue(px[j]))
            val hi = maxOf(Color.red(px[j]), Color.green(px[j]), Color.blue(px[j]))
            // Greyish pixels touching the new backing fade into it: fully near the tile's edge,
            // in proportion to how light they are beside the logo.
            if (near && hi - lo < 40 && lo > 60) {
                val t = if (edge) 1f else ((lo - 60) / 145f).coerceIn(0f, 0.85f)
                px[j] = (blend(px[j], BuiltinIcons.DARK_BOTTOM, t) and 0x00FFFFFF) or (px[j] and 0xFF000000.toInt())
            }
        }
        if (filled > 0) b.setPixels(px, 0, w, 0, 0, w, h)
    }

    private inline fun push(px: IntArray, seen: BooleanArray, stack: IntArray, j: Int, light: (Int) -> Boolean): Boolean {
        if (seen[j] || !light(px[j])) return false
        seen[j] = true
        return true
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
