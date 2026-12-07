package pl.iptv.owntv.uinuvio.ds

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.iptv.owntv.uinuvio.R

/** Design System Nuvio TV v2.1.0 (plansza 960x540 dp, wylacznie ciemny motyw). */
const val NUVIO_DS_VERSION = "2.1.0"

val SatoshiFontFamily = FontFamily(
    Font(R.font.satoshi_medium, FontWeight.Medium),
    Font(R.font.satoshi_bold, FontWeight.Bold),
)

@Immutable
data class NuvioPalette(
    val bg: Color,
    val surface: Color,
    val panel: Color,
    val focus: Color,
    val onFocus: Color,
    val onFocus70: Color,
    val white: Color,
    val text: Color,
    val text70: Color,
    val text50: Color,
    val fill12: Color,
    val fill24: Color,
    val fill36: Color,
    val line: Color,
    val lineStrong: Color,
    val live: Color,
    val liveBadge: Color,
    val archive: Color,
    val switchOn: Color,
    val delay: Color,
    val onDelay: Color,
    val sliderFill: Color,
    val scrim: Color,
    val scrim30: Color,
    val glassFlat: Color,
    val trayFlat: Color,
    val hazeFlat: Color,
    val frostFlat: Color,
    val button: Color,
    val badgeOnImage: Color,
    val chipOnImage: Color,
    val onImageRing: Color,
    val focusRing: Color,
    val stack1: Color,
    val stack2: Color,
    val error: Color,
    val errorContainer: Color,
    val rating1: Color,
    val rating2: Color,
    val rating3: Color,
    val rating4: Color,
    val highContrast: Boolean,
)

object NuvioPalettes {
    val Standard = NuvioPalette(
        bg = Color(0xFF2C2C2E),
        surface = Color(0xFF3A3A3C),
        panel = Color(0xF53A3A3C),
        focus = Color(0xFFFFFFFF),
        onFocus = Color(0xFF111111),
        onFocus70 = Color(0xB3111111),
        white = Color(0xFFFFFFFF),
        text = Color(0xFFFFFFFF),
        text70 = Color(0xB3FFFFFF),
        text50 = Color(0x80FFFFFF),
        fill12 = Color(0x1FFFFFFF),
        fill24 = Color(0x3DFFFFFF),
        fill36 = Color(0x5CFFFFFF),
        line = Color(0x1FFFFFFF),
        lineStrong = Color(0xB3FFFFFF),
        live = Color(0xFFE5484D),
        liveBadge = Color(0xFFC8323A),
        archive = Color(0xFF3DD68C),
        switchOn = Color(0xFF30D158),
        delay = Color(0xFFF5C542),
        onDelay = Color(0xFF1B1500),
        sliderFill = Color(0xFF4A7DEB),
        scrim = Color(0x99000000),
        scrim30 = Color(0x4D000000),
        glassFlat = Color(0xF72C2C2E),
        trayFlat = Color(0xFF3A3A3C),
        hazeFlat = Color(0xFF48484A),
        frostFlat = Color(0xFF48484A),
        button = Color(0x8C161618),
        badgeOnImage = Color(0x99000000),
        chipOnImage = Color(0x59000000),
        onImageRing = Color(0x59FFFFFF),
        focusRing = Color(0xE6FFFFFF),
        stack1 = Color(0x33000000),
        stack2 = Color(0x33000000),
        error = Color(0xFFFF7B80),
        errorContainer = Color(0xFF5A2A2C),
        rating1 = Color(0xFFF5473C),
        rating2 = Color(0xFFFF8A1F),
        rating3 = Color(0xFFF5C518),
        rating4 = Color(0xFF3FD070),
        highContrast = false,
    )

    /** Wariant dostepnosciowy High Contrast 7:1 (Freely UK: zolty fokus #FCC934). */
    val HighContrast = Standard.copy(
        bg = Color(0xFF0E0E10),
        surface = Color(0xFF1E1E22),
        panel = Color(0xFA16161A),
        focus = Color(0xFFFCC934),
        onFocus = Color(0xFF000000),
        onFocus70 = Color(0xCC000000),
        text70 = Color(0xE6FFFFFF),
        text50 = Color(0xBFFFFFFF),
        fill12 = Color(0x2EFFFFFF),
        fill24 = Color(0x4DFFFFFF),
        line = Color(0x40FFFFFF),
        glassFlat = Color(0xFA141418),
        trayFlat = Color(0xFF222228),
        hazeFlat = Color(0xFF2A2A32),
        focusRing = Color(0xFFFCC934),
        highContrast = true,
    )
}

val LocalNuvioPalette = staticCompositionLocalOf { NuvioPalettes.Standard }

val NuvioColor: NuvioPalette
    @Composable get() = LocalNuvioPalette.current

@Composable
fun NuvioTheme(
    highContrast: Boolean = false,
    content: @Composable () -> Unit,
) {
    val palette = if (highContrast) NuvioPalettes.HighContrast else NuvioPalettes.Standard
    CompositionLocalProvider(LocalNuvioPalette provides palette) {
        content()
    }
}

object NuvioSpacing {
    val Space4 = 4.dp
    val Space8 = 8.dp
    val Space12 = 12.dp
    val Space16 = 16.dp
    val Space20 = 20.dp
    val Space24 = 24.dp
    val Space40 = 40.dp
}

object NuvioRadius {
    val Radius6 = 6.dp
    val Radius16 = 16.dp
    val Radius28 = 28.dp
    val RadiusFull = 999.dp
}

