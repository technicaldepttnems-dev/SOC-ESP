package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import com.example.map.BuildingFootprint
import com.example.map.GeoPoint
import com.example.map.MapLayerMode
import com.example.map.RouteResult
import com.example.map.TileKey
import com.example.map.VectorRoad
import com.example.map.VectorRoadClass
import com.example.map.VectorTileData
import com.example.map.WebMercator
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * True pinhole perspective projection mapping ground-plane WebMercator offsets (gx, gy)
 * and elevation (elevPx above ground) into screen coordinates, plus exact inverse ground pick.
 */
class Map3DProjection(
  val width: Float,
  val height: Float,
  val pitchDeg: Float,
  val headingDeg: Float,
  val headingUp: Boolean,
) {
  val is3D: Boolean = pitchDeg > 1f
  val pivotX: Float = width * 0.5f
  val pivotY: Float = if (is3D) height * (0.50f + 0.22f * (pitchDeg / 60f).coerceIn(0f, 1.15f)) else height * 0.5f
  val focal: Float = if (is3D) height * 0.96f else height * 10f
  val nearPlane: Float = focal * 0.20f

  private val theta = Math.toRadians(pitchDeg.toDouble())
  private val cosT = cos(theta).toFloat()
  private val sinT = sin(theta).toFloat()

  private val rotRad = if (headingUp) Math.toRadians(-headingDeg.toDouble()) else 0.0
  private val cosR = cos(rotRad).toFloat()
  private val sinR = sin(rotRad).toFloat()

  /** Y-coordinate on screen of the infinite vanishing horizon. */
  val horizonY: Float = if (sinT > 0.02f) pivotY - focal * (cosT / sinT) else -10_000f

  data class ProjectedPoint(val x: Float, val y: Float, val depth: Float)

  fun projectGround(gx: Float, gy: Float, elevPx: Float = 0f): ProjectedPoint? {
    val rx = gx * cosR - gy * sinR
    val ry = gx * sinR + gy * cosR
    if (!is3D) {
      return ProjectedPoint(pivotX + rx, pivotY + ry - elevPx, focal)
    }
    val yCam = ry * cosT - elevPx * sinT
    val zCam = -ry * sinT - elevPx * cosT
    val depth = focal + zCam
    if (depth < nearPlane) return null
    val scale = focal / depth
    return ProjectedPoint(
      x = pivotX + rx * scale,
      y = pivotY + yCam * scale,
      depth = depth,
    )
  }

  fun projectGroundClamped(gx: Float, gy: Float, elevPx: Float = 0f): Pair<Float, Float> {
    val rx = gx * cosR - gy * sinR
    val ry = gx * sinR + gy * cosR
    if (!is3D) return (pivotX + rx) to (pivotY + ry - elevPx)
    val zCam = -ry * sinT - elevPx * cosT
    val depth = focal + zCam
    val minDepth = nearPlane * 0.65f
    if (depth < minDepth) {
      val safeRy = (focal - minDepth - elevPx * cosT) / sinT.coerceAtLeast(0.01f)
      val yCam = safeRy * cosT - elevPx * sinT
      val scale = focal / minDepth
      return (pivotX + rx * scale) to (pivotY + yCam * scale)
    }
    val yCam = ry * cosT - elevPx * sinT
    val scale = focal / depth
    return (pivotX + rx * scale) to (pivotY + yCam * scale)
  }

  /**
   * Un-project a ground vertex slightly clamped to the near plane so tiles/routes crossing
   * behind the camera still draw continuously instead of popping out abruptly.
   */
  fun projectTileCornerClamped(gx: Float, gy: Float): Pair<Float, Float>? =
    projectGroundClamped(gx, gy, elevPx = 0f)

  /** Exact inverse projection from screen pixel (sx, sy) back onto ground offset (gx, gy). */
  fun screenToGroundOffset(sx: Float, sy: Float): Pair<Float, Float>? {
    val dx = sx - pivotX
    val dy = sy - pivotY
    if (!is3D) {
      val gx = dx * cosR + dy * sinR
      val gy = -dx * sinR + dy * cosR
      return gx to gy
    }
    val denom = focal * cosT + dy * sinT
    if (denom <= focal * 0.04f) return null // Tapped in the sky or right on horizon
    val ry = (dy * focal) / denom
    val depth = focal - ry * sinT
    if (depth < nearPlane * 0.5f) return null
    val rx = dx * depth / focal
    // Inverse of rotation by rotRad
    val gx = rx * cosR + ry * sinR
    val gy = -rx * sinR + ry * cosR
    return gx to gy
  }

  /** Compute ground scale factor (ground px per screen px) at a drag point. */
  fun dragDeltaToGround(dx: Float, dy: Float): Pair<Float, Float> {
    if (!is3D) {
      val gx = dx * cosR + dy * sinR
      val gy = -dx * sinR + dy * cosR
      return gx to gy
    }
    // Scale vertical drag gently to compensate for perspective foreshortening
    val scaledDy = dy / cosT.coerceAtLeast(0.35f)
    val gx = dx * cosR + scaledDy * sinR
    val gy = -dx * sinR + scaledDy * cosR
    return gx to gy
  }
}

private data class ProjectedWall(
  val x0: Float, val y0: Float,
  val x1: Float, val y1: Float,
  val x2: Float, val y2: Float,
  val x3: Float, val y3: Float,
  val shade: Float,
  val depth: Float,
)

private data class RenderBuilding(
  val depth: Float,
  val basePts: List<Offset>,
  val roofPts: List<Offset>,
  val walls: List<ProjectedWall>,
  val heightMeters: Float,
)

