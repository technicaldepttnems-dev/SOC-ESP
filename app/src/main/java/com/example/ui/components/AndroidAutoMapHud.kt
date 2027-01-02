package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.GofaIcons
import com.example.model.GofaSimBadge
import com.example.model.HudState
import com.example.model.ManeuverType
import com.example.model.RepinavBgMode
import com.example.model.RoadSignType
import com.example.model.VehicleMode
import com.example.ui.theme.BeVietnamProFont
import com.example.ui.theme.JetBrainsMonoFont
import com.example.ui.theme.SpaceGroteskFont
import kotlin.math.roundToInt

/** Formats remaining duration cleanly like "12 phút" or "1 giờ 25 phút". */
fun formatCompactDurationVi(durationSeconds: Double): String {
  val totalMin = (durationSeconds / 60.0).roundToInt().coerceAtLeast(1)
  return if (totalMin >= 60) {
    val h = totalMin / 60
    val m = totalMin % 60
    if (m == 0) "$h giờ" else "$h giờ $m phút"
  } else {
    "$totalMin phút"
  }
}

/**
 * Android Auto / Google Maps style top rounded deep-teal navigation banner:
 * Left: crisp bold white curved turn arrow.
 * Right top: bold distance ("140 m").
 * Right bottom: outlined highway shield ("QL52") + bold Vietnamese street name ("Võ Nguyên Giáp / XLHN").
 */
