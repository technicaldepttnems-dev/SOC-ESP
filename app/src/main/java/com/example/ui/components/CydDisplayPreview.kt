package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.CydTouchPage
import com.example.model.Esp32Protocol
import com.example.model.GofaIcons
import com.example.model.HudLayoutMode
import com.example.model.HudState
import com.example.model.HudThemePreset
import com.example.model.ManeuverType
import com.example.model.RepinavBgMode
import com.example.model.RoadSignType
import com.example.ui.theme.BeVietnamProFont
import com.example.ui.theme.BezelFrame
import com.example.ui.theme.BezelHighlight
import com.example.ui.theme.GoldPin
import com.example.ui.theme.JetBrainsMonoFont
import com.example.ui.theme.PcbDarkGreen
import com.example.ui.theme.SpaceGroteskFont
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun CydDisplayPreview(
  hud: HudState,
  page: CydTouchPage,
  bleConnected: Boolean,
  wifiConnected: Boolean,
  onSelectPage: (CydTouchPage) -> Unit,
  onToggleBlePreview: () -> Unit,
  onSetWifiModePreview: (Int) -> Unit,
  onSelectTheme: (HudThemePreset) -> Unit,
  onAdjustBrightness: (Int) -> Unit,
  onToggleAutoDim: () -> Unit,
  onRotate: (Int) -> Unit,
  onToggleLayout: () -> Unit = {},
  onToggleMute: () -> Unit = {},
  onOpenMaps: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val landscape = hud.isLandscape()
  val ledColor = when {
    bleConnected -> Color(0xFF10B981)
    wifiConnected -> Color(0xFF22D3EE)
    else -> Color(0xFFFB7185)
  }

  Column(
    modifier = modifier.fillMaxWidth(),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    // Hardware PCB bezel frame mimicking ESP32-2432S028 (Cheap Yellow Display)
    Box(
      modifier = Modifier
        .widthIn(max = if (landscape) 380.dp else 282.dp)
        .fillMaxWidth()
        .shadow(18.dp, RoundedCornerShape(22.dp), spotColor = hud.themePreset.primary.copy(alpha = 0.28f))
        .clip(RoundedCornerShape(22.dp))
        .background(
          Brush.linearGradient(
            listOf(PcbDarkGreen, BezelFrame, Color(0xFF0A121C))
          )
        )
        .border(1.5.dp, BezelHighlight, RoundedCornerShape(22.dp))
        .padding(12.dp),
    ) {
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // PCB silkscreen header bar
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
              modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(ledColor),
            )
            Spacer(Modifier.width(6.dp))
            Text(
              text = "ESP32-2432S028 • ${if (landscape) "320×240" else "240×320"}",
              fontFamily = JetBrainsMonoFont,
              fontSize = 9.sp,
              color = Color(0xFF8CA0BC),
            )
          }
          // Mini gold header pins
          Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(5) {
              Box(
                modifier = Modifier
                  .size(4.dp)
                  .clip(CircleShape)
                  .background(GoldPin),
              )
            }
          }
        }

        Spacer(Modifier.height(6.dp))

        // Inner TFT LCD Glass Screen (dimmed realistically according to brightness slider)
        val dimAlpha = 0.55f + (hud.brightness / 100f) * 0.45f
        val screenBg = if (page == CydTouchPage.HUD && hud.layoutMode == HudLayoutMode.CLASSIC) {
          when (hud.repinavBg) {
            RepinavBgMode.CYAN_LIGHT -> Color(0xFFDDF8FC)
            RepinavBgMode.CYAN_DARK -> Color(0xFF062C36)
            RepinavBgMode.WHITE -> Color.White
          }
        } else {
          hud.themePreset.bg
        }
        val screenBorder = if (page == CydTouchPage.HUD && hud.layoutMode == HudLayoutMode.CLASSIC) {
          when (hud.repinavBg) {
            RepinavBgMode.CYAN_LIGHT -> Color(0xFF8CD3DE)
            RepinavBgMode.CYAN_DARK -> Color(0xFF17697C)
            RepinavBgMode.WHITE -> Color(0xFFCBD5E1)
          }
        } else {
          hud.themePreset.border
        }
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(if (landscape) 4f / 3f else 3f / 4f)
            .clip(RoundedCornerShape(12.dp))
            .background(screenBg)
            .border(1.dp, screenBorder, RoundedCornerShape(12.dp))
            .alpha(dimAlpha),
        ) {
          AnimatedContent(
            targetState = Pair(page, hud.layoutMode),
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(150)) },
            label = "cyd_page",
          ) { (current, mode) ->
            when {
              current == CydTouchPage.HUD && mode == HudLayoutMode.MAP -> MapHudPreviewContent(
                hud = hud,
                bleConnected = bleConnected,
                onExitMap = onToggleLayout,
                onOpenSettings = { onSelectPage(CydTouchPage.SETTINGS) },
              )
              current == CydTouchPage.HUD && mode == HudLayoutMode.REPINAV -> RepinavHudContent(
                hud = hud,
                bleConnected = bleConnected,
                wifiConnected = wifiConnected,
                landscape = landscape,
                onToggleLayout = onToggleLayout,
                onToggleMute = onToggleMute,
                onOpenMaps = onOpenMaps,
                onOpenSettings = { onSelectPage(CydTouchPage.SETTINGS) },
              )
              current == CydTouchPage.HUD -> CydHudContent(
                hud = hud,
                bleConnected = bleConnected,
                wifiConnected = wifiConnected,
                landscape = landscape,
                onToggleLayout = onToggleLayout,
                onOpenSettings = { onSelectPage(CydTouchPage.SETTINGS) },
              )
              else -> CydTouchSettingsOverlay(
                page = current,
                hud = hud,
                bleConnected = bleConnected,
                wifiConnected = wifiConnected,
                onSelectPage = onSelectPage,
                onToggleBlePreview = onToggleBlePreview,
                onSetWifiModePreview = onSetWifiModePreview,
                onSelectTheme = onSelectTheme,
                onAdjustBrightness = onAdjustBrightness,
                onToggleAutoDim = onToggleAutoDim,
                onRotate = onRotate,
              )
            }
          }
          val alertLevel = if (page == CydTouchPage.HUD) {
            speedAlertLevel(hud.speedValue, hud.speedLimit)
          } else {
            SpeedAlertLevel.NONE
          }
          OverspeedFlashBorder(
            level = alertLevel,
            strokeWidth = 5.dp,
            cornerRadius = 12.dp,
            modifier = Modifier.matchParentSize(),
          )
        }

        Spacer(Modifier.height(6.dp))
        val hintText = when {
          page == CydTouchPage.HUD && hud.layoutMode == HudLayoutMode.CLASSIC ->
            "Chạm chấm trạng thái góc trái để mở Cài đặt cảm ứng CYD"
          else ->
            "Chạm biểu tượng bánh răng trên màn hình để mở Cài đặt cảm ứng CYD"
        }
        Text(
          text = hintText,
          style = MaterialTheme.typography.labelSmall,
          color = Color(0xFF7D93B2),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun CydHudContent(
  hud: HudState,
  bleConnected: Boolean,
  wifiConnected: Boolean,
  landscape: Boolean,
  onToggleLayout: () -> Unit,
  onOpenSettings: () -> Unit,
) {
  val (bgCyan, cardBg, cardBorder, inkDark, inkMuted) = when (hud.repinavBg) {
    RepinavBgMode.CYAN_LIGHT -> arrayOf(
      Color(0xFFDDF8FC),
      Color(0xFFC5F0F6),
      Color(0xFF8CD3DE),
      Color(0xFF0D3B48),
      Color(0xFF356270),
    )
    RepinavBgMode.CYAN_DARK -> arrayOf(
      Color(0xFF062C36),
      Color(0xFF0D4755),
      Color(0xFF17697C),
      Color(0xFFF0FDFF),
      Color(0xFF8AD8E6),
    )
    RepinavBgMode.WHITE -> arrayOf(
      Color.White,
      Color(0xFFF1F5F9),
      Color(0xFFCBD5E1),
      Color(0xFF1E293B),
      Color(0xFF5B6777),
    )
  }
  val greenBox = Color(0xFF0F8A4D)
  val crimson = Color(0xFFE11D48)
  val orange = Color(0xFFEA580C)
  val yellow = Color(0xFFFACC15)

  val alertLevel = speedAlertLevel(hud.speedValue, hud.speedLimit)
  val speedColor = when (alertLevel) {
    SpeedAlertLevel.RED -> crimson
    SpeedAlertLevel.ORANGE -> orange
    else -> inkDark
  }
  val cams = remember(hud.leftCameras, hud.cameraAlert, hud.cameraDistanceMeters, hud.camIcon, hud.roadSign) {
    resolveMapCameras(hud)
  }
  val rightSigns = remember(hud.rightSigns, hud.roadSign, hud.signDistanceMeters, hud.signIcon) {
    resolveMapRightSigns(hud)
  }
  val limitIconId = remember(hud.speedLimit) { GofaIcons.speedIcon(hud.speedLimit) }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(bgCyan),
  ) {
    if (landscape) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        // Main 3-column upper zone (maximized vertical space, no header clutter)
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          // Left column: live speed + KM/H + enlarged camera alert icon(s)
          Column(
            modifier = Modifier
              .weight(0.27f)
              .fillMaxHeight()
              .padding(top = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
          ) {
            Text(
              text = "${hud.speedValue}",
              fontFamily = SpaceGroteskFont,
              fontWeight = FontWeight.ExtraBold,
              fontSize = if (hud.speedValue >= 100) 30.sp else 38.sp,
              lineHeight = 38.sp,
              color = speedColor,
              maxLines = 1,
            )
            Text(
              text = "KM/H",
              fontFamily = SpaceGroteskFont,
              fontWeight = FontWeight.Bold,
              fontSize = 10.sp,
              letterSpacing = 0.6.sp,
              color = inkMuted,
              maxLines = 1,
            )
            if (cams.isNotEmpty()) {
              Spacer(Modifier.height(4.dp))
              if (cams.size == 1) {
                val c = cams.first()
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                  GofaIconImage(id = c.iconId, size = 56.dp)
                  if (c.distanceMeters > 0) {
                    Spacer(Modifier.height(1.dp))
                    Text(
                      text = formatGofaDistance(c.distanceMeters),
                      fontFamily = SpaceGroteskFont,
                      fontWeight = FontWeight.Bold,
                      fontSize = 10.sp,
                      color = crimson,
                      maxLines = 1,
                    )
                  }
                }
              } else {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                  cams.take(2).forEach { c ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                      GofaIconImage(id = c.iconId, size = 40.dp)
                      if (c.distanceMeters > 0) {
                        Text(
                          text = formatGofaDistance(c.distanceMeters),
                          fontFamily = SpaceGroteskFont,
                          fontWeight = FontWeight.Bold,
                          fontSize = 8.5.sp,
                          color = crimson,
                          maxLines = 1,
                        )
                      }
                    }
                  }
                }
              }
            }
          }

          // Center column: ENLARGED max speed-limit sign + overspeed status pill
          Column(
            modifier = Modifier
              .weight(0.46f)
              .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
          ) {
            ClassicCenterSpeedSign(
              speedLimit = hud.speedLimit,
              limitIconId = limitIconId,
              size = 128.dp,
            )
            if (alertLevel != SpeedAlertLevel.NONE) {
              Spacer(Modifier.height(4.dp))
              val (pillText, pillBg, pillFg) = when (alertLevel) {
                SpeedAlertLevel.RED -> Triple("QUÁ TỐC ĐỘ", crimson, Color.White)
                SpeedAlertLevel.ORANGE -> Triple("SÁT TỐC ĐỘ", orange, Color.White)
                else -> Triple("GẦN TỐC ĐỘ", yellow, inkDark)
              }
              Surface(
                shape = RoundedCornerShape(7.dp),
                color = pillBg,
              ) {
                Text(
                  text = pillText,
                  fontFamily = SpaceGroteskFont,
                  fontWeight = FontWeight.ExtraBold,
                  fontSize = 10.5.sp,
                  letterSpacing = 0.3.sp,
                  color = pillFg,
                  maxLines = 1,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                )
              }
            }
          }

          // Right column: enlarged borderless stacked non-camera traffic signs
          Column(
            modifier = Modifier
              .weight(0.27f)
              .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(
              space = if (rightSigns.size >= 3) 3.dp else 5.dp,
              alignment = Alignment.CenterVertically,
            ),
          ) {
            val iconSize = when (rightSigns.size) {
              1 -> 74.dp
              2 -> 58.dp
              else -> 46.dp
            }
            rightSigns.take(3).forEach { s ->
              Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GofaIconImage(id = s.iconId, size = iconSize)
                if (s.distanceMeters > 0 && rightSigns.size <= 2) {
                  Text(
                    text = formatGofaDistance(s.distanceMeters),
                    fontFamily = SpaceGroteskFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    color = inkMuted,
                    maxLines = 1,
                  )
                }
              }
            }
          }
        }

        Spacer(Modifier.height(5.dp))

        // Bottom rounded icy-cyan turn-by-turn navigation card
        ClassicBottomTurnCard(
          hud = hud,
          cardBg = cardBg,
          cardBorder = cardBorder,
          greenBox = greenBox,
          inkDark = inkDark,
          inkMuted = inkMuted,
          modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        )
      }
    } else {
      // Portrait 240x320 layout
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Spacer(Modifier.height(8.dp))
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center,
        ) {
          ClassicCenterSpeedSign(
            speedLimit = hud.speedLimit,
            limitIconId = limitIconId,
            size = 126.dp,
          )
          if (alertLevel != SpeedAlertLevel.NONE) {
            Spacer(Modifier.height(6.dp))
            val (pillText, pillBg, pillFg) = when (alertLevel) {
              SpeedAlertLevel.RED -> Triple("QUÁ TỐC ĐỘ", crimson, Color.White)
              SpeedAlertLevel.ORANGE -> Triple("SÁT TỐC ĐỘ", orange, Color.White)
              else -> Triple("GẦN TỐC ĐỘ", yellow, inkDark)
            }
            Surface(
              shape = RoundedCornerShape(7.dp),
              color = pillBg,
            ) {
              Text(
                text = pillText,
                fontFamily = SpaceGroteskFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 10.5.sp,
                color = pillFg,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
              )
            }
          }
        }

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
          horizontalArrangement = Arrangement.SpaceAround,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
              text = "${hud.speedValue}",
              fontFamily = SpaceGroteskFont,
              fontWeight = FontWeight.ExtraBold,
              fontSize = 34.sp,
              lineHeight = 34.sp,
              color = speedColor,
              maxLines = 1,
            )
            Text(
              text = "KM/H",
              fontFamily = SpaceGroteskFont,
              fontWeight = FontWeight.Bold,
              fontSize = 10.sp,
              color = inkMuted,
            )
          }
          cams.firstOrNull()?.let { c ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              GofaIconImage(id = c.iconId, size = 54.dp)
              if (c.distanceMeters > 0) {
                Text(
                  text = formatGofaDistance(c.distanceMeters),
                  fontFamily = SpaceGroteskFont,
                  fontWeight = FontWeight.Bold,
                  fontSize = 9.5.sp,
                  color = crimson,
                )
              }
            }
          }
          rightSigns.firstOrNull()?.let { s ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              GofaIconImage(id = s.iconId, size = 58.dp)
              if (s.distanceMeters > 0) {
                Text(
                  text = formatGofaDistance(s.distanceMeters),
                  fontFamily = SpaceGroteskFont,
                  fontWeight = FontWeight.Bold,
                  fontSize = 9.5.sp,
                  color = inkMuted,
                )
              }
            }
          }
        }

        ClassicBottomTurnCard(
          hud = hud,
          cardBg = cardBg,
          cardBorder = cardBorder,
          greenBox = greenBox,
          inkDark = inkDark,
          inkMuted = inkMuted,
          modifier = Modifier
            .fillMaxWidth()
            .height(60.dp),
        )
      }
    }

    // Top-left: GOFA connection status dot + current time (no vehicle/heading text, no speaker/settings buttons)
    Row(
      modifier = Modifier
        .align(Alignment.TopStart)
        .padding(start = 6.dp, top = 4.dp)
        .testTag("cyd_preview_gofa_dot")
        .minimumInteractiveComponentSize()
        .clickable(onClick = onOpenSettings)
        .semantics {
          contentDescription = if (bleConnected) {
            "GOFA đã kết nối lúc ${hud.clockText}. Chạm để mở cài đặt cảm ứng ESP32"
          } else {
            "GOFA chưa kết nối lúc ${hud.clockText}. Chạm để mở cài đặt cảm ứng ESP32"
          }
        },
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      RepinavMapStatusDot(
        connected = bleConnected,
        dotSize = 9.dp,
        haloPadding = 2.5.dp,
      )
      if (hud.clockText.isNotBlank()) {
        Text(
          text = hud.clockText,
          fontFamily = BeVietnamProFont,
          fontWeight = FontWeight.Medium,
          fontSize = 10.5.sp,
          color = inkDark,
          maxLines = 1,
        )
      }
    }
  }
}

