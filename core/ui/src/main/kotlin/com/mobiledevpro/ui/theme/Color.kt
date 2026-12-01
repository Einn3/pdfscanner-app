package com.mobiledevpro.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Paleta natural, cálida y juvenil (Verde salvia / bosque suave + Terracota / ámbar)
val md_theme_light_primary = Color(0xFF286A48)
val md_theme_light_onPrimary = Color(0xFFFFFFFF)
val md_theme_light_primaryContainer = Color(0xFFAEF2C6)
val md_theme_light_onPrimaryContainer = Color(0xFF002111)

val md_theme_light_secondary = Color(0xFF4D6355)
val md_theme_light_onSecondary = Color(0xFFFFFFFF)
val md_theme_light_secondaryContainer = Color(0xFFD0E8D7)
val md_theme_light_onSecondaryContainer = Color(0xFF0B1F14)

val md_theme_light_tertiary = Color(0xFF8C4E29)
val md_theme_light_onTertiary = Color(0xFFFFFFFF)
val md_theme_light_tertiaryContainer = Color(0xFFFFDBCA)
val md_theme_light_onTertiaryContainer = Color(0xFF331100)

val md_theme_light_error = Color(0xFFBA1A1A)
val md_theme_light_errorContainer = Color(0xFFFFDAD6)
val md_theme_light_onError = Color(0xFFFFFFFF)
val md_theme_light_onErrorContainer = Color(0xFF410002)

val md_theme_light_background = Color(0xFFF6FBF4)
val md_theme_light_onBackground = Color(0xFF181D19)
val md_theme_light_surface = Color(0xFFF6FBF4)
val md_theme_light_onSurface = Color(0xFF181D19)
val md_theme_light_surfaceVariant = Color(0xFFDCE5DC)
val md_theme_light_onSurfaceVariant = Color(0xFF404942)
val md_theme_light_outline = Color(0xFF707972)
val md_theme_light_outlineVariant = Color(0xFFC0C9C0)
val md_theme_light_inverseOnSurface = Color(0xFFEEF2EC)
val md_theme_light_inverseSurface = Color(0xFF2C322D)
val md_theme_light_inversePrimary = Color(0xFF92D5AB)
val md_theme_light_surfaceTint = Color(0xFF286A48)
val md_theme_light_scrim = Color(0xFF000000)

val md_theme_dark_primary = Color(0xFF92D5AB)
val md_theme_dark_onPrimary = Color(0xFF003920)
val md_theme_dark_primaryContainer = Color(0xFF075232)
val md_theme_dark_onPrimaryContainer = Color(0xFFAEF2C6)

val md_theme_dark_secondary = Color(0xFFB4CCBC)
val md_theme_dark_onSecondary = Color(0xFF203529)
val md_theme_dark_secondaryContainer = Color(0xFF364B3E)
val md_theme_dark_onSecondaryContainer = Color(0xFFD0E8D7)

val md_theme_dark_tertiary = Color(0xFFFFB68E)
val md_theme_dark_onTertiary = Color(0xFF532201)
val md_theme_dark_tertiaryContainer = Color(0xFF6F3714)
val md_theme_dark_onTertiaryContainer = Color(0xFFFFDBCA)

val md_theme_dark_error = Color(0xFFFFB4AB)
val md_theme_dark_errorContainer = Color(0xFF93000A)
val md_theme_dark_onError = Color(0xFF690005)
val md_theme_dark_onErrorContainer = Color(0xFFFFDAD6)

val md_theme_dark_background = Color(0xFF101511)
val md_theme_dark_onBackground = Color(0xFFDFE4DD)
val md_theme_dark_surface = Color(0xFF101511)
val md_theme_dark_onSurface = Color(0xFFDFE4DD)
val md_theme_dark_surfaceVariant = Color(0xFF404942)
val md_theme_dark_onSurfaceVariant = Color(0xFFC0C9C0)
val md_theme_dark_outline = Color(0xFF8A938B)
val md_theme_dark_outlineVariant = Color(0xFF404942)
val md_theme_dark_inverseOnSurface = Color(0xFF101511)
val md_theme_dark_inverseSurface = Color(0xFFDFE4DD)
val md_theme_dark_inversePrimary = Color(0xFF286A48)
val md_theme_dark_surfaceTint = Color(0xFF92D5AB)
val md_theme_dark_scrim = Color(0xFF000000)

@get:Composable
val ColorScheme.topAppBarColor: Color
    get() = surface

@get:Composable
val ColorScheme.lightGreen: Color
    get() = Color(0xFF4CAF50)

@get:Composable
val ColorScheme.red: Color
    get() = error
