package com.phoneuse.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Design tokens for the light and dark themes. */
@Immutable
data class PuColors(
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val line: Color,
    val lineSoft: Color,
    val inputBorder: Color,
    val text: Color,
    val textSub: Color,
    /** Secondary body text (step lines, card bodies). */
    val text2: Color,
    val bubble: Color,
    /** Fill of primary buttons and the send/stop circles: the accent blue. Switches turn green ([success]). */
    val primary: Color,
    val onPrimary: Color,
    val accent: Color,
    val accentText: Color,
    val accentSoft: Color,
    val accentBorder: Color,
    val danger: Color,
    val dangerSoft: Color,
    val dangerBorder: Color,
    val money: Color,
    val moneySoft: Color,
    val moneyBorder: Color,
    val secure: Color,
    val secureSoft: Color,
    val secureBorder: Color,
    val success: Color,
    /** Sunken boxes inside cards (file lists, quoted content). */
    val sunken: Color,
    val chip: Color,
    val segmentBg: Color,
    val segmentOn: Color,
    val switchOff: Color,
    val radioOff: Color,
    val scrim: Color,
    val glow: Color,
    val agentDot: Color,
    val liveBg: Color,
    val liveBorder: Color,
    val liveText: Color,
    /** Memory purple: used-memory chips, the "기억했어요" line. */
    val memory: Color,
    val memorySoft: Color,
    val memoryText: Color,
    /** Background of a memory the app is not sure about ("맞나요?"). */
    val guessBg: Color,
)

/** The iPhone palette: grouped-grey background, white surfaces, the blue accent, green switches, red danger. */
val LightPu = PuColors(
    dark = false,
    bg = Color(0xFFF2F2F7),
    surface = Color(0xFFFFFFFF),
    line = Color(0xFFE5E5EA),
    lineSoft = Color(0xFFE9E9EE),
    inputBorder = Color(0xFFD1D1D6),
    text = Color(0xFF1C1C1E),
    textSub = Color(0xFF8E8E93),
    text2 = Color(0xFF3C3C43),
    bubble = Color(0xFFE9E9EA),
    primary = Color(0xFF007AFF),
    onPrimary = Color(0xFFFFFFFF),
    accent = Color(0xFF007AFF),
    accentText = Color(0xFF005FCC),
    accentSoft = Color(0xFFE9F2FE),
    accentBorder = Color(0xFFC5DCFB),
    danger = Color(0xFFFF3B30),
    dangerSoft = Color(0xFFFFE9E6),
    dangerBorder = Color(0xFFFBC7C1),
    money = Color(0xFFC25E00),
    moneySoft = Color(0xFFFDF0E1),
    moneyBorder = Color(0xFFF7D9AC),
    secure = Color(0xFF1C1C1E),
    secureSoft = Color(0xFFF2F2F7),
    secureBorder = Color(0xFFE5E5EA),
    success = Color(0xFF34C759),
    sunken = Color(0xFFF2F2F7),
    chip = Color(0xFFF3F3F8),
    segmentBg = Color(0xFFE9E9EA),
    segmentOn = Color(0xFFFFFFFF),
    switchOff = Color(0xFFE9E9EA),
    radioOff = Color(0xFFC7C7CC),
    scrim = Color(0x401C1C1E),
    glow = Color(0xFF007AFF),
    agentDot = Color(0xFF007AFF),
    liveBg = Color(0xFFE9F2FE),
    liveBorder = Color(0xFFC5DCFB),
    liveText = Color(0xFF005FCC),
    memory = Color(0xFFAF52DE),
    memorySoft = Color(0xFFF5EBFC),
    memoryText = Color(0xFF8B3FB8),
    guessBg = Color(0xFFF4F7FC),
)

val DarkPu = PuColors(
    dark = true,
    bg = Color(0xFF000000),
    surface = Color(0xFF1C1C1E),
    line = Color(0xFF38383A),
    lineSoft = Color(0xFF2C2C2E),
    inputBorder = Color(0xFF48484A),
    text = Color(0xFFFFFFFF),
    textSub = Color(0xFF8E8E93),
    text2 = Color(0xFFC7C7CC),
    bubble = Color(0xFF2C2C2E),
    primary = Color(0xFF0A84FF),
    onPrimary = Color(0xFFFFFFFF),
    accent = Color(0xFF0A84FF),
    accentText = Color(0xFF6EA8FE),
    accentSoft = Color(0xFF12263C),
    accentBorder = Color(0xFF2A4667),
    danger = Color(0xFFFF453A),
    dangerSoft = Color(0xFF3A211D),
    dangerBorder = Color(0xFF5A302A),
    money = Color(0xFFFF9F0A),
    moneySoft = Color(0xFF372708),
    moneyBorder = Color(0xFF5F4310),
    secure = Color(0xFFFFFFFF),
    secureSoft = Color(0xFF2C2C2E),
    secureBorder = Color(0xFF38383A),
    success = Color(0xFF34C759),
    sunken = Color(0xFF2C2C2E),
    chip = Color(0xFF26262A),
    segmentBg = Color(0xFF2C2C2E),
    // A grey capsule in the dark theme: white text on a white capsule would vanish (the iOS dark segmented control).
    segmentOn = Color(0xFF636366),
    switchOff = Color(0xFF39393D),
    radioOff = Color(0xFF636366),
    scrim = Color(0x73000000),
    glow = Color(0xFF0A84FF),
    agentDot = Color(0xFF0A84FF),
    liveBg = Color(0xFF12263C),
    liveBorder = Color(0xFF2A4667),
    liveText = Color(0xFF6EA8FE),
    memory = Color(0xFFDA8FFF),
    memorySoft = Color(0xFF2C2137),
    memoryText = Color(0xFFCF8BF7),
    guessBg = Color(0xFF232A33),
)

val LocalPu = staticCompositionLocalOf { LightPu }

/** Shorthand for the current palette. */
val pu: PuColors
    @Composable get() = LocalPu.current

/** The tokens as the Material3 scheme: [dark] picks the pair, [c] the palette that dresses it. */
fun toScheme(dark: Boolean, c: PuColors): ColorScheme = if (dark) {
    darkColorScheme(
        primary = c.primary, onPrimary = c.onPrimary, background = c.bg, onBackground = c.text,
        surface = c.surface, onSurface = c.text, onSurfaceVariant = c.textSub, outline = c.inputBorder,
        outlineVariant = c.line, error = c.danger, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
        surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surface, scrim = Color.Black,
    )
} else {
    lightColorScheme(
        primary = c.primary, onPrimary = c.onPrimary, background = c.bg, onBackground = c.text,
        surface = c.surface, onSurface = c.text, onSurfaceVariant = c.textSub, outline = c.inputBorder,
        outlineVariant = c.line, error = c.danger, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
        surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surface, scrim = Color.Black,
    )
}