@Composable
fun AndroidAutoTurnBanner(
  maneuver: ManeuverType,
  distanceMeters: Int,
  streetText: String,
  modifier: Modifier = Modifier,
  compact: Boolean = false,
) {
  val bannerBg = Color(0xFF0A6650)
  val bannerBorder = Color(0xFF288E76)
  val shieldCode = parseVietnameseRoadShield(streetText)

  Surface(
    shape = RoundedCornerShape(if (compact) 11.dp else 14.dp),
    color = bannerBg.copy(alpha = 0.96f),
    border = BorderStroke(1.dp, bannerBorder.copy(alpha = 0.7f)),
    shadowElevation = 4.dp,
    modifier = modifier
      .fillMaxWidth()
      .testTag("android_auto_turn_banner"),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier
        .fillMaxWidth()
        .padding(
          horizontal = if (compact) 10.dp else 12.dp,
          vertical = if (compact) 7.dp else 9.dp,
        ),
    ) {
      TurnBannerArrowGlyph(
        maneuver = maneuver,
        color = Color.White,
        modifier = Modifier.size(if (compact) 28.dp else 34.dp),
      )
      Spacer(Modifier.width(if (compact) 10.dp else 12.dp))
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.Center,
      ) {
        Text(
          text = if (distanceMeters > 0) formatGoogleNavDistance(distanceMeters) else "Đi thẳng",
          color = Color.White,
          fontFamily = SpaceGroteskFont,
          fontWeight = FontWeight.Bold,
          fontSize = if (compact) 16.sp else 20.sp,
          lineHeight = if (compact) 18.sp else 22.sp,
          maxLines = 1,
        )
        Spacer(Modifier.height(if (compact) 2.dp else 3.dp))
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          if (shieldCode != null) {
            Surface(
              shape = RoundedCornerShape(4.dp),
              color = Color.Transparent,
              border = BorderStroke(1.2.dp, Color(0xCCEEFBF7)),
            ) {
              Text(
                text = shieldCode,
                color = Color.White,
                fontFamily = SpaceGroteskFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = if (compact) 10.sp else 11.sp,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
              )
            }
          }
          Text(
            text = streetText.ifBlank { "Đang chờ lộ trình..." },
            color = Color(0xFFEBFBF7),
            fontWeight = FontWeight.Medium,
            fontSize = if (compact) 12.sp else 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

/**
 * Floating white circular speed pill anchored bottom-left (matches reference photo: "8 km/h").
 */
@Composable
fun FloatingSpeedCircle(
  speedKmh: Int,
  overSpeed: Boolean,
  modifier: Modifier = Modifier,
  size: Dp = 50.dp,
) {
  Surface(
    shape = CircleShape,
    color = if (overSpeed) Color(0xFFE53935) else Color(0xF5F4F7F5),
    border = BorderStroke(
      width = if (overSpeed) 2.dp else 1.2.dp,
      color = if (overSpeed) Color(0xFFFFCDD2) else Color(0xFFB8C4BE),
    ),
    shadowElevation = 4.dp,
    modifier = modifier
      .size(size)
      .testTag("map_floating_speed_circle"),
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Text(
        text = "$speedKmh",
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.Bold,
        fontSize = (size.value * 0.36f).sp,
        lineHeight = (size.value * 0.38f).sp,
        color = if (overSpeed) Color.White else Color(0xFF1F2933),
        maxLines = 1,
      )
      Text(
        text = if (overSpeed) "QUÁ" else "km/h",
        fontFamily = JetBrainsMonoFont,
        fontSize = (size.value * 0.16f).sp,
        lineHeight = (size.value * 0.18f).sp,
        color = if (overSpeed) Color(0xFFFFEBEE) else Color(0xFF52606D),
        fontWeight = FontWeight.Medium,
        maxLines = 1,
      )
    }
  }
}

/**
 * Sleek dark rounded bottom turn pill matching the user's video: "[↱]  814 m  Lê Lợi".
 */
@Composable
fun DarkMapTurnBottomPill(
  maneuver: ManeuverType,
  distanceMeters: Int,
  streetText: String,
  distanceText: String = "",
  etaClock: String = "",
  remainText: String = "",
  onClose: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
  compact: Boolean = false,
  lightMode: Boolean = false,
  bgMode: RepinavBgMode? = null,
) {
  val bg = when {
    bgMode == RepinavBgMode.CYAN_LIGHT -> Color(0xFAC5F0F6)
    bgMode == RepinavBgMode.CYAN_DARK -> Color(0xFA0D4755)
    bgMode == RepinavBgMode.WHITE || lightMode -> Color(0xFAFFFFFF)
    else -> Color(0xEB0B1526)
  }
  val borderCol = when {
    bgMode == RepinavBgMode.CYAN_LIGHT -> Color(0xFF8CD3DE)
    bgMode == RepinavBgMode.CYAN_DARK -> Color(0xFF17697C)
    bgMode == RepinavBgMode.WHITE || lightMode -> Color(0xFFCBD5E1)
    else -> Color(0xFF2A5B85)
  }
  val greenBox = Color(0xFF0F8A4D)
  val distCol = when {
    bgMode == RepinavBgMode.CYAN_LIGHT -> Color(0xFF0D3B48)
    bgMode == RepinavBgMode.CYAN_DARK -> Color(0xFFF0FDFF)
    bgMode == RepinavBgMode.WHITE || lightMode -> Color(0xFF1E293B)
    else -> Color.White
  }
  val labelCol = when {
    bgMode == RepinavBgMode.CYAN_LIGHT -> Color(0xFF356270)
    bgMode == RepinavBgMode.CYAN_DARK -> Color(0xFF8AD8E6)
    bgMode == RepinavBgMode.WHITE || lightMode -> Color(0xFF5B6777)
    else -> Color(0xFF9AC0E0)
  }
  val streetCol = when {
    bgMode == RepinavBgMode.CYAN_LIGHT -> Color(0xFF0D3B48)
    bgMode == RepinavBgMode.CYAN_DARK -> Color(0xFFF0FDFF)
    bgMode == RepinavBgMode.WHITE || lightMode -> Color(0xFF1E293B)
    else -> Color(0xFFDDECF8)
  }
  val closeCol = when {
    bgMode == RepinavBgMode.CYAN_DARK -> Color(0xFF8AD8E6)
    bgMode != null || lightMode -> Color(0xFF64748B)
    else -> Color(0xFF94A3B8)
  }
  val shownDist = when {
    distanceText.isNotBlank() && distanceText != "--" -> distanceText.replace('.', ',')
    distanceMeters > 0 -> formatGoogleNavDistance(distanceMeters)
    else -> "--"
  }
  val navTextSize = if (compact) 11.5.sp else 13.sp

  Surface(
    shape = RoundedCornerShape(if (compact) 11.dp else 14.dp),
    color = bg,
    border = BorderStroke(1.2.dp, borderCol),
    shadowElevation = 6.dp,
    modifier = modifier
      .fillMaxWidth()
      .testTag("dark_map_turn_pill"),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier
        .fillMaxWidth()
        .padding(
          horizontal = if (compact) 7.dp else 9.dp,
          vertical = if (compact) 6.dp else 8.dp,
        ),
    ) {
      Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
          .size(if (compact) 34.dp else 40.dp)
          .clip(RoundedCornerShape(if (compact) 8.dp else 10.dp))
          .background(greenBox),
      ) {
        TurnBannerArrowGlyph(
          maneuver = maneuver,
          color = Color.White,
          modifier = Modifier.size(if (compact) 21.dp else 25.dp),
        )
      }
      Spacer(Modifier.width(if (compact) 8.dp else 10.dp))
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.Center,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 6.dp),
        ) {
          Text(
            text = shownDist,
            color = distCol,
            fontFamily = BeVietnamProFont,
            fontWeight = FontWeight.Bold,
            fontSize = navTextSize,
            maxLines = 1,
          )
          Text(
            text = maneuver.labelVi,
            color = labelCol,
            fontFamily = BeVietnamProFont,
            fontWeight = FontWeight.Medium,
            fontSize = if (compact) 10.5.sp else 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Text(
          text = streetText.ifBlank { "Đang chờ lộ trình..." },
          color = streetCol,
          fontFamily = BeVietnamProFont,
          fontWeight = FontWeight.Bold,
          fontSize = navTextSize,
          maxLines = 1,
          modifier = Modifier
            .fillMaxWidth()
            .basicMarquee(iterations = Int.MAX_VALUE),
        )
      }
      if (etaClock.isNotBlank() || remainText.isNotBlank()) {
        Spacer(Modifier.width(6.dp))
        Column(
          horizontalAlignment = Alignment.End,
          verticalArrangement = Arrangement.Center,
        ) {
          if (etaClock.isNotBlank()) {
            Text(
              text = etaClock,
              color = distCol,
              fontFamily = JetBrainsMonoFont,
              fontWeight = FontWeight.Bold,
              fontSize = if (compact) 10.sp else 11.5.sp,
              maxLines = 1,
            )
          }
          if (remainText.isNotBlank()) {
            Text(
              text = remainText.replace('.', ','),
              color = labelCol,
              fontFamily = JetBrainsMonoFont,
              fontWeight = FontWeight.Medium,
              fontSize = if (compact) 9.sp else 10.5.sp,
              maxLines = 1,
            )
          }
        }
      }
      if (onClose != null) {
        Spacer(Modifier.width(4.dp))
        Box(
          contentAlignment = Alignment.Center,
          modifier = Modifier
            .size(if (compact) 24.dp else 28.dp)
            .clickable(onClick = onClose),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "Thoát",
            tint = closeCol,
            modifier = Modifier.size(if (compact) 15.dp else 18.dp),
          )
        }
      }
    }
  }
}

