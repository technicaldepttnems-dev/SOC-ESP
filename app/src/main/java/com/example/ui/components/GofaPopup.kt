package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.GofaIcons
import com.example.model.HudState
import com.example.model.RoadSignType
import com.example.ui.theme.BeVietnamProFont
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Draws a razor-sharp Gofa-authentic vector sign for all 27 sign IDs.
 * Falls back to the bundled PNG asset only for unknown IDs.
 */
@Composable
fun GofaIconImage(id: Int, size: Dp, modifier: Modifier = Modifier) {
  if (id in GofaIcons.NAMES.indices) {
    GofaVectorSign(id = id, size = size, modifier = modifier)
    return
  }
  val context = LocalContext.current
  val safeName = GofaIcons.NAMES.getOrNull(id) ?: return
  val image = remember(safeName) {
    context.assets.open("gofa_signs/$safeName.png")
      .use { android.graphics.BitmapFactory.decodeStream(it) }
      ?.asImageBitmap()
  } ?: return
  Image(
    bitmap = image,
    contentDescription = safeName,
    filterQuality = FilterQuality.High,
    modifier = modifier.size(size),
  )
}

fun formatGofaDistance(meters: Int): String =
  if (meters >= 1000) String.format(java.util.Locale.US, "%.1fkm", meters / 1000f) else "${meters}m"

data class GofaPopupEvent(
  val iconId: Int,
  val distanceMeters: Int = 0,
  val seq: Long = System.nanoTime(),
)

private data class QueuedGofaAlert(
  val iconId: Int,
  val initialDistance: Int,
)

private data class AlertSnapshot(
  val speedLimit: Int,
  val camIcon: Int,
  val camAlert: RoadSignType,
  val camDist: Int,
  val signIcon: Int,
  val roadSign: RoadSignType,
  val signDist: Int,
)

/**
 * Enlarged Gofa-style alert popup (3s for a single sign, 1.25s per sign when multiple signs arrive).
 * Shows a dimmed scrim, crisp vector Gofa sign, bold Vietnamese title, distance pill,
 * and live current speed. Tap anywhere on the popup to dismiss immediately.
 */
@Composable
fun GofaAlertPopup(hud: HudState, iconSize: Dp, modifier: Modifier = Modifier) {
  val latest by rememberUpdatedState(hud)
  var shown by remember { mutableStateOf<QueuedGofaAlert?>(null) }

  LaunchedEffect(Unit) {
    val queue = ArrayDeque<QueuedGofaAlert>()
    val wake = Channel<Unit>(Channel.CONFLATED)
    var burstMulti = false

    fun enqueue(alert: QueuedGofaAlert) {
      if (queue.size < 8) {
        queue.addLast(alert)
        if (shown != null || queue.size > 1) burstMulti = true
        wake.trySend(Unit)
      }
    }

    launch {
      var prev: AlertSnapshot? = null
      snapshotFlow {
        AlertSnapshot(
          speedLimit = latest.speedLimit,
          camIcon = latest.camIcon,
          camAlert = latest.cameraAlert,
          camDist = latest.cameraDistanceMeters,
          signIcon = latest.signIcon,
          roadSign = latest.roadSign,
          signDist = latest.signDistanceMeters,
        )
      }.collect { now ->
        prev?.let { old ->
          if (now.speedLimit != old.speedLimit && now.speedLimit > 0) {
            GofaIcons.speedIcon(now.speedLimit).takeIf { it >= 0 }?.let {
              enqueue(QueuedGofaAlert(iconId = it, initialDistance = 0))
            }
          }

          val newCamId = if (now.camIcon >= 0) now.camIcon else gofaFallbackIconId(now.camAlert)
          val oldCamId = if (old.camIcon >= 0) old.camIcon else gofaFallbackIconId(old.camAlert)
          if (newCamId >= 0 && newCamId != oldCamId) {
            enqueue(QueuedGofaAlert(iconId = newCamId, initialDistance = now.camDist))
          }

          val newSignId = if (now.signIcon >= 0) now.signIcon else gofaFallbackIconId(now.roadSign)
          val oldSignId = if (old.signIcon >= 0) old.signIcon else gofaFallbackIconId(old.roadSign)
          if (newSignId >= 0 && newSignId != oldSignId) {
            enqueue(QueuedGofaAlert(iconId = newSignId, initialDistance = now.signDist))
          }
        }
        prev = now
      }
    }

    while (true) {
      if (queue.isEmpty()) {
        burstMulti = false
        wake.receive()
        continue
      }
      if (queue.size > 1) burstMulti = true
      val alert = queue.removeFirst()
      shown = alert
      val startedAt = System.currentTimeMillis()
      while (shown === alert) {
        val showMs = if (burstMulti || queue.isNotEmpty()) 1_250L else 3_000L
        val elapsed = System.currentTimeMillis() - startedAt
        if (elapsed >= showMs) break
        delay((showMs - elapsed).coerceAtMost(150L))
      }
      if (shown === alert) shown = null
    }
  }

  val alert = shown
  val liveCamId = if (hud.camIcon >= 0) hud.camIcon else gofaFallbackIconId(hud.cameraAlert)
  val liveSignId = if (hud.signIcon >= 0) hud.signIcon else gofaFallbackIconId(hud.roadSign)
  val distance = alert?.let { active ->
    when (active.iconId) {
      liveCamId -> hud.cameraDistanceMeters.takeIf { it > 0 } ?: active.initialDistance
      liveSignId -> hud.signDistanceMeters.takeIf { it > 0 } ?: active.initialDistance
      else -> active.initialDistance
    }
  } ?: 0

  GofaPopupScrimCard(
    iconId = alert?.iconId,
    distance = distance,
    hud = hud,
    iconSize = iconSize,
    onDismiss = { shown = null },
    modifier = modifier,
  )
}

