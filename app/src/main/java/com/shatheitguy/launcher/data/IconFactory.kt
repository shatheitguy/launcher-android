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
        // Icons keep their own design: background, then logo, nothing enlarged or recoloured here.
        icon.background?.let { it.setBounds(l, l, r, r); it.draw(canvas) } ?: canvas.drawColor(Color.WHITE)
        fg?.let { canvas.drawBitmap(it, 0f, 0f, paint) }
        fg?.recycle()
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
        // A picture rather than a backing: the icon keeps its own design. A gradient backing
        // (MikroTik's) still counts, as its colours stay near the middle one.
        if (ringPx.count { dist(it, base) < 110 } < ringPx.size * 0.7f) return
        // Already a dark icon (black or grey). A deep colour (WireGuard's or MikroTik's red) still
        // turns into the dark tile with the logo in that colour, as on iOS.
        if (luma(base) < 70 && saturation(base) < 0.35f) return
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
        // Artwork in a different colour running to the tile's edge (Hik-Connect's purple corner,
        // a flag stripe) would be left half-converted: such icons keep their own design. A white
        // logo touching the edge (WireGuard's tail) is fine; it simply sits on the dark tile.
        val foreign = seeds.count { j ->
            !seen[j] && Color.alpha(px[j]) > 200 && saturation(px[j]) > 0.3f &&
                (saturation(base) < 0.2f || hueGap(px[j], base) > 30f)
        }
        if (foreign > seeds.size * 0.06f) return
        // The logo takes the backing's colour, made bright enough to read on the dark tile
        // (WireGuard's deep red would all but vanish otherwise).
        val brand = readable(Color.rgb((sr / filled).toInt(), (sg / filled).toInt(), (sb / filled).toInt()))
        // A large white shape is an object with its own look (UniFi's disc), not a glyph: it stays
        // as it is on the dark tile, and only thin white logos (WireGuard's dragon, Facebook's f)
        // take the brand colour.
        // A solid shape fills most of the box around it (a disc about 80%); a logo drawn in strokes
        // (WireGuard's dragon) fills far less, however big it is.
        var whiteArea = 0
        var bx0 = w; var by0 = h; var bx1 = -1; var by1 = -1
        for (j in px.indices) if (!seen[j] && Color.alpha(px[j]) > 200 && saturation(px[j]) < 0.2f && luma(px[j]) > 180f) {
            whiteArea++
            val x = j % w; val y = j / w
            if (x < bx0) bx0 = x; if (x > bx1) bx1 = x; if (y < by0) by0 = y; if (y > by1) by1 = y
        }
        val boxArea = if (bx1 < 0) 1 else (bx1 - bx0 + 1) * (by1 - by0 + 1)
        val whiteObject = saturation(base) > 0.3f && whiteArea > w * h * 0.15f && whiteArea > boxArea * 0.6f
        val tintLogo = saturation(brand) > 0.3f && luma(brand) < 235 && !whiteObject
        // Cut-outs: areas inside the logo in the backing's colour (Google Home's house, Find Hub's
        // centre, Chrome's ring) are the backing showing through, so they go dark too, as on iOS.
        val hole = IntArray(w * h)
        // On a white tile any enclosed white is a cut-out, however small (the streaks in
        // etisalat's letters); on a coloured one, tiny specks are kept as highlights.
        val minHole = if (luma(base) > 200f) 6 else w * h / 300
        // Cut-outs go dark only where the logo itself changes: a black logo flipped light
        // (ChatGPT's knot) or a white logo taking the brand colour (WireGuard's loops). A coloured
        // logo on a white tile keeps its white parts as designed (Brave's face, Google Home's
        // house), and an object's inner colours (UniFi's ring) are part of it.
        var darkInk = 0; var colourInk = 0
        for (j in px.indices) if (!seen[j] && Color.alpha(px[j]) > 200) {
            if (saturation(px[j]) < 0.18f && luma(px[j]) < 150f) darkInk++
            else if (saturation(px[j]) > 0.3f) colourInk++
        }
        // A large solid dark object on a white tile (Lenovo Camera's lens: black ring, navy glass)
        // is a picture, not a flat logo: only the tile goes dark; it is never flipped light or
        // brightened, so the icon keeps its original look.
        var darkArea = 0
        var dx0 = w; var dy0 = h; var dx1 = -1; var dy1 = -1
        if (luma(base) > 200f) for (j in px.indices) if (!seen[j] && Color.alpha(px[j]) > 200 && luma(px[j]) < 110f) {
            darkArea++
            val x = j % w; val y = j / w
            if (x < dx0) dx0 = x; if (x > dx1) dx1 = x; if (y < dy0) dy0 = y; if (y > dy1) dy1 = y
        }
        val darkBox = if (dx1 < 0) 1 else (dx1 - dx0 + 1) * (dy1 - dy0 + 1)
        val darkObject = darkArea > w * h * 0.15f && darkArea > darkBox * 0.6f
        val flippedLogo = luma(base) > 200f && darkInk > 0 && colourInk < darkInk / 4 && !darkObject
        // A coloured logo on a white tile keeps its white shapes, but thin white streaks cut into
        // its letters (etisalat's) are the tile showing through: those go dark. Round shapes (the
        // inside of nol's letters, Brave's face) stay as designed.
        val streaksOnly = !whiteObject && !tintLogo && !flippedLogo && !darkObject && luma(base) > 200f
        if (!whiteObject && (tintLogo || flippedLogo || streaksOnly)) for (start in px.indices) {
            if (seen[start] || Color.alpha(px[start]) < 200 || dist(px[start], base) >= 40) continue
            var n = 0
            top = 0
            var hx0 = w; var hy0 = h; var hx1 = -1; var hy1 = -1
            seen[start] = true; stack[top++] = start
            while (top > 0) {
                val j = stack[--top]
                hole[n++] = j
                val x = j % w
                val y = j / w
                if (x < hx0) hx0 = x; if (x > hx1) hx1 = x; if (y < hy0) hy0 = y; if (y > hy1) hy1 = y
                fun go(q: Int) {
                    if (seen[q] || Color.alpha(px[q]) < 200) return
                    if (dist(px[q], px[j]) < 22 && dist(px[q], base) < 40) { seen[q] = true; stack[top++] = q }
                }
                if (x > 0) go(j - 1)
                if (x < w - 1) go(j + 1)
                if (j >= w) go(j - w)
                if (j + w < px.size) go(j + w)
            }
            // Small specks (a highlight, a dot) are part of the logo: give them back.
            if (n < minHole) for (k in 0 until n) seen[hole[k]] = false
            else if (streaksOnly) {
                // How thick the shape is on average: its area over its length.
                val length = maxOf(hx1 - hx0 + 1, hy1 - hy0 + 1)
                if (n.toFloat() / length > w * 0.03f) for (k in 0 until n) seen[hole[k]] = false
            }
        }
        // The darkest neutral part of a logo on a white tile: it becomes the brightest part when flipped.
        var inkL = 255f
        if (!tintLogo && luma(base) > 200f) for (j in px.indices) {
            if (!seen[j] && Color.alpha(px[j]) > 200 && saturation(px[j]) < 0.18f) inkL = minOf(inkL, luma(px[j]))
        }
        val baseL = luma(base)
        // How far (in pixels, up to 4) each pixel is from the old backing: the rim where a logo's
        // anti-aliased edge still carries backing colour.
        val rim = IntArray(w * h) { 99 }
        run {
            val q = IntArray(w * h)
            var head = 0
            var tail = 0
            for (j in px.indices) if (seen[j]) { rim[j] = 0; q[tail++] = j }
            while (head < tail) {
                val j = q[head++]
                val d = rim[j]
                if (d >= 4) continue
                val x = j % w
                fun go(k: Int) { if (rim[k] > d + 1) { rim[k] = d + 1; q[tail++] = k } }
                if (x > 0) go(j - 1)
                if (x < w - 1) go(j + 1)
                if (j >= w) go(j - w)
                if (j + w < px.size) go(j + w)
            }
        }
        // A light (white or grey) logo on a coloured tile (MikroTik's): each pixel is part logo,
        // part backing, and its share of logo is how much lighter than the backing it is. Only
        // that share takes the brand colour, so edges leave no white specks, and the backing's
        // own darker shading (MikroTik's shadow beams) goes dark with the rest of the backing.
        var lighter = 0; var lighterNeutral = 0; var darker = 0; var logoL = baseL
        if (tintLogo) for (j in px.indices) if (!seen[j] && Color.alpha(px[j]) > 200) {
            val l = luma(px[j])
            if (l > baseL + 60f) { lighter++; if (saturation(px[j]) < 0.25f) lighterNeutral++; logoL = maxOf(logoL, l) }
            else if (l < baseL - 40f && !(saturation(px[j]) > 0.3f && hueGap(px[j], base) < 25f)) darker++
        }
        val lightLogo = tintLogo && lighter > 0 && lighterNeutral >= lighter * 0.7f && darker < lighter / 4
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
            if (lightLogo) {
                val share = ((luma(px[j]) - baseL) / (logoL - baseL).coerceAtLeast(1f)).coerceIn(0f, 1f)
                px[j] = (blend(bg, brand, share) and 0x00FFFFFF) or (a shl 24)
            } else if (tintLogo) {
                // How white the pixel is decides how much brand colour it takes; anti-aliased
                // edges (part backing colour) blend toward the dark tile.
                // White, grey or black parts of the logo all take the brand colour (iOS keeps
                // e.g. noon's ring yellow and Facebook's "f" blue); coloured parts stay as they are.
                // Near-black parts count as well: a navy logo on a yellow tile (Ninja VPN) would
                // otherwise disappear into the dark one.
                val neutral = maxOf(
                    (1f - saturation(px[j]) / 0.25f).coerceIn(0f, 1f),
                    (1f - (luma(px[j]) - 40f) / 40f).coerceIn(0f, 1f),
                )
                val fromBase = (1f - dist(px[j], base) / 160f).coerceIn(0f, 1f)
                var c = blend(px[j], brand, neutral)
                c = blend(c, bg, fromBase)
                px[j] = (c and 0x00FFFFFF) or (a shl 24)
            } else if (darkObject) {
                // The object keeps its own colours. Pixels at the rim of anything on the old white
                // tile (the ring's soft edge, the red dot's edge) are part their own colour, part
                // white tile: the white part is taken out and replaced by the dark tile, so no grey
                // dots or pink fringe are left. Highlights inside (the lens's glints) are further
                // in and stay as they are.
                if (rim[j] <= 4) {
                    val p = px[j]
                    val white = minOf(
                        Color.red(p) / Color.red(base).coerceAtLeast(1).toFloat(),
                        Color.green(p) / Color.green(base).coerceAtLeast(1).toFloat(),
                        Color.blue(p) / Color.blue(base).coerceAtLeast(1).toFloat(),
                    ).coerceIn(0f, 1f)
                    val own = 1f - white
                    val c = if (own < 0.03f) bg else {
                        fun ch(v: Int, bv: Int) = ((v - white * bv) / own).toInt().coerceIn(0, 255)
                        blend(bg, Color.rgb(ch(Color.red(p), Color.red(base)), ch(Color.green(p), Color.green(base)), ch(Color.blue(p), Color.blue(base))), own)
                    }
                    px[j] = (c and 0x00FFFFFF) or (a shl 24)
                }
            } else if (saturation(px[j]) < 0.18f && luma(base) > 200f && (luma(px[j]) < 150f || near && inkL < 150f)) {
                // A black or grey logo on what was a white tile would vanish on the dark one:
                // flip it light, as iOS does.
                // Anti-aliased edges are part logo, part white tile: they fade into the dark tile
                // instead of leaving a grey glow round the logo (ChatGPT).
                val l = luma(px[j])
                val v = (255 - inkL * 0.55f).toInt().coerceIn(0, 255)
                val cover = ((baseL - l) / (baseL - inkL).coerceAtLeast(1f)).coerceIn(0f, 1f)
                val c = blend(bg, Color.rgb(v, v, v), cover)
                px[j] = (c and 0x00FFFFFF) or (a shl 24)
            } else if (luma(base) > 200f && saturation(px[j]) >= 0.18f && luma(px[j]) < 110f) {
                // A dark coloured logo (Ninja VPN's navy, nol's blue) would sink into the dark
                // tile: lift it to a readable brightness, same hue.
                val c = if (near) blend(readable(px[j], 0.8f), bg, (1f - dist(px[j], base) / 160f).coerceIn(0f, 0.9f))
                else readable(px[j], 0.8f)
                px[j] = (c and 0x00FFFFFF) or (a shl 24)
            } else if (near) {
                // Soften the seam between the logo and the new dark backing.
                val t = (1f - dist(px[j], base) / 160f).coerceIn(0f, 0.9f)
                px[j] = (blend(px[j], bg, t) and 0x00FFFFFF) or (a shl 24)
            }
        }
        b.setPixels(px, 0, w, 0, 0, w, h)
    }

    /** Difference in hue between two colours, in degrees (0–180). */
    private fun hueGap(a: Int, b: Int): Float {
        val ha = FloatArray(3).also { Color.colorToHSV(a, it) }[0]
        val hb = FloatArray(3).also { Color.colorToHSV(b, it) }[0]
        val d = abs(ha - hb) % 360f
        return if (d > 180f) 360f - d else d
    }

    /** [c] with its brightness raised so it reads on the dark tile; hue and saturation kept. */
    private fun readable(c: Int, minValue: Float = 0.85f): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        if (hsv[2] < minValue) hsv[2] = minValue
        return Color.HSVToColor(hsv)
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