@Composable
private fun ClassicCenterSpeedSign(
  speedLimit: Int,
  limitIconId: Int,
  size: Dp,
) {
  if (limitIconId >= 0) {
    GofaIconImage(
      id = limitIconId,
      size = size,
      modifier = Modifier.semantics {
        contentDescription = "Tốc độ tối đa $speedLimit km/h"
      },
    )
  } else {
    val hasLimit = speedLimit > 0
    Box(
      modifier = Modifier
        .size(size)
        .clip(CircleShape)
        .background(Color.White)
        .border(
          width = 10.dp,
          color = if (hasLimit) Color(0xFFE52548) else Color(0xFF8CD3DE),
          shape = CircleShape,
        )
        .semantics {
          contentDescription = if (hasLimit) "Tốc độ tối đa $speedLimit km/h" else "Chưa rõ tốc độ tối đa"
        },
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = if (hasLimit) "$speedLimit" else "--",
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.ExtraBold,
        fontSize = if (speedLimit >= 100) 34.sp else 44.sp,
        color = if (hasLimit) Color(0xFF111827) else Color(0xFF64748B),
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun ClassicBottomTurnCard(
  hud: HudState,
  cardBg: Color,
  cardBorder: Color,
  greenBox: Color,
  inkDark: Color,
  inkMuted: Color,
  modifier: Modifier = Modifier,
) {
  val hasEta = hud.etaText.isNotBlank() && hud.etaText != "--:--" && hud.etaText != "00:00"
  val rightTime = if (hasEta) hud.etaText else hud.clockText
  val rightRemain = hud.remainingText.takeIf { it.isNotBlank() && it != "--" }?.replace('.', ',').orEmpty()
  val street = hud.streetLabel.trim().ifBlank { "Sẵn sàng dẫn đường" }
  val distText = hud.formattedDistanceVi()

  Row(
    modifier = modifier
      .clip(RoundedCornerShape(14.dp))
      .background(cardBg)
      .border(1.dp, cardBorder, RoundedCornerShape(14.dp))
      .padding(horizontal = 9.dp, vertical = 7.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    // Rounded green square with white curved maneuver arrow
    Box(
      modifier = Modifier
        .size(42.dp)
        .clip(RoundedCornerShape(10.dp))
        .background(greenBox),
      contentAlignment = Alignment.Center,
    ) {
      ManeuverArrowCanvas(
        maneuver = hud.maneuver,
        color = Color.White,
        bgColor = greenBox,
        size = 28.dp,
      )
    }

    Spacer(Modifier.width(10.dp))

    // Middle: distance + maneuver label on top, full Vietnamese street name below
    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.Center,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = distText,
          fontFamily = BeVietnamProFont,
          fontWeight = FontWeight.Bold,
          fontSize = 12.5.sp,
          lineHeight = 15.sp,
          color = inkDark,
          maxLines = 1,
        )
        Text(
          text = hud.maneuver.labelVi,
          fontFamily = BeVietnamProFont,
          fontWeight = FontWeight.Medium,
          fontSize = 11.sp,
          lineHeight = 14.sp,
          color = inkMuted,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Spacer(Modifier.height(1.dp))
      Text(
        text = street,
        fontFamily = BeVietnamProFont,
        fontWeight = FontWeight.Bold,
        fontSize = 12.5.sp,
        lineHeight = 15.sp,
        color = inkDark,
        maxLines = 1,
        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
      )
    }

    if (rightTime.isNotBlank() || rightRemain.isNotBlank()) {
      Spacer(Modifier.width(8.dp))
      Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.Center,
      ) {
        Text(
          text = rightTime,
          fontFamily = JetBrainsMonoFont,
          fontWeight = FontWeight.Bold,
          fontSize = 12.sp,
          lineHeight = 14.sp,
          color = inkDark,
          maxLines = 1,
        )
        if (rightRemain.isNotBlank()) {
          Spacer(Modifier.height(2.dp))
          Text(
            text = rightRemain,
            fontFamily = SpaceGroteskFont,
            fontWeight = FontWeight.Medium,
            fontSize = 10.5.sp,
            lineHeight = 12.sp,
            color = inkMuted,
            maxLines = 1,
          )
        }
      }
    }
  }
}

@Composable
private fun MiniDotLabel(label: String, color: Color) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Box(
      modifier = Modifier
        .size(5.dp)
        .clip(CircleShape)
        .background(color),
    )
    Spacer(Modifier.width(3.dp))
    Text(
      text = label,
      fontFamily = JetBrainsMonoFont,
      fontSize = 8.sp,
      fontWeight = FontWeight.SemiBold,
      color = color,
    )
  }
}