/**
 * Top-right compact vertical alert stack matching the video (icon + distance right below).
 */
@Composable
fun DarkAlertBadgeColumn(
  badges: List<com.example.model.GofaSimBadge>,
  iconSize: Dp = 32.dp,
  modifier: Modifier = Modifier,
  lightMode: Boolean = false,
) {
  if (badges.isEmpty()) return
  val bg = if (lightMode) Color(0xF5FFFFFF) else Color(0xD90B1526)
  val borderCol = if (lightMode) Color(0xFFB4C5CC) else Color(0xFF24496B)
  val textCol = if (lightMode) Color(0xFF141D1D) else Color.White
  Column(
    modifier = modifier,
    verticalArrangement = Arrangement.spacedBy(5.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    badges.take(3).forEach { badge ->
      Surface(
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = BorderStroke(1.dp, borderCol),
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
        ) {
          GofaVectorSign(id = badge.iconId, size = iconSize)
          if (badge.distanceMeters > 0) {
            Spacer(Modifier.height(1.dp))
            Text(
              text = formatGofaDistance(badge.distanceMeters),
              fontFamily = JetBrainsMonoFont,
              fontSize = 9.sp,
              fontWeight = FontWeight.Bold,
              color = textCol,
              maxLines = 1,
            )
          }
        }
      }
    }
  }
}

/**
 * Compact speed pill tucked right beneath the large top-left GOFA speed-limit sign.
 */
