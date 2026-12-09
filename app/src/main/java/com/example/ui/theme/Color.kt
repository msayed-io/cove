package com.example.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// ============================================================================
// Cove — Dual Adaptive Design System
//   • Dark Mode:  Stealth Silver & OLED Black (#000000 + Matte Charcoal + Platinum)
//   • Light Mode: Frosted Alabaster & Onyx Slate (#F4F6FA + Pure White Glass + Deep Slate + Cobalt)
// ============================================================================

@Immutable
data class CovePalette(
    val isDark: Boolean,

    // --- Surfaces ---
    val void: Color,
    val elevated: Color,
    val card: Color,
    val cardAlpha: Color,
    val dock: Color,
    val searchBar: Color,
    val searchBarFocused: Color,
    val segTrack: Color,
    val surfaceSubtle: Color,
    val scrimOverlay: Color,

    // --- Brand / Accents & Contrast Pairs ---
    val accentPrimary: Color,
    val accentPrimaryEnd: Color,
    val onAccentPrimary: Color,
    val accentSecondary: Color,
    val accentGlow: Color,

    // --- Hero Gradient ---
    val heroGradStart: Color,
    val heroGradMid: Color,
    val heroGradEnd: Color,

    // --- Atmospheric Radial Bloom ---
    val bloomCenter: Color,
    val bloomMid: Color,

    // --- Typography ---
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,

    // --- Borders & Dividers ---
    val borderSubtle: Color,
    val borderStandard: Color,
    val borderStrong: Color,
    val divider: Color,

    // --- Navigation / Badges / Secondary Actions ---
    val tabActiveBg: Color,
    val badgeSoftBg: Color,
    val badgeBorder: Color,
    val secondaryButtonBg: Color,
    val secondaryButtonContent: Color,

    // --- Semantic ---
    val error: Color,
    val errorContainer: Color,
    val onError: Color,
    val success: Color,

    // --- Frosted & Liquid Glass Parameters ---
    val glassFill: Color,
    val glassCardWashAlpha: Float,
    val glassCapsuleAlpha: Float,
    val glassDockAlpha: Float,
    val glassTopBevel: Color,

    // --- Brand Logo Tint (null preserves original metallic gradient on dark OLED) ---
    val logoTint: Color?
)

val DarkCovePalette = CovePalette(
    isDark = true,

    void = Color(0xFF000000),
    elevated = Color(0xFF0B0C0E),
    card = Color(0xFF111215),
    cardAlpha = Color(0xD9111215),
    dock = Color(0xFF000000),
    searchBar = Color(0xD90C0D0F),
    searchBarFocused = Color(0xFF000000),
    segTrack = Color(0xE6090A0C),
    surfaceSubtle = Color(0xFF16171A),
    scrimOverlay = Color(0xA6000000),

    accentPrimary = Color(0xFFF1F5F9),
    accentPrimaryEnd = Color(0xFFFFFFFF),
    onAccentPrimary = Color(0xFF000000),
    accentSecondary = Color(0xFFCBD5E1),
    accentGlow = Color(0xFF94A3B8),

    heroGradStart = Color(0xFF94A3B8),
    heroGradMid = Color(0xFFFFFFFF),
    heroGradEnd = Color(0xFFCBD5E1),

    bloomCenter = Color(0x26F1F5F9),
    bloomMid = Color(0x0DCBD5E1),

    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFF94A3B8),
    textMuted = Color(0xFF64748B),

    borderSubtle = Color(0x14FFFFFF),
    borderStandard = Color(0x1AFFFFFF),
    borderStrong = Color(0x29FFFFFF),
    divider = Color(0x0DFFFFFF),

    tabActiveBg = Color(0x26FFFFFF),
    badgeSoftBg = Color(0x26F1F5F9),
    badgeBorder = Color(0x4DF1F5F9),
    secondaryButtonBg = Color(0xFF111215),
    secondaryButtonContent = Color(0xFFFFFFFF),

    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
    onError = Color(0xFF690005),
    success = Color(0xFF34D399),

    glassFill = Color(0xFF000000),
    glassCardWashAlpha = 0.78f,
    glassCapsuleAlpha = 0.52f,
    glassDockAlpha = 0.56f,
    glassTopBevel = Color(0x1FFFFFFF),

    logoTint = null
)