@Composable
fun InteractiveMapCanvas(
  modifier: Modifier = Modifier,
  layerMode: MapLayerMode,
  is3DMode: Boolean,
  pitchDeg: Float,
  headingUp: Boolean,
  showBuildings3D: Boolean,
  centerPoint: GeoPoint,
  vehiclePoint: GeoPoint,
  vehicleHeading: Float,
  isMoving: Boolean = true,
  zoom: Int,
  destination: GeoPoint?,
  activeRoute: RouteResult?,
  tileBitmaps: Map<TileKey, Bitmap>,
  overlayRoadBitmaps: Map<TileKey, Bitmap> = emptyMap(),
  overlayLabelBitmaps: Map<TileKey, Bitmap> = emptyMap(),
  buildings: List<BuildingFootprint>,
  vectorMode25D: Boolean = false,
  vectorData: VectorTileData? = null,
  darkNightMode: Boolean = true,
  tileRadiusX: Int,
  tileRadiusY: Int,
  onSizeChanged: (IntSize) -> Unit,
  onPan: (GeoPoint) -> Unit,
  onTapGround: (GeoPoint) -> Unit,
  onZoomChange: ((Int) -> Unit)? = null,
) {
  val effectivePitch = if (is3DMode) pitchDeg.coerceIn(20f, 66f) else 0f
  val latestCenter by rememberUpdatedState(centerPoint)
  val latestZoom by rememberUpdatedState(zoom)
  val latestHeading by rememberUpdatedState(vehicleHeading)
  val latestHeadingUp by rememberUpdatedState(headingUp)
  val latestPitch by rememberUpdatedState(effectivePitch)
  val latestOnPan by rememberUpdatedState(onPan)
  val latestOnTapGround by rememberUpdatedState(onTapGround)
  val latestOnZoomChange by rememberUpdatedState(onZoomChange)
  var pinchAccum by remember { mutableFloatStateOf(1f) }
  val tilePaint = remember {
    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
  }
  val tileMatrix = remember { Matrix() }
  val roadLabelPaint = remember(darkNightMode) {
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      textAlign = Paint.Align.CENTER
      typeface = android.graphics.Typeface.DEFAULT_BOLD
      textSize = if (darkNightMode) 27f else 25f
      color = if (darkNightMode) android.graphics.Color.rgb(240, 246, 255) else android.graphics.Color.rgb(26, 36, 45)
      style = Paint.Style.FILL
    }
  }
  val roadLabelHaloPaint = remember(darkNightMode) {
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      textAlign = Paint.Align.CENTER
      typeface = android.graphics.Typeface.DEFAULT_BOLD
      textSize = if (darkNightMode) 27f else 25f
      color = if (darkNightMode) android.graphics.Color.argb(235, 6, 13, 26) else android.graphics.Color.argb(245, 255, 255, 255)
      style = Paint.Style.STROKE
      strokeWidth = 7f
      strokeJoin = Paint.Join.ROUND
    }
  }

  Canvas(
    modifier = modifier
      .onSizeChanged(onSizeChanged)
      .pointerInput(Unit) {
        detectTransformGestures { _, pan, gestureZoom, _ ->
          val curZoom = latestZoom
          val curCenter = latestCenter
          val proj = Map3DProjection(
            width = size.width.toFloat(),
            height = size.height.toFloat(),
            pitchDeg = latestPitch,
            headingDeg = latestHeading,
            headingUp = latestHeadingUp,
          )
          if (pan.x != 0f || pan.y != 0f) {
            val (gx, gy) = proj.dragDeltaToGround(pan.x, pan.y)
            val (cx, cy) = WebMercator.latLonToTileFrac(curCenter.lat, curCenter.lon, curZoom)
            latestOnPan(
              WebMercator.tileFracToLatLon(
                cx - gx / WebMercator.TILE_SIZE,
                cy - gy / WebMercator.TILE_SIZE,
                curZoom,
              )
            )
          }
          val zoomCb = latestOnZoomChange
          if (zoomCb != null && gestureZoom != 1f) {
            pinchAccum = (pinchAccum * gestureZoom).coerceIn(0.3f, 3.2f)
            if (pinchAccum >= 1.35f) {
              val next = (curZoom + 1).coerceIn(12, 21)
              pinchAccum /= 1.35f
              if (next != curZoom) zoomCb(next)
            } else if (pinchAccum <= 0.74f) {
              val next = (curZoom - 1).coerceIn(12, 21)
              pinchAccum /= 0.74f
              if (next != curZoom) zoomCb(next)
            }
          }
        }
      }
      .pointerInput(Unit) {
        detectTapGestures { offset ->
          val curZoom = latestZoom
          val curCenter = latestCenter
          val proj = Map3DProjection(
            width = size.width.toFloat(),
            height = size.height.toFloat(),
            pitchDeg = latestPitch,
            headingDeg = latestHeading,
            headingUp = latestHeadingUp,
          )
          val (gx, gy) = proj.screenToGroundOffset(offset.x, offset.y) ?: return@detectTapGestures
          val (cx, cy) = WebMercator.latLonToTileFrac(curCenter.lat, curCenter.lon, curZoom)
          latestOnTapGround(
            WebMercator.tileFracToLatLon(
              cx + gx / WebMercator.TILE_SIZE,
              cy + gy / WebMercator.TILE_SIZE,
              curZoom,
            )
          )
        }
      },
  ) {
    val proj = Map3DProjection(
      width = size.width,
      height = size.height,
      pitchDeg = effectivePitch,
      headingDeg = vehicleHeading,
      headingUp = headingUp,
    )

    val (centerTileX, centerTileY) = WebMercator.latLonToTileFrac(centerPoint.lat, centerPoint.lon, zoom)
    val maxIdx = (1 shl zoom) - 1
    val baseTileX = floor(centerTileX).toInt()
    val baseTileY = floor(centerTileY).toInt()
    val tilePx = WebMercator.TILE_SIZE.toFloat()

    val useVectorLayer = vectorMode25D && vectorData != null && !vectorData.isEmpty

    // 1. Background / Horizon Sky
    if (is3DMode) {
      val horizonEnd = (proj.horizonY.coerceIn(0f, size.height * 0.48f)) + 36f
      val skyColors = when {
        useVectorLayer && darkNightMode -> listOf(Color(0xFF060B15), Color(0xFF091120), Color(0xFF0D182C))
        useVectorLayer -> listOf(Color(0xFF7CB7E8), Color(0xFFB6D8F3), Color(0xFFEAF2F8))
        layerMode == MapLayerMode.SATELLITE -> listOf(Color(0xFF061321), Color(0xFF13334C), Color(0xFF2B5876))
        else -> listOf(Color(0xFF5FA2DC), Color(0xFF9EC7EA), Color(0xFFDDEAF5))
      }
      drawRect(
        brush = Brush.verticalGradient(
          colors = skyColors,
          startY = 0f,
          endY = horizonEnd.coerceAtLeast(80f),
        ),
        size = size,
      )
      // Ground base color below horizon
      val groundBase = when {
        useVectorLayer && darkNightMode -> Color(0xFF060D1A) // Deep crisp midnight navy
        useVectorLayer -> Color(0xFFEDEBE8) // GOFA warm light cream
        layerMode == MapLayerMode.SATELLITE -> Color(0xFF14272D)
        else -> Color(0xFFDDE6EE)
      }
      drawRect(
        color = groundBase,
        topLeft = Offset(0f, proj.horizonY.coerceAtLeast(0f)),
        size = androidx.compose.ui.geometry.Size(size.width, (size.height - proj.horizonY.coerceAtLeast(0f)).coerceAtLeast(0f)),
      )
    } else {
      drawRect(
        color = when {
          useVectorLayer && darkNightMode -> Color(0xFF060D1A)
          useVectorLayer -> Color(0xFFEDEBE8)
          layerMode == MapLayerMode.SATELLITE -> Color(0xFF102027)
          else -> Color(0xFFE5ECF2)
        },
        size = size,
      )
    }

    // 2. Map tiles OR crisp offline 2.5D Vector layer
    if (useVectorLayer && vectorData != null) {
      drawVector25DLayer(
        vectorData = vectorData,
        proj = proj,
        centerTileX = centerTileX,
        centerTileY = centerTileY,
        tilePx = tilePx,
        zoom = zoom,
        darkNightMode = darkNightMode,
        roadLabelPaint = roadLabelPaint,
        roadLabelHaloPaint = roadLabelHaloPaint,
      )
    } else {
      val pad = 0.8f // Tiny overlap prevents hairline seams between adjacent tiles
      val srcQuad = FloatArray(8)
      val dstQuad = FloatArray(8)
      drawIntoCanvas { canvas ->
        val nc = canvas.nativeCanvas
        val extraY = if (is3DMode) 2 else 0
        val extraX = if (is3DMode) 1 else 0
        for (dy in -(tileRadiusY + extraY)..(tileRadiusY + 1)) {
          val ty = baseTileY + dy
          if (ty < 0 || ty > maxIdx) continue
          for (dx in -(tileRadiusX + extraX)..(tileRadiusX + extraX)) {
            val rawX = baseTileX + dx
            val tx = ((rawX % (maxIdx + 1)) + (maxIdx + 1)) % (maxIdx + 1)
            val exactKey = TileKey(layerMode, zoom, tx, ty)
            var matchedKey: TileKey? = null
            var bmp: Bitmap? = tileBitmaps[exactKey]
            var cropDelta = 0
            if (bmp != null) {
              matchedKey = exactKey
            } else {
              // Fallback smoothly to parent tile when zoomed past native Esri Z19 (Z20/Z21) or still loading
              for (d in 1..3) {
                val pz = zoom - d
                if (pz < 10) break
                val pk = TileKey(layerMode, pz, tx shr d, ty shr d)
                val pb = tileBitmaps[pk]
                if (pb != null) {
                  bmp = pb
                  matchedKey = pk
                  cropDelta = d
                  break
                }
              }
            }
            if (bmp == null || matchedKey == null) continue

            val gx0 = ((rawX - centerTileX) * tilePx).toFloat() - pad
            val gy0 = ((ty - centerTileY) * tilePx).toFloat() - pad
            val gx1 = gx0 + tilePx + pad * 2f
            val gy1 = gy0 + tilePx + pad * 2f

            val p0 = proj.projectTileCornerClamped(gx0, gy0) ?: continue
            val p1 = proj.projectTileCornerClamped(gx1, gy0) ?: continue
            val p2 = proj.projectTileCornerClamped(gx1, gy1) ?: continue
            val p3 = proj.projectTileCornerClamped(gx0, gy1) ?: continue

            // Cull tiles fully off-screen or completely above the horizon
            val minY = minOf(p0.second, p1.second, p2.second, p3.second)
            val maxY = maxOf(p0.second, p1.second, p2.second, p3.second)
            val minX = minOf(p0.first, p1.first, p2.first, p3.first)
            val maxX = maxOf(p0.first, p1.first, p2.first, p3.first)
            if (maxY < proj.horizonY.coerceAtLeast(0f) - 4f || minY > size.height + 20f) continue
            if (maxX < -40f || minX > size.width + 40f) continue

            val bw = bmp.width.toFloat()
            val bh = bmp.height.toFloat()
            if (cropDelta == 0) {
              srcQuad[0] = 0f; srcQuad[1] = 0f
              srcQuad[2] = bw; srcQuad[3] = 0f
              srcQuad[4] = bw; srcQuad[5] = bh
              srcQuad[6] = 0f; srcQuad[7] = bh
            } else {
              val div = 1 shl cropDelta
              val mask = div - 1
              val sw = bw / div.toFloat()
              val sh = bh / div.toFloat()
              val sx0 = (tx and mask) * sw
              val sy0 = (ty and mask) * sh
              srcQuad[0] = sx0; srcQuad[1] = sy0
              srcQuad[2] = sx0 + sw; srcQuad[3] = sy0
              srcQuad[4] = sx0 + sw; srcQuad[5] = sy0 + sh
              srcQuad[6] = sx0; srcQuad[7] = sy0 + sh
            }

            dstQuad[0] = p0.first; dstQuad[1] = p0.second
            dstQuad[2] = p1.first; dstQuad[3] = p1.second
            dstQuad[4] = p2.first; dstQuad[5] = p2.second
            dstQuad[6] = p3.first; dstQuad[7] = p3.second

            tileMatrix.reset()
            val ok = tileMatrix.setPolyToPoly(srcQuad, 0, dstQuad, 0, 4)
            if (ok) {
              nc.drawBitmap(bmp, tileMatrix, tilePaint)
              if (layerMode == MapLayerMode.SATELLITE) {
                overlayRoadBitmaps[matchedKey]?.let { nc.drawBitmap(it, tileMatrix, tilePaint) }
                overlayLabelBitmaps[matchedKey]?.let { nc.drawBitmap(it, tileMatrix, tilePaint) }
              }
            }
          }
        }
      }
    }

    // 3. Soft atmospheric horizon haze over distant 3D tiles / vector ground
    if (is3DMode) {
      val hzTop = proj.horizonY.coerceAtLeast(0f)
      val hazeColor = when {
        useVectorLayer && darkNightMode -> Color(0xFF091120)
        useVectorLayer -> Color(0xFFEAF2F8)
        layerMode == MapLayerMode.SATELLITE -> Color(0xFF2B5876)
        else -> Color(0xFFDDEAF5)
      }
      drawRect(
        brush = Brush.verticalGradient(
          colors = listOf(hazeColor.copy(alpha = 0.92f), hazeColor.copy(alpha = 0.35f), Color.Transparent),
          startY = hzTop - 4f,
          endY = hzTop + size.height * 0.22f,
        ),
        topLeft = Offset(0f, (hzTop - 4f).coerceAtLeast(0f)),
        size = androidx.compose.ui.geometry.Size(size.width, size.height * 0.25f),
      )
    }

    // 4. Google Maps-style split route ribbon: silver-grey behind vehicle, electric royal-blue ahead (no chevrons)
    val (vxRoute, vyRoute) = WebMercator.latLonToTileFrac(vehiclePoint.lat, vehiclePoint.lon, zoom)
    val vgxRoute = ((vxRoute - centerTileX) * tilePx).toFloat()
    val vgyRoute = ((vyRoute - centerTileY) * tilePx).toFloat()
    val vScreenProj = proj.projectGround(vgxRoute, vgyRoute, elevPx = if (is3DMode) 2.5f else 0f)

    if (activeRoute != null && activeRoute.points.size >= 2) {
      val pts = activeRoute.points
      // Find closest segment to the vehicle so behind vs. ahead splits accurately under the puck
      var bestSeg = 0
      var bestT = 0.0
      var bestDistSq = Double.MAX_VALUE
      val cosLat = cos(Math.toRadians(vehiclePoint.lat)).coerceAtLeast(0.1)
      for (i in 0 until pts.lastIndex) {
        val a = pts[i]
        val b = pts[i + 1]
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
        val a = pts[bestSeg]
        val b = pts[bestSeg + 1]
        GeoPoint(
          lat = a.lat + (b.lat - a.lat) * bestT,
          lon = a.lon + (b.lon - a.lon) * bestT,
        )
      } else {
        null
      }

      val traveledPath = Path()
      val upcomingPath = Path()
      var traveledStarted = false
      var upcomingStarted = false

      val elev = if (is3DMode) 2.5f else 0f
      if (splitGeo != null) {
        // Traveled portion: 0..bestSeg -> splitGeo (clamped so it never breaks behind camera)
        for (i in 0..bestSeg) {
          val (tx, ty) = WebMercator.latLonToTileFrac(pts[i].lat, pts[i].lon, zoom)
          val gp = proj.projectGroundClamped(((tx - centerTileX) * tilePx).toFloat(), ((ty - centerTileY) * tilePx).toFloat(), elevPx = elev)
          if (!traveledStarted) {
            traveledPath.moveTo(gp.first, gp.second)
            traveledStarted = true
          } else {
            traveledPath.lineTo(gp.first, gp.second)
          }
        }
        val (stx, sty) = WebMercator.latLonToTileFrac(splitGeo.lat, splitGeo.lon, zoom)
        val splitProj = proj.projectGroundClamped(((stx - centerTileX) * tilePx).toFloat(), ((sty - centerTileY) * tilePx).toFloat(), elevPx = elev)
        if (traveledStarted) traveledPath.lineTo(splitProj.first, splitProj.second)
        upcomingPath.moveTo(splitProj.first, splitProj.second)
        upcomingStarted = true
        // Upcoming portion: bestSeg+1..lastIndex
        for (i in (bestSeg + 1)..pts.lastIndex) {
          val (tx, ty) = WebMercator.latLonToTileFrac(pts[i].lat, pts[i].lon, zoom)
          val gp = proj.projectGroundClamped(((tx - centerTileX) * tilePx).toFloat(), ((ty - centerTileY) * tilePx).toFloat(), elevPx = elev)
          upcomingPath.lineTo(gp.first, gp.second)
        }
      } else {
        for (pt in pts) {
          val (tx, ty) = WebMercator.latLonToTileFrac(pt.lat, pt.lon, zoom)
          val gp = proj.projectGroundClamped(((tx - centerTileX) * tilePx).toFloat(), ((ty - centerTileY) * tilePx).toFloat(), elevPx = elev)
          if (!upcomingStarted) {
            upcomingPath.moveTo(gp.first, gp.second)
            upcomingStarted = true
          } else {
            upcomingPath.lineTo(gp.first, gp.second)
          }
        }
        if (vScreenProj != null && !upcomingStarted) {
          upcomingPath.moveTo(vScreenProj.x, vScreenProj.y)
        }
      }

      // Draw traveled segment first (Google Maps grey tail behind vehicle)
      if (traveledStarted) {
        drawPath(
          path = traveledPath,
          color = if (darkNightMode && useVectorLayer) Color(0xFF15253E) else Color(0xFF7B8189).copy(alpha = 0.92f),
          style = Stroke(width = 16f, cap = StrokeCap.Butt, join = StrokeJoin.Round),
        )
        drawPath(
          path = traveledPath,
          color = if (darkNightMode && useVectorLayer) Color(0xFF475C7A) else Color(0xFFACB0B5),
          style = Stroke(width = 10.5f, cap = StrokeCap.Butt, join = StrokeJoin.Round),
        )
      }

      // Draw upcoming segment boldly on top
      if (upcomingStarted) {
        if (darkNightMode && useVectorLayer) {
          drawPath(
            path = upcomingPath,
            color = Color(0x5500A8FF),
            style = Stroke(width = 20.4f, cap = StrokeCap.Round, join = StrokeJoin.Round),
          )
          drawPath(
            path = upcomingPath,
            color = Color(0xFF007BFF),
            style = Stroke(width = 12.8f, cap = StrokeCap.Round, join = StrokeJoin.Round),
          )
          drawPath(
            path = upcomingPath,
            color = Color(0xFF33D1FF),
            style = Stroke(width = 7.2f, cap = StrokeCap.Round, join = StrokeJoin.Round),
          )
          drawPath(
            path = upcomingPath,
            color = Color(0xFFE0F8FF),
            style = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round),
          )
        } else {
          drawPath(
            path = upcomingPath,
            color = Color(0xFF0B479C),
            style = Stroke(width = 14.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
          )
          drawPath(
            path = upcomingPath,
            color = Color(0xFF1A73E8),
            style = Stroke(width = 10.0f, cap = StrokeCap.Round, join = StrokeJoin.Round),
          )
          drawPath(
            path = upcomingPath,
            color = Color(0xFF5BAEFF),
            style = Stroke(width = 2.7f, cap = StrokeCap.Round, join = StrokeJoin.Round),
          )
        }
      }
    }

    // 5. Real extruded 2.5D/3D OpenStreetMap buildings (painter-sorted back-to-front!)
    val activeBuildings = if (useVectorLayer && vectorData != null) vectorData.buildings else buildings
    if (is3DMode && showBuildings3D && zoom >= 14 && activeBuildings.isNotEmpty()) {
      drawBuildings3D(
        buildings = activeBuildings,
        proj = proj,
        centerLat = centerPoint.lat,
        centerTileX = centerTileX,
        centerTileY = centerTileY,
        tilePx = tilePx,
        zoom = zoom,
        isSatellite = !useVectorLayer && layerMode == MapLayerMode.SATELLITE,
        darkNightMode = darkNightMode && useVectorLayer,
      )
    }

    // 6. Destination beacon pin (3D floating marker with pole & shadow)
    destination?.let { dest ->
      val (tx, ty) = WebMercator.latLonToTileFrac(dest.lat, dest.lon, zoom)
      val gx = ((tx - centerTileX) * tilePx).toFloat()
      val gy = ((ty - centerTileY) * tilePx).toFloat()
      val base = proj.projectGround(gx, gy, elevPx = 0f)
      val top = proj.projectGround(gx, gy, elevPx = if (is3DMode) 44f else 0f)
      if (base != null && top != null) {
        if (is3DMode) {
          drawCircle(color = Color.Black.copy(alpha = 0.35f), radius = 12f, center = Offset(base.x, base.y))
          drawLine(
            color = Color.White,
            start = Offset(base.x, base.y),
            end = Offset(top.x, top.y),
            strokeWidth = 5f,
            cap = StrokeCap.Round,
          )
        }
        drawCircle(color = Color.White, radius = 16f, center = Offset(top.x, top.y))
        drawCircle(color = Color(0xFF10B981), radius = 11.5f, center = Offset(top.x, top.y))
        drawCircle(color = Color.White, radius = 4.2f, center = Offset(top.x, top.y))
      }
    }

    // 7. Vehicle marker: crisp red-and-white navigation chevron arrow in dark mode (matches video!)
    val (vx, vy) = WebMercator.latLonToTileFrac(vehiclePoint.lat, vehiclePoint.lon, zoom)
    val vgx = ((vx - centerTileX) * tilePx).toFloat()
    val vgy = ((vy - centerTileY) * tilePx).toFloat()
    val vCenter = proj.projectGround(vgx, vgy, elevPx = if (is3DMode) 3f else 0f)
    if (vCenter != null) {
      if (useVectorLayer) {
        val headRad = Math.toRadians(vehicleHeading.toDouble())
        val fX = sin(headRad).toFloat()
        val fY = -cos(headRad).toFloat()
        val rX = cos(headRad).toFloat()
        val rY = sin(headRad).toFloat()
        val s = if (is3DMode) 1.55f else 1.3f

        val tip = proj.projectGround(vgx + fX * 19f * s, vgy + fY * 19f * s, elevPx = if (is3DMode) 5f else 0f)
        val right = proj.projectGround(vgx - fX * 13f * s + rX * 13f * s, vgy - fY * 13f * s + rY * 13f * s, elevPx = if (is3DMode) 5f else 0f)
        val tail = proj.projectGround(vgx - fX * 6f * s, vgy - fY * 6f * s, elevPx = if (is3DMode) 5f else 0f)
        val left = proj.projectGround(vgx - fX * 13f * s - rX * 13f * s, vgy - fY * 13f * s - rY * 13f * s, elevPx = if (is3DMode) 5f else 0f)

        if (!darkNightMode) {
          // Pure white halo border around navigation arrow (zero green bleed!)
          drawCircle(
            color = Color.White,
            radius = 42f,
            center = Offset(vCenter.x, vCenter.y),
          )
        }
        drawCircle(
          color = Color(0x44000000),
          radius = 22f,
          center = Offset(vCenter.x, vCenter.y + 4f),
        )
        if (tip != null && right != null && tail != null && left != null) {
          val chevron = Path().apply {
            moveTo(tip.x, tip.y)
            lineTo(right.x, right.y)
            lineTo(tail.x, tail.y)
            lineTo(left.x, left.y)
            close()
          }
          val bodyCol = if (darkNightMode) Color(0xFFF22038) else Color(0xFF007F4B)
          val shadeCol = if (darkNightMode) Color(0xFFD6142A) else Color(0xFF005D35)
          drawPath(path = chevron, color = Color.White, style = Stroke(width = 7f, join = StrokeJoin.Round, cap = StrokeCap.Round))
          drawPath(path = chevron, color = bodyCol)
          val rightHalf = Path().apply {
            moveTo(tip.x, tip.y)
            lineTo(right.x, right.y)
            lineTo(tail.x, tail.y)
            close()
          }
          drawPath(path = rightHalf, color = shadeCol)
        }
      } else {
        val puckRadius = if (is3DMode) 28f else 25f
        drawCircle(
          color = Color.Black.copy(alpha = 0.26f),
          radius = puckRadius + 1.5f,
          center = Offset(vCenter.x, vCenter.y + 2.5f),
        )
        drawCircle(
          color = Color.White.copy(alpha = 0.96f),
          radius = puckRadius,
          center = Offset(vCenter.x, vCenter.y),
        )
        drawCircle(
          color = Color(0xFFD5DCE4),
          radius = puckRadius,
          center = Offset(vCenter.x, vCenter.y),
          style = Stroke(width = 1.2f),
        )
        if (!isMoving) {
          drawCircle(
            color = Color(0xFF165DFC),
            radius = if (is3DMode) 11f else 9.5f,
            center = Offset(vCenter.x, vCenter.y),
          )
        } else {
          val headRad = Math.toRadians(vehicleHeading.toDouble())
          val fX = sin(headRad).toFloat()
          val fY = -cos(headRad).toFloat()
          val rX = cos(headRad).toFloat()
          val rY = sin(headRad).toFloat()
          val arrowScale = if (is3DMode) 1.08f else 1.0f

          val tip = proj.projectGround(vgx + fX * 16.5f * arrowScale, vgy + fY * 16.5f * arrowScale, elevPx = if (is3DMode) 4f else 0f)
          val right = proj.projectGround(vgx - fX * 11.5f * arrowScale + rX * 11.5f * arrowScale, vgy - fY * 11.5f * arrowScale + rY * 11.5f * arrowScale, elevPx = if (is3DMode) 4f else 0f)
          val tail = proj.projectGround(vgx - fX * 6.0f * arrowScale, vgy - fY * 6.0f * arrowScale, elevPx = if (is3DMode) 4f else 0f)
          val left = proj.projectGround(vgx - fX * 11.5f * arrowScale - rX * 11.5f * arrowScale, vgy - fY * 11.5f * arrowScale - rY * 11.5f * arrowScale, elevPx = if (is3DMode) 4f else 0f)

          if (tip != null && right != null && tail != null && left != null) {
            val dart = Path().apply {
              moveTo(tip.x, tip.y)
              lineTo(right.x, right.y)
              lineTo(tail.x, tail.y)
              lineTo(left.x, left.y)
              close()
            }
            drawPath(path = dart, color = Color(0xFF165DFC))
          }
        }
      }
    }
  }
}

