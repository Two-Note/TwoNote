package org.twonote.plugins.ui.theme.dhbw
import androidx.compose.ui.graphics.Color

// ── Light (exact values from App.tsx DHBW light theme) ────────────────────────
// primary  → accent / btnBg
val primaryLight = Color(0xFFE2001A)
val onPrimaryLight = Color(0xFFFFFFFF)              // btnText
val primaryContainerLight = Color(0xFFE2001A)       // accent
val onPrimaryContainerLight = Color(0xFFFFFFFF)     // btnText

// secondary → textMuted / toolActive
val secondaryLight = Color(0xFF5C6971)              // textMuted
val onSecondaryLight = Color(0xFFFFFFFF)
val secondaryContainerLight = Color(0xFFD8DFE2)     // toolActive
val onSecondaryContainerLight = Color(0xFF1A1E20)   // text

// tertiary → toolHover / tabBarBg
val tertiaryLight = Color(0xFF5C6971)               // textMuted (same family)
val onTertiaryLight = Color(0xFFFFFFFF)
val tertiaryContainerLight = Color(0xFFE2E6E8)      // toolHover / tabBarBg
val onTertiaryContainerLight = Color(0xFF1A1E20)    // text

// error
val errorLight = Color(0xFFBA1A1A)
val onErrorLight = Color(0xFFFFFFFF)
val errorContainerLight = Color(0xFFFFDAD6)
val onErrorContainerLight = Color(0xFF93000A)

// backgrounds / surfaces
val backgroundLight = Color(0xFFFCFCFC)             // canvasBg
val onBackgroundLight = Color(0xFF1A1E20)           // text
val surfaceLight = Color(0xFFFCFCFC)                // canvasBg
val onSurfaceLight = Color(0xFF1A1E20)              // text
val surfaceVariantLight = Color(0xFFE2E6E8)         // toolHover / tabBarBg
val onSurfaceVariantLight = Color(0xFF5C6971)       // textMuted
val outlineLight = Color(0xFFE5E5E5)                // border
val outlineVariantLight = Color(0xFFD0D8DC)         // inputBorder
val scrimLight = Color(0xFF000000)
val inverseSurfaceLight = Color(0xFF1E2428)         // dark workspaceBg
val inverseOnSurfaceLight = Color(0xFFE8EDEF)       // dark text
val inversePrimaryLight = Color(0xFFE2001A)         // accent stays
val surfaceDimLight = Color(0xFFD8DFE2)             // toolActive
val surfaceBrightLight = Color(0xFFFFFFFF)          // modalBg
val surfaceContainerLowestLight = Color(0xFFFFFFFF) // modalBg
val surfaceContainerLowLight = Color(0xFFF5F7F8)    // inputBg
val surfaceContainerLight = Color(0xFFF0F2F3)       // workspaceBg
val surfaceContainerHighLight = Color(0xFFEAEEF0)   // tabInactiveBg
val surfaceContainerHighestLight = Color(0xFFE2E6E8) // tabBarBg / toolHover

