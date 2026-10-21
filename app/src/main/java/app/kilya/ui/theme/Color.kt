package app.kilya.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Renkler Arayuz Tasarimlari/ ekranlarından ve 01-karsilama.svg'den alındı.

// Marka
val KilyaBlue = Color(0xFF4A90E2)
val KilyaBlueLight = Color(0xFF5C9BE5)
val KilyaGreen = Color(0xFF5BC58C)
val KilyaGreenLight = Color(0xFF6CC990)

// Metin
val Ink = Color(0xFF1E2A38)
val InkMuted = Color(0xFF6B7685)
val InkSubtle = Color(0xFF9AA4B2)

// Zemin ve yüzeyler
val Background = Color(0xFFF5F7FA)
val Surface = Color(0xFFFFFFFF)
val SurfaceTint = Color(0xFFF8FBFF)
val Outline = Color(0xFFD5DEEA)
val OutlineBlue = Color(0xFFB9D3F2)

// Durumlar
val Success = Color(0xFF2FB36B)
val SuccessContainer = Color(0xFFE6F6EC)
val Warning = Color(0xFFF59E2E)
val WarningContainer = Color(0xFFFFF3E3)
val Error = Color(0xFFE5484D)
val ErrorContainer = Color(0xFFFDECEC)

/** Birincil butonlar ve logo yazısı: soldan sağa maviden yeşile. */
val BrandGradient = Brush.horizontalGradient(listOf(KilyaBlueLight, KilyaGreenLight))