val LightCovePalette = CovePalette(
    isDark = false,

    // Soft cool alabaster canvas (#F4F6FA) creates clean contrast behind pure-white frosted surfaces
    void = Color(0xFFF4F6FA),
    elevated = Color(0xFFFFFFFF),
    card = Color(0xFFFFFFFF),
    cardAlpha = Color(0xEBFFFFFF),
    dock = Color(0xFFFFFFFF),
    searchBar = Color(0xE6FFFFFF),
    searchBarFocused = Color(0xFFFFFFFF),
    segTrack = Color(0xFFE7ECF4),
    surfaceSubtle = Color(0xFFEAEFF6),
    scrimOverlay = Color(0x7A0F172A),

    // Deep Onyx Slate primary CTA + Crisp Cobalt highlight accent
    accentPrimary = Color(0xFF0F172A),
    accentPrimaryEnd = Color(0xFF1E293B),
    onAccentPrimary = Color(0xFFFFFFFF),
    accentSecondary = Color(0xFF334155),
    accentGlow = Color(0xFF1D4ED8),

    heroGradStart = Color(0xFF0F172A),
    heroGradMid = Color(0xFF1D4ED8),
    heroGradEnd = Color(0xFF334155),

    bloomCenter = Color(0x243B82F6),
    bloomMid = Color(0x1093C5FD),

    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF475569),
    textMuted = Color(0xFF64748B),

    borderSubtle = Color(0x140F172A),
    borderStandard = Color(0x1F0F172A),
    borderStrong = Color(0x2E0F172A),
    divider = Color(0x120F172A),

    tabActiveBg = Color(0x171D4ED8),
    badgeSoftBg = Color(0x171D4ED8),
    badgeBorder = Color(0x331D4ED8),
    secondaryButtonBg = Color(0xFFE2E8F0),
    secondaryButtonContent = Color(0xFF0F172A),

    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFEE2E2),
    onError = Color(0xFFFFFFFF),
    success = Color(0xFF047857),

    glassFill = Color(0xFFFFFFFF),
    glassCardWashAlpha = 0.86f,
    glassCapsuleAlpha = 0.82f,
    glassDockAlpha = 0.88f,
    glassTopBevel = Color(0xCCFFFFFF),

    logoTint = Color(0xFF0F172A)
)

val LocalCovePalette = staticCompositionLocalOf { DarkCovePalette }

val CoveColors: CovePalette
    @Composable
    @ReadOnlyComposable
    get() = LocalCovePalette.current

// ============================================================================
// Legacy Static Tokens (Kept for backward compatibility & non-composable tests)
// ============================================================================
object CG {
    val Void = Color(0xFF000000)
    val Elevated = Color(0xFF0B0C0E)
    val Card = Color(0xFF111215)
    val CardAlpha = Color(0xD9111215)
    val Dock = Color(0xE60C0D0F)
    val SearchBar = Color(0xD90C0D0F)
    val SegTrack = Color(0xE6090A0C)

    val Cobalt = Color(0xFFF1F5F9)
    val CobaltLight = Color(0xFFFFFFFF)
    val CobaltGlow = Color(0xFF94A3B8)
    val Indigo = Color(0xFFCBD5E1)
    val BloomMid = Color(0xFF334155)

    val Platinum = Color(0xFFF1F5F9)
    val SilverPrimary = Color(0xFFFFFFFF)
    val SilverAccent = Color(0xFFCBD5E1)
    val SilverGlow = Color(0xFF94A3B8)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextMuted = Color(0xFF94A3B8)
    val TextDim = Color(0xFF64748B)
    val Slate300 = Color(0xFFCBD5E1)

    val Border10 = Color(0x1AFFFFFF)
    val Border09 = Color(0x17FFFFFF)
    val Border12 = Color(0x1FFFFFFF)
    val Border08 = Color(0x14FFFFFF)
    val Divider05 = Color(0x0DFFFFFF)

    val BadgeLockBg = Color(0x0DFFFFFF)
    val BadgeCheckBg = Color(0x26F1F5F9)
    val BadgeCheckBorder = Color(0x4DF1F5F9)
    val TabActiveBg = Color(0x26FFFFFF)

    val Error = Color(0xFFFFB4AB)
    val ErrorContainer = Color(0xFF93000A)
    val OnError = Color(0xFF690005)
    val Success = Color(0xFF34D399)

    val RadiusCard = 30.dp
    val RadiusXs = 6.dp
    val RadiusSm = 10.dp
    val RadiusMd = 14.dp
    val RadiusLg = 18.dp
    val RadiusXl = 22.dp
    val Radius2Xl = 28.dp
    val Radius3Xl = 36.dp