/**
 * Full-screen overlay driven by an explicit simulation trigger so users immediately
 * see the enlarged Gofa alert popup without needing to scroll up to the hero preview.
 */
@Composable
fun GofaAlertPopupOverlay(
  event: GofaPopupEvent?,
  hud: HudState,
  onDismiss: () -> Unit,
  iconSize: Dp = 152.dp,
  modifier: Modifier = Modifier,
) {
  LaunchedEffect(event?.seq) {
    if (event != null) {
      delay(3_000L)
      onDismiss()
    }
  }

  GofaPopupScrimCard(
    iconId = event?.iconId,
    distance = event?.distanceMeters ?: 0,
    hud = hud,
    iconSize = iconSize,
    onDismiss = onDismiss,
    modifier = modifier,
  )
}

@Composable
private fun GofaPopupScrimCard(
  iconId: Int?,
  distance: Int,
  hud: HudState,
  iconSize: Dp,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isCompact = iconSize < 140.dp

  AnimatedVisibility(
    visible = iconId != null,
    enter = fadeIn() + scaleIn(
      initialScale = 0.84f,
      animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioLowBouncy),
    ),
    exit = fadeOut() + scaleOut(targetScale = 0.90f),
    modifier = Modifier.fillMaxSize(),
  ) {
    val id = iconId ?: return@AnimatedVisibility
    val accent = gofaSignAccentColor(id)
    val title = gofaSignTitle(id)
    val overSpeed = hud.speedLimit > 0 && hud.speedValue > hud.speedLimit
    val cardRadius = if (isCompact) 20.dp else 28.dp

    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(Color.Black.copy(alpha = 0.42f))
        .clickable(
          interactionSource = remember { MutableInteractionSource() },
          indication = null,
          onClick = onDismiss,
        ),
      contentAlignment = Alignment.Center,
    ) {
      Column(
        modifier = modifier
          .testTag("gofa_alert_popup_card")
          .widthIn(min = if (isCompact) 156.dp else 248.dp, max = if (isCompact) 210.dp else 320.dp)
          .shadow(elevation = if (isCompact) 10.dp else 20.dp, shape = RoundedCornerShape(cardRadius))
          .background(Color.White, RoundedCornerShape(cardRadius))
          .border(width = if (isCompact) 2.5.dp else 3.5.dp, color = accent, shape = RoundedCornerShape(cardRadius))
          .padding(horizontal = if (isCompact) 14.dp else 22.dp, vertical = if (isCompact) 12.dp else 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
      ) {
        Text(
          text = title,
          fontFamily = BeVietnamProFont,
          fontWeight = FontWeight.Bold,
          fontSize = if (isCompact) 12.sp else 18.sp,
          lineHeight = if (isCompact) 14.sp else 22.sp,
          color = Color(0xFF0F172A),
          textAlign = TextAlign.Center,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(if (isCompact) 8.dp else 12.dp))

        GofaVectorSign(id = id, size = iconSize)

        if (distance > 0) {
          Spacer(Modifier.height(if (isCompact) 8.dp else 12.dp))
          Surface(
            shape = RoundedCornerShape(50),
            color = accent,
          ) {
            Text(
              text = "Còn ${formatGofaDistance(distance)}",
              fontFamily = BeVietnamProFont,
              fontWeight = FontWeight.Bold,
              fontSize = if (isCompact) 13.sp else 22.sp,
              color = Color.White,
              maxLines = 1,
              modifier = Modifier.padding(
                horizontal = if (isCompact) 12.dp else 18.dp,
                vertical = if (isCompact) 3.dp else 6.dp,
              ),
            )
          }
        }

        Spacer(Modifier.height(if (isCompact) 6.dp else 10.dp))
        Text(
          text = "${hud.speedValue} ${hud.speedUnit}",
          fontFamily = BeVietnamProFont,
          fontWeight = FontWeight.SemiBold,
          fontSize = if (isCompact) 12.sp else 18.sp,
          color = if (overSpeed) Color(0xFFEF233C) else Color(0xFF334155),
          maxLines = 1,
        )
      }
    }
  }
}
