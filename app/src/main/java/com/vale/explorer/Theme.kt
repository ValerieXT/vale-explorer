package com.vale.explorer

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.ui.unit.sp
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset

/** Satu ramp netral grafit, satu aksen tinta biru. Warna kaya hanya di bar penyimpanan. */
data class Pal(
    val bg: Color, val surface: Color, val surface2: Color, val line: Color,
    val ink: Color, val ink2: Color, val ink3: Color,
    val accent: Color, val accentInk: Color, val onAccent: Color,
    val btn: Color, val onBtn: Color,
    val ok: Color, val warn: Color, val bad: Color,
    val photo: Color, val video: Color, val audio: Color,
)

val LightPal = Pal(
    bg = Color(0xFFF2F2F4), surface = Color.White, surface2 = Color(0xFFEDEDF0), line = Color(0x171C1C1E),
    ink = Color(0xFF1C1C1E), ink2 = Color(0xFF5B5B62), ink3 = Color(0xFF8A8A91),
    accent = Color(0xFF2F5BEA), accentInk = Color(0xFF2A51D1), onAccent = Color.White,
    btn = Color(0xFF2F5BEA), onBtn = Color.White,
    ok = Color(0xFF248A4E), warn = Color(0xFFA86A12), bad = Color(0xFFC8372D),
    photo = Color(0xFFE08A3C), video = Color(0xFFC94B64), audio = Color(0xFF2E9C8F),
)

val DarkPal = Pal(
    bg = Color(0xFF0E0E10), surface = Color(0xFF1A1A1D), surface2 = Color(0xFF26262A), line = Color(0x1FF2F2F4),
    ink = Color(0xFFF2F2F4), ink2 = Color(0xFFA6A6AD), ink3 = Color(0xFF707078),
    accent = Color(0xFF7090FF), accentInk = Color(0xFF8DA6FF), onAccent = Color(0xFF0E0E10),
    btn = Color(0xFFF2F2F4), onBtn = Color(0xFF111113),
    ok = Color(0xFF4CC27E), warn = Color(0xFFE0A43A), bad = Color(0xFFF0645A),
    photo = Color(0xFFE9A15F), video = Color(0xFFDD6A80), audio = Color(0xFF48B8AA),
)

val LocalPal = staticCompositionLocalOf { LightPal }
val pal: Pal @Composable get() = LocalPal.current

@Composable
fun ValeTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val p = if (dark) DarkPal else LightPal
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = p.accent, onPrimary = p.onAccent, background = p.bg, onBackground = p.ink,
        surface = p.surface, onSurface = p.ink, onSurfaceVariant = p.ink2, outline = p.line, outlineVariant = p.line,
        surfaceContainer = p.surface, surfaceContainerLow = p.surface, surfaceContainerHigh = p.surface,
        surfaceContainerHighest = p.surface2, secondaryContainer = p.surface2, surfaceTint = Color.Transparent,
    )
    // Tracking 0 untuk teks antarmuka; bawaan M3 (0.5sp) membuat teks kecil terlihat renggang.
    val ty = Typography().run {
        copy(
            bodyLarge = bodyLarge.copy(letterSpacing = 0.sp), bodyMedium = bodyMedium.copy(letterSpacing = 0.sp),
            bodySmall = bodySmall.copy(letterSpacing = 0.sp), labelLarge = labelLarge.copy(letterSpacing = 0.sp),
            labelMedium = labelMedium.copy(letterSpacing = 0.sp), labelSmall = labelSmall.copy(letterSpacing = 0.sp),
            titleMedium = titleMedium.copy(letterSpacing = 0.sp), titleSmall = titleSmall.copy(letterSpacing = 0.sp),
        )
    }
    CompositionLocalProvider(LocalPal provides p) { MaterialTheme(colorScheme = scheme, typography = ty, content = content) }
}

/** Pegas teredam kritis (Apple: damping 1.0, response ~0.33 dtk). Tanpa pantulan. */
val navSpring = spring(dampingRatio = 1f, stiffness = 380f, visibilityThreshold = IntOffset.VisibilityThreshold)

/** Tombol: mengecil 4% saat jari menempel, langsung, tanpa ripple. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.press(enabled: Boolean = true, onLong: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (down) 0.96f else 1f, spring(1f, Spring.StiffnessHigh), label = "press")
    graphicsLayer { scaleX = s; scaleY = s }
        .combinedClickable(interactionSource = src, indication = null, enabled = enabled, onLongClick = onLong, onClick = onClick)
}

/** Baris daftar: sorotan latar saat ditekan, seperti daftar iOS. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.rowPress(selected: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val p = pal
    background(
        when {
            selected -> p.accent.copy(alpha = 0.12f)
            down -> p.ink.copy(alpha = 0.06f)
            else -> Color.Transparent
        }
    ).combinedClickable(interactionSource = src, indication = null, onLongClick = onLong, onClick = onClick)
}
