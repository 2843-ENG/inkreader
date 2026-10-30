package com.inkreader.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.inkreader.app.data.repo.AppThemeMode

// ---------- 品牌色 ----------
val InkBrown = Color(0xFF8A6A4B)
val InkBrownDeep = Color(0xFF5C4227)
val InkBrownLight = Color(0xFFC9A77E)
val InkGreen = Color(0xFF5E6B5A)
val PaperWarm = Color(0xFFF7F3EC)
val PaperWhite = Color(0xFFFFFDF9)
val PaperCream = Color(0xFFEDE4D4)
val InkText = Color(0xFF2B2620)
val InkTextSoft = Color(0xFF6B6155)

/** 启动窗口底色：必须和下面两套 scheme 的 background 一致，否则启动会闪一下别的颜色。 */
val WindowBgLight = PaperWarm
val WindowBgDark = Color(0xFF14120F)

/** 深色界面上的墨色，供「浅色纸张 + 强制深色外观」时的阅读菜单使用。 */
val InkOnDark = Color(0xFFE8E1D5)
val InkOnDarkSoft = Color(0xFFB3A897)

private val LightScheme = lightColorScheme(
    primary = InkBrown,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF0E2D0),
    onPrimaryContainer = InkBrownDeep,
    secondary = InkGreen,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3E8DE),
    onSecondaryContainer = Color(0xFF2E3A2C),
    tertiary = Color(0xFF9C6A5A),
    background = PaperWarm,
    onBackground = InkText,
    surface = PaperWhite,
    onSurface = InkText,
    surfaceVariant = PaperCream,
    onSurfaceVariant = InkTextSoft,
    surfaceContainer = Color(0xFFF1EBE0),
    surfaceContainerHigh = Color(0xFFEBE4D7),
    surfaceContainerLow = Color(0xFFFAF7F1),
    outline = Color(0xFFD5C8B4),
    outlineVariant = Color(0xFFE6DCCC),
    error = Color(0xFFB3261E),
    onError = Color.White,
    scrim = Color(0x99000000)
)

private val DarkScheme = darkColorScheme(
    primary = InkBrownLight,
    onPrimary = Color(0xFF2A1F14),
    primaryContainer = Color(0xFF4A3826),
    onPrimaryContainer = Color(0xFFF2DFC8),
    secondary = Color(0xFFA9BAA3),
    onSecondary = Color(0xFF1B241A),
    secondaryContainer = Color(0xFF33402F),
    onSecondaryContainer = Color(0xFFD6E3D0),
    tertiary = Color(0xFFD3A392),
    background = Color(0xFF14120F),
    onBackground = Color(0xFFE8E1D5),
    surface = Color(0xFF1C1915),
    onSurface = Color(0xFFE8E1D5),
    surfaceVariant = Color(0xFF2A251E),
    onSurfaceVariant = Color(0xFFB3A897),
    surfaceContainer = Color(0xFF211D18),
    surfaceContainerHigh = Color(0xFF2A251E),
    surfaceContainerLow = Color(0xFF181512),
    outline = Color(0xFF4A4238),
    outlineVariant = Color(0xFF332D25),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    scrim = Color(0xCC000000)
)

// 阅读纸张的唯一定义在 data/repo/SettingsStore.kt 的 ReaderThemes，
// 这里只放「界面配色」，不要再复制一份纸张色，否则两处会各自漂移。

// ---------- 字体 ----------
val SerifFamily = FontFamily.Serif
val SansFamily = FontFamily.SansSerif

val InkTypography = androidx.compose.material3.Typography(
    displaySmall = TextStyle(
        fontFamily = SerifFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        letterSpacing = 0.5.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = SerifFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        letterSpacing = 0.3.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = SerifFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp
    ),
    titleLarge = TextStyle(
        fontFamily = SerifFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp
    ),
    titleMedium = TextStyle(
        fontFamily = SansFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = SansFamily,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = SansFamily,
        fontSize = 13.5.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontFamily = SansFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp
    ),
    labelMedium = TextStyle(
        fontFamily = SansFamily,
        fontSize = 11.5.sp
    )
)

@Composable
fun InkTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val scheme = if (darkTheme) DarkScheme else LightScheme
    MaterialTheme(
        colorScheme = scheme,
        typography = InkTypography,
        content = content
    )
}

/**
 * 「应用外观」的明暗判定：只服务书架 / 云端 / 设置页这些界面本身。
 * 阅读页的正文与菜单由纸张决定，不走这里。
 */
@Composable
fun resolveDarkTheme(mode: AppThemeMode): Boolean = when (mode) {
    AppThemeMode.System -> isSystemInDarkTheme()
    AppThemeMode.Light -> false
    AppThemeMode.Dark -> true
}