@Composable
fun DarkCompactSpeedChip(
  speedKmh: Int,
  overSpeed: Boolean,
  modifier: Modifier = Modifier,
  lightMode: Boolean = false,
  bgMode: RepinavBgMode? = null,
) {
  val bg = when {
    overSpeed -> Color(0xE6DC2626)
    bgMode == RepinavBgMode.CYAN_LIGHT -> Color(0xF5C5F0F6)
    bgMode == RepinavBgMode.CYAN_DARK -> Color(0xE60D4755)
    bgMode == RepinavBgMode.WHITE || lightMode -> Color(0xF7FFFFFF)
    else -> Color(0xE60B1526)
  }
  val borderCol = when {
    overSpeed -> Color(0xFFFCA5A5)
    bgMode == RepinavBgMode.CYAN_LIGHT -> Color(0xFF8CD3DE)
    bgMode == RepinavBgMode.CYAN_DARK -> Color(0xFF17697C)
    bgMode == RepinavBgMode.WHITE || lightMode -> Color(0xFFCBD5E1)
    else -> Color(0xFF2A5B85)
  }
  val valCol = when {
    overSpeed || bgMode == RepinavBgMode.CYAN_DARK || (!lightMode && bgMode == null) -> Color.White
    bgMode == RepinavBgMode.CYAN_LIGHT -> Color(0xFF0D3B48)
    else -> Color(0xFF1E293B)
  }
  val unitCol = when {
    overSpeed -> Color(0xFFFFE4E6)
    bgMode == RepinavBgMode.CYAN_DARK -> Color(0xFF8AD8E6)
    bgMode == RepinavBgMode.CYAN_LIGHT -> Color(0xFF356270)
    bgMode == RepinavBgMode.WHITE || lightMode -> Color(0xFF475569)
    else -> Color(0xFF93C5FD)
  }
  Surface(
    shape = RoundedCornerShape(9.dp),
    color = bg,
    border = BorderStroke(1.dp, borderCol),
    shadowElevation = 3.dp,
    modifier = modifier.testTag("map_dark_speed_chip"),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
      Text(
        text = "$speedKmh",
        color = valCol,
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        maxLines = 1,
      )
      Spacer(Modifier.width(3.dp))
      Text(
        text = "km/h",
        color = unitCol,
        fontFamily = JetBrainsMonoFont,
        fontSize = 9.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
      )
    }
  }
}

/** Resolves up to 2 camera / traffic-light badges matching REPINAV logic. */
fun resolveMapCameras(hud: HudState): List<GofaSimBadge> = when {
  hud.leftCameras.isNotEmpty() -> hud.leftCameras.take(2)
  hud.camIcon >= 0 -> listOf(GofaSimBadge(hud.camIcon, hud.cameraDistanceMeters))
  hud.roadSign.isCameraAlert() -> {
    val id = gofaFallbackIconId(hud.roadSign)
    if (id >= 0) listOf(GofaSimBadge(id, hud.cameraDistanceMeters)) else emptyList()
  }
  else -> emptyList()
}

/** Resolves up to 3 non-camera traffic sign badges matching REPINAV logic. */
fun resolveMapRightSigns(hud: HudState): List<GofaSimBadge> = when {
  hud.rightSigns.isNotEmpty() -> hud.rightSigns.take(3)
  hud.signIcon >= 0 -> listOf(GofaSimBadge(hud.signIcon, hud.signDistanceMeters))
  hud.roadSign != RoadSignType.NONE && !hud.roadSign.isCameraAlert() -> {
    val id = gofaFallbackIconId(hud.roadSign)
    if (id >= 0) listOf(GofaSimBadge(id, hud.signDistanceMeters)) else emptyList()
  }
  else -> emptyList()
}

/** Green/red GOFA connection status dot with halo ring matching REPINAV. */
@Composable
fun RepinavMapStatusDot(
  connected: Boolean,
  dotSize: Dp = 9.dp,
  haloPadding: Dp = 2.dp,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier = modifier
      .size(dotSize + haloPadding * 2)
      .clip(CircleShape)
      .background(Color(0xFFE8EDF2))
      .semantics {
        contentDescription = if (connected) "Đã kết nối GOFA" else "Chưa kết nối GOFA"
      },
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier = Modifier
        .size(dotSize)
        .clip(CircleShape)
        .background(if (connected) Color(0xFF22C55E) else Color(0xFFEF4444)),
    )
  }
}

/** Borderless GOFA traffic sign/camera icon with colored distance capsule matching REPINAV. */
@Composable
fun RepinavMapAlertBadge(
  badge: GofaSimBadge,
  iconSize: Dp,
  fontSize: TextUnit,
  pillHPad: Dp,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier,
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    GofaIconImage(badge.iconId, iconSize)
    if (badge.distanceMeters > 0) {
      Box(
        modifier = Modifier
          .clip(RoundedCornerShape(50))
          .background(repinavPillColor(badge.iconId))
          .padding(horizontal = pillHPad, vertical = 1.dp),
      ) {
        Text(
          text = formatGofaDistance(badge.distanceMeters),
          fontFamily = BeVietnamProFont,
          fontWeight = FontWeight.Bold,
          fontSize = fontSize,
          lineHeight = fontSize,
          color = Color.White,
          maxLines = 1,
        )
      }
    }
  }
}

