package com.shatheitguy.launcher.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader

/** Original wallpapers, drawn on the device from soft overlapping colour fields. */
object Wallpapers {
    data class Preset(val name: String, val colors: List<Int>, val blobs: List<Blob>)
    data class Blob(val x: Float, val y: Float, val r: Float, val color: Int)

    val presets = listOf(
        Preset(
            "Dawn", listOf(0xFF2B3A8C.toInt(), 0xFF7B4FD6.toInt(), 0xFFF0789E.toInt()),
            listOf(Blob(0.15f, 0.2f, 0.7f, 0xCC4F7BFF.toInt()), Blob(0.9f, 0.55f, 0.65f, 0xBBFF7FA8.toInt()), Blob(0.3f, 0.95f, 0.6f, 0xAAFFB36B.toInt())),
        ),
        Preset(
            "Lagoon", listOf(0xFF06304A.toInt(), 0xFF0B7A8F.toInt(), 0xFF5EE0C2.toInt()),
            listOf(Blob(0.8f, 0.15f, 0.6f, 0xAA35C3FF.toInt()), Blob(0.1f, 0.6f, 0.7f, 0xAA1AD6A8.toInt()), Blob(0.7f, 0.95f, 0.55f, 0x993A5BFF.toInt())),
        ),
        Preset(
            "Ember", listOf(0xFF2A0E2E.toInt(), 0xFFB23A48.toInt(), 0xFFFFA45B.toInt()),
            listOf(Blob(0.2f, 0.3f, 0.65f, 0xBBFF5E5B.toInt()), Blob(0.85f, 0.7f, 0.6f, 0xAAFFC15E.toInt()), Blob(0.4f, 0.0f, 0.5f, 0x99A33BFF.toInt())),
        ),
        Preset(
            "Graphite", listOf(0xFF0E0F13.toInt(), 0xFF262A33.toInt(), 0xFF3C4250.toInt()),
            listOf(Blob(0.8f, 0.2f, 0.6f, 0x664D6BFF.toInt()), Blob(0.15f, 0.85f, 0.6f, 0x557A5CFF.toInt())),
        ),
    )

    fun render(preset: Preset, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        p.shader = LinearGradient(0f, 0f, w * 0.4f, h.toFloat(), preset.colors.toIntArray(), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        val span = maxOf(w, h).toFloat()
        for (b in preset.blobs) {
            val cx = b.x * w
            val cy = b.y * h
            val r = b.r * span
            p.shader = RadialGradient(cx, cy, r, intArrayOf(b.color, b.color and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, r, p)
        }
        return bmp
    }
}