// ── Light Medium Contrast (borders/outlines tightened) ────────────────────────
val primaryLightMediumContrast = Color(0xFFE2001A)
val onPrimaryLightMediumContrast = Color(0xFFFFFFFF)
val primaryContainerLightMediumContrast = Color(0xFFE2001A)
val onPrimaryContainerLightMediumContrast = Color(0xFFFFFFFF)
val secondaryLightMediumContrast = Color(0xFF5C6971)
val onSecondaryLightMediumContrast = Color(0xFFFFFFFF)
val secondaryContainerLightMediumContrast = Color(0xFFD8DFE2)
val onSecondaryContainerLightMediumContrast = Color(0xFF1A1E20)
val tertiaryLightMediumContrast = Color(0xFF5C6971)
val onTertiaryLightMediumContrast = Color(0xFFFFFFFF)
val tertiaryContainerLightMediumContrast = Color(0xFFE2E6E8)
val onTertiaryContainerLightMediumContrast = Color(0xFF1A1E20)
val errorLightMediumContrast = Color(0xFFBA1A1A)
val onErrorLightMediumContrast = Color(0xFFFFFFFF)
val errorContainerLightMediumContrast = Color(0xFFFFDAD6)
val onErrorContainerLightMediumContrast = Color(0xFF93000A)
val backgroundLightMediumContrast = Color(0xFFFCFCFC)
val onBackgroundLightMediumContrast = Color(0xFF1A1E20)
val surfaceLightMediumContrast = Color(0xFFFCFCFC)
val onSurfaceLightMediumContrast = Color(0xFF1A1E20)
val surfaceVariantLightMediumContrast = Color(0xFFE2E6E8)
val onSurfaceVariantLightMediumContrast = Color(0xFF5C6971)
val outlineLightMediumContrast = Color(0xFFD0D8DC)  // inputBorder (tighter)
val outlineVariantLightMediumContrast = Color(0xFFE5E5E5)
val scrimLightMediumContrast = Color(0xFF000000)
val inverseSurfaceLightMediumContrast = Color(0xFF1E2428)
val inverseOnSurfaceLightMediumContrast = Color(0xFFE8EDEF)
val inversePrimaryLightMediumContrast = Color(0xFFE2001A)
val surfaceDimLightMediumContrast = Color(0xFFD8DFE2)
val surfaceBrightLightMediumContrast = Color(0xFFFFFFFF)
val surfaceContainerLowestLightMediumContrast = Color(0xFFFFFFFF)
val surfaceContainerLowLightMediumContrast = Color(0xFFF5F7F8)
val surfaceContainerLightMediumContrast = Color(0xFFF0F2F3)
val surfaceContainerHighLightMediumContrast = Color(0xFFEAEEF0)
val surfaceContainerHighestLightMediumContrast = Color(0xFFE2E6E8)

// ── Light High Contrast (text forced to pure black, borders maximised) ─────────
val primaryLightHighContrast = Color(0xFFE2001A)
val onPrimaryLightHighContrast = Color(0xFFFFFFFF)
val primaryContainerLightHighContrast = Color(0xFFE2001A)
val onPrimaryContainerLightHighContrast = Color(0xFFFFFFFF)
val secondaryLightHighContrast = Color(0xFF5C6971)
val onSecondaryLightHighContrast = Color(0xFFFFFFFF)
val secondaryContainerLightHighContrast = Color(0xFFD8DFE2)
val onSecondaryContainerLightHighContrast = Color(0xFF000000)
val tertiaryLightHighContrast = Color(0xFF5C6971)
val onTertiaryLightHighContrast = Color(0xFFFFFFFF)
val tertiaryContainerLightHighContrast = Color(0xFFE2E6E8)
val onTertiaryContainerLightHighContrast = Color(0xFF000000)
val errorLightHighContrast = Color(0xFFBA1A1A)
val onErrorLightHighContrast = Color(0xFFFFFFFF)
val errorContainerLightHighContrast = Color(0xFFFFDAD6)
val onErrorContainerLightHighContrast = Color(0xFF000000)
val backgroundLightHighContrast = Color(0xFFFCFCFC)
val onBackgroundLightHighContrast = Color(0xFF000000)
val surfaceLightHighContrast = Color(0xFFFCFCFC)
val onSurfaceLightHighContrast = Color(0xFF000000)
val surfaceVariantLightHighContrast = Color(0xFFE2E6E8)
val onSurfaceVariantLightHighContrast = Color(0xFF000000)
val outlineLightHighContrast = Color(0xFF1A1E20)    // text (maximum contrast)
val outlineVariantLightHighContrast = Color(0xFF5C6971)
val scrimLightHighContrast = Color(0xFF000000)
val inverseSurfaceLightHighContrast = Color(0xFF1E2428)
val inverseOnSurfaceLightHighContrast = Color(0xFFFFFFFF)
val inversePrimaryLightHighContrast = Color(0xFFE2001A)
val surfaceDimLightHighContrast = Color(0xFFD8DFE2)
val surfaceBrightLightHighContrast = Color(0xFFFFFFFF)
val surfaceContainerLowestLightHighContrast = Color(0xFFFFFFFF)
val surfaceContainerLowLightHighContrast = Color(0xFFF5F7F8)
val surfaceContainerLightHighContrast = Color(0xFFF0F2F3)
val surfaceContainerHighLightHighContrast = Color(0xFFEAEEF0)
val surfaceContainerHighestLightHighContrast = Color(0xFFE2E6E8)

