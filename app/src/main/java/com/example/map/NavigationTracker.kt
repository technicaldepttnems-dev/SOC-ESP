package com.example.map

import com.example.model.ManeuverType
import com.example.model.VehicleMode
import com.example.ui.components.formatArrivalClock
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Shared progress snapshot produced by [IndexedRoute.computeProgress] for BOTH
 * real-world GPS navigation and route simulation so both modes behave identically:
 * exact along-route remaining distance, live counting-down ETA, monotonic turn progression,
 * off-route detection, turn bar progress (`dp`), and arrival detection.
 */
data class RouteProgress(
  val nearestSegmentIndex: Int,
  val nearestSegmentT: Double,
  val snappedPoint: GeoPoint,
  val distanceAlongRouteMeters: Double,
  val totalRouteMeters: Double,
  val remainingDistanceMeters: Double,
  val remainingDurationSeconds: Double,
  val offRouteMeters: Double,
  val upcomingStepIndex: Int,
  val upcomingManeuver: ManeuverType,
  val distanceToTurnMeters: Int,
  val turnProgress: Float,
  val upcomingStreetVn: String,
  val etaClockText: String,
  val remainingText: String,
  val hasArrived: Boolean,
)

/**
 * Pre-indexed route geometry so every GPS/simulation tick runs in fast O(N) planar math
 * and never jumps backward to maneuvers already passed (even on loops or U-turns).
 */