@Composable
private fun NextTurnWidget(hud: HudState, modifier: Modifier = Modifier) {
  val th = hud.themePreset
  val progress by animateFloatAsState(
    targetValue = hud.distanceProgress.coerceIn(0f, 1f),
    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
    label = "turn_progress",
  )

  Row(
    modifier = modifier
      .clip(RoundedCornerShape(12.dp))
      .background(th.surface)
      .border(1.dp, th.border, RoundedCornerShape(12.dp))
      .padding(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier = Modifier
        .size(62.dp)
        .clip(RoundedCornerShape(10.dp))
        .background(th.surfaceAlt)
        .border(1.2.dp, th.primary.copy(alpha = 0.7f), RoundedCornerShape(10.dp)),
      contentAlignment = Alignment.Center,
    ) {
      ManeuverArrowCanvas(
        maneuver = hud.maneuver,
        color = th.primary,
        bgColor = th.surfaceAlt,
        size = 48.dp,
      )
    }
    Spacer(Modifier.width(10.dp))
    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.Center,
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.Bottom) {
          Text(
            text = if (hud.distanceValue > 0) "${hud.distanceValue}" else "--",
            fontFamily = SpaceGroteskFont,
            fontWeight = FontWeight.Bold,
            fontSize = 28.sp,
            lineHeight = 29.sp,
            color = th.textMain,
          )
          Spacer(Modifier.width(4.dp))
          Text(
            text = hud.distanceUnit,
            fontFamily = SpaceGroteskFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            color = th.primary,
            modifier = Modifier.padding(bottom = 3.dp),
          )
        }
        Surface(
          shape = RoundedCornerShape(6.dp),
          color = th.surfaceAlt,
          border = BorderStroke(0.8.dp, th.border),
        ) {
          Text(
            text = "${hud.speedValue} ${hud.speedUnit}",
            fontFamily = JetBrainsMonoFont,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = th.secondary,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
          )
        }
      }
      Spacer(Modifier.height(7.dp))
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(5.dp)
          .clip(RoundedCornerShape(50))
          .background(th.surfaceAlt),
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth(progress.coerceAtLeast(0.06f))
            .fillMaxHeight()
            .clip(RoundedCornerShape(50))
            .background(
              Brush.horizontalGradient(listOf(th.primary, th.secondary))
            ),
        )
      }
    }
  }
}