// ── Dark (exact values from App.tsx DHBW dark theme) ──────────────────────────
// primary → accent / btnBg
val primaryDark = Color(0xFFE2001A)                 // accent / btnBg
val onPrimaryDark = Color(0xFFFFFFFF)               // btnText
val primaryContainerDark = Color(0xFFE2001A)        // accent
val onPrimaryContainerDark = Color(0xFFFFFFFF)      // btnText

// secondary → textMuted / toolActive
val secondaryDark = Color(0xFF7A9099)               // textMuted
val onSecondaryDark = Color(0xFF181E22)             // canvasBg
val secondaryContainerDark = Color(0xFF2E3A42)      // toolActive
val onSecondaryContainerDark = Color(0xFFE8EDEF)    // text

// tertiary → toolHover / tabBarBg
val tertiaryDark = Color(0xFF7A9099)                // textMuted (same family)
val onTertiaryDark = Color(0xFF181E22)              // canvasBg
val tertiaryContainerDark = Color(0xFF263038)       // toolHover
val onTertiaryContainerDark = Color(0xFFE8EDEF)     // text

// error
val errorDark = Color(0xFFFFB4AB)
val onErrorDark = Color(0xFF690005)
val errorContainerDark = Color(0xFF93000A)
val onErrorContainerDark = Color(0xFFFFDAD6)

// backgrounds / surfaces
val backgroundDark = Color(0xFF181E22)              // canvasBg
val onBackgroundDark = Color(0xFFE8EDEF)            // text
val surfaceDark = Color(0xFF181E22)                 // canvasBg
val onSurfaceDark = Color(0xFFE8EDEF)               // text
val surfaceVariantDark = Color(0xFF2E3840)          // border
val onSurfaceVariantDark = Color(0xFF7A9099)        // textMuted
val outlineDark = Color(0xFF2E3840)                 // border
val outlineVariantDark = Color(0xFF3A4850)          // inputBorder
val scrimDark = Color(0xFF000000)
val inverseSurfaceDark = Color(0xFFF0F2F3)          // light workspaceBg
val inverseOnSurfaceDark = Color(0xFF1A1E20)        // light text
val inversePrimaryDark = Color(0xFFE2001A)          // accent stays
val surfaceDimDark = Color(0xFF181E22)              // canvasBg
val surfaceBrightDark = Color(0xFF2E3A42)           // toolActive
val surfaceContainerLowestDark = Color(0xFF121A1E)  // below canvasBg
val surfaceContainerLowDark = Color(0xFF1E2428)     // workspaceBg
val surfaceContainerDark = Color(0xFF212930)        // tabBarBg
val surfaceContainerHighDark = Color(0xFF252D32)    // toolbarBg
val surfaceContainerHighestDark = Color(0xFF2A343C) // inputBg