object NuvioSize {
    val H36 = 36.dp
    val H44 = 44.dp
    val H56 = 56.dp
    val Icon16 = 16.dp
    val Icon20 = 20.dp
    val Icon24 = 24.dp
    val Icon28 = 28.dp
    val ButtonMinW = 160.dp
    val PosterW = 130.dp
    val PosterH = 195.dp
    val LandscapeW = 160.dp
    val LandscapeH = 114.dp
    val ChannelW = 240.dp
    val ChannelH = 135.dp
    val ResultW = 280.dp
    val ResultH = 80.dp
    val TopBandH = 216.dp
    val NextW = 160.dp
    val NextH = 90.dp
    val DayW = 56.dp
    val DayH = 64.dp
    val KeyW = 36.dp
    val EpgChannelCol = 166.dp
    val SwitchW = 44.dp
    val SwitchH = 24.dp
    val SwitchKnob = 20.dp
    val PanelW = 400.dp
    val DialogW = 440.dp
    val StageW = 960.dp
    val StageH = 540.dp
    val StillW = 205.dp
    val StillH = 115.dp
    val SplitCol = 216.dp
    val SplitRight = 296.dp
    val PlayerPanelW = 360.dp
    val EpgSlotW = 220.dp
    val EpgCellH = 44.dp
    val EpgRowH = 48.dp
    val LogoPlayerW = 300.dp
    val NavTop = 24.dp
    val ContentTop = 76.dp
    val ProgressH = 4.dp
    val TrackH = 8.dp
    val TrackHFocus = 12.dp
    val Knob = 16.dp
    val Dot = 10.dp
    val KeyboardGap = 4.dp
    val ChipH = 20.dp
    val TagH = 20.dp
    val StackOffset = 5.dp
    val Stroke1 = 1.dp
    val Stroke2 = 2.dp
    val Stroke3 = 3.dp
    val PreviewW = 640.dp
    val PreviewH = 360.dp
}

object NuvioType {
    val Family = SatoshiFontFamily

    val Caption = TextStyle(
        fontFamily = Family,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Bold,
    )
    val CaptionRegular = TextStyle(
        fontFamily = Family,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    )
    val BodySmall = TextStyle(
        fontFamily = Family,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
    )
    val LabelSmall = TextStyle(
        fontFamily = Family,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Bold,
    )
    val Body = TextStyle(
        fontFamily = Family,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Medium,
    )
    val Label = TextStyle(
        fontFamily = Family,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Bold,
    )
    val TitleShelf = TextStyle(
        fontFamily = Family,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Bold,
    )
    val TitleSection = TextStyle(
        fontFamily = Family,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.Bold,
    )
    val TitleScreen = TextStyle(
        fontFamily = Family,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold,
    )
    val Display = TextStyle(
        fontFamily = Family,
        fontSize = 40.sp,
        lineHeight = 44.sp,
        fontWeight = FontWeight.Bold,
    )
    val Eyebrow = TextStyle(
        fontFamily = Family,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
    )
}

object NuvioMotion {
    const val DurFocus = 200
    const val DurScroll = 320
    const val DurBg = 500
    const val LongPress = 520L
    val Ease = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1.0f)
}

object NuvioScale {
    const val ScaleFocus = 1.1f
    const val ScaleButton = 1.08f
    val LiftFocus = (-4).dp
}

object NuvioOpacity {
    const val OpacityDisabled = 0.5f
    const val OpacityDim = 0.3f
    const val OpacityStack1 = 0.7f
    const val OpacityStack2 = 0.4f
}

object NuvioGradient {
    val ScrimPlayer = Brush.verticalGradient(
        0.3f to Color(0x00000000),
        0.55f to Color(0x99000000),
        1.0f to Color(0xE6000000),
    )
    val ScrimCaption = Brush.verticalGradient(
        0.0f to Color(0x00000000),
        1.0f to Color(0xB8000000),
    )
    val Gloss = Brush.linearGradient(
        0.0f to Color(0x14FFFFFF),
        0.45f to Color(0x00FFFFFF),
        start = Offset.Zero,
        end = Offset(240f, 240f),
    )
    fun epgFadeLeft(bg: Color): Brush = Brush.horizontalGradient(
        0.4f to bg,
        1.0f to bg.copy(alpha = 0f),
    )
    fun epgFadeRight(bg: Color): Brush = Brush.horizontalGradient(
        0.0f to bg.copy(alpha = 0f),
        0.6f to bg,
    )
    fun previewFadeLeft(bg: Color): Brush = Brush.horizontalGradient(
        0.0f to bg,
        0.45f to Color.Transparent,
    )
    fun previewFadeBottom(bg: Color): Brush = Brush.verticalGradient(
        0.55f to Color.Transparent,
        0.92f to bg,
        1.0f to bg,
    )
    private val tilePalettes = listOf(
        Color(0xFF3A4A66) to Color(0xFF1C2333),
        Color(0xFF4A3A3A) to Color(0xFF231B1B),
        Color(0xFF3A4A44) to Color(0xFF1B2320),
        Color(0xFF46405A) to Color(0xFF201D2A),
        Color(0xFF3A3A4A) to Color(0xFF1B1B23),
    )
    fun fallbackTileBrush(key: String): Brush {
        val idx = ((key.hashCode() and Int.MAX_VALUE) % tilePalettes.size)
        val (top, bottom) = tilePalettes[idx]
        return Brush.linearGradient(0f to top, 1f to bottom, start = Offset.Zero, end = Offset(220f, 160f))
    }
}