@Composable
private fun RoadSignWidgetCard(hud: HudState, modifier: Modifier = Modifier) {
  val th = hud.themePreset
  val hasSign = hud.roadSign != RoadSignType.NONE && !hud.roadSign.isCameraAlert()
  val hasCam = hud.cameraAlert.isCameraAlert()
  val ringOrange = Color(0xFFEA4E1B)
  val borderCol = when {
    hasCam && !hasSign -> ringOrange
    hud.roadSign == RoadSignType.NO_OVERTAKE ||
      hud.roadSign == RoadSignType.NO_ENTRY ||
      hud.roadSign == RoadSignType.NO_LEFT_TURN ||
      hud.roadSign == RoadSignType.NO_RIGHT_TURN ||
      hud.roadSign == RoadSignType.NO_UTURN ||
      hud.roadSign == RoadSignType.NO_PARKING -> th.danger
    hud.roadSign == RoadSignType.SHARP_TURN || hud.roadSign == RoadSignType.SCHOOL_ZONE -> th.warning
    hud.roadSign == RoadSignType.END_SPEED_LIMIT ||
      hud.roadSign == RoadSignType.END_ALL_RESTRICTIONS ||
      hud.roadSign == RoadSignType.END_NO_OVERTAKE -> th.secondary
    hasCam -> ringOrange
    hasSign -> th.primary
    else -> th.border
  }

  Box(
    modifier = modifier
      .clip(RoundedCornerShape(12.dp))
      .background(th.surface)
      .border(1.2.dp, borderCol, RoundedCornerShape(12.dp))
      .padding(6.dp)
      .semantics {
        contentDescription = when {
          hasCam && hasSign -> "Biển báo ${hud.roadSign.labelVi} và ${hud.cameraAlert.labelVi}"
          hasCam -> "Cảnh báo ${hud.cameraAlert.labelVi}"
          else -> "Biển báo ${hud.roadSign.labelVi}"
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    if (hasCam && !hasSign) {
      CameraAlertBadge(
        sign = hud.cameraAlert,
        distanceMeters = hud.cameraDistanceMeters,
        badgeSize = 68.dp,
        primary = th.primary,
        secondary = th.secondary,
        surfaceAlt = th.surfaceAlt,
      )
    } else {
      RoadSignCanvas(
        sign = if (hasSign) hud.roadSign else RoadSignType.NONE,
        primary = th.primary,
        secondary = th.secondary,
        surfaceAlt = th.surfaceAlt,
        size = 64.dp,
      )
      if (hasSign && hud.signDistanceMeters > 0) {
        Surface(
          shape = RoundedCornerShape(50),
          color = th.surfaceAlt.copy(alpha = 0.92f),
          border = BorderStroke(0.8.dp, borderCol.copy(alpha = 0.7f)),
          modifier = Modifier.align(Alignment.BottomEnd),
        ) {
          Text(
            text = formatAlertDistance(hud.signDistanceMeters),
            fontFamily = JetBrainsMonoFont,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            color = th.textMain,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
          )
        }
      }
      if (hasCam && hasSign) {
        CameraAlertBadge(
          sign = hud.cameraAlert,
          distanceMeters = hud.cameraDistanceMeters,
          badgeSize = 28.dp,
          primary = th.primary,
          secondary = th.secondary,
          surfaceAlt = th.surfaceAlt,
          modifier = Modifier.align(Alignment.TopStart),
        )
      }
    }
  }
}

private fun formatAlertDistance(meters: Int): String {
  return if (meters >= 1000) {
    String.format(java.util.Locale.US, "%.1fkm", meters / 1000f)
  } else {
    "${meters}m"
  }
}

@Composable
fun CameraAlertBadge(
  sign: RoadSignType,
  distanceMeters: Int,
  badgeSize: Dp,
  primary: Color,
  secondary: Color,
  surfaceAlt: Color,
  pillBelow: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val pillOrange = Color(0xFFF58A07)
  val showDist = distanceMeters > 0
  val iconSign = if (sign == RoadSignType.RED_LIGHT_CAM) RoadSignType.RED_LIGHT_CAM else RoadSignType.SPEED_CAM
  if (pillBelow) {
    Column(
      modifier = modifier,
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      RoadSignCanvas(
        sign = iconSign,
        primary = primary,
        secondary = secondary,
        surfaceAlt = surfaceAlt,
        size = badgeSize,
      )
      if (showDist) {
        Spacer(Modifier.height((badgeSize * 0.06f).coerceAtLeast(3.dp)))
        Surface(
          shape = RoundedCornerShape(50),
          color = pillOrange,
        ) {
          Text(
            text = formatAlertDistance(distanceMeters),
            fontFamily = SpaceGroteskFont,
            fontSize = (badgeSize.value * 0.21f).coerceIn(9f, 15f).sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
            modifier = Modifier.padding(
              horizontal = (badgeSize * 0.14f).coerceAtLeast(6.dp),
              vertical = (badgeSize * 0.03f).coerceAtLeast(1.5.dp),
            ),
          )
        }
      }
    }
    return
  }
  Box(
    modifier = modifier.width(badgeSize * 1.12f),
    contentAlignment = Alignment.TopCenter,
  ) {
    RoadSignCanvas(
      sign = iconSign,
      primary = primary,
      secondary = secondary,
      surfaceAlt = surfaceAlt,
      size = badgeSize,
    )
    if (showDist) {
      Surface(
        shape = RoundedCornerShape(50),
        color = pillOrange,
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .padding(top = badgeSize * 0.74f),
      ) {
        Text(
          text = formatAlertDistance(distanceMeters),
          fontFamily = SpaceGroteskFont,
          fontSize = (badgeSize.value * 0.21f).coerceIn(8.5f, 15f).sp,
          fontWeight = FontWeight.Bold,
          color = Color.White,
          maxLines = 1,
          modifier = Modifier.padding(
            horizontal = (badgeSize * 0.14f).coerceAtLeast(6.dp),
            vertical = (badgeSize * 0.03f).coerceAtLeast(1.5.dp),
          ),
        )
      }
    }
  }
}

@Composable
fun RoadSignAlertBadge(
  sign: RoadSignType,
  distanceMeters: Int,
  badgeSize: Dp,
  primary: Color,
  secondary: Color,
  surfaceAlt: Color,
  pillBelow: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val pillColor = when (sign) {
    RoadSignType.NO_OVERTAKE,
    RoadSignType.NO_ENTRY,
    RoadSignType.NO_LEFT_TURN,
    RoadSignType.NO_RIGHT_TURN,
    RoadSignType.NO_UTURN,
    RoadSignType.NO_PARKING,
    -> Color(0xFFDC2626)
    RoadSignType.SHARP_TURN,
    RoadSignType.SCHOOL_ZONE,
    -> Color(0xFFF58A07)
    RoadSignType.END_SPEED_LIMIT,
    RoadSignType.END_ALL_RESTRICTIONS,
    RoadSignType.END_NO_OVERTAKE,
    -> Color(0xFF334155)
    else -> primary
  }
  val showDist = distanceMeters > 0
  if (pillBelow) {
    Column(
      modifier = modifier,
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      RoadSignCanvas(
        sign = sign,
        primary = primary,
        secondary = secondary,
        surfaceAlt = surfaceAlt,
        size = badgeSize,
      )
      if (showDist) {
        Spacer(Modifier.height((badgeSize * 0.06f).coerceAtLeast(3.dp)))
        Surface(
          shape = RoundedCornerShape(50),
          color = pillColor,
        ) {
          Text(
            text = formatAlertDistance(distanceMeters),
            fontFamily = SpaceGroteskFont,
            fontSize = (badgeSize.value * 0.20f).coerceIn(9f, 14f).sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
            modifier = Modifier.padding(
              horizontal = (badgeSize * 0.14f).coerceAtLeast(6.dp),
              vertical = (badgeSize * 0.03f).coerceAtLeast(1.5.dp),
            ),
          )
        }
      }
    }
    return
  }
  Box(
    modifier = modifier.width(badgeSize * 1.12f),
    contentAlignment = Alignment.TopCenter,
  ) {
    RoadSignCanvas(
      sign = sign,
      primary = primary,
      secondary = secondary,
      surfaceAlt = surfaceAlt,
      size = badgeSize,
    )
    if (showDist) {
      Surface(
        shape = RoundedCornerShape(50),
        color = pillColor,
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .padding(top = badgeSize * 0.78f),
      ) {
        Text(
          text = formatAlertDistance(distanceMeters),
          fontFamily = SpaceGroteskFont,
          fontSize = (badgeSize.value * 0.20f).coerceIn(8.5f, 14f).sp,
          fontWeight = FontWeight.Bold,
          color = Color.White,
          maxLines = 1,
          modifier = Modifier.padding(
            horizontal = (badgeSize * 0.14f).coerceAtLeast(6.dp),
            vertical = (badgeSize * 0.03f).coerceAtLeast(1.5.dp),
          ),
        )
      }
    }
  }
}

@Composable
private fun SpeedLimitWidgetCard(hud: HudState, modifier: Modifier = Modifier) {
  val th = hud.themePreset
  val hasLimit = hud.speedLimit > 0
  val overSpeed = hasLimit && hud.speedValue > hud.speedLimit

  Box(
    modifier = modifier
      .clip(RoundedCornerShape(12.dp))
      .background(if (overSpeed) Color(0xFF3A0C12) else th.surface)
      .border(if (overSpeed) 2.dp else 1.dp, if (overSpeed) th.danger else th.border, RoundedCornerShape(12.dp))
      .padding(6.dp)
      .semantics { contentDescription = "Tốc độ tối đa cho phép ${hud.speedLimit} ${hud.speedUnit}" },
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier = Modifier
        .size(76.dp)
        .clip(CircleShape)
        .background(if (hasLimit) Color.White else th.surfaceAlt)
        .border(
          width = 8.dp,
          color = if (hasLimit) Color(0xFFEF4444) else th.border,
          shape = CircleShape,
        ),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = if (hasLimit) "${hud.speedLimit}" else "--",
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.Bold,
        fontSize = if (hud.speedLimit >= 100) 22.sp else 29.sp,
        color = if (hasLimit) Color(0xFF0A1424) else th.textMuted,
      )
    }
  }
}

