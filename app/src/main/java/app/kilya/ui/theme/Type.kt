package app.kilya.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.kilya.R

/** Tasarımın yazı tipi. Lisans: licenses/poppins-OFL.txt */
val Poppins = FontFamily(
    Font(R.font.poppins_regular, FontWeight.Normal),
    Font(R.font.poppins_medium, FontWeight.Medium),
    Font(R.font.poppins_semibold, FontWeight.SemiBold),
    Font(R.font.poppins_bold, FontWeight.Bold),
)

private fun style(size: Int, line: Int, weight: FontWeight, color: androidx.compose.ui.graphics.Color = Ink) =
    TextStyle(fontFamily = Poppins, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, color = color)

val Typography = Typography(
    // Skor gibi büyük sayılar
    displayMedium = style(40, 48, FontWeight.SemiBold),
    // Ekran başlıkları ("Oturum aç", "Bluetooth izni gerekli")
    headlineMedium = style(24, 32, FontWeight.SemiBold),
    headlineSmall = style(20, 28, FontWeight.SemiBold),
    // Kart başlıkları
    titleLarge = style(18, 26, FontWeight.SemiBold),
    titleMedium = style(16, 24, FontWeight.Medium),
    titleSmall = style(14, 20, FontWeight.Medium),
    bodyLarge = style(15, 22, FontWeight.Normal),
    bodyMedium = style(14, 20, FontWeight.Normal, InkMuted),
    bodySmall = style(12, 16, FontWeight.Normal, InkMuted),
    // Buton ve alan etiketleri
    labelLarge = style(15, 20, FontWeight.Medium),
    labelMedium = style(13, 18, FontWeight.Medium),
    labelSmall = style(11, 14, FontWeight.Normal, InkSubtle),
)