/** Left camera cluster below speed-limit sign (1 big or 2 side-by-side) matching REPINAV. */
@Composable
fun RepinavMapLeftCameras(
  cameras: List<GofaSimBadge>,
  singleIconSize: Dp,
  dualIconSize: Dp,
  singleFontSize: TextUnit,
  dualFontSize: TextUnit,
  modifier: Modifier = Modifier,
) {
  when {
    cameras.size == 1 -> RepinavMapAlertBadge(
      badge = cameras[0],
      iconSize = singleIconSize,
      fontSize = singleFontSize,
      pillHPad = 5.dp,
      modifier = modifier,
    )
    cameras.size >= 2 -> Row(
      modifier = modifier,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      cameras.take(2).forEach { cam ->
        RepinavMapAlertBadge(
          badge = cam,
          iconSize = dualIconSize,
          fontSize = dualFontSize,
          pillHPad = 3.dp,
        )
      }
    }
  }
}

/** Right adaptive 1/2/3 non-camera sign column matching REPINAV. */
@Composable
fun RepinavMapRightColumn(
  signs: List<GofaSimBadge>,
  compact: Boolean,
  modifier: Modifier = Modifier,
) {
  if (signs.isEmpty()) return
  val n = signs.size.coerceAtMost(3)
  val signSize = when (n) {
    1 -> if (compact) 46.dp else 56.dp
    2 -> if (compact) 38.dp else 46.dp
    else -> if (compact) 32.dp else 38.dp
  }
  val fontSz = when (n) {
    1 -> if (compact) 8.5.sp else 11.sp
    2 -> if (compact) 7.5.sp else 9.5.sp
    else -> if (compact) 7.sp else 8.5.sp
  }
  Column(
    modifier = modifier,
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp),
  ) {
    signs.take(3).forEach { badge ->
      RepinavMapAlertBadge(
        badge = badge,
        iconSize = signSize,
        fontSize = fontSz,
        pillHPad = if (n >= 3) 4.dp else 6.dp,
      )
    }
  }
}

/**
 * Pixel-matched 320x240 landscape preview of the ESP32 `Map 2D` GOFA light navigation mode (uiStyle = 2):
 * warm cream background, zoomed-out streets with nearby Vietnamese names, emerald arterial avenue,
 * grey passed route behind vehicle + vivid blue route ahead (-15% slimmer), GOFA green chevron + halo,
 * GOFA connection dot above enlarged speed-limit sign, REPINAV-style borderless signs & cameras,
 * and light bottom turn pill with full scrolling street name.
 */