    val Space4 = 4.dp
    val Space8 = 8.dp
    val Space12 = 12.dp
    val Space16 = 16.dp
    val Space20 = 20.dp
    val Space24 = 24.dp
    val Space32 = 32.dp
    val Space40 = 40.dp
    val Space48 = 48.dp
}

object OmniGetDesignTokens {
    val Surface0 = CG.Void
    val Surface1 = CG.Card
    val Surface2 = CG.Elevated
    val Surface3 = Color(0xFF16171A)
    val Surface4 = Color(0xFF1C1D21)
    val SurfaceGlass = CG.CardAlpha

    val TextPrimary = CG.TextPrimary
    val TextSecondary = CG.TextMuted
    val TextMuted = CG.TextDim
    val TextQuaternary = Color(0x4D94A3B8)

    val Accent = CG.Platinum
    val AccentHover = CG.SilverAccent
    val AccentPressed = CG.SilverPrimary
    val AccentTint = CG.TabActiveBg

    val SuccessText = CG.Success
    val SuccessBg = CG.BadgeCheckBg
    val DangerText = CG.Error
    val DangerBg = CG.ErrorContainer

    val RadiusXs = CG.RadiusXs
    val RadiusSm = CG.RadiusSm
    val RadiusMd = CG.RadiusMd
    val RadiusLg = CG.RadiusLg
    val RadiusXl = CG.RadiusXl
    val Radius2Xl = CG.Radius2Xl
    val Radius3Xl = CG.Radius3Xl

    val Space4 = CG.Space4
    val Space8 = CG.Space8
    val Space12 = CG.Space12
    val Space16 = CG.Space16
    val Space20 = CG.Space20
    val Space24 = CG.Space24
    val Space32 = CG.Space32
    val Space40 = CG.Space40
    val Space48 = CG.Space48
}

val ObsidianSurface = CG.Void
val ObsidianSurfaceDim = CG.Void
val ObsidianSurfaceBright = CG.Card
val ObsidianSurfaceContainerLowest = CG.Void
val ObsidianSurfaceContainerLow = CG.Elevated
val ObsidianSurfaceContainer = CG.Card
val ObsidianSurfaceContainerHigh = CG.Card
val ObsidianSurfaceContainerHighest = Color(0xFF16171A)
val ObsidianOnSurface = CG.TextPrimary
val ObsidianOnSurfaceVariant = CG.TextMuted
val ObsidianInverseSurface = CG.TextPrimary
val ObsidianInverseOnSurface = CG.Void
val ObsidianOutline = Color(0x338D90A0)
val ObsidianOutlineVariant = Color(0xFF434655)
val ObsidianSurfaceTint = CG.Platinum

val ObsidianPrimary = CG.Platinum
val ObsidianOnPrimary = Color(0xFF000000)
val ObsidianPrimaryContainer = Color(0xFF1E2026)
val ObsidianOnPrimaryContainer = Color(0xFFFFFFFF)
val ObsidianInversePrimary = Color(0xFF000000)

val ObsidianSecondary = CG.SilverAccent
val ObsidianOnSecondary = Color(0xFF000000)
val ObsidianSecondaryContainer = Color(0xFF262830)
val ObsidianOnSecondaryContainer = Color(0xFFF1F5F9)

val ObsidianTertiary = Color(0xFFCBD5E1)
val ObsidianOnTertiary = Color(0xFF000000)
val ObsidianTertiaryContainer = Color(0xFF1E2026)
val ObsidianOnTertiaryContainer = Color(0xFFEDF0FF)

val ObsidianError = CG.Error
val ObsidianOnError = CG.OnError
val ObsidianErrorContainer = CG.ErrorContainer
val ObsidianOnErrorContainer = Color(0xFFFFDAD6)

val ObsidianBackground = CG.Void
val ObsidianOnBackground = CG.TextPrimary
val ObsidianSurfaceVariant = Color(0xFF16171A)

val OledBlack = CG.Void
val OledSurface = CG.Card
val AccentSkyBlue = CG.Platinum
val SilverZinc = CG.TextMuted

val TextWhite = CG.TextPrimary
val TextGray = CG.TextMuted
val TextMuted = CG.TextDim
val SurfaceCard = CG.Card
val SuccessGreen = CG.Success
val ErrorRed = CG.Error
