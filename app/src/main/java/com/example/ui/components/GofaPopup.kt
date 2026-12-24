package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.GofaIcons
import com.example.model.HudState
import com.example.ui.theme.BeVietnamProFont
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun GofaIconImage(id: Int, size: Dp, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val image = remember(id) {
    context.assets.open("gofa_signs/${GofaIcons.NAMES[id]}.png")
      .use { android.graphics.BitmapFactory.decodeStream(it) }.asImageBitmap()
  }
  Image(bitmap = image, contentDescription = GofaIcons.NAMES[id], modifier = modifier.size(size))
}

fun formatGofaDistance(meters: Int): String =
  if (meters >= 1000) String.format(java.util.Locale.US, "%.1fkm", meters / 1000f) else "${meters}m"

/** Phóng to từng cảnh báo / tốc độ tối đa mới ở giữa màn hình trong 3 giây, lần lượt. */
@Composable
fun GofaAlertPopup(hud: HudState, iconSize: Dp, modifier: Modifier = Modifier) {
  val latest by rememberUpdatedState(hud)
  var shown by remember { mutableStateOf(-1) }
  LaunchedEffect(Unit) {
    val queue = Channel<Int>(8)
    launch {
      var previous: Triple<Int, Int, Int>? = null
      snapshotFlow { Triple(latest.camIcon, latest.signIcon, latest.speedLimit) }.collect { now ->
        previous?.let { old ->
          if (now.third != old.third) GofaIcons.speedIcon(now.third).takeIf { it >= 0 }?.let { queue.trySend(it) }
          if (now.first >= 0 && now.first != old.first) queue.trySend(now.first)
          if (now.second >= 0 && now.second != old.second) queue.trySend(now.second)
        }
        previous = now
      }
    }
    for (id in queue) {
      shown = id
      delay(3_000L)
      shown = -1
    }
  }
  val id = shown
  if (id < 0) return
  val distance = when (id) {
    hud.camIcon -> hud.cameraDistanceMeters
    hud.signIcon -> hud.signDistanceMeters
    else -> 0
  }
  Column(
    modifier = modifier
      .background(Color.White, RoundedCornerShape(18.dp))
      .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(18.dp))
      .padding(18.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    GofaIconImage(id, iconSize)
    if (distance > 0) {
      Text(
        text = formatGofaDistance(distance),
        fontFamily = BeVietnamProFont,
        fontWeight = FontWeight.Medium,
        fontSize = 28.sp,
        color = Color(0xFF1E293B),
      )
    }
  }
}