@Composable
fun RoadSignCanvas(
  sign: RoadSignType,
  primary: Color,
  secondary: Color,
  surfaceAlt: Color,
  size: Dp,
  modifier: Modifier = Modifier,
) {
  Canvas(modifier = modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height
    val cx = w / 2f
    val cy = h / 2f
    val r = minOf(w, h) * 0.45f
    val red = Color(0xFFEF4444)
    val blue = Color(0xFF0284C7)
    val amber = Color(0xFFFACC15)
    val dark = Color(0xFF111827)

    when (sign) {
      RoadSignType.SPEED_CAM -> {
        val ringOrange = Color(0xFFEA4E1B)
        drawCircle(ringOrange, radius = r, center = Offset(cx, cy))
        drawCircle(Color.White, radius = r * 0.78f, center = Offset(cx, cy))

        val s = r / 30f
        val cosA = cos(28.0 * PI / 180.0).toFloat()
        val sinA = sin(28.0 * PI / 180.0).toFloat()
        fun pt(lx: Float, ly: Float) = Offset(
          cx + (lx * cosA - ly * sinA) * s,
          cy + (lx * sinA + ly * cosA) * s,
        )

        // Tilted black CCTV camera body
        val body = Path().apply {
          val p0 = pt(-11f, -7f)
          val p1 = pt(9f, -7f)
          val p2 = pt(9f, 5f)
          val p3 = pt(-11f, 5f)
          moveTo(p0.x, p0.y)
          lineTo(p1.x, p1.y)
          lineTo(p2.x, p2.y)
          lineTo(p3.x, p3.y)
          close()
        }
        drawPath(body, Color.Black)
        listOf(pt(-10f, -5.5f), pt(8f, -5.5f), pt(8f, 3.5f), pt(-10f, 3.5f)).forEach {
          drawCircle(Color.Black, radius = 1.8f * s, center = it)
        }

        // Angled lens hood protruding bottom-right
        val hood = Path().apply {
          val h0 = pt(10.5f, -3.5f)
          val h1 = pt(15.5f, -4.5f)
          val h2 = pt(15.5f, 3.5f)
          val h3 = pt(10.5f, 2.5f)
          moveTo(h0.x, h0.y)
          lineTo(h1.x, h1.y)
          lineTo(h2.x, h2.y)
          lineTo(h3.x, h3.y)
          close()
        }
        drawPath(hood, Color.Black)

        // Small white indicator dot near bottom-right of body
        drawCircle(Color.White, radius = 1.25f * s, center = pt(5.0f, 1.0f))

        // Vertical wall-mount plate + curved elbow arm on bottom-left
        val plateX = cx - 15.2f * s
        drawRoundRect(
          color = Color.Black,
          topLeft = Offset(plateX, cy + 1.8f * s),
          size = Size(2.7f * s, 11.5f * s),
          cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.2f * s),
        )
        val arm = Path().apply {
          moveTo(plateX + 2.0f * s, cy + 7.5f * s)
          quadraticTo(cx - 8.0f * s, cy + 8.0f * s, cx - 5.2f * s, cy + 2.2f * s)
        }
        drawPath(arm, Color.Black, style = Stroke(width = 4.2f * s, cap = StrokeCap.Round))
        drawLine(Color.Black, pt(-6.5f, 5.8f), pt(-0.2f, 5.8f), strokeWidth = 2.6f * s, cap = StrokeCap.Round)
      }
      RoadSignType.RED_LIGHT_CAM -> {
        val ringOrange = Color(0xFFEA4E1B)
        drawCircle(ringOrange, radius = r, center = Offset(cx, cy))
        drawCircle(Color.White, radius = r * 0.78f, center = Offset(cx, cy))
        drawRoundRect(dark, topLeft = Offset(cx - r * 0.28f, cy - r * 0.56f), size = Size(r * 0.56f, r * 1.12f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f))
        drawCircle(red, radius = r * 0.14f, center = Offset(cx, cy - r * 0.31f))
        drawCircle(amber, radius = r * 0.14f, center = Offset(cx, cy))
        drawCircle(Color(0xFF22C55E), radius = r * 0.14f, center = Offset(cx, cy + r * 0.31f))
      }
      RoadSignType.RESIDENTIAL_IN, RoadSignType.RESIDENTIAL_OUT -> {
        drawRoundRect(blue, topLeft = Offset(cx - r, cy - r * 0.78f), size = Size(r * 2f, r * 1.56f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f))
        drawRoundRect(Color.White, topLeft = Offset(cx - r, cy - r * 0.78f), size = Size(r * 2f, r * 1.56f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f), style = Stroke(3f))
        drawRect(Color.White, topLeft = Offset(cx - r * 0.68f, cy + r * 0.06f), size = Size(r * 0.36f, r * 0.46f))
        val roof = Path().apply {
          moveTo(cx - r * 0.74f, cy + r * 0.08f)
          lineTo(cx - r * 0.50f, cy - r * 0.24f)
          lineTo(cx - r * 0.26f, cy + r * 0.08f)
          close()
        }
        drawPath(roof, Color.White)
        drawRect(Color.White, topLeft = Offset(cx - r * 0.16f, cy - r * 0.22f), size = Size(r * 0.38f, r * 0.74f))
        drawRect(Color.White, topLeft = Offset(cx + r * 0.34f, cy - r * 0.46f), size = Size(r * 0.36f, r * 0.98f))
        if (sign == RoadSignType.RESIDENTIAL_OUT) {
          drawLine(red, Offset(cx - r * 0.85f, cy + r * 0.65f), Offset(cx + r * 0.85f, cy - r * 0.65f), strokeWidth = 9f, cap = StrokeCap.Round)
        }
      }
      RoadSignType.NO_OVERTAKE -> {
        drawCircle(red, radius = r, center = Offset(cx, cy))
        drawCircle(Color.White, radius = r * 0.78f, center = Offset(cx, cy))
        drawRoundRect(red, topLeft = Offset(cx - r * 0.52f, cy - r * 0.16f), size = Size(r * 0.42f, r * 0.42f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f))
        drawRoundRect(dark, topLeft = Offset(cx + r * 0.10f, cy - r * 0.16f), size = Size(r * 0.42f, r * 0.42f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f))
        drawRect(red, topLeft = Offset(cx - r * 0.45f, cy - r * 0.34f), size = Size(r * 0.28f, r * 0.19f))
        drawRect(dark, topLeft = Offset(cx + r * 0.17f, cy - r * 0.34f), size = Size(r * 0.28f, r * 0.19f))
      }
      RoadSignType.END_NO_OVERTAKE -> {
        drawCircle(Color.White, radius = r, center = Offset(cx, cy))
        drawCircle(dark, radius = r, center = Offset(cx, cy), style = Stroke(3f))
        drawRoundRect(Color(0xFF9CA3AF), topLeft = Offset(cx - r * 0.50f, cy - r * 0.18f), size = Size(r * 0.38f, r * 0.40f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(5f))
        drawRoundRect(Color(0xFF9CA3AF), topLeft = Offset(cx + r * 0.12f, cy - r * 0.18f), size = Size(r * 0.38f, r * 0.40f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(5f))
        listOf(-6f, 0f, 6f).forEach { off ->
          drawLine(dark, Offset(cx - r * 0.62f + off, cy + r * 0.62f), Offset(cx + r * 0.62f + off, cy - r * 0.62f), strokeWidth = 2.5f)
        }
      }
      RoadSignType.SHARP_TURN -> {
        val triOut = Path().apply {
          moveTo(cx, cy - r)
          lineTo(cx - r, cy + r * 0.80f)
          lineTo(cx + r, cy + r * 0.80f)
          close()
        }
        val triIn = Path().apply {
          moveTo(cx, cy - r * 0.64f)
          lineTo(cx - r * 0.72f, cy + r * 0.64f)
          lineTo(cx + r * 0.72f, cy + r * 0.64f)
          close()
        }
        drawPath(triOut, red)
        drawPath(triIn, amber)
        drawLine(dark, Offset(cx - r * 0.14f, cy + r * 0.46f), Offset(cx - r * 0.14f, cy + r * 0.04f), strokeWidth = 7f, cap = StrokeCap.Round)
        drawLine(dark, Offset(cx - r * 0.14f, cy + r * 0.04f), Offset(cx + r * 0.26f, cy + r * 0.04f), strokeWidth = 7f, cap = StrokeCap.Round)
      }
      RoadSignType.SCHOOL_ZONE -> {
        val triOut = Path().apply {
          moveTo(cx, cy - r)
          lineTo(cx - r, cy + r * 0.80f)
          lineTo(cx + r, cy + r * 0.80f)
          close()
        }
        val triIn = Path().apply {
          moveTo(cx, cy - r * 0.64f)
          lineTo(cx - r * 0.72f, cy + r * 0.64f)
          lineTo(cx + r * 0.72f, cy + r * 0.64f)
          close()
        }
        drawPath(triOut, red)
        drawPath(triIn, amber)
        drawCircle(dark, radius = r * 0.14f, center = Offset(cx - r * 0.14f, cy - r * 0.02f))
        drawRect(dark, topLeft = Offset(cx - r * 0.24f, cy + r * 0.14f), size = Size(r * 0.20f, r * 0.34f))
        drawCircle(dark, radius = r * 0.10f, center = Offset(cx + r * 0.20f, cy + r * 0.12f))
        drawRect(dark, topLeft = Offset(cx + r * 0.12f, cy + r * 0.24f), size = Size(r * 0.16f, r * 0.24f))
      }
      RoadSignType.END_SPEED_LIMIT -> {
        drawCircle(Color.White, radius = r, center = Offset(cx, cy))
        drawCircle(Color(0xFF4B5563), radius = r, center = Offset(cx, cy), style = Stroke(3.5f))
        drawLine(Color(0xFF9CA3AF), Offset(cx - r * 0.42f, cy - r * 0.22f), Offset(cx - r * 0.08f, cy - r * 0.22f), strokeWidth = 5f, cap = StrokeCap.Round)
        drawLine(Color(0xFF9CA3AF), Offset(cx - r * 0.42f, cy + r * 0.22f), Offset(cx - r * 0.08f, cy + r * 0.22f), strokeWidth = 5f, cap = StrokeCap.Round)
        drawOval(Color(0xFF9CA3AF), topLeft = Offset(cx + r * 0.04f, cy - r * 0.28f), size = Size(r * 0.36f, r * 0.56f), style = Stroke(4.5f))
        listOf(-7f, -2f, 3f, 8f).forEach { off ->
          drawLine(dark, Offset(cx - r * 0.62f + off, cy + r * 0.62f), Offset(cx + r * 0.62f + off, cy - r * 0.62f), strokeWidth = 2.4f)
        }
      }
      RoadSignType.END_ALL_RESTRICTIONS -> {
        drawCircle(Color.White, radius = r, center = Offset(cx, cy))
        drawCircle(Color(0xFF4B5563), radius = r, center = Offset(cx, cy), style = Stroke(3.5f))
        listOf(-10f, -5f, 0f, 5f, 10f).forEach { off ->
          drawLine(dark, Offset(cx - r * 0.66f + off, cy + r * 0.66f), Offset(cx + r * 0.66f + off, cy - r * 0.66f), strokeWidth = 2.6f)
        }
      }
      RoadSignType.NO_ENTRY -> {
        drawCircle(red, radius = r, center = Offset(cx, cy))
        drawRoundRect(
          Color.White,
          topLeft = Offset(cx - r * 0.64f, cy - r * 0.18f),
          size = Size(r * 1.28f, r * 0.36f),
          cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f),
        )
      }
      RoadSignType.NO_LEFT_TURN -> {
        drawCircle(red, radius = r, center = Offset(cx, cy))
        drawCircle(Color.White, radius = r * 0.78f, center = Offset(cx, cy))
        drawLine(dark, Offset(cx + r * 0.22f, cy + r * 0.44f), Offset(cx + r * 0.22f, cy - r * 0.14f), strokeWidth = 7f, cap = StrokeCap.Round)
        drawLine(dark, Offset(cx + r * 0.22f, cy - r * 0.14f), Offset(cx - r * 0.26f, cy - r * 0.14f), strokeWidth = 7f, cap = StrokeCap.Round)
        val head = Path().apply {
          moveTo(cx - r * 0.42f, cy - r * 0.14f)
          lineTo(cx - r * 0.16f, cy - r * 0.34f)
          lineTo(cx - r * 0.16f, cy + r * 0.06f)
          close()
        }
        drawPath(head, dark)
        drawLine(red, Offset(cx - r * 0.62f, cy - r * 0.62f), Offset(cx + r * 0.62f, cy + r * 0.62f), strokeWidth = 7f, cap = StrokeCap.Round)
      }
      RoadSignType.NO_RIGHT_TURN -> {
        drawCircle(red, radius = r, center = Offset(cx, cy))
        drawCircle(Color.White, radius = r * 0.78f, center = Offset(cx, cy))
        drawLine(dark, Offset(cx - r * 0.22f, cy + r * 0.44f), Offset(cx - r * 0.22f, cy - r * 0.14f), strokeWidth = 7f, cap = StrokeCap.Round)
        drawLine(dark, Offset(cx - r * 0.22f, cy - r * 0.14f), Offset(cx + r * 0.26f, cy - r * 0.14f), strokeWidth = 7f, cap = StrokeCap.Round)
        val head = Path().apply {
          moveTo(cx + r * 0.42f, cy - r * 0.14f)
          lineTo(cx + r * 0.16f, cy - r * 0.34f)
          lineTo(cx + r * 0.16f, cy + r * 0.06f)
          close()
        }
        drawPath(head, dark)
        drawLine(red, Offset(cx - r * 0.62f, cy - r * 0.62f), Offset(cx + r * 0.62f, cy + r * 0.62f), strokeWidth = 7f, cap = StrokeCap.Round)
      }
      RoadSignType.NO_UTURN -> {
        drawCircle(red, radius = r, center = Offset(cx, cy))
        drawCircle(Color.White, radius = r * 0.78f, center = Offset(cx, cy))
        drawLine(dark, Offset(cx + r * 0.24f, cy + r * 0.42f), Offset(cx + r * 0.24f, cy - r * 0.10f), strokeWidth = 6.5f, cap = StrokeCap.Round)
        drawArc(
          color = dark,
          startAngle = 180f,
          sweepAngle = 180f,
          useCenter = false,
          topLeft = Offset(cx - r * 0.24f, cy - r * 0.34f),
          size = Size(r * 0.48f, r * 0.48f),
          style = Stroke(6.5f, cap = StrokeCap.Round),
        )
        drawLine(dark, Offset(cx - r * 0.24f, cy - r * 0.10f), Offset(cx - r * 0.24f, cy + r * 0.22f), strokeWidth = 6.5f, cap = StrokeCap.Round)
        val head = Path().apply {
          moveTo(cx - r * 0.24f, cy + r * 0.44f)
          lineTo(cx - r * 0.42f, cy + r * 0.16f)
          lineTo(cx - r * 0.06f, cy + r * 0.16f)
          close()
        }
        drawPath(head, dark)
        drawLine(red, Offset(cx - r * 0.62f, cy - r * 0.62f), Offset(cx + r * 0.62f, cy + r * 0.62f), strokeWidth = 7f, cap = StrokeCap.Round)
      }
      RoadSignType.NO_PARKING -> {
        drawCircle(red, radius = r, center = Offset(cx, cy))
        drawCircle(Color(0xFF1D4ED8), radius = r * 0.76f, center = Offset(cx, cy))
        drawLine(red, Offset(cx - r * 0.54f, cy - r * 0.54f), Offset(cx + r * 0.54f, cy + r * 0.54f), strokeWidth = 8.5f, cap = StrokeCap.Round)
        drawLine(red, Offset(cx + r * 0.54f, cy - r * 0.54f), Offset(cx - r * 0.54f, cy + r * 0.54f), strokeWidth = 8.5f, cap = StrokeCap.Round)
      }
      RoadSignType.NONE -> {
        drawCircle(surfaceAlt, radius = r * 0.9f, center = Offset(cx, cy))
        drawCircle(secondary, radius = r * 0.9f, center = Offset(cx, cy), style = Stroke(4f))
        drawLine(secondary, Offset(cx - r * 0.32f, cy + r * 0.04f), Offset(cx - r * 0.06f, cy + r * 0.30f), strokeWidth = 7f, cap = StrokeCap.Round)
        drawLine(secondary, Offset(cx - r * 0.06f, cy + r * 0.30f), Offset(cx + r * 0.38f, cy - r * 0.26f), strokeWidth = 7f, cap = StrokeCap.Round)
      }
    }
  }
}

