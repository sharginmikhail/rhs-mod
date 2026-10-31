package com.mshar.rhstv

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Colors from the approved mockup. Sizes in the app are the mockup's 1920x1080 pixels
 * halved: the TV lays its UI out in 960x540 dp.
 */
object Rhs {
  val Ground = Color(0xFF0F0D0C)
  val Field = Color(0xFF1E1A18)
  val Raised = Color(0xFF2A2320)
  val Text = Color(0xFFF5EFE8)
  val Soft = Color(0xFFD6CCC2)
  val Muted = Color(0xFFB5ABA1)
  val Accent = Color(0xFFC4452A)
  /** The heart of a title in favorites. */
  val Favorite = Color(0xFFE5383B)
  val Focus = Color(0xFFF2C384)
  val Glass = Color(0x24F5EFE8)
  val Track = Color(0x38F5EFE8)
  val Scrim = Color(0xB80F0D0C)
}

val Unbounded = FontFamily(Font(R.font.unbounded_bold, FontWeight.Bold))

val Manrope =
    FontFamily(
        Font(R.font.manrope_regular, FontWeight.Normal),
        Font(R.font.manrope_medium, FontWeight.Medium),
        Font(R.font.manrope_semibold, FontWeight.SemiBold),
        Font(R.font.manrope_bold, FontWeight.Bold),
    )

private val Body = TextStyle(fontFamily = Manrope, fontSize = 13.sp, color = Rhs.Text)

@Composable
fun RhsTheme(content: @Composable () -> Unit) {
  MaterialTheme(
      colorScheme =
          darkColorScheme(
              primary = Rhs.Accent,
              onPrimary = Color.White,
              background = Rhs.Ground,
              surface = Rhs.Ground,
              onSurface = Rhs.Text,
              onBackground = Rhs.Text,
          ),
      typography =
          Typography(
              bodyLarge = Body,
              bodyMedium = Body,
              bodySmall = Body.copy(fontSize = 11.sp),
              labelLarge = Body.copy(fontWeight = FontWeight.Bold),
          ),
  ) {
    CompositionLocalProvider(
        LocalContentColor provides Rhs.Text,
        androidx.compose.material3.LocalTextStyle provides Body,
        content = content,
    )
  }
}