private fun DrawScope.drawBuildings3D(
  buildings: List<BuildingFootprint>,
  proj: Map3DProjection,
  centerLat: Double,
  centerTileX: Double,
  centerTileY: Double,
  tilePx: Float,
  zoom: Int,
  isSatellite: Boolean,
  darkNightMode: Boolean = false,
) {
  val metersPerPx = WebMercator.metersPerPixel(centerLat, zoom).toFloat().coerceAtLeast(0.05f)
  val renderList = ArrayList<RenderBuilding>(buildings.size)

  for (b in buildings) {
    val (ctx, cty) = WebMercator.latLonToTileFrac(b.centroid.lat, b.centroid.lon, zoom)
    val cgx = ((ctx - centerTileX) * tilePx).toFloat()
    val cgy = ((cty - centerTileY) * tilePx).toFloat()
    val cProj = proj.projectGround(cgx, cgy, elevPx = 0f) ?: continue
    if (cProj.y < proj.horizonY + 8f || cProj.y > size.height + 120f) continue
    if (cProj.x < -140f || cProj.x > size.width + 140f) continue

    val elevPx = (b.heightMeters / metersPerPx).coerceIn(4f, 160f)
    val basePts = ArrayList<Offset>(b.points.size)
    val roofPts = ArrayList<Offset>(b.points.size)
    var valid = true
    for (pt in b.points) {
      val (tx, ty) = WebMercator.latLonToTileFrac(pt.lat, pt.lon, zoom)
      val gx = ((tx - centerTileX) * tilePx).toFloat()
      val gy = ((ty - centerTileY) * tilePx).toFloat()
      val bp = proj.projectGround(gx, gy, elevPx = 0f)
      val rp = proj.projectGround(gx, gy, elevPx = elevPx)
      if (bp == null || rp == null) {
        valid = false
        break
      }
      basePts.add(Offset(bp.x, bp.y))
      roofPts.add(Offset(rp.x, rp.y))
    }
    if (!valid || basePts.size < 3) continue

    val walls = ArrayList<ProjectedWall>(basePts.size)
    for (i in basePts.indices) {
      val j = (i + 1) % basePts.size
      val b0 = basePts[i]
      val b1 = basePts[j]
      val r1 = roofPts[j]
      val r0 = roofPts[i]
      val dx = b1.x - b0.x
      val dy = b1.y - b0.y
      val len = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
      // Directional sun lighting based on wall orientation
      val light = (0.55f + 0.45f * ((-dy / len) * 0.65f + (dx / len) * 0.75f)).coerceIn(0.45f, 1.0f)
      val wallDepth = (b0.y + b1.y) * -0.5f
      walls.add(ProjectedWall(b0.x, b0.y, b1.x, b1.y, r1.x, r1.y, r0.x, r0.y, light, wallDepth))
    }
    walls.sortByDescending { it.depth }
    renderList.add(RenderBuilding(cProj.depth, basePts, roofPts, walls, b.heightMeters))
  }

  // Painter's algorithm: draw farthest buildings first
  renderList.sortByDescending { it.depth }

  val wallBaseColor = when {
    darkNightMode -> Color(0xFF121E36)
    isSatellite -> Color(0xFFD6DEE8)
    else -> Color(0xFFE7EFF7)
  }
  val roofBaseColor = when {
    darkNightMode -> Color(0xFF1A2A47)
    isSatellite -> Color(0xFFEEF4FA)
    else -> Color(0xFFF6FAFD)
  }
  val edgeColor = when {
    darkNightMode -> Color(0xFF2D4670)
    isSatellite -> Color(0xFF475569)
    else -> Color(0xFF94A3B8)
  }

  val alpha = if (darkNightMode) 0.72f else if (isSatellite) 0.76f else 0.88f
  for (rb in renderList) {
    val tallMix = ((rb.heightMeters - 12f) / 48f).coerceIn(0f, 1f)
    for (w in rb.walls) {
      val p = Path().apply {
        moveTo(w.x0, w.y0)
        lineTo(w.x1, w.y1)
        lineTo(w.x2, w.y2)
        lineTo(w.x3, w.y3)
        close()
      }
      val r = if (darkNightMode) (wallBaseColor.red * w.shade).coerceIn(0f, 1f) else ((wallBaseColor.red * (1f - tallMix * 0.25f) + 0.12f * tallMix) * w.shade).coerceIn(0f, 1f)
      val g = if (darkNightMode) ((wallBaseColor.green + 0.04f * tallMix) * w.shade).coerceIn(0f, 1f) else ((wallBaseColor.green * (1f - tallMix * 0.12f) + 0.30f * tallMix) * w.shade).coerceIn(0f, 1f)
      val bl = if (darkNightMode) ((wallBaseColor.blue + 0.08f * tallMix) * w.shade).coerceIn(0f, 1f) else ((wallBaseColor.blue + 0.10f * tallMix) * w.shade).coerceIn(0f, 1f)
      drawPath(path = p, color = Color(r, g, bl, alpha))
    }
    val roofPath = Path().apply {
      rb.roofPts.forEachIndexed { idx, pt ->
        if (idx == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
      }
      close()
    }
    val rr = if (darkNightMode) roofBaseColor.red else (roofBaseColor.red - tallMix * 0.10f).coerceIn(0f, 1f)
    val rg = if (darkNightMode) (roofBaseColor.green + 0.03f * tallMix).coerceIn(0f, 1f) else (roofBaseColor.green - tallMix * 0.04f).coerceIn(0f, 1f)
    drawPath(path = roofPath, color = Color(rr, rg, roofBaseColor.blue, alpha.coerceAtLeast(if (darkNightMode) 0.78f else 0.84f)))
    drawPath(path = roofPath, color = edgeColor.copy(alpha = if (darkNightMode) 0.60f else 0.50f), style = Stroke(width = 1.1f))
  }
}

/**
 * Draws real OpenStreetMap offline vector polygons & roads in true pinhole 2.5D perspective.
 */
private fun DrawScope.drawVector25DLayer(
  vectorData: VectorTileData,
  proj: Map3DProjection,
  centerTileX: Double,
  centerTileY: Double,
  tilePx: Float,
  zoom: Int,
  darkNightMode: Boolean,
  roadLabelPaint: Paint,
  roadLabelHaloPaint: Paint,
) {
  // 1. Parks & green spaces
  val parkColor = if (darkNightMode) Color(0xFF0E2326) else Color(0xFFD6ECD2)
  for (park in vectorData.parks) {
    val path = Path()
    var started = false
    for (pt in park.points) {
      val (tx, ty) = WebMercator.latLonToTileFrac(pt.lat, pt.lon, zoom)
      val sp = proj.projectTileCornerClamped(((tx - centerTileX) * tilePx).toFloat(), ((ty - centerTileY) * tilePx).toFloat()) ?: continue
      if (!started) {
        path.moveTo(sp.first, sp.second)
        started = true
      } else {
        path.lineTo(sp.first, sp.second)
      }
    }
    if (started) {
      path.close()
      drawPath(path = path, color = parkColor)
    }
  }

  // 2. Rivers, lakes & canals
  val waterColor = if (darkNightMode) Color(0xFF0A2A4A) else Color(0xFFA2E0F9)
  for (water in vectorData.waters) {
    val path = Path()
    var started = false
    for (pt in water.points) {
      val (tx, ty) = WebMercator.latLonToTileFrac(pt.lat, pt.lon, zoom)
      val sp = proj.projectTileCornerClamped(((tx - centerTileX) * tilePx).toFloat(), ((ty - centerTileY) * tilePx).toFloat()) ?: continue
      if (!started) {
        path.moveTo(sp.first, sp.second)
        started = true
      } else {
        path.lineTo(sp.first, sp.second)
      }
    }
    if (!started) continue
    if (water.isPolygon) {
      path.close()
      drawPath(path = path, color = waterColor)
    } else {
      drawPath(
        path = path,
        color = waterColor,
        style = Stroke(width = 14f, cap = StrokeCap.Round, join = StrokeJoin.Round),
      )
    }
  }

  // 3. Roads (build screen-space paths once per road, then paint casing pass + fill pass)
  val roadPaths = ArrayList<Triple<VectorRoad, Path, List<Offset>>>(vectorData.roads.size)
  for (road in vectorData.roads) {
    val path = Path()
    val pts2d = ArrayList<Offset>(road.points.size)
    var started = false
    var minX = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    for (pt in road.points) {
      val (tx, ty) = WebMercator.latLonToTileFrac(pt.lat, pt.lon, zoom)
      val sp = proj.projectTileCornerClamped(((tx - centerTileX) * tilePx).toFloat(), ((ty - centerTileY) * tilePx).toFloat()) ?: continue
      val ox = sp.first
      val oy = sp.second
      if (ox < minX) minX = ox
      if (ox > maxX) maxX = ox
      if (oy < minY) minY = oy
      if (oy > maxY) maxY = oy
      pts2d.add(Offset(ox, oy))
      if (!started) {
        path.moveTo(ox, oy)
        started = true
      } else {
        path.lineTo(ox, oy)
      }
    }
    if (pts2d.size < 2) continue
    if (maxX < -60f || minX > size.width + 60f || maxY < proj.horizonY - 20f || minY > size.height + 60f) continue
    roadPaths.add(Triple(road, path, pts2d))
  }

  val zoomScale = when {
    zoom >= 17 -> 1.32f
    zoom == 16 -> 1.0f
    zoom == 15 -> 0.78f
    else -> 0.58f
  }

  // Pass A: subtle crisp road casing
  for ((road, path, _) in roadPaths) {
    val (casingW, casingColor) = if (darkNightMode) {
      when (road.roadClass) {
        VectorRoadClass.MOTORWAY -> (18f * zoomScale) to Color(0xFF13264D)
        VectorRoadClass.PRIMARY -> (15.5f * zoomScale) to Color(0xFF122449)
        VectorRoadClass.SECONDARY -> (12.5f * zoomScale) to Color(0xFF10203F)
        VectorRoadClass.LOCAL -> (9.5f * zoomScale) to Color(0xFF0D1B36)
        VectorRoadClass.SERVICE -> (6.2f * zoomScale) to Color(0xFF0B162C)
      }
    } else {
      when (road.roadClass) {
        VectorRoadClass.MOTORWAY -> (16.5f * zoomScale) to Color(0xFF8DA6BD)
        VectorRoadClass.PRIMARY -> (14.5f * zoomScale) to Color(0xFF8DA6BD)
        VectorRoadClass.SECONDARY -> (11.5f * zoomScale) to Color(0xFFA8B4C4)
        VectorRoadClass.LOCAL -> (8.2f * zoomScale) to Color(0xFFA8B4C4)
        VectorRoadClass.SERVICE -> (5.2f * zoomScale) to Color(0xFFBFC8D4)
      }
    }
    drawPath(
      path = path,
      color = casingColor,
      style = Stroke(width = casingW, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
  }

  // Pass B: crisp road fills (GOFA emerald-mint arterial stripes in light mode!)
  for ((road, path, _) in roadPaths) {
    val (fillW, fillColor) = if (darkNightMode) {
      when (road.roadClass) {
        VectorRoadClass.MOTORWAY -> (13.5f * zoomScale) to Color(0xFF4F87C6)
        VectorRoadClass.PRIMARY -> (11.5f * zoomScale) to Color(0xFF4377B5)
        VectorRoadClass.SECONDARY -> (9.2f * zoomScale) to Color(0xFF34629A)
        VectorRoadClass.LOCAL -> (6.8f * zoomScale) to Color(0xFF2A4B82)
        VectorRoadClass.SERVICE -> (4.2f * zoomScale) to Color(0xFF1F3862)
      }
    } else {
      when (road.roadClass) {
        VectorRoadClass.MOTORWAY -> (12.5f * zoomScale) to Color(0xFF2BC696)
        VectorRoadClass.PRIMARY -> (10.8f * zoomScale) to Color(0xFF2BC696)
        VectorRoadClass.SECONDARY -> (8.6f * zoomScale) to Color(0xFFFFFFFF)
        VectorRoadClass.LOCAL -> (5.8f * zoomScale) to Color(0xFFB4C0D0)
        VectorRoadClass.SERVICE -> (3.6f * zoomScale) to Color(0xFFC5CDD8)
      }
    }
    drawPath(
      path = path,
      color = fillColor,
      style = Stroke(width = fillW, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    if (!darkNightMode && (road.roadClass == VectorRoadClass.MOTORWAY || road.roadClass == VectorRoadClass.PRIMARY)) {
      drawPath(
        path = path,
        color = Color.White,
        style = Stroke(width = 2.4f * zoomScale, cap = StrokeCap.Round, join = StrokeJoin.Round),
      )
    }
  }

  // 4. Haloed Vietnamese street names along clearest visible segments (visible even zoomed out at z14+)
  if (zoom >= 14) {
    val drawnNames = HashSet<String>()
    val placedCenters = ArrayList<Offset>()
    drawIntoCanvas { canvas ->
      val nc = canvas.nativeCanvas
      val prioritized = roadPaths.sortedBy { (r, _, _) ->
        when (r.roadClass) {
          VectorRoadClass.MOTORWAY -> 0
          VectorRoadClass.PRIMARY -> 1
          VectorRoadClass.SECONDARY -> 2
          VectorRoadClass.LOCAL -> 3
          VectorRoadClass.SERVICE -> 4
        }
      }
      for ((road, _, pts2d) in prioritized) {
        val label = road.name
        if (label.isBlank() || label.length > 48 || !drawnNames.add(label)) continue
        // Pick longest visible segment near screen center
        var bestA: Offset? = null
        var bestB: Offset? = null
        var bestLen = 0f
        for (i in 0 until pts2d.lastIndex) {
          val a = pts2d[i]
          val b = pts2d[i + 1]
          val mx = (a.x + b.x) * 0.5f
          val my = (a.y + b.y) * 0.5f
          if (mx < 70f || mx > size.width - 70f || my < proj.horizonY + 36f || my > size.height - 96f) continue
          val dx = b.x - a.x
          val dy = b.y - a.y
          val len = sqrt(dx * dx + dy * dy)
          if (len > bestLen) {
            bestLen = len
            bestA = a
            bestB = b
          }
        }
        val a = bestA ?: continue
        val b = bestB ?: continue
        if (bestLen < 85f) continue
        val mx = (a.x + b.x) * 0.5f
        val my = (a.y + b.y) * 0.5f
        val tooClose = placedCenters.any { prev ->
          val dx = prev.x - mx
          val dy = prev.y - my
          dx * dx + dy * dy < 115f * 115f
        }
        if (tooClose) continue
        placedCenters.add(Offset(mx, my))

        var angleDeg = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
        if (angleDeg > 90f) angleDeg -= 180f
        if (angleDeg < -90f) angleDeg += 180f
        if (abs(angleDeg) > 85f) continue

        nc.save()
        nc.translate(mx, my)
        nc.rotate(angleDeg)
        nc.drawText(label, 0f, 8f, roadLabelHaloPaint)
        nc.drawText(label, 0f, 8f, roadLabelPaint)
        nc.restore()
        if (placedCenters.size >= 10) break
      }
    }
  }
}

