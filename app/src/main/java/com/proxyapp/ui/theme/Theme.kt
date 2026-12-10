package com.proxyapp.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.proxyapp.data.ProxyConfig

// 1. ONYX GOLD (Dark - Default)
private val OnyxGoldColorScheme = darkColorScheme(
    primary = Color(0xFFE0B252),                 // #E0B252 Warm Gold
    onPrimary = Color(0xFF0A0A0C),
    primaryContainer = Color(0xFF262112),
    onPrimaryContainer = Color(0xFFF3CC78),      // Accent Glow

    secondary = Color(0xFFFACC15),            // Warning #FACC15
    onSecondary = Color(0xFF0A0A0C),
    secondaryContainer = Color(0xFF1C1C20),
    onSecondaryContainer = Color(0xFFF2F0EA),

    tertiary = Color(0xFFE0B252),
    onTertiary = Color(0xFF0A0A0C),

    background = Color(0xFF0A0A0C),             // #0A0A0C
    onBackground = Color(0xFFF2F0EA),          // #F2F0EA

    surface = Color(0xFF131316),                // #131316
    onSurface = Color(0xFFF2F0EA),
    surfaceVariant = Color(0xFF1C1C20),        // #1C1C20
    onSurfaceVariant = Color(0xFFB5B2A8),      // #B5B2A8

    outline = Color(0xFF27272C),               // #27272C
    outlineVariant = Color(0xFF1C1C20),

    error = Color(0xFFEF4444),                 // #EF4444 Danger
    onError = Color(0xFFFFFFFF)
)

// 2. PAPER MONO (Light - #0FA3B1 Accent)
private val PaperMonoColorScheme = lightColorScheme(
    primary = Color(0xFF0FA3B1),                 // #0FA3B1 Vibrant Teal Accent
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0F7FA),
    onPrimaryContainer = Color(0xFF0FA3B1),

    secondary = Color(0xFFD97706),            // Warning #D97706
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0F7FA),
    onSecondaryContainer = Color(0xFF0FA3B1),

    tertiary = Color(0xFF0FA3B1),
    onTertiary = Color(0xFFFFFFFF),

    background = Color(0xFFFAFAFA),             // #FAFAFA Paper Light
    onBackground = Color(0xFF111111),          // #111111 Text

    surface = Color(0xFFFFFFFF),                // #FFFFFF Pure White Card
    onSurface = Color(0xFF111111),
    surfaceVariant = Color(0xFFF1F5F9),        // #F1F5F9 Soft Surface
    onSurfaceVariant = Color(0xFF475569),      // #475569 Text 2

    outline = Color(0xFFE2E8F0),               // #E2E8F0 Border
    outlineVariant = Color(0xFFCBD5E1),

    error = Color(0xFFDC2626),                 // #DC2626 Danger
    onError = Color(0xFFFFFFFF)
)

@Composable
fun ProxyHubTheme(
    themeMode: ProxyConfig.AppThemeMode? = ProxyConfig.AppThemeMode.ONYX_GOLD,
    content: @Composable () -> Unit
) {
    val safeMode = themeMode ?: ProxyConfig.AppThemeMode.ONYX_GOLD
    val colorScheme = when (safeMode) {
        ProxyConfig.AppThemeMode.ONYX_GOLD -> OnyxGoldColorScheme
        ProxyConfig.AppThemeMode.PAPER_MONO -> PaperMonoColorScheme
    }

    val isLight = safeMode == ProxyConfig.AppThemeMode.PAPER_MONO
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            var ctx = view.context
            while (ctx is android.content.ContextWrapper) {
                if (ctx is Activity) {
                    WindowCompat.getInsetsController(ctx.window, view)
                        .isAppearanceLightStatusBars = isLight
                    break
                }
                ctx = ctx.baseContext
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        content = content
    )
}
