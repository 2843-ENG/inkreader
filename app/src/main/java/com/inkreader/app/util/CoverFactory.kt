package com.inkreader.app.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.io.File
import kotlin.math.abs

/**
 * 为没有封面的书（主要是 TXT）生成一张渐变色封面，避免书架出现空白格子。
 */
object CoverFactory {

    private val palettes = listOf(
        intArrayOf(0xFF3E4A46.toInt(), 0xFF1E2724.toInt()),
        intArrayOf(0xFF4A3B33.toInt(), 0xFF241C18.toInt()),
        intArrayOf(0xFF3A3F52.toInt(), 0xFF1E212B.toInt()),
        intArrayOf(0xFF52403A.toInt(), 0xFF2A211E.toInt()),
        intArrayOf(0xFF33474B.toInt(), 0xFF1B2A2E.toInt()),
        intArrayOf(0xFF463A4C.toInt(), 0xFF241D28.toInt()),
        intArrayOf(0xFF4C4A33.toInt(), 0xFF272619.toInt())
    )

    private const val W = 600
    private const val H = 900

    fun generate(title: String, author: String, dest: File): Boolean {
        return try {
            val safeTitle = title.ifBlank { "未命名" }
            val colors = palettes[abs(safeTitle.hashCode()) % palettes.size]

            val bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, W.toFloat(), H.toFloat(),
                    colors[0], colors[1], Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bg)

            // 内描边
            val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                color = 0x33FFF3E0
            }
            canvas.drawRect(44f, 44f, W - 44f, H - 44f, frame)

            // 顶部装饰短线
            val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x88FFF3E0.toInt()
                strokeWidth = 3f
            }
            canvas.drawLine(W / 2f - 46f, 210f, W / 2f + 46f, 210f, rule)

            // 书名（自动换行，最多 4 行）
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFF6EEDF.toInt()
                textSize = 62f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val lines = wrap(safeTitle, titlePaint, (W - 140).toFloat(), 4)
            var y = if (lines.size >= 4) 300f else 330f
            lines.forEach { line ->
                canvas.drawText(line, W / 2f, y, titlePaint)
                y += 84f
            }

            // 作者
            if (author.isNotBlank()) {
                val authorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xCCE8DDC9.toInt()
                    textSize = 30f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(author.take(18), W / 2f, y + 26f, authorPaint)
            }

            // 底部标签
            val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x99E8DDC9.toInt()
                textSize = 24f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("墨阅 · TXT", W / 2f, H - 92f, tagPaint)

            // 圆角裁切
            val rounded = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
            val rc = Canvas(rounded)
            val path = android.graphics.Path().apply {
                addRoundRect(RectF(0f, 0f, W.toFloat(), H.toFloat()), 18f, 18f, android.graphics.Path.Direction.CW)
            }
            rc.clipPath(path)
            rc.drawBitmap(bitmap, 0f, 0f, null)
            bitmap.recycle()

            dest.parentFile?.mkdirs()
            dest.outputStream().use { out ->
                rounded.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            rounded.recycle()
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun wrap(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        val out = ArrayList<String>()
        var current = StringBuilder()
        for (ch in text) {
            val test = current.toString() + ch
            if (current.isNotEmpty() && paint.measureText(test) > maxWidth) {
                out.add(current.toString())
                current = StringBuilder().append(ch)
                if (out.size >= maxLines) break
            } else {
                current.append(ch)
            }
        }
        if (current.isNotEmpty()) {
            if (out.size < maxLines) {
                out.add(current.toString())
            } else {
                var last = out.last()
                while (last.isNotEmpty() && paint.measureText("$last…") > maxWidth) {
                    last = last.dropLast(1)
                }
                out[out.size - 1] = "$last…"
            }
        }
        return if (out.isEmpty()) listOf(text.take(6)) else out
    }
}