class IndexedRoute private constructor(
  val route: RouteResult,
  val points: List<GeoPoint>,
  val cumDist: DoubleArray,
  val totalMeters: Double,
  private val stepCumDist: DoubleArray,
) {
  companion object {
    fun from(route: RouteResult): IndexedRoute? {
      val pts = route.points
      if (pts.size < 2) return null
      val cum = DoubleArray(pts.size)
      for (i in 1 until pts.size) {
        cum[i] = cum[i - 1] + WebMercator.haversineMeters(pts[i - 1], pts[i])
      }
      val total = cum.last().coerceAtLeast(1.0)

      // Map each step monotonically onto the polyline so progress only advances forward
      val stepCum = DoubleArray(route.steps.size)
      var searchStart = 0
      for (si in route.steps.indices) {
        val loc = route.steps[si].location
        val proj = projectOntoPolyline(loc, pts, cum, startSeg = searchStart)
        stepCum[si] = proj.alongMeters
        searchStart = proj.segIndex.coerceIn(0, pts.lastIndex - 1)
      }
      return IndexedRoute(route, pts, cum, total, stepCum)
    }

    private data class PolyProjection(
      val segIndex: Int,
      val segT: Double,
      val snapped: GeoPoint,
      val alongMeters: Double,
      val distMeters: Double,
    )

    private fun projectOntoPolyline(
      point: GeoPoint,
      pts: List<GeoPoint>,
      cum: DoubleArray,
      startSeg: Int = 0,
    ): PolyProjection {
      var bestSeg = startSeg.coerceIn(0, pts.lastIndex - 1)
      var bestT = 0.0
      var bestDistSq = Double.MAX_VALUE
      val cosLat = cos(Math.toRadians(point.lat)).coerceAtLeast(0.1)
      for (i in bestSeg until pts.lastIndex) {
        val a = pts[i]
        val b = pts[i + 1]
        val ax = (a.lon - point.lon) * 111_320.0 * cosLat
        val ay = (a.lat - point.lat) * 111_320.0
        val bx = (b.lon - point.lon) * 111_320.0 * cosLat
        val by = (b.lat - point.lat) * 111_320.0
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
      val a = pts[bestSeg]
      val b = pts[bestSeg + 1]
      val segLen = (cum[bestSeg + 1] - cum[bestSeg]).coerceAtLeast(0.0)
      return PolyProjection(
        segIndex = bestSeg,
        segT = bestT,
        snapped = GeoPoint(a.lat + (b.lat - a.lat) * bestT, a.lon + (b.lon - a.lon) * bestT),
        alongMeters = cum[bestSeg] + segLen * bestT,
        distMeters = sqrt(bestDistSq),
      )
    }
  }

  /** Interpolates position and forward road bearing at an exact distance along the polyline. */
  fun sampleAtDistance(distMeters: Double): Triple<GeoPoint, Float, Int> {
    val clamped = distMeters.coerceIn(0.0, totalMeters)
    var lo = 0
    var hi = points.lastIndex - 1
    while (lo < hi) {
      val mid = (lo + hi + 1) ushr 1
      if (cumDist[mid] <= clamped) lo = mid else hi = mid - 1
    }
    val segLen = (cumDist[lo + 1] - cumDist[lo]).coerceAtLeast(0.001)
    val t = ((clamped - cumDist[lo]) / segLen).coerceIn(0.0, 1.0)
    val a = points[lo]
    val b = points[lo + 1]
    val pos = GeoPoint(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
    val bearing = WebMercator.bearingDegrees(a, b)
    return Triple(pos, bearing, lo)
  }

  /**
   * Computes upcoming road curvature (0..180 deg) over the next ~65m ahead so simulated
   * driving naturally decelerates into sharp turns/roundabouts and accelerates on straights.
   */
  fun lookaheadTurnAngleDeg(alongMeters: Double, lookaheadMeters: Double = 65.0): Float {
    val (_, bNow, _) = sampleAtDistance(alongMeters)
    val aheadDist = (alongMeters + lookaheadMeters).coerceAtMost(totalMeters)
    if (aheadDist - alongMeters < 8.0) return 0f
    var maxDelta = 0f
    val steps = 3
    for (s in 1..steps) {
      val d = alongMeters + (aheadDist - alongMeters) * (s.toDouble() / steps)
      val (_, bAhead, _) = sampleAtDistance(d)
      val delta = abs(shortestAngleDeltaDeg(bNow, bAhead))
      if (delta > maxDelta) maxDelta = delta
    }
    return maxDelta
  }

  fun computeProgress(
    point: GeoPoint,
    destLabel: String?,
    currentSpeedMps: Double? = null,
    minStartSeg: Int = 0,
  ): RouteProgress {
    val proj = projectOntoPolyline(point, points, cumDist, startSeg = minStartSeg.coerceIn(0, points.lastIndex - 1))
    val along = proj.alongMeters.coerceIn(0.0, totalMeters)
    val remainM = (totalMeters - along).coerceAtLeast(0.0)
    val hasArrived = remainM <= 18.0 && proj.distMeters <= 35.0

    // Duration countdown: use OSRM duration ratio blended gently with current speed if moving
    val baseRatio = (remainM / totalMeters).coerceIn(0.0, 1.0)
    val osrmRemainSec = route.durationSeconds * baseRatio
    val liveRemainSec = if (hasArrived) {
      0.0
    } else if (currentSpeedMps != null && currentSpeedMps >= 2.5) {
      val speedEstimate = remainM / currentSpeedMps
      // Blend keeps urban ETA stable without flickering at traffic lights
      (osrmRemainSec * 0.65 + speedEstimate * 0.35).coerceAtLeast(5.0)
    } else {
      osrmRemainSec
    }

    val steps = route.steps
    val upcomingIdx: Int
    val upcomingManeuver: ManeuverType
    val distToTurn: Int
    val turnProgress: Float
    val streetVn: String

    if (hasArrived) {
      upcomingIdx = steps.lastIndex.coerceAtLeast(0)
      upcomingManeuver = ManeuverType.ARRIVE
      distToTurn = 0
      turnProgress = 1f
      streetVn = destLabel?.ifBlank { "Đã đến điểm đến" } ?: "Đã đến điểm đến"
    } else if (steps.isEmpty()) {
      upcomingIdx = 0
      upcomingManeuver = ManeuverType.STRAIGHT
      distToTurn = remainM.roundToInt()
      turnProgress = (along / totalMeters).toFloat().coerceIn(0f, 1f)
      streetVn = destLabel.orEmpty()
    } else {
      // Advance monotonically past steps that are behind or within 16m
      var idx = steps.lastIndex
      for (i in steps.indices) {
        val isLast = i == steps.lastIndex
        val delta = stepCumDist[i] - along
        if (delta > 16.0 || (isLast && delta >= -10.0)) {
          idx = i
          break
        }
      }
      // Skip immediate "depart" step once already rolling past start
      if (idx == 0 && steps.size > 1 && steps[0].maneuverType == "depart") {
        idx = 1
      }
      val target = steps[idx]
      val prevStepCum = if (idx > 0) stepCumDist[idx - 1] else 0.0
      val targetCum = if (target.maneuverType == "arrive") totalMeters else stepCumDist[idx].coerceAtLeast(along)
      val segSpan = (targetCum - prevStepCum).coerceAtLeast(25.0)
      val distAhead = (targetCum - along).coerceAtLeast(0.0)

      upcomingIdx = idx
      upcomingManeuver = osrmToManeuver(target.maneuverType, target.modifier)
      distToTurn = distAhead.roundToInt()
      turnProgress = (1.0 - (distAhead / segSpan)).toFloat().coerceIn(0f, 1f)
      streetVn = target.streetName
        .ifBlank { target.instruction }
        .ifBlank { destLabel ?: "" }
    }

    val remainText = formatRemainingDistance(remainM)
    val etaText = if (hasArrived) "Đã đến" else formatArrivalClock(liveRemainSec)

    return RouteProgress(
      nearestSegmentIndex = proj.segIndex,
      nearestSegmentT = proj.segT,
      snappedPoint = proj.snapped,
      distanceAlongRouteMeters = along,
      totalRouteMeters = totalMeters,
      remainingDistanceMeters = remainM,
      remainingDurationSeconds = liveRemainSec,
      offRouteMeters = proj.distMeters,
      upcomingStepIndex = upcomingIdx,
      upcomingManeuver = upcomingManeuver,
      distanceToTurnMeters = distToTurn,
      turnProgress = turnProgress,
      upcomingStreetVn = streetVn,
      etaClockText = etaText,
      remainingText = remainText,
      hasArrived = hasArrived,
    )
  }
}

fun formatRemainingDistance(meters: Double): String {
  val safe = meters.coerceAtLeast(0.0)
  return if (safe >= 1000.0) {
    String.format(Locale.US, "%.1f km", safe / 1000.0)
  } else {
    "${safe.roundToInt()} m"
  }
}

fun shortestAngleDeltaDeg(fromDeg: Float, toDeg: Float): Float {
  var delta = (toDeg - fromDeg) % 360f
  if (delta > 180f) delta -= 360f
  if (delta < -180f) delta += 360f
  return delta
}

fun lerpAngleDeg(fromDeg: Float, toDeg: Float, alpha: Float): Float {
  val clamped = alpha.coerceIn(0f, 1f)
  val raw = fromDeg + shortestAngleDeltaDeg(fromDeg, toDeg) * clamped
  return ((raw % 360f) + 360f) % 360f
}

/**
 * Realistic urban speed controller for route simulation:
 * accelerates smoothly from stop, slows naturally before corners/roundabouts,
 * and brakes smoothly to 0 km/h on arrival at the destination.
 */
fun computeSimulatedTargetSpeedMps(
  indexed: IndexedRoute,
  alongMeters: Double,
  vehicleMode: VehicleMode,
  speedLimitKmh: Int,
): Double {
  val remain = (indexed.totalMeters - alongMeters).coerceAtLeast(0.0)
  if (remain <= 14.0) return 0.0

  // Urban cruise ceiling matching vehicle mode & active speed limit if known
  val modeCruiseKmh = if (vehicleMode == VehicleMode.CAR) 48.0 else 40.0
  val cruiseKmh = if (speedLimitKmh >= 20) {
    minOf(modeCruiseKmh, speedLimitKmh.toDouble())
  } else {
    modeCruiseKmh
  }

  val turnDeg = indexed.lookaheadTurnAngleDeg(alongMeters, lookaheadMeters = 60.0)
  val cornerCapKmh = when {
    turnDeg >= 70f -> 18.0
    turnDeg >= 40f -> 26.0
    turnDeg >= 20f -> 34.0
    else -> cruiseKmh
  }

  // Smooth braking curve approaching destination within the last 65m
  val arrivalCapKmh = if (remain < 65.0) {
    (remain / 65.0).coerceIn(0.18, 1.0) * cruiseKmh
  } else {
    cruiseKmh
  }

  return minOf(cruiseKmh, cornerCapKmh, arrivalCapKmh) / 3.6
}

fun osrmToManeuver(type: String, modifier: String): ManeuverType = when {
  type == "arrive" -> ManeuverType.ARRIVE
  type == "roundabout" || type == "rotary" || type == "exit roundabout" -> ManeuverType.ROUNDABOUT
  modifier == "uturn" -> ManeuverType.UTURN
  modifier == "sharp left" -> ManeuverType.SHARP_LEFT
  modifier == "left" -> ManeuverType.LEFT
  modifier == "slight left" -> ManeuverType.SLIGHT_LEFT
  modifier == "sharp right" -> ManeuverType.SHARP_RIGHT
  modifier == "right" -> ManeuverType.RIGHT
  modifier == "slight right" -> ManeuverType.SLIGHT_RIGHT
  else -> ManeuverType.STRAIGHT
}

/** Projects the next ~220m of the active route into ESP32 REPINAV mini-map coordinates. */
fun buildEspMiniPath(
  routePoints: List<GeoPoint>,
  vehicle: GeoPoint,
  headingDeg: Float,
): List<Int> {
  if (routePoints.size < 2) return emptyList()
  var nearestIdx = 0
  var nearestDist = Double.MAX_VALUE
  routePoints.forEachIndexed { idx, pt ->
    val d = WebMercator.haversineMeters(vehicle, pt)
    if (d < nearestDist) {
      nearestDist = d
      nearestIdx = idx
    }
  }
  val headRad = Math.toRadians(headingDeg.toDouble())
  val cosH = cos(headRad)
  val sinH = kotlin.math.sin(headRad)
  val cosLat = cos(Math.toRadians(vehicle.lat)).coerceAtLeast(0.1)
  val scale = 0.22

  val out = ArrayList<Int>(40)
  var lastX = Int.MIN_VALUE
  var lastY = Int.MIN_VALUE

  val startBackIdx = (nearestIdx - 8).coerceAtLeast(0)
  for (i in startBackIdx until nearestIdx) {
    val pt = routePoints[i]
    val eastM = (pt.lon - vehicle.lon) * 111_320.0 * cosLat
    val northM = (pt.lat - vehicle.lat) * 111_320.0
    val forwardM = eastM * sinH + northM * cosH
    val rightM = eastM * cosH - northM * sinH
    if (forwardM < -195.0 || forwardM > 4.0) continue
    val px = (rightM * scale).roundToInt().coerceIn(-44, 44)
    val py = (-forwardM * scale).roundToInt().coerceIn(-44, 44)
    if (px == lastX && py == lastY) continue
    out.add(px)
    out.add(py)
    lastX = px
    lastY = py
    if (out.size >= 14) break
  }

  if (!(lastX == 0 && lastY == 0)) {
    out.add(0)
    out.add(0)
    lastX = 0
    lastY = 0
  }

  for (i in nearestIdx..routePoints.lastIndex) {
    val pt = routePoints[i]
    val eastM = (pt.lon - vehicle.lon) * 111_320.0 * cosLat
    val northM = (pt.lat - vehicle.lat) * 111_320.0
    val forwardM = eastM * sinH + northM * cosH
    val rightM = eastM * cosH - northM * sinH
    if (forwardM < -6.0) continue
    val px = (rightM * scale).roundToInt().coerceIn(-44, 44)
    val py = (-forwardM * scale).roundToInt().coerceIn(-44, 44)
    if (px == lastX && py == lastY) continue
    out.add(px)
    out.add(py)
    lastX = px
    lastY = py
    if (out.size >= 40 || forwardM > 220.0) break
  }
  return out
}

/** Clips a 2D segment in meters to [-limit, +limit] without distorting diagonal road angles. */
private fun clipSegToBox(
  ax: Double,
  ay: Double,
  bx: Double,
  by: Double,
  limit: Double,
): DoubleArray? {
  var t0 = 0.0
  var t1 = 1.0
  val dx = bx - ax
  val dy = by - ay
  fun clip(p: Double, q: Double): Boolean {
    if (abs(p) < 1e-9) return q >= 0.0
    val r = q / p
    if (p < 0.0) {
      if (r > t1) return false
      if (r > t0) t0 = r
    } else {
      if (r < t0) return false
      if (r < t1) t1 = r
    }
    return true
  }
  if (!clip(-dx, ax + limit)) return null
  if (!clip(dx, limit - ax)) return null
  if (!clip(-dy, ay + limit)) return null
  if (!clip(dy, limit - ay)) return null
  return doubleArrayOf(ax + t0 * dx, ay + t0 * dy, ax + t1 * dx, ay + t1 * dy)
}

/**
 * Projects a street-level view of the active route (-140 m behind .. +280 m ahead) into
 * ESP32 Map 2D Z17 coordinates (`mpathz`, scale = 3 m/unit, clamped -120..120 -> ±360 m, max 20 pts).
 * Kept separate from [buildEspMiniPath] so REPINAV's tight mini-map stays unchanged.
 */
fun buildEspWideMiniPath(
  routePoints: List<GeoPoint>,
  vehicle: GeoPoint,
  headingDeg: Float,
): List<Int> {
  if (routePoints.size < 2) return emptyList()
  var nearestIdx = 0
  var nearestDist = Double.MAX_VALUE
  routePoints.forEachIndexed { idx, pt ->
    val d = WebMercator.haversineMeters(vehicle, pt)
    if (d < nearestDist) {
      nearestDist = d
      nearestIdx = idx
    }
  }
  val headRad = Math.toRadians(headingDeg.toDouble())
  val cosH = cos(headRad)
  val sinH = kotlin.math.sin(headRad)
  val cosLat = cos(Math.toRadians(vehicle.lat)).coerceAtLeast(0.1)
  val scale = 1.0 / 3.0 // 3 m/unit -> ±360 m range with crisp street-level precision

  val rearRaw = ArrayList<Pair<Int, Int>>(24)
  var lastRX = Int.MIN_VALUE
  var lastRY = Int.MIN_VALUE
  for (i in 0 until nearestIdx) {
    val pt = routePoints[i]
    val eastM = (pt.lon - vehicle.lon) * 111_320.0 * cosLat
    val northM = (pt.lat - vehicle.lat) * 111_320.0
    val forwardM = eastM * sinH + northM * cosH
    val rightM = eastM * cosH - northM * sinH
    if (forwardM < -160.0 || forwardM > 6.0) continue
    if (abs(rightM) > 360.0) continue
    val px = (rightM * scale).roundToInt().coerceIn(-120, 120)
    val py = (-forwardM * scale).roundToInt().coerceIn(-120, 120)
    if (lastRX != Int.MIN_VALUE && abs(px - lastRX) + abs(py - lastRY) < 2) continue
    rearRaw.add(px to py)
    lastRX = px
    lastRY = py
  }

  val out = ArrayList<Int>(40)
  var lastX = Int.MIN_VALUE
  var lastY = Int.MIN_VALUE

  val maxRearPts = 7
  if (rearRaw.size <= maxRearPts) {
    for ((px, py) in rearRaw) {
      out.add(px)
      out.add(py)
      lastX = px
      lastY = py
    }
  } else {
    val step = (rearRaw.size - 1).toDouble() / (maxRearPts - 1).toDouble()
    for (k in 0 until maxRearPts) {
      val (px, py) = rearRaw[(k * step).roundToInt().coerceIn(0, rearRaw.lastIndex)]
      if (px == lastX && py == lastY) continue
      out.add(px)
      out.add(py)
      lastX = px
      lastY = py
    }
  }

  // Exact (0,0) split point where grey passed route meets vivid blue upcoming route
  if (!(lastX == 0 && lastY == 0)) {
    out.add(0)
    out.add(0)
    lastX = 0
    lastY = 0
  }

  for (i in nearestIdx..routePoints.lastIndex) {
    val pt = routePoints[i]
    val eastM = (pt.lon - vehicle.lon) * 111_320.0 * cosLat
    val northM = (pt.lat - vehicle.lat) * 111_320.0
    val forwardM = eastM * sinH + northM * cosH
    val rightM = eastM * cosH - northM * sinH
    if (forwardM < -8.0) continue
    val px = (rightM * scale).roundToInt().coerceIn(-120, 120)
    val py = (-forwardM * scale).roundToInt().coerceIn(-120, 120)
    val isLast = (i == routePoints.lastIndex)
    if (!isLast && abs(px - lastX) + abs(py - lastY) < 2) continue
    if (px == lastX && py == lastY) continue
    out.add(px)
    out.add(py)
    lastX = px
    lastY = py
    if (out.size >= 40 || forwardM > 320.0) break
  }
  return out
}

/**
 * Extracts up to 20 nearest vector road segments around the vehicle in heading-up
 * local coordinates (units = meters / 3, clipped cleanly to ±360 m) for ESP32 Map 2D Z17 mode.
 */
fun buildEspNearbyRoads(
  roads: List<VectorRoad>,
  vehicle: GeoPoint,
  headingDeg: Float,
  maxSegs: Int = 20,
): List<Int> {
  if (roads.isEmpty()) return emptyList()
  val headRad = Math.toRadians(headingDeg.toDouble())
  val cosH = cos(headRad)
  val sinH = kotlin.math.sin(headRad)
  val cosLat = cos(Math.toRadians(vehicle.lat)).coerceAtLeast(0.1)
  val scale = 1.0 / 3.0 // 3 m/unit -> ±360 m

  data class ScoredSeg(val score: Double, val x0: Int, val y0: Int, val x1: Int, val y1: Int, val cls: Int)
  val candidates = ArrayList<ScoredSeg>(96)

  for (road in roads) {
    val clsCode = when (road.roadClass) {
      VectorRoadClass.MOTORWAY -> 0
      VectorRoadClass.PRIMARY -> 1
      VectorRoadClass.SECONDARY -> 2
      VectorRoadClass.LOCAL -> 3
      VectorRoadClass.SERVICE -> 4
    }
    if (clsCode == 4 && candidates.size > 48) continue
    val pts = road.points
    for (i in 0 until pts.lastIndex) {
      val a = pts[i]
      val b = pts[i + 1]
      val aE = (a.lon - vehicle.lon) * 111_320.0 * cosLat
      val aN = (a.lat - vehicle.lat) * 111_320.0
      val bE = (b.lon - vehicle.lon) * 111_320.0 * cosLat
      val bN = (b.lat - vehicle.lat) * 111_320.0

      val aFwd = aE * sinH + aN * cosH
      val aRgt = aE * cosH - aN * sinH
      val bFwd = bE * sinH + bN * cosH
      val bRgt = bE * cosH - bN * sinH

      // True Z17 street-level coverage (-140 m .. +260 m ahead, ±260 m laterally)
      if (maxOf(aFwd, bFwd) < -140.0 || minOf(aFwd, bFwd) > 260.0) continue
      if (maxOf(aRgt, bRgt) < -260.0 || minOf(aRgt, bRgt) > 260.0) continue
      val lenSq = (bRgt - aRgt) * (bRgt - aRgt) + (bFwd - aFwd) * (bFwd - aFwd)
      if (lenSq < 144.0) continue // skip tiny <12m fragments

      val clipped = clipSegToBox(aRgt, aFwd, bRgt, bFwd, 360.0) ?: continue
      val midR = (clipped[0] + clipped[2]) * 0.5
      val midF = (clipped[1] + clipped[3]) * 0.5
      val dist = sqrt(midR * midR + (midF - 70.0) * (midF - 70.0))
      val score = dist + clsCode * 38.0
      val x0 = (clipped[0] * scale).roundToInt().coerceIn(-120, 120)
      val y0 = (clipped[1] * scale).roundToInt().coerceIn(-120, 120)
      val x1 = (clipped[2] * scale).roundToInt().coerceIn(-120, 120)
      val y1 = (clipped[3] * scale).roundToInt().coerceIn(-120, 120)
      if (x0 == x1 && y0 == y1) continue
      candidates.add(ScoredSeg(score, x0, y0, x1, y1, clsCode))
    }
  }

  candidates.sortBy { it.score }
  val out = ArrayList<Int>(maxSegs * 5)
  for (seg in candidates.take(maxSegs)) {
    out.add(seg.x0)
    out.add(seg.y0)
    out.add(seg.x1)
    out.add(seg.y1)
    out.add(seg.cls)
  }
  return out
}

/** Compact heading-up street name label for ESP32 2D light map (`mlbl` BLE packet, scale = 3 m/unit). */
data class EspRoadLabel(
  val x: Int,
  val y: Int,
  val name: String,
)

/**
 * Picks up to [maxLabels] distinct, well-spaced nearby Vietnamese street names around the vehicle
 * so the ESP32 2D Z17 map displays neighboring street names clearly without overlapping.
 */
fun buildEspNearbyLabels(
  roads: List<VectorRoad>,
  vehicle: GeoPoint,
  headingDeg: Float,
  maxLabels: Int = 7,
): List<EspRoadLabel> {
  if (roads.isEmpty()) return emptyList()
  val headRad = Math.toRadians(headingDeg.toDouble())
  val cosH = cos(headRad)
  val sinH = kotlin.math.sin(headRad)
  val cosLat = cos(Math.toRadians(vehicle.lat)).coerceAtLeast(0.1)
  val scale = 1.0 / 3.0 // 3 m/unit -> ±360 m

  data class ScoredLabel(val score: Double, val rgtM: Double, val fwdM: Double, val name: String)
  val candidates = ArrayList<ScoredLabel>(48)

  for (road in roads) {
    val cleanName = road.name.trim()
    if (cleanName.length < 2 || cleanName.length > 52) continue
    val clsBias = when (road.roadClass) {
      VectorRoadClass.MOTORWAY -> 0.0
      VectorRoadClass.PRIMARY -> 15.0
      VectorRoadClass.SECONDARY -> 35.0
      VectorRoadClass.LOCAL -> 65.0
      VectorRoadClass.SERVICE -> 140.0
    }
    var bestLenSq = 0.0
    var bestR = 0.0
    var bestF = 0.0
    val pts = road.points
    for (i in 0 until pts.lastIndex) {
      val a = pts[i]
      val b = pts[i + 1]
      val aE = (a.lon - vehicle.lon) * 111_320.0 * cosLat
      val aN = (a.lat - vehicle.lat) * 111_320.0
      val bE = (b.lon - vehicle.lon) * 111_320.0 * cosLat
      val bN = (b.lat - vehicle.lat) * 111_320.0

      val aFwd = aE * sinH + aN * cosH
      val aRgt = aE * cosH - aN * sinH
      val bFwd = bE * sinH + bN * cosH
      val bRgt = bE * cosH - bN * sinH

      val midR = (aRgt + bRgt) * 0.5
      val midF = (aFwd + bFwd) * 0.5
      if (midF < -75.0 || midF > 210.0 || midR < -210.0 || midR > 210.0) continue
      val lenSq = (bRgt - aRgt) * (bRgt - aRgt) + (bFwd - aFwd) * (bFwd - aFwd)
      if (lenSq > bestLenSq) {
        bestLenSq = lenSq
        bestR = midR
        bestF = midF
      }
    }
    if (bestLenSq < 400.0) continue // skip short <20m snippets
    val dist = sqrt(bestR * bestR + (bestF - 70.0) * (bestF - 70.0))
    candidates.add(ScoredLabel(dist + clsBias, bestR, bestF, cleanName))
  }

  candidates.sortBy { it.score }
  val seen = HashSet<String>()
  val picked = ArrayList<ScoredLabel>(maxLabels)
  for (c in candidates) {
    if (!seen.add(c.name.lowercase())) continue
    val tooClose = picked.any { prev ->
      val dr = prev.rgtM - c.rgtM
      val df = prev.fwdM - c.fwdM
      dr * dr + df * df < 70.0 * 70.0
    }
    if (tooClose) continue
    picked.add(c)
    if (picked.size >= maxLabels) break
  }

  return picked.map {
    EspRoadLabel(
      x = (it.rgtM * scale).roundToInt().coerceIn(-120, 120),
      y = (it.fwdM * scale).roundToInt().coerceIn(-120, 120),
      name = it.name,
    )
  }
}
