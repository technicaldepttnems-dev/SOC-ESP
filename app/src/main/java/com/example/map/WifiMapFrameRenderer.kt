package com.example.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.example.model.GofaIcons
import com.example.model.HudState
import com.example.model.ManeuverType
import com.example.ui.components.formatArrivalClock
import com.example.ui.components.formatGoogleNavDistance
import com.example.ui.components.parseVietnameseRoadShield
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure off-screen 320x240 Android Bitmap/Canvas renderer matching our Google Maps
 * navigation UI (both light 2D street map and satellite hybrid with roads & labels).
 * Runs entirely in background RAM inside HudSyncService — works smoothly even when
 * the phone screen is turned OFF and locked inside a pocket!
 */
class WifiMapFrameRenderer {
  companion object {
    const val FRAME_W = 320
    const val FRAME_H = 240
    const val MAX_ESP_JPEG_BYTES = 22_000 // Comfortably fits ESP32 BLE-safe 24KB buffer
    private const val NAV_BAR_H = 44f
  }

  private val bitmap: Bitmap = Bitmap.createBitmap(FRAME_W, FRAME_H, Bitmap.Config.ARGB_8888)
  private val canvas = Canvas(bitmap)
  private val outStream = ByteArrayOutputStream(16 * 1024)
  private val bgTileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val inFlightKeys = ConcurrentHashMap.newKeySet<String>()
  val tilesUpdatedDirty = AtomicBoolean(false)

