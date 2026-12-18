package com.family.vpn.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object VpnColors {
    val BackgroundDeep = Color(0xFF0B101D)
    val BackgroundTopIdle = Color(0xFF142142)
    val BackgroundTopConnected = Color(0xFF0A2E25)
    val BackgroundTopConnecting = Color(0xFF2E200B)

    val SurfaceCard = Color(0xFF151F36)
    val SurfaceElevated = Color(0xFF1E2C4A)
    val SurfaceBorder = Color(0xFF2A3B61)

    val AccentBlue = Color(0xFF4F8CFF)
    val AccentIndigo = Color(0xFF2563EB)
    val AccentCyan = Color(0xFF38E2F5)
    val ConnectedGreen = Color(0xFF18C989)
    val ConnectedGreenDark = Color(0xFF059669)
    val ConnectingAmber = Color(0xFFFFB020)
    val ConnectingAmberDark = Color(0xFFD97706)
    val ErrorRed = Color(0xFFFF5A5F)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFFB3C2D9)
    val TextMuted = Color(0xFF8CA0BD)
}

private val FamilyVpnExpressiveColorScheme = darkColorScheme(
    primary = VpnColors.AccentBlue,
    onPrimary = Color(0xFF04142E),
    primaryContainer = Color(0xFF1A3466),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = VpnColors.AccentCyan,
    onSecondary = Color(0xFF03232B),
    secondaryContainer = Color(0xFF16384C),
    onSecondaryContainer = Color(0xFFCFFAFE),
    tertiary = VpnColors.ConnectedGreen,
    onTertiary = Color(0xFF032419),
    tertiaryContainer = Color(0xFF0E3D2E),
    onTertiaryContainer = Color(0xFFD1FAE5),
    background = VpnColors.BackgroundDeep,
    onBackground = VpnColors.TextPrimary,
    surface = VpnColors.SurfaceCard,
    onSurface = VpnColors.TextPrimary,
    surfaceContainerLowest = Color(0xFF080C17),
    surfaceContainerLow = Color(0xFF11192B),
    surfaceContainer = VpnColors.SurfaceCard,
    surfaceContainerHigh = VpnColors.SurfaceElevated,
    surfaceContainerHighest = Color(0xFF253559),
    surfaceVariant = VpnColors.SurfaceElevated,
    onSurfaceVariant = VpnColors.TextSecondary,
    outline = VpnColors.SurfaceBorder,
    outlineVariant = Color(0xFF202E4A),
    error = VpnColors.ErrorRed,
    onError = Color.White,
    errorContainer = Color(0xFF45161B),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val FamilyVpnExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp)
)

private val FamilyVpnExpressiveTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 36.sp,
        lineHeight = 42.sp,
        letterSpacing = (-0.8).sp
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.3.sp
    )
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FamilyVpnTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(
        colorScheme = FamilyVpnExpressiveColorScheme,
        motionScheme = MotionScheme.expressive(),
        shapes = FamilyVpnExpressiveShapes,
        typography = FamilyVpnExpressiveTypography,
        content = content
    )
}