@Composable
fun MapHudPreviewContent(
  hud: HudState,
  onExitMap: () -> Unit,
  onOpenSettings: () -> Unit,
  bleConnected: Boolean = false,
) {
  val distMeters = if (hud.distanceUnit.equals("km", ignoreCase = true)) hud.distanceValue * 1000 else hud.distanceValue
  val overSpeed = hud.speedLimit > 0 && hud.speedValue > hud.speedLimit
  val limitIconId = GofaIcons.speedIcon(hud.speedLimit)
  val effectiveCams = resolveMapCameras(hud)
  val effectiveRightSigns = resolveMapRightSigns(hud)

  val mapBg = when (hud.repinavBg) {
    RepinavBgMode.CYAN_LIGHT -> Color(0xFFDDF8FC)
    RepinavBgMode.CYAN_DARK -> Color(0xFF062C36)
    RepinavBgMode.WHITE -> Color.White
  }
  val blockFill = when (hud.repinavBg) {
    RepinavBgMode.CYAN_LIGHT -> Color(0xFFC5F0F6)
    RepinavBgMode.CYAN_DARK -> Color(0xFF0D4755)
    RepinavBgMode.WHITE -> Color(0xFFEDEBE8)
  }
  val blockEdge = when (hud.repinavBg) {
    RepinavBgMode.CYAN_LIGHT -> Color(0xFF8CD3DE)
    RepinavBgMode.CYAN_DARK -> Color(0xFF17697C)
    RepinavBgMode.WHITE -> Color(0xFFCBD5E1)
  }
  val roadCase = when (hud.repinavBg) {
    RepinavBgMode.CYAN_LIGHT -> Color(0xFF88A9BE)
    RepinavBgMode.CYAN_DARK -> Color(0xFF0E4D5C)
    RepinavBgMode.WHITE -> Color(0xFFB4C0D0)
  }
  val roadMinor = when (hud.repinavBg) {
    RepinavBgMode.CYAN_LIGHT -> Color(0xFFB2DFEA)
    RepinavBgMode.CYAN_DARK -> Color(0xFF17697C)
    RepinavBgMode.WHITE -> Color(0xFFDFE4EB)
  }
  val roadSec = if (hud.repinavBg == RepinavBgMode.CYAN_DARK) Color(0xFF216D80) else Color.White
  val roadMainCase = if (hud.repinavBg == RepinavBgMode.CYAN_DARK) Color(0xFF17697C) else Color(0xFF8DA6BD)
  val roadMainCore = if (hud.repinavBg == RepinavBgMode.CYAN_LIGHT) Color(0xFF0891B2) else Color(0xFF2BC696)
  val labelText = if (hud.repinavBg == RepinavBgMode.CYAN_DARK) Color(0xFFF0FDFF) else Color(0xFF1A242D)
  val labelHalo = if (hud.repinavBg == RepinavBgMode.CYAN_DARK) Color(0xCC062C36) else Color(0xCCFFFFFF)

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(mapBg),
  ) {
    // Zoomed-out flat 2D GOFA light vector map matching ESP32 map_hud_ui.h
    Canvas(modifier = Modifier.fillMaxSize()) {
      val w = size.width
      val h = size.height
      drawRect(color = mapBg, size = size)

      // Subtle flat city block footprints synced to REPINAV bg
      listOf(
        Pair(Offset(w * 0.03f, h * 0.12f), Size(w * 0.21f, h * 0.22f)),
        Pair(Offset(w * 0.29f, h * 0.08f), Size(w * 0.16f, h * 0.26f)),
        Pair(Offset(w * 0.55f, h * 0.08f), Size(w * 0.19f, h * 0.26f)),
        Pair(Offset(w * 0.03f, h * 0.44f), Size(w * 0.21f, h * 0.26f)),
        Pair(Offset(w * 0.29f, h * 0.44f), Size(w * 0.16f, h * 0.26f)),
        Pair(Offset(w * 0.55f, h * 0.44f), Size(w * 0.19f, h * 0.26f)),
        Pair(Offset(w * 0.79f, h * 0.44f), Size(w * 0.17f, h * 0.26f)),
      ).forEach { (tl, sz) ->
        drawRoundRect(blockFill, tl, sz, CornerRadius(6f, 6f))
        drawRoundRect(blockEdge, tl, sz, CornerRadius(6f, 6f), style = Stroke(width = 1f))
      }

      // Crisp streets + arterial stripe synced to REPINAV bg
      fun road(a: Offset, b: Offset, width: Float, fill: Color = roadSec, casing: Color = roadCase) {
        drawLine(casing, a, b, strokeWidth = width + 2.6f, cap = StrokeCap.Round)
        drawLine(fill, a, b, strokeWidth = width, cap = StrokeCap.Round)
      }
      // Surrounding zoomed-out grid streets
      road(Offset(w * 0.26f, 0f), Offset(w * 0.26f, h), 5.5f, roadMinor)
      road(Offset(w * 0.76f, 0f), Offset(w * 0.76f, h), 6.5f, roadSec)
      road(Offset(0f, h * 0.39f), Offset(w, h * 0.39f), 8f, roadSec)
      road(Offset(0f, h * 0.74f), Offset(w, h * 0.74f), 6f, roadMinor)
      road(Offset(w * 0.04f, h * 0.18f), Offset(w * 0.50f, h * 0.39f), 4.5f, roadMinor)
      // Main arterial avenue
      drawLine(roadMainCase, Offset(w * 0.50f, 0f), Offset(w * 0.50f, h), strokeWidth = 15f, cap = StrokeCap.Round)
      drawLine(roadMainCore, Offset(w * 0.50f, 0f), Offset(w * 0.50f, h), strokeWidth = 10.5f, cap = StrokeCap.Round)
      drawLine(Color.White, Offset(w * 0.50f, 0f), Offset(w * 0.50f, h), strokeWidth = 2.4f, cap = StrokeCap.Round)

      // Split Route Polyline: passed tail in GREY (Google Maps style) + active route ahead in vivid BLUE
      val vx = w * 0.50f
      val vy = h * 0.67f
      val passedPath = Path().apply {
        moveTo(vx, h * 0.90f)
        lineTo(vx, vy)
      }
      drawPath(passedPath, Color(0xFF7B7D7B), style = Stroke(width = 8.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
      drawPath(passedPath, Color(0xFFACB0B5), style = Stroke(width = 6.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))

      val activePath = Path().apply {
        moveTo(vx, vy)
        lineTo(vx, h * 0.39f)
        lineTo(w * 0.76f, h * 0.39f)
        lineTo(w * 0.76f, h * 0.14f)
      }
      drawPath(activePath, Color(0xFF0B479C), style = Stroke(width = 9.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
      drawPath(activePath, Color(0xFF1A73E8), style = Stroke(width = 6.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
      drawPath(activePath, Color(0xFF5BAEFF), style = Stroke(width = 2.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))

      // Camera pin dot on the active road ahead
      if (hud.camIcon >= 0 || hud.leftCameras.isNotEmpty()) {
        drawCircle(Color.White, radius = 6.5f, center = Offset(w * 0.50f, h * 0.39f))
        drawCircle(Color(0xFFEF233C), radius = 4.6f, center = Offset(w * 0.50f, h * 0.39f))
        drawCircle(Color.White, radius = 1.6f, center = Offset(w * 0.50f, h * 0.39f))
      }

      // GOFA emerald-green chevron arrow + pure white halo border (zero green bleed!)
      drawCircle(Color.White, radius = 22f, center = Offset(vx, vy))
      val shadowArrow = Path().apply {
        moveTo(vx, vy - 12f)
        lineTo(vx + 12f, vy + 12f)
        lineTo(vx, vy + 7f)
        lineTo(vx - 12f, vy + 12f)
        close()
      }
      drawPath(shadowArrow, Color(0x40000000))
      val arrow = Path().apply {
        moveTo(vx, vy - 15f)
        lineTo(vx + 12.5f, vy + 11f)
        lineTo(vx, vy + 5f)
        lineTo(vx - 12.5f, vy + 11f)
        close()
      }
      drawPath(arrow, Color.White, style = Stroke(width = 4.5f, join = StrokeJoin.Round, cap = StrokeCap.Round))
      drawPath(arrow, Color(0xFF007F4B))
      val arrowRight = Path().apply {
        moveTo(vx, vy - 15f)
        lineTo(vx + 12.5f, vy + 11f)
        lineTo(vx, vy + 5f)
        close()
      }
      drawPath(arrowRight, Color(0xFF005D35))
    }

    // Subtle nearby street name labels showing zoomed-out readability
    Text(
      text = "Nguyễn Bá Phát",
      fontSize = 8.5.sp,
      fontWeight = FontWeight.Bold,
      color = labelText,
      modifier = Modifier
        .align(Alignment.TopCenter)
        .padding(top = 62.dp, start = 18.dp)
        .background(labelHalo, RoundedCornerShape(4.dp))
        .padding(horizontal = 3.dp, vertical = 1.dp),
    )
    Text(
      text = "Tự Đức",
      fontSize = 8.sp,
      fontWeight = FontWeight.Bold,
      color = labelText,
      modifier = Modifier
        .align(Alignment.CenterStart)
        .padding(start = 18.dp, top = 46.dp)
        .background(labelHalo, RoundedCornerShape(4.dp))
        .padding(horizontal = 3.dp, vertical = 1.dp),
    )

    // Top-left: GOFA connection status dot + ENLARGED 68dp speed-limit ring + speed chip + REPINAV-style cameras
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(3.dp),
      modifier = Modifier
        .align(Alignment.TopStart)
        .padding(start = 8.dp, top = 4.dp)
        .clickable(onClick = onOpenSettings),
    ) {
      RepinavMapStatusDot(connected = bleConnected, dotSize = 8.5.dp, haloPadding = 2.dp)
      if (limitIconId >= 0) {
        GofaVectorSign(id = limitIconId, size = 66.dp)
      }
      DarkCompactSpeedChip(
        speedKmh = hud.speedValue,
        overSpeed = overSpeed,
        lightMode = hud.repinavBg != RepinavBgMode.CYAN_DARK,
        bgMode = hud.repinavBg,
      )
      if (effectiveCams.isNotEmpty()) {
        Spacer(Modifier.height(1.dp))
        RepinavMapLeftCameras(
          cameras = effectiveCams,
          singleIconSize = 36.dp,
          dualIconSize = 27.dp,
          singleFontSize = 8.sp,
          dualFontSize = 6.5.sp,
        )
      }
    }

    // Top-right: REPINAV-style borderless non-camera warning signs with colored distance capsules
    RepinavMapRightColumn(
      signs = effectiveRightSigns,
      compact = true,
      modifier = Modifier
        .align(Alignment.TopEnd)
        .padding(end = 8.dp, top = 8.dp),
    )

    // Bottom: sleek rounded turn pill synced with REPINAV bg + ETA / remaining distance matching Classic
    val hasEta = hud.etaText.isNotBlank() && hud.etaText != "--:--" && hud.etaText != "00:00"
    val rightTime = if (hasEta) hud.etaText else hud.clockText
    val rightRemain = hud.remainingText.takeIf { it.isNotBlank() && it != "--" }?.replace('.', ',').orEmpty()
    DarkMapTurnBottomPill(
      maneuver = hud.maneuver,
      distanceMeters = distMeters,
      distanceText = hud.formattedDistanceVi(),
      streetText = hud.streetLabel,
      etaClock = rightTime,
      remainText = rightRemain,
      onClose = onExitMap,
      compact = true,
      lightMode = hud.repinavBg != RepinavBgMode.CYAN_DARK,
      bgMode = hud.repinavBg,
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .padding(horizontal = 8.dp, vertical = 6.dp),
    )
  }
}

@Composable
private fun TurnBannerArrowGlyph(
  maneuver: ManeuverType,
  color: Color,
  modifier: Modifier = Modifier,
) {
  Canvas(modifier = modifier) {
    val w = size.width
    val h = size.height
    val strokeW = (w * 0.105f).coerceAtLeast(2.4f)
    val shaftStroke = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)

    fun drawHead(tip: Offset, backLeft: Offset, backRight: Offset) {
      val head = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(backLeft.x, backLeft.y)
        lineTo(backRight.x, backRight.y)
        close()
      }
      drawPath(head, color = color)
    }

    when (maneuver) {
      ManeuverType.LEFT, ManeuverType.SLIGHT_LEFT, ManeuverType.SHARP_LEFT -> {
        val shaft = Path().apply {
          moveTo(w * 0.66f, h * 0.88f)
          lineTo(w * 0.66f, h * 0.50f)
          quadraticTo(w * 0.66f, h * 0.28f, w * 0.44f, h * 0.28f)
          lineTo(w * 0.30f, h * 0.28f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(Offset(w * 0.12f, h * 0.28f), Offset(w * 0.38f, h * 0.11f), Offset(w * 0.38f, h * 0.45f))
      }
      ManeuverType.RIGHT, ManeuverType.SLIGHT_RIGHT, ManeuverType.SHARP_RIGHT -> {
        val shaft = Path().apply {
          moveTo(w * 0.34f, h * 0.88f)
          lineTo(w * 0.34f, h * 0.50f)
          quadraticTo(w * 0.34f, h * 0.28f, w * 0.56f, h * 0.28f)
          lineTo(w * 0.70f, h * 0.28f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(Offset(w * 0.88f, h * 0.28f), Offset(w * 0.62f, h * 0.11f), Offset(w * 0.62f, h * 0.45f))
      }
      ManeuverType.UTURN -> {
        val shaft = Path().apply {
          moveTo(w * 0.66f, h * 0.86f)
          lineTo(w * 0.66f, h * 0.36f)
          cubicTo(w * 0.66f, h * 0.12f, w * 0.30f, h * 0.12f, w * 0.30f, h * 0.36f)
          lineTo(w * 0.30f, h * 0.60f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(Offset(w * 0.30f, h * 0.84f), Offset(w * 0.12f, h * 0.58f), Offset(w * 0.48f, h * 0.58f))
      }
      ManeuverType.ROUNDABOUT -> {
        drawCircle(color, radius = w * 0.18f, center = Offset(w * 0.48f, h * 0.54f), style = Stroke(width = strokeW * 0.85f))
        drawLine(color, Offset(w * 0.48f, h * 0.90f), Offset(w * 0.48f, h * 0.72f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.62f, h * 0.42f), Offset(w * 0.78f, h * 0.26f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawHead(Offset(w * 0.88f, h * 0.16f), Offset(w * 0.62f, h * 0.17f), Offset(w * 0.83f, h * 0.38f))
      }
      else -> {
        drawLine(color, Offset(w * 0.50f, h * 0.88f), Offset(w * 0.50f, h * 0.30f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawHead(Offset(w * 0.50f, h * 0.10f), Offset(w * 0.28f, h * 0.38f), Offset(w * 0.72f, h * 0.38f))
      }
    }
  }
}
