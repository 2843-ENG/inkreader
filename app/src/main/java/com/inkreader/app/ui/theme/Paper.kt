package com.inkreader.app.ui.theme

/**
 * 纸张色的取色工具。
 *
 * 阅读页只有「纸张」一个色彩来源：正文、菜单、面板全部从纸张色推导，
 * 这样选「纯黑」时不会再出现一条比正文亮的菜单色带。
 */
internal object Paper {

    /** 纸张是否偏亮。用来决定正文用深字还是浅字、菜单走浅色还是深色变体。 */
    fun isLight(argb: Long): Boolean = luminance(argb) > 0.5

    private fun luminance(argb: Long): Double {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
    }

    /**
     * 阅读菜单 / 面板的底色。
     *
     * - 深色纸张：向暖灰微提亮，和正文拉开一档（纯黑 → #191713，夜间 → #25221E）。
     * - 浅色纸张 + 浅色界面：向暖白提亮（纸白 → #FBF8F3）。
     * - 浅色纸张 + 深色界面（用户强制深色外观）：按比例压到深色，保留纸张色相。
     */
    fun surface(paper: Long, darkUi: Boolean): Long = when {
        !isLight(paper) -> blend(paper, 0xFF2E2A24, 0.55f)
        darkUi -> scaleToLuminance(paper, 0.11)
        else -> blend(paper, 0xFFFFFDF9, 0.55f)
    }

    private fun blend(from: Long, to: Long, t: Float): Long {
        val f = t.coerceIn(0f, 1f)
        fun channel(shift: Int): Long {
            val a = (from shr shift) and 0xFF
            val b = (to shr shift) and 0xFF
            return (a + (b - a) * f).toLong().coerceIn(0L, 255L)
        }
        return argb(channel(16), channel(8), channel(0))
    }

    private fun scaleToLuminance(color: Long, target: Double): Long {
        val r = ((color shr 16) and 0xFF).toDouble()
        val g = ((color shr 8) and 0xFF).toDouble()
        val b = (color and 0xFF).toDouble()
        val lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
        if (lum <= 0.001) return color
        val k = (target / lum).coerceIn(0.0, 1.0)
        fun channel(v: Double) = (v * k).toLong().coerceIn(0L, 255L)
        return argb(channel(r), channel(g), channel(b))
    }

    private fun argb(r: Long, g: Long, b: Long): Long =
        (0xFFL shl 24) or (r shl 16) or (g shl 8) or b
}