  private val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
  private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
  }
  private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    textAlign = Paint.Align.CENTER
    typeface = Typeface.DEFAULT_BOLD
  }
  private val leftTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    textAlign = Paint.Align.LEFT
    typeface = Typeface.DEFAULT_BOLD
  }

  /**
   * Renders a full 320x240 Google Maps-style navigation frame in memory and encodes
   * it to compact JPEG bytes (auto-adjusting quality to stay safely under 35 KB).
   */
  suspend fun renderJpeg(
    context: Context,
    layerMode: MapLayerMode,
    zoom: Int,
    vehiclePoint: GeoPoint,
    vehicleHeading: Float,
    speedKmh: Int,
    hud: HudState,
    activeRoute: RouteResult?,
    headingUp: Boolean,
    maneuverOverride: ManeuverType? = null,
    distMetersOverride: Int? = null,
    streetOverride: String? = null,
    etaOverride: String? = null,
  ): ByteArray {
    val safeZoom = zoom.coerceIn(5, 18)
    val (centerTileX, centerTileY) = WebMercator.latLonToTileFrac(vehiclePoint.lat, vehiclePoint.lon, safeZoom)
    val maxIdx = (1 shl safeZoom) - 1
    val baseTileX = floor(centerTileX).toInt()
    val baseTileY = floor(centerTileY).toInt()
    val tilePx = WebMercator.TILE_SIZE.toFloat()

    // Background fill matching layer theme
    canvas.drawColor(if (layerMode == MapLayerMode.SATELLITE) Color.rgb(18, 34, 40) else Color.rgb(245, 245, 240))

    val pivotX = FRAME_W * 0.5f
    val pivotY = (FRAME_H - NAV_BAR_H) * 0.58f
    val rotRad = if (headingUp) Math.toRadians(-vehicleHeading.toDouble()) else 0.0
    val cosR = cos(rotRad).toFloat()
    val sinR = sin(rotRad).toFloat()

    fun worldToScreen(gx: Float, gy: Float): Pair<Float, Float> {
      val rx = gx * cosR - gy * sinR
      val ry = gx * sinR + gy * cosR
      return (pivotX + rx) to (pivotY + ry)
    }

    // 1. Draw cached tiles immediately (ZERO blocking on slow 4G/5G fetches!)
    //    Missing tiles load asynchronously in bgTileScope and set tilesUpdatedDirty.
    val radius = if (headingUp) 2 else 1
    canvas.save()
    canvas.translate(pivotX, pivotY)
    if (headingUp) canvas.rotate(-vehicleHeading)
    val srcRect = Rect()
    val dstRect = RectF()
    for (dy in -radius..radius) {
      val ty = baseTileY + dy
      if (ty < 0 || ty > maxIdx) continue
      for (dx in -radius..radius) {
        val rawX = baseTileX + dx
        val tx = ((rawX % (maxIdx + 1)) + (maxIdx + 1)) % (maxIdx + 1)
        val key = TileKey(layerMode, safeZoom, tx, ty)
        val bmp = MapTileRepository.getCached(key)
        if (bmp != null) {
          val gx0 = ((rawX - centerTileX) * tilePx).toFloat() - 0.5f
          val gy0 = ((ty - centerTileY) * tilePx).toFloat() - 0.5f
          srcRect.set(0, 0, bmp.width, bmp.height)
          dstRect.set(gx0, gy0, gx0 + tilePx + 1f, gy0 + tilePx + 1f)
          canvas.drawBitmap(bmp, srcRect, dstRect, tilePaint)
          if (layerMode == MapLayerMode.SATELLITE) {
            val roadBmp = MapTileRepository.getCachedOverlay(HybridOverlayType.ROADS, safeZoom, tx, ty)
            if (roadBmp != null) {
              canvas.drawBitmap(roadBmp, srcRect, dstRect, tilePaint)
            } else {
              scheduleOverlayFetch(context, HybridOverlayType.ROADS, safeZoom, tx, ty)
            }
            val lblBmp = MapTileRepository.getCachedOverlay(HybridOverlayType.LABELS, safeZoom, tx, ty)
            if (lblBmp != null) {
              canvas.drawBitmap(lblBmp, srcRect, dstRect, tilePaint)
            } else {
              scheduleOverlayFetch(context, HybridOverlayType.LABELS, safeZoom, tx, ty)
            }
          }
        } else {
          scheduleBaseTileFetch(context, key)
        }
      }
    }
    canvas.restore()

    // 2. Google Maps-style split route ribbon (silver-grey traveled behind, royal-blue ahead, zero chevrons)
    if (activeRoute != null && activeRoute.points.size >= 2) {
      drawSplitRoute(
        routePoints = activeRoute.points,
        vehiclePoint = vehiclePoint,
        centerTileX = centerTileX,
        centerTileY = centerTileY,
        tilePx = tilePx,
        zoom = safeZoom,
        worldToScreen = ::worldToScreen,
      )
    }

    // 3. Google Maps vehicle puck: solid white circular disc + blue dot (stopped) OR blue arrow dart (moving)
    val isMoving = speedKmh >= 3
    drawVehiclePuck(pivotX, pivotY, vehicleHeading, headingUp, isMoving)

    // 4. Top-left circular GOFA speed limit sign (hugs red outer rim, zero white square box!)
    val limit = hud.speedLimit
    val overSpeed = limit > 0 && speedKmh > limit
    drawSpeedLimitBadge(limit)

    // 5. Top-right live speed pill (turns red when overspeeding)
    drawSpeedPill(speedKmh, overSpeed)

    // 6. Bottom-left GOFA camera badges positioned cleanly above teal bar
    val cams = hud.leftCameras.ifEmpty {
      if (hud.camIcon >= 0) listOf(com.example.model.GofaSimBadge(hud.camIcon, hud.cameraDistanceMeters)) else emptyList()
    }.take(2)
    if (cams.isNotEmpty()) {
      var cy = FRAME_H - NAV_BAR_H - 22f
      cams.forEach { badge ->
        drawCompactCamBadge(24f, cy, badge.iconId, badge.distanceMeters)
        cy -= 40f
      }
    }

    // 7. Full-width Google Maps deep-teal bottom navigation bar
    val man = maneuverOverride ?: hud.maneuver
    val distMeters = distMetersOverride ?: if (hud.distanceUnit.equals("km", ignoreCase = true)) {
      hud.distanceValue * 1000
    } else {
      hud.distanceValue
    }
    val street = (streetOverride ?: hud.streetLabel).ifBlank { "Tiếp tục đi thẳng" }
    val eta = etaOverride ?: if (activeRoute != null) {
      formatArrivalClock(activeRoute.durationSeconds)
    } else {
      hud.etaText.ifBlank { "--:--" }
    }
    drawGoogleMapsBottomBar(man, distMeters, street, eta)

    // 8. Compress cleanly to compact JPEG under ESP32 BLE-safe 24KB buffer cap
    var quality = if (layerMode == MapLayerMode.SATELLITE) 52 else 64
    var bytes: ByteArray
    do {
      outStream.reset()
      bitmap.compress(Bitmap.CompressFormat.JPEG, quality, outStream)
      bytes = outStream.toByteArray()
      quality -= 8
    } while (bytes.size > MAX_ESP_JPEG_BYTES && quality >= 26)
    return bytes
  }

  private fun scheduleBaseTileFetch(context: Context, key: TileKey) {
    val id = "base_${key.layer.folder}_${key.z}_${key.x}_${key.y}"
    if (!inFlightKeys.add(id)) return
    bgTileScope.launch {
      try {
        val loaded = MapTileRepository.fetchTile(context, key)
        if (loaded != null) tilesUpdatedDirty.set(true)
      } finally {
        inFlightKeys.remove(id)
      }
    }
  }

  private fun scheduleOverlayFetch(context: Context, type: HybridOverlayType, z: Int, x: Int, y: Int) {
    val id = "ov_${type.folder}_${z}_${x}_${y}"
    if (!inFlightKeys.add(id)) return
    bgTileScope.launch {
      try {
        val loaded = MapTileRepository.fetchOverlayTile(context, type, z, x, y)
        if (loaded != null) tilesUpdatedDirty.set(true)
      } finally {
        inFlightKeys.remove(id)
      }
    }
  }

  private fun drawSplitRoute(
    routePoints: List<GeoPoint>,
    vehiclePoint: GeoPoint,
    centerTileX: Double,
    centerTileY: Double,
    tilePx: Float,
    zoom: Int,
    worldToScreen: (Float, Float) -> Pair<Float, Float>,
  ) {
    var bestSeg = 0
    var bestT = 0.0
    var bestDistSq = Double.MAX_VALUE
    val cosLat = cos(Math.toRadians(vehiclePoint.lat)).coerceAtLeast(0.1)
    for (i in 0 until routePoints.lastIndex) {
      val a = routePoints[i]
      val b = routePoints[i + 1]
      val ax = (a.lon - vehiclePoint.lon) * 111_320.0 * cosLat
      val ay = (a.lat - vehiclePoint.lat) * 111_320.0
      val bx = (b.lon - vehiclePoint.lon) * 111_320.0 * cosLat
      val by = (b.lat - vehiclePoint.lat) * 111_320.0
      val dx = bx - ax
      val dy = by - ay
      val lenSq = dx * dx + dy * dy
      val t = if (lenSq > 0.0) (-(ax * dx + ay * dy) / lenSq).coerceIn(0.0, 1.0) else 0.0
      val px = ax + t * dx
      val py = ay + t * dy
      val dSq = px * px + py * py
      if (dSq < bestDistSq) {
        bestDistSq = dSq
        bestSeg = i
        bestT = t
      }
    }

    val splitGeo = if (bestDistSq < 60.0 * 60.0) {
      val a = routePoints[bestSeg]
      val b = routePoints[bestSeg + 1]
      GeoPoint(a.lat + (b.lat - a.lat) * bestT, a.lon + (b.lon - a.lon) * bestT)
    } else {
      null
    }

    val traveledPath = Path()
    val upcomingPath = Path()
    var trStarted = false
    var upStarted = false

    fun toScreen(pt: GeoPoint): Pair<Float, Float> {
      val (tx, ty) = WebMercator.latLonToTileFrac(pt.lat, pt.lon, zoom)
      return worldToScreen(((tx - centerTileX) * tilePx).toFloat(), ((ty - centerTileY) * tilePx).toFloat())
    }

    if (splitGeo != null) {
      for (i in 0..bestSeg) {
        val (sx, sy) = toScreen(routePoints[i])
        if (!trStarted) {
          traveledPath.moveTo(sx, sy); trStarted = true
        } else {
          traveledPath.lineTo(sx, sy)
        }
      }
      val (spx, spy) = toScreen(splitGeo)
      if (trStarted) traveledPath.lineTo(spx, spy)
      upcomingPath.moveTo(spx, spy)
      upStarted = true
      for (i in (bestSeg + 1)..routePoints.lastIndex) {
        val (sx, sy) = toScreen(routePoints[i])
        upcomingPath.lineTo(sx, sy)
      }
    } else {
      for (pt in routePoints) {
        val (sx, sy) = toScreen(pt)
        if (!upStarted) {
          upcomingPath.moveTo(sx, sy); upStarted = true
        } else {
          upcomingPath.lineTo(sx, sy)
        }
      }
    }

    if (trStarted) {
      linePaint.color = Color.rgb(55, 65, 81)
      linePaint.strokeWidth = 9.5f
      canvas.drawPath(traveledPath, linePaint)
      linePaint.color = Color.rgb(201, 206, 212)
      linePaint.strokeWidth = 6.5f
      canvas.drawPath(traveledPath, linePaint)
    }
    if (upStarted) {
      linePaint.color = Color.rgb(15, 18, 61)
      linePaint.strokeWidth = 10.5f
      canvas.drawPath(upcomingPath, linePaint)
      linePaint.color = Color.rgb(59, 29, 245)
      linePaint.strokeWidth = 7.2f
      canvas.drawPath(upcomingPath, linePaint)
    }

    // Small emerald destination marker
    val (ex, ey) = toScreen(routePoints.last())
    if (ex in -10f..(FRAME_W + 10f) && ey in -10f..(FRAME_H - NAV_BAR_H + 8f)) {
      fillPaint.color = Color.WHITE
      canvas.drawCircle(ex, ey, 6f, fillPaint)
      fillPaint.color = Color.rgb(16, 185, 129)
      canvas.drawCircle(ex, ey, 4f, fillPaint)
    }
  }

  private fun drawVehiclePuck(cx: Float, cy: Float, headingDeg: Float, headingUp: Boolean, isMoving: Boolean) {
    val r = 13.5f
    fillPaint.color = Color.argb(65, 0, 0, 0)
    canvas.drawCircle(cx, cy + 1.5f, r + 1f, fillPaint)

    fillPaint.color = Color.WHITE
    canvas.drawCircle(cx, cy, r, fillPaint)

    linePaint.color = Color.rgb(213, 220, 228)
    linePaint.strokeWidth = 1.2f
    canvas.drawCircle(cx, cy, r, linePaint)

    val blueCol = Color.rgb(22, 93, 252)
    fillPaint.color = blueCol
    if (!isMoving) {
      // Stationary: crisp solid royal-blue dot inside white circle (matches Google Maps screenshot!)
      canvas.drawCircle(cx, cy, 5.2f, fillPaint)
    } else {
      val drawDeg = if (headingUp) 0f else headingDeg
      canvas.save()
      canvas.translate(cx, cy)
      canvas.rotate(drawDeg)
      val dart = Path().apply {
        moveTo(0f, -9.2f)
        lineTo(6.6f, 6.4f)
        lineTo(0f, 3.3f)
        lineTo(-6.6f, 6.4f)
        close()
      }
      canvas.drawPath(dart, fillPaint)
      canvas.restore()
    }
  }

  private fun drawSpeedLimitBadge(limit: Int) {
    val cx = 33f
    val cy = 33f
    val outerR = 26f
    fillPaint.color = Color.argb(60, 0, 0, 0)
    canvas.drawCircle(cx, cy + 1.5f, outerR + 0.5f, fillPaint)

    fillPaint.color = Color.rgb(225, 29, 44) // Vivid Vietnam traffic-sign red rim
    canvas.drawCircle(cx, cy, outerR, fillPaint)
    fillPaint.color = Color.WHITE
    canvas.drawCircle(cx, cy, outerR - 5.2f, fillPaint)

    textPaint.color = Color.rgb(18, 22, 28)
    textPaint.textSize = if (limit >= 100) 17f else 21f
    val label = if (limit > 0) "$limit" else "--"
    val baseline = cy - (textPaint.descent() + textPaint.ascent()) * 0.5f
    canvas.drawText(label, cx, baseline, textPaint)
  }

  private fun drawSpeedPill(speedKmh: Int, overSpeed: Boolean) {
    val rect = RectF(FRAME_W - 68f, 8f, FRAME_W - 8f, 48f)
    fillPaint.color = if (overSpeed) Color.argb(235, 185, 28, 28) else Color.argb(215, 6, 44, 54)
    canvas.drawRoundRect(rect, 10f, 10f, fillPaint)
    linePaint.color = if (overSpeed) Color.rgb(252, 165, 165) else Color.argb(120, 77, 208, 225)
    linePaint.strokeWidth = if (overSpeed) 1.6f else 1f
    canvas.drawRoundRect(rect, 10f, 10f, linePaint)

    textPaint.color = Color.WHITE
    textPaint.textSize = 20f
    canvas.drawText("$speedKmh", rect.centerX(), rect.top + 23f, textPaint)

    textPaint.color = if (overSpeed) Color.rgb(254, 202, 202) else Color.rgb(128, 222, 234)
    textPaint.textSize = 8.5f
    canvas.drawText(if (overSpeed) "QUÁ TỐC" else "km/h", rect.centerX(), rect.top + 35f, textPaint)
  }

  private fun drawCompactCamBadge(cx: Float, cy: Float, iconId: Int, distMeters: Int) {
    val isRedLight = (GofaIcons.NAMES.getOrNull(iconId) == "cam_redlight")
    fillPaint.color = Color.WHITE
    canvas.drawCircle(cx, cy, 13f, fillPaint)
    linePaint.color = if (isRedLight) Color.rgb(220, 38, 38) else Color.rgb(234, 88, 12)
    linePaint.strokeWidth = 2.6f
    canvas.drawCircle(cx, cy, 13f, linePaint)
    textPaint.color = Color.rgb(15, 23, 42)
    textPaint.textSize = 8.5f
    val txt = if (isRedLight) "ĐĐ" else "CAM"
    val base = cy - (textPaint.descent() + textPaint.ascent()) * 0.5f
    canvas.drawText(txt, cx, base, textPaint)
    if (distMeters > 0) {
      val distLabel = if (distMeters >= 1000) "${(distMeters / 1000.0).roundToInt()}km" else "${distMeters}m"
      val pill = RectF(cx - 18f, cy + 10f, cx + 18f, cy + 21f)
      fillPaint.color = Color.argb(220, 15, 23, 42)
      canvas.drawRoundRect(pill, 4f, 4f, fillPaint)
      textPaint.color = Color.WHITE
      textPaint.textSize = 7.8f
      canvas.drawText(distLabel, cx, pill.centerY() - (textPaint.descent() + textPaint.ascent()) * 0.5f, textPaint)
    }
  }

  private fun drawGoogleMapsBottomBar(maneuver: ManeuverType, distMeters: Int, street: String, etaText: String) {
    val top = FRAME_H - NAV_BAR_H
    fillPaint.color = Color.rgb(5, 105, 105) // Exact Google Maps deep teal (#056969)
    canvas.drawRect(0f, top, FRAME_W.toFloat(), FRAME_H.toFloat(), fillPaint)
    fillPaint.color = Color.rgb(14, 128, 128)
    canvas.drawRect(0f, top, FRAME_W.toFloat(), top + 1f, fillPaint)

    // Left: bold white turn arrow + Vietnamese distance underneath
    drawTurnArrow(28f, top + 16f, 10.5f, maneuver)
    textPaint.color = Color.WHITE
    textPaint.textSize = 10.5f
    textPaint.typeface = Typeface.DEFAULT_BOLD
    canvas.drawText(formatGoogleNavDistance(distMeters), 28f, top + 37f, textPaint)

    // Right: blue highway shield (e.g. DT601) OR bold white Vietnamese street name + ETA clock below
    val shield = parseVietnameseRoadShield(street)
    if (shield != null) {
      leftTextPaint.textSize = 14f
      val tw = leftTextPaint.measureText(shield)
      val badgeRect = RectF(58f, top + 5f, 58f + tw + 16f, top + 24f)
      fillPaint.color = Color.rgb(43, 111, 214)
      canvas.drawRoundRect(badgeRect, 4f, 4f, fillPaint)
      linePaint.color = Color.WHITE
      linePaint.strokeWidth = 1.4f
      canvas.drawRoundRect(badgeRect, 4f, 4f, linePaint)
      textPaint.color = Color.WHITE
      textPaint.textSize = 13f
      canvas.drawText(shield, badgeRect.centerX(), badgeRect.centerY() - (textPaint.descent() + textPaint.ascent()) * 0.5f, textPaint)
    } else {
      leftTextPaint.color = Color.WHITE
      leftTextPaint.textSize = 13.5f
      leftTextPaint.typeface = Typeface.DEFAULT_BOLD
      val maxTextW = FRAME_W - 68f
      var display = street
      if (leftTextPaint.measureText(display) > maxTextW) {
        while (display.length > 3 && leftTextPaint.measureText("$display...") > maxTextW) {
          display = display.dropLast(1)
        }
        display = "$display..."
      }
      canvas.drawText(display, 58f, top + 19f, leftTextPaint)
    }

    leftTextPaint.color = Color.rgb(189, 220, 220)
    leftTextPaint.textSize = 11.5f
    leftTextPaint.typeface = Typeface.DEFAULT
    canvas.drawText(etaText, 58f, top + 36f, leftTextPaint)
  }

  private fun drawTurnArrow(cx: Float, cy: Float, r: Float, m: ManeuverType) {
    val p = Path()
    linePaint.color = Color.WHITE
    linePaint.strokeWidth = 3.0f
    fillPaint.color = Color.WHITE

    fun triHead(tx: Float, ty: Float, angDeg: Float) {
      val rad = Math.toRadians(angDeg.toDouble())
      val fx = cos(rad).toFloat()
      val fy = sin(rad).toFloat()
      val bx = tx - fx * 6.5f
      val by = ty - fy * 6.5f
      val rx = -fy * 5.0f
      val ry = fx * 5.0f
      val h = Path().apply {
        moveTo(tx, ty)
        lineTo(bx + rx, by + ry)
        lineTo(bx - rx, by - ry)
        close()
      }
      canvas.drawPath(h, fillPaint)
    }

    when (m) {
      ManeuverType.RIGHT -> {
        p.moveTo(cx - 4.5f, cy + r - 1f)
        p.lineTo(cx - 4.5f, cy - 1f)
        p.quadTo(cx - 4.5f, cy - 4.5f, cx - 1f, cy - 4.5f)
        p.lineTo(cx + 4f, cy - 4.5f)
        canvas.drawPath(p, linePaint)
        triHead(cx + r, cy - 4.5f, 0f)
      }
      ManeuverType.LEFT -> {
        p.moveTo(cx + 4.5f, cy + r - 1f)
        p.lineTo(cx + 4.5f, cy - 1f)
        p.quadTo(cx + 4.5f, cy - 4.5f, cx + 1f, cy - 4.5f)
        p.lineTo(cx - 4f, cy - 4.5f)
        canvas.drawPath(p, linePaint)
        triHead(cx - r, cy - 4.5f, 180f)
      }
      ManeuverType.SLIGHT_RIGHT -> {
        p.moveTo(cx - 2.5f, cy + r - 1f)
        p.lineTo(cx - 2.5f, cy + 1f)
        p.lineTo(cx + 4.5f, cy - 5.5f)
        canvas.drawPath(p, linePaint)
        triHead(cx + r - 1f, cy - r + 1f, -45f)
      }
      ManeuverType.SLIGHT_LEFT -> {
        p.moveTo(cx + 2.5f, cy + r - 1f)
        p.lineTo(cx + 2.5f, cy + 1f)
        p.lineTo(cx - 4.5f, cy - 5.5f)
        canvas.drawPath(p, linePaint)
        triHead(cx - r + 1f, cy - r + 1f, -135f)
      }
      ManeuverType.UTURN -> {
        p.moveTo(cx + 4.5f, cy + r - 2f)
        p.lineTo(cx + 4.5f, cy - 2f)
        p.cubicTo(cx + 4.5f, cy - 8f, cx - 4.5f, cy - 8f, cx - 4.5f, cy - 2f)
        p.lineTo(cx - 4.5f, cy + 3.5f)
        canvas.drawPath(p, linePaint)
        triHead(cx - 4.5f, cy + r - 1f, 90f)
      }
      else -> {
        p.moveTo(cx, cy + r - 1f)
        p.lineTo(cx, cy - 4f)
        canvas.drawPath(p, linePaint)
        triHead(cx, cy - r + 1f, -90f)
      }
    }
  }
}