// ── Dark Medium Contrast (outlines slightly lifted) ────────────────────────────
val primaryDarkMediumContrast = Color(0xFFE2001A)
val onPrimaryDarkMediumContrast = Color(0xFFFFFFFF)
val primaryContainerDarkMediumContrast = Color(0xFFE2001A)
val onPrimaryContainerDarkMediumContrast = Color(0xFFFFFFFF)
val secondaryDarkMediumContrast = Color(0xFF7A9099)
val onSecondaryDarkMediumContrast = Color(0xFF181E22)
val secondaryContainerDarkMediumContrast = Color(0xFF2E3A42)
val onSecondaryContainerDarkMediumContrast = Color(0xFFE8EDEF)
val tertiaryDarkMediumContrast = Color(0xFF7A9099)
val onTertiaryDarkMediumContrast = Color(0xFF181E22)
val tertiaryContainerDarkMediumContrast = Color(0xFF263038)
val onTertiaryContainerDarkMediumContrast = Color(0xFFE8EDEF)
val errorDarkMediumContrast = Color(0xFFFFB4AB)
val onErrorDarkMediumContrast = Color(0xFF690005)
val errorContainerDarkMediumContrast = Color(0xFF93000A)
val onErrorContainerDarkMediumContrast = Color(0xFFFFDAD6)
val backgroundDarkMediumContrast = Color(0xFF181E22)
val onBackgroundDarkMediumContrast = Color(0xFFE8EDEF)
val surfaceDarkMediumContrast = Color(0xFF181E22)
val onSurfaceDarkMediumContrast = Color(0xFFE8EDEF)
val surfaceVariantDarkMediumContrast = Color(0xFF2E3840)
val onSurfaceVariantDarkMediumContrast = Color(0xFF7A9099)
val outlineDarkMediumContrast = Color(0xFF3A4850)   // inputBorder (lifted)
val outlineVariantDarkMediumContrast = Color(0xFF2E3840)
val scrimDarkMediumContrast = Color(0xFF000000)
val inverseSurfaceDarkMediumContrast = Color(0xFFF0F2F3)
val inverseOnSurfaceDarkMediumContrast = Color(0xFF1A1E20)
val inversePrimaryDarkMediumContrast = Color(0xFFE2001A)
val surfaceDimDarkMediumContrast = Color(0xFF181E22)
val surfaceBrightDarkMediumContrast = Color(0xFF2E3A42)
val surfaceContainerLowestDarkMediumContrast = Color(0xFF121A1E)
val surfaceContainerLowDarkMediumContrast = Color(0xFF1E2428)
val surfaceContainerDarkMediumContrast = Color(0xFF212930)
val surfaceContainerHighDarkMediumContrast = Color(0xFF252D32)
val surfaceContainerHighestDarkMediumContrast = Color(0xFF2A343C)

// ── Dark High Contrast (text forced to pure white, outlines maximised) ─────────
val primaryDarkHighContrast = Color(0xFFE2001A)
val onPrimaryDarkHighContrast = Color(0xFFFFFFFF)
val primaryContainerDarkHighContrast = Color(0xFFE2001A)
val onPrimaryContainerDarkHighContrast = Color(0xFFFFFFFF)
val secondaryDarkHighContrast = Color(0xFF7A9099)
val onSecondaryDarkHighContrast = Color(0xFFFFFFFF)
val secondaryContainerDarkHighContrast = Color(0xFF2E3A42)
val onSecondaryContainerDarkHighContrast = Color(0xFFFFFFFF)
val tertiaryDarkHighContrast = Color(0xFF7A9099)
val onTertiaryDarkHighContrast = Color(0xFFFFFFFF)
val tertiaryContainerDarkHighContrast = Color(0xFF263038)
val onTertiaryContainerDarkHighContrast = Color(0xFFFFFFFF)
val errorDarkHighContrast = Color(0xFFFFB4AB)
val onErrorDarkHighContrast = Color(0xFF000000)
val errorContainerDarkHighContrast = Color(0xFF93000A)
val onErrorContainerDarkHighContrast = Color(0xFFFFFFFF)
val backgroundDarkHighContrast = Color(0xFF181E22)
val onBackgroundDarkHighContrast = Color(0xFFFFFFFF)
val surfaceDarkHighContrast = Color(0xFF181E22)
val onSurfaceDarkHighContrast = Color(0xFFFFFFFF)
val surfaceVariantDarkHighContrast = Color(0xFF2E3840)
val onSurfaceVariantDarkHighContrast = Color(0xFFFFFFFF)
val outlineDarkHighContrast = Color(0xFFE8EDEF)     // text (maximum contrast)
val outlineVariantDarkHighContrast = Color(0xFF7A9099)
val scrimDarkHighContrast = Color(0xFF000000)
val inverseSurfaceDarkHighContrast = Color(0xFFF0F2F3)
val inverseOnSurfaceDarkHighContrast = Color(0xFF000000)
val inversePrimaryDarkHighContrast = Color(0xFFE2001A)
val surfaceDimDarkHighContrast = Color(0xFF181E22)
val surfaceBrightDarkHighContrast = Color(0xFF2E3A42)
val surfaceContainerLowestDarkHighContrast = Color(0xFF000000)
val surfaceContainerLowDarkHighContrast = Color(0xFF1E2428)
val surfaceContainerDarkHighContrast = Color(0xFF212930)
val surfaceContainerHighDarkHighContrast = Color(0xFF252D32)
val surfaceContainerHighestDarkHighContrast = Color(0xFF2A343C)