@Composable
fun ManeuverArrowCanvas(
  maneuver: ManeuverType,
  color: Color,
  bgColor: Color,
  size: Dp,
  modifier: Modifier = Modifier,
) {
  Canvas(modifier = modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height
    val cx = w / 2f
    val cy = h / 2f
    val stroke = w * 0.145f
    val shaftStroke = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)

    fun drawHead(tip: Offset, angleDeg: Float, len: Float = w * 0.28f) {
      val a1 = (angleDeg + 145f) * PI / 180.0
      val a2 = (angleDeg - 145f) * PI / 180.0
      val p = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(tip.x + (cos(a1) * len).toFloat(), tip.y + (sin(a1) * len).toFloat())
        lineTo(tip.x + (cos(a2) * len).toFloat(), tip.y + (sin(a2) * len).toFloat())
        close()
      }
      drawPath(p, color = color)
    }

    when (maneuver) {
      ManeuverType.STRAIGHT -> {
        drawLine(color, Offset(cx, h * 0.88f), Offset(cx, h * 0.26f), stroke, StrokeCap.Round)
        drawHead(Offset(cx, h * 0.10f), -90f)
      }
      ManeuverType.SLIGHT_LEFT -> {
        val shaft = Path().apply {
          moveTo(cx + w * 0.18f, h * 0.88f)
          lineTo(cx + w * 0.18f, h * 0.60f)
          quadraticTo(cx + w * 0.18f, h * 0.44f, cx + w * 0.04f, h * 0.34f)
          lineTo(w * 0.27f, h * 0.24f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(Offset(w * 0.16f, h * 0.15f), -135f)
      }
      ManeuverType.LEFT -> {
        val shaft = Path().apply {
          moveTo(w * 0.66f, h * 0.88f)
          lineTo(w * 0.66f, h * 0.50f)
          quadraticTo(w * 0.66f, h * 0.28f, w * 0.44f, h * 0.28f)
          lineTo(w * 0.30f, h * 0.28f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(Offset(w * 0.12f, h * 0.28f), 180f)
      }
      ManeuverType.SHARP_LEFT -> {
        val shaft = Path().apply {
          moveTo(cx + w * 0.22f, h * 0.86f)
          lineTo(cx + w * 0.22f, h * 0.42f)
          quadraticTo(cx + w * 0.22f, h * 0.18f, cx - w * 0.02f, h * 0.34f)
          lineTo(w * 0.24f, h * 0.58f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(Offset(w * 0.14f, h * 0.68f), 135f)
      }
      ManeuverType.SLIGHT_RIGHT -> {
        val shaft = Path().apply {
          moveTo(cx - w * 0.18f, h * 0.88f)
          lineTo(cx - w * 0.18f, h * 0.60f)
          quadraticTo(cx - w * 0.18f, h * 0.44f, cx - w * 0.04f, h * 0.34f)
          lineTo(w * 0.73f, h * 0.24f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(Offset(w * 0.84f, h * 0.15f), -45f)
      }
      ManeuverType.RIGHT -> {
        val shaft = Path().apply {
          moveTo(w * 0.34f, h * 0.88f)
          lineTo(w * 0.34f, h * 0.50f)
          quadraticTo(w * 0.34f, h * 0.28f, w * 0.56f, h * 0.28f)
          lineTo(w * 0.70f, h * 0.28f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(Offset(w * 0.88f, h * 0.28f), 0f)
      }
      ManeuverType.SHARP_RIGHT -> {
        val shaft = Path().apply {
          moveTo(cx - w * 0.22f, h * 0.86f)
          lineTo(cx - w * 0.22f, h * 0.42f)
          quadraticTo(cx - w * 0.22f, h * 0.18f, cx + w * 0.02f, h * 0.34f)
          lineTo(w * 0.76f, h * 0.58f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(Offset(w * 0.86f, h * 0.68f), 45f)
      }
      ManeuverType.UTURN -> {
        val shaft = Path().apply {
          moveTo(w * 0.68f, h * 0.86f)
          lineTo(w * 0.68f, h * 0.36f)
          cubicTo(w * 0.68f, h * 0.12f, w * 0.30f, h * 0.12f, w * 0.30f, h * 0.36f)
          lineTo(w * 0.30f, h * 0.60f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(Offset(w * 0.30f, h * 0.78f), 90f)
      }
      ManeuverType.ROUNDABOUT -> {
        drawLine(color, Offset(cx, h * 0.90f), Offset(cx, h * 0.68f), stroke, StrokeCap.Round)
        drawCircle(color, radius = w * 0.20f, center = Offset(cx, cy - h * 0.02f), style = Stroke(stroke * 0.88f))
        val exit = Path().apply {
          moveTo(cx + w * 0.10f, cy - h * 0.18f)
          quadraticTo(cx + w * 0.20f, h * 0.24f, w * 0.76f, h * 0.18f)
        }
        drawPath(exit, color = color, style = shaftStroke)
        drawHead(Offset(w * 0.86f, h * 0.12f), -45f, w * 0.24f)
      }
      ManeuverType.ARRIVE -> {
        drawCircle(color, radius = w * 0.28f, center = Offset(cx, h * 0.38f))
        drawCircle(bgColor, radius = w * 0.12f, center = Offset(cx, h * 0.38f))
        val pin = Path().apply {
          moveTo(cx - w * 0.22f, h * 0.50f)
          lineTo(cx + w * 0.22f, h * 0.50f)
          lineTo(cx, h * 0.88f)
          close()
        }
        drawPath(pin, color = color)
      }
    }
  }
}

@Composable
private fun CydTouchSettingsOverlay(
  page: CydTouchPage,
  hud: HudState,
  bleConnected: Boolean,
  wifiConnected: Boolean,
  onSelectPage: (CydTouchPage) -> Unit,
  onToggleBlePreview: () -> Unit,
  onSetWifiModePreview: (Int) -> Unit,
  onSelectTheme: (HudThemePreset) -> Unit,
  onAdjustBrightness: (Int) -> Unit,
  onToggleAutoDim: () -> Unit,
  onRotate: (Int) -> Unit,
) {
  val th = hud.themePreset
  val title = when (page) {
    CydTouchPage.SETTINGS -> "CÀI ĐẶT CẢM ỨNG"
    CydTouchPage.BLE_PAIR -> "BLUETOOTH BLE"
    CydTouchPage.WIFI_SETUP -> "WI-FI CẤU HÌNH"
    CydTouchPage.DISPLAY -> "MÀN HÌNH & MÀU"
    else -> "HUD"
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .background(th.bg),
  ) {
    // Header with Back button
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .height(34.dp)
        .background(th.surface)
        .padding(horizontal = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier
          .testTag("cyd_touch_back_btn")
          .clip(RoundedCornerShape(6.dp))
          .background(th.surfaceAlt)
          .border(0.8.dp, th.border, RoundedCornerShape(6.dp))
          .clickable {
            onSelectPage(if (page == CydTouchPage.SETTINGS) CydTouchPage.HUD else CydTouchPage.SETTINGS)
          }
          .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
          contentDescription = stringResource(R.string.cd_back_to_hud),
          tint = th.primary,
          modifier = Modifier.size(12.dp),
        )
        Spacer(Modifier.width(3.dp))
        Text("Back", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = th.primary)
      }
      Spacer(Modifier.width(8.dp))
      Text(
        text = title,
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        color = th.textMain,
      )
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(th.border))

    when (page) {
      CydTouchPage.SETTINGS -> {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TouchMenuTile(
              title = "Bluetooth",
              subtitle = if (bleConnected) "Connected" else if (hud.bleEnabledOnCyd) "Ready..." else "Disabled",
              icon = Icons.Rounded.Bluetooth,
              accent = th.primary,
              th = th,
              onClick = { onSelectPage(CydTouchPage.BLE_PAIR) },
              modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            TouchMenuTile(
              title = "Display",
              subtitle = "${th.label} • ${hud.brightness}%",
              icon = Icons.Rounded.Palette,
              accent = th.warning,
              th = th,
              onClick = { onSelectPage(CydTouchPage.DISPLAY) },
              modifier = Modifier.weight(1f).fillMaxHeight(),
            )
          }
          Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TouchMenuTile(
              title = "UI Mode",
              subtitle = hud.layoutMode.label,
              icon = Icons.Rounded.BrightnessMedium,
              accent = th.secondary,
              th = th,
              onClick = { onSelectPage(CydTouchPage.HUD) },
              modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            TouchMenuTile(
              title = "Back HUD",
              subtitle = "Navigation",
              icon = Icons.Rounded.Settings,
              accent = th.primary,
              th = th,
              onClick = { onSelectPage(CydTouchPage.HUD) },
              modifier = Modifier.weight(1f).fillMaxHeight(),
            )
          }
        }
      }

      CydTouchPage.BLE_PAIR -> {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(8.dp),
          verticalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(10.dp))
              .background(th.surface)
              .border(1.dp, if (bleConnected) th.secondary else th.primary, RoundedCornerShape(10.dp))
              .padding(10.dp),
          ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("Thiết bị:", fontSize = 9.sp, color = th.textMuted)
              Text("PIN: 243208", fontFamily = JetBrainsMonoFont, fontSize = 9.sp, color = th.textMain)
            }
            Text(
              text = Esp32Protocol.BLE_DEVICE_NAME,
              fontFamily = SpaceGroteskFont,
              fontWeight = FontWeight.Bold,
              fontSize = 18.sp,
              color = th.primary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
              text = when {
                bleConnected -> "TRẠNG THÁI: ĐÃ GHÉP NỐI"
                hud.bleEnabledOnCyd -> "SẴN SÀNG GHÉP NỐI QUA APP"
                else -> "ĐÃ TẮT BLUETOOTH"
              },
              fontFamily = JetBrainsMonoFont,
              fontSize = 8.sp,
              color = if (bleConnected) th.secondary else th.warning,
            )
          }
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
              modifier = Modifier
                .weight(1f)
                .height(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (hud.bleEnabledOnCyd) th.primary else th.surfaceAlt)
                .clickable(onClick = onToggleBlePreview),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = if (hud.bleEnabledOnCyd) "TẮT BLE" else "BẬT BLE",
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                color = if (hud.bleEnabledOnCyd) th.bg else th.textMain,
              )
            }
            Box(
              modifier = Modifier
                .weight(1f)
                .height(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(th.surfaceAlt)
                .border(1.dp, th.danger, RoundedCornerShape(8.dp))
                .clickable { onSelectPage(CydTouchPage.HUD) },
              contentAlignment = Alignment.Center,
            ) {
              Text("XONG", fontWeight = FontWeight.Bold, fontSize = 10.sp, color = th.danger)
            }
          }
          Text(
            text = "Mở tab Kết nối → Quét BLE để ghép nối tự động",
            fontSize = 8.sp,
            color = th.textMuted,
          )
        }
      }

      CydTouchPage.WIFI_SETUP -> {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(8.dp),
          verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("OFF", "AP Mode", "STA").forEachIndexed { idx, label ->
              val sel = hud.wifiModeOnCyd == idx
              Box(
                modifier = Modifier
                  .weight(1f)
                  .height(28.dp)
                  .clip(RoundedCornerShape(7.dp))
                  .background(if (sel) th.secondary else th.surfaceAlt)
                  .clickable { onSetWifiModePreview(idx) },
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = label,
                  fontSize = 9.sp,
                  fontWeight = FontWeight.Bold,
                  color = if (sel) th.bg else th.textMain,
                )
              }
            }
          }
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(10.dp))
              .background(th.surface)
              .border(1.dp, th.border, RoundedCornerShape(10.dp))
              .padding(8.dp),
          ) {
            Text(
              text = if (hud.wifiModeOnCyd == 1) "SSID: CYD-MapHUD  •  Pass: 12345678" else "Chế độ: ${if (wifiConnected) "Đã kết nối" else "Chờ mạng"}",
              fontSize = 9.sp,
              color = th.textMuted,
            )
            Spacer(Modifier.height(2.dp))
            Text(
              text = "IP: ${hud.cydIp}",
              fontFamily = JetBrainsMonoFont,
              fontWeight = FontWeight.Bold,
              fontSize = 13.sp,
              color = th.primary,
            )
          }
          Text(
            text = "Trên bo mạch thật: chạm mạng Wi-Fi để mở bàn phím mini ngay trên TFT 2.8\" hoặc vào http://192.168.4.1",
            fontSize = 8.sp,
            color = th.textMuted,
            lineHeight = 11.sp,
          )
        }
      }

      CydTouchPage.DISPLAY -> {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(8.dp))
              .background(th.surface)
              .border(1.dp, th.border, RoundedCornerShape(8.dp))
              .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text("Sáng ${hud.brightness}%", fontSize = 10.sp, color = th.textMain, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              MiniKey("−", th) { onAdjustBrightness((hud.brightness - 10).coerceAtLeast(10)) }
              MiniKey("+", th) { onAdjustBrightness((hud.brightness + 10).coerceAtMost(100)) }
              MiniKey(if (hud.autoDimLdr) "LDR ON" else "LDR", th, active = hud.autoDimLdr) { onToggleAutoDim() }
            }
          }
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            HudThemePreset.entries.forEach { preset ->
              val sel = hud.themePreset == preset
              Column(
                modifier = Modifier
                  .weight(1f)
                  .clip(RoundedCornerShape(8.dp))
                  .background(preset.surface)
                  .border(if (sel) 1.5.dp else 0.8.dp, if (sel) preset.primary else th.border, RoundedCornerShape(8.dp))
                  .clickable { onSelectTheme(preset) }
                  .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(preset.primary))
                Spacer(Modifier.height(2.dp))
                Text(preset.label, fontSize = 8.sp, color = preset.textMain)
              }
            }
          }
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf("0°", "90°", "180°", "270°").forEachIndexed { idx, deg ->
              val sel = hud.rotation == idx
              Box(
                modifier = Modifier
                  .weight(1f)
                  .height(28.dp)
                  .clip(RoundedCornerShape(7.dp))
                  .background(if (sel) th.primary else th.surfaceAlt)
                  .clickable { onRotate(idx) },
                contentAlignment = Alignment.Center,
              ) {
                Text(deg, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = if (sel) th.bg else th.textMain)
              }
            }
          }
        }
      }
      else -> Unit
    }
  }
}

@Composable
private fun TouchMenuTile(
  title: String,
  subtitle: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  accent: Color,
  th: HudThemePreset,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier
      .clip(RoundedCornerShape(10.dp))
      .background(th.surface)
      .border(1.dp, th.border, RoundedCornerShape(10.dp))
      .clickable(onClick = onClick)
      .padding(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier = Modifier
        .size(28.dp)
        .clip(RoundedCornerShape(8.dp))
        .background(accent.copy(alpha = 0.16f)),
      contentAlignment = Alignment.Center,
    ) {
      Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
    }
    Spacer(Modifier.width(7.dp))
    Column {
      Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = th.textMain, maxLines = 1)
      Text(subtitle, fontSize = 8.sp, color = th.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
  }
}

@Composable
private fun MiniKey(
  label: String,
  th: HudThemePreset,
  active: Boolean = false,
  onClick: () -> Unit,
) {
  Box(
    modifier = Modifier
      .clip(RoundedCornerShape(6.dp))
      .background(if (active) th.secondary else th.surfaceAlt)
      .clickable(onClick = onClick)
      .padding(horizontal = 8.dp, vertical = 4.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(label, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = if (active) th.bg else th.primary)
  }
}
