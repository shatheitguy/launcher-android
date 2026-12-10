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
        icon.background?.let { it.setBounds(l, l, r, r); it.draw(canvas) } ?: canvas.drawColor(Color.WHITE)
        if (dark) canvas.drawColor(0xD6141416.toInt())
        icon.foreground?.let { it.setBounds(l, l, r, r); it.draw(canvas) }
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
