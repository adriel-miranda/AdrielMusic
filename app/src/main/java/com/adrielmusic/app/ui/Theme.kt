package com.adrielmusic.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.adrielmusic.app.R
import com.adrielmusic.app.data.Accent
import com.adrielmusic.app.data.ThemeMode

val Montserrat = FontFamily(
    Font(R.font.montserrat_600, FontWeight.SemiBold),
    Font(R.font.montserrat_700, FontWeight.Bold),
    Font(R.font.montserrat_800_italic, FontWeight.ExtraBold, FontStyle.Italic),
)

/** Cores tiradas da marca. */
object Brand {
    val Black = Color(0xFF07030F)
    val Violet = Color(0xFF7A1CFF)
    val Purple = Color(0xFFA24BFF)
    val Magenta = Color(0xFFE02BFF)
    val Indigo = Color(0xFF4B1BFF)
    val swoosh = Brush.linearGradient(listOf(Violet, Magenta))
}

private data class AccentColors(val dark: Color, val light: Color, val containerDark: Color, val containerLight: Color)

private fun Accent.colors() = when (this) {
    Accent.PURPLE -> AccentColors(Color(0xFFB57BFF), Color(0xFF7418E8), Color(0xFF3B1470), Color(0xFFECDDFF))
    Accent.MAGENTA -> AccentColors(Color(0xFFEE7BFF), Color(0xFFA80FC4), Color(0xFF560F66), Color(0xFFFBDCFF))
    Accent.INDIGO -> AccentColors(Color(0xFF9C8CFF), Color(0xFF4A22E0), Color(0xFF28157A), Color(0xFFE2DEFF))
}

@Composable
fun isDark(mode: ThemeMode) = when (mode) {
    ThemeMode.DARK, ThemeMode.BLACK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun AdrielMusicTheme(mode: ThemeMode, accent: Accent, content: @Composable () -> Unit) {
    val a = accent.colors()
    val scheme = if (isDark(mode)) {
        val black = mode == ThemeMode.BLACK
        darkColorScheme(
            primary = a.dark, onPrimary = Color(0xFF1B0438),
            primaryContainer = a.containerDark, onPrimaryContainer = Color(0xFFF3E8FF),
            secondary = a.dark, onSecondary = Color(0xFF1B0438),
            secondaryContainer = a.containerDark, onSecondaryContainer = Color(0xFFF3E8FF),
            background = if (black) Color.Black else Brand.Black, onBackground = Color(0xFFF6F1FF),
            surface = if (black) Color.Black else Brand.Black, onSurface = Color(0xFFF6F1FF),
            surfaceVariant = Color(0xFF211636), onSurfaceVariant = Color(0xFFB9ABD1),
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = if (black) Color(0xFF0B0712) else Color(0xFF110A1F),
            surfaceContainer = if (black) Color(0xFF0F0A18) else Color(0xFF150D26),
            surfaceContainerHigh = Color(0xFF1C1230), surfaceContainerHighest = Color(0xFF261A3E),
            outline = Color(0xFF6A5A87), outlineVariant = Color(0xFF2E2147),
        )
    } else {
        lightColorScheme(
            primary = a.light, onPrimary = Color.White,
            primaryContainer = a.containerLight, onPrimaryContainer = Color(0xFF26074F),
            secondary = a.light, onSecondary = Color.White,
            secondaryContainer = a.containerLight, onSecondaryContainer = Color(0xFF26074F),
            background = Color(0xFFFAF8FE), onBackground = Color(0xFF190F2B),
            surface = Color(0xFFFAF8FE), onSurface = Color(0xFF190F2B),
            surfaceVariant = Color(0xFFEAE3F6), onSurfaceVariant = Color(0xFF5D5073),
            surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF5F0FC),
            surfaceContainer = Color(0xFFF0EAF9), surfaceContainerHigh = Color(0xFFEAE3F6),
            surfaceContainerHighest = Color(0xFFE3DAF2),
            outline = Color(0xFF85779C), outlineVariant = Color(0xFFD8CDE9),
        )
    }
    val base = Typography()
    fun androidx.compose.ui.text.TextStyle.brand(w: FontWeight = FontWeight.Bold) = copy(fontFamily = Montserrat, fontWeight = w)
    MaterialTheme(
        colorScheme = scheme,
        typography = base.copy(
            headlineLarge = base.headlineLarge.brand().copy(fontSize = 30.sp, letterSpacing = (-0.5).sp),
            headlineMedium = base.headlineMedium.brand().copy(fontSize = 26.sp, letterSpacing = (-0.4).sp),
            headlineSmall = base.headlineSmall.brand().copy(fontSize = 22.sp, letterSpacing = (-0.2).sp),
            titleLarge = base.titleLarge.brand().copy(fontSize = 19.sp),
            titleMedium = base.titleMedium.brand(FontWeight.SemiBold).copy(fontSize = 15.sp, letterSpacing = 0.sp),
            labelLarge = base.labelLarge.brand(FontWeight.SemiBold).copy(letterSpacing = 0.sp),
        ),
        content = content,
    )
}
