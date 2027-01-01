package com.example.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

enum class MapLayerMode(val label: String, val folder: String) {
  STREET("Bản đồ 2D", "osm"),
  SATELLITE("Vệ tinh", "sat"),
}

enum class HybridOverlayType(val folder: String) {
  ROADS("hybrid_roads"),
  LABELS("hybrid_labels"),
}

data class GeoPoint(val lat: Double, val lon: Double)

data class GeoBounds(val minLat: Double, val minLon: Double, val maxLat: Double, val maxLon: Double)

data class OfflineRegionPreset(
  val id: String,
  val label: String,
  val subtitle: String,
  val bounds: GeoBounds?, // null = use current map viewport center
  val minZoom: Int,
  val maxZoom: Int,
  val previewCenter: GeoPoint? = null,
)

data class OfflineCacheStats(
  val tileCount: Int = 0,
  val sizeBytes: Long = 0L,
) {
  val sizeMb: Double get() = sizeBytes / (1024.0 * 1024.0)
}

data class DownloadProgress(
  val active: Boolean = false,
  val label: String = "",
  val done: Int = 0,
  val total: Int = 0,
  val skipped: Int = 0,
  val failed: Int = 0,
)

data class TileKey(val layer: MapLayerMode, val z: Int, val x: Int, val y: Int)

data class RouteStep(
  val instruction: String,
  val streetName: String,
  val distanceMeters: Double,
  val maneuverType: String,
  val modifier: String,
  val location: GeoPoint,
)

data class RouteResult(
  val points: List<GeoPoint>,
  val distanceMeters: Double,
  val durationSeconds: Double,
  val steps: List<RouteStep> = emptyList(),
)

object WebMercator {
  const val TILE_SIZE = 256.0

  fun latLonToTileFrac(lat: Double, lon: Double, zoom: Int): Pair<Double, Double> {
    val n = 2.0.pow(zoom)
    val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
    val latRad = Math.toRadians(clampedLat)
    val x = (lon + 180.0) / 360.0 * n
    val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n
    return x to y
  }

  fun tileFracToLatLon(tileX: Double, tileY: Double, zoom: Int): GeoPoint {
    val n = 2.0.pow(zoom)
    val lon = tileX / n * 360.0 - 180.0
    val latRad = atan2(kotlin.math.sinh(PI * (1.0 - 2.0 * tileY / n)), 1.0)
    return GeoPoint(Math.toDegrees(latRad), lon)
  }

  fun haversineMeters(a: GeoPoint, b: GeoPoint): Double {
    val r = 6_371_000.0
    val dLat = Math.toRadians(b.lat - a.lat)
    val dLon = Math.toRadians(b.lon - a.lon)
    val lat1 = Math.toRadians(a.lat)
    val lat2 = Math.toRadians(b.lat)
    val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
    return 2.0 * r * atan2(sqrt(h), sqrt(1.0 - h))
  }

  fun bearingDegrees(from: GeoPoint, to: GeoPoint): Float {
    val lat1 = Math.toRadians(from.lat)
    val lat2 = Math.toRadians(to.lat)
    val dLon = Math.toRadians(to.lon - from.lon)
    val y = sin(dLon) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
    return ((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0).toFloat()
  }

  fun offsetMeters(origin: GeoPoint, northMeters: Double, eastMeters: Double): GeoPoint {
    val dLat = northMeters / 111_320.0
    val dLon = eastMeters / (111_320.0 * cos(Math.toRadians(origin.lat)).coerceAtLeast(0.1))
    return GeoPoint(origin.lat + dLat, origin.lon + dLon)
  }

  fun boundsAround(center: GeoPoint, radiusMeters: Double): GeoBounds {
    val sw = offsetMeters(center, -radiusMeters, -radiusMeters)
    val ne = offsetMeters(center, radiusMeters, radiusMeters)
    return GeoBounds(sw.lat, sw.lon, ne.lat, ne.lon)
  }

  /** Approximate minimum distance from a point to a polyline (meters). */
  fun distanceToPolylineMeters(point: GeoPoint, line: List<GeoPoint>): Double {
    if (line.isEmpty()) return Double.MAX_VALUE
    var best = Double.MAX_VALUE
    val cosLat = cos(Math.toRadians(point.lat)).coerceAtLeast(0.1)
    for (i in 0 until line.lastIndex) {
      val a = line[i]
      val b = line[i + 1]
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
      val d = sqrt(px * px + py * py)
      if (d < best) best = d
    }
    if (line.size == 1) best = haversineMeters(point, line[0])
    return best
  }

  /** Enumerate all tiles covering a bounding box across zoom levels. */
  fun tilesForBounds(layer: MapLayerMode, bounds: GeoBounds, minZoom: Int, maxZoom: Int, hardCap: Int = 500): List<TileKey> {
    val out = ArrayList<TileKey>()
    for (z in minZoom..maxZoom) {
      val (x1f, y1f) = latLonToTileFrac(bounds.maxLat, bounds.minLon, z)
      val (x2f, y2f) = latLonToTileFrac(bounds.minLat, bounds.maxLon, z)
      val maxIdx = (1 shl z) - 1
      val xStart = floor(x1f).toInt().coerceIn(0, maxIdx)
      val xEnd = floor(x2f).toInt().coerceIn(0, maxIdx)
      val yStart = floor(y1f).toInt().coerceIn(0, maxIdx)
      val yEnd = floor(y2f).toInt().coerceIn(0, maxIdx)
      for (x in xStart..xEnd) {
        for (y in yStart..yEnd) {
          out.add(TileKey(layer, z, x, y))
          if (out.size >= hardCap) return out
        }
      }
    }
    return out
  }

  /** Offline RGB565 256x256 raw tile storage estimate (128 KB per tile) for a square area. */
  fun estimateOfflineRgb565(lat: Double, zoom: Int, areaKm: Int): Pair<Int, Double> {
    val metersPerTile = 40_075_016.686 * cos(Math.toRadians(lat)).coerceAtLeast(0.2) / 2.0.pow(zoom)
    val sideTiles = floor((areaKm * 1000.0) / metersPerTile).toInt().coerceAtLeast(1) + 1
    val totalTiles = sideTiles * sideTiles
    val sizeMb = totalTiles * 128.0 / 1024.0
    return totalTiles to sizeMb
  }

  /** Ground meters represented by one 256px tile pixel at given latitude and zoom. */
  fun metersPerPixel(lat: Double, zoom: Int): Double =
    (156_543.03392 * cos(Math.toRadians(lat)).coerceAtLeast(0.1)) / 2.0.pow(zoom)
}

object OfflineVietnamPresets {
  val VIETNAM_OVERVIEW = OfflineRegionPreset(
    id = "vn_overview",
    label = "Toàn Việt Nam (Z5–Z9)",
    subtitle = "Tổng quan cả nước • quốc lộ & tỉnh thành",
    bounds = GeoBounds(minLat = 8.4, minLon = 102.1, maxLat = 23.4, maxLon = 109.5),
    minZoom = 5,
    maxZoom = 9,
    previewCenter = GeoPoint(16.0471, 108.2068),
  )

  val HCMC = OfflineRegionPreset(
    id = "hcmc",
    label = "TP.HCM (Z13–Z16)",
    subtitle = "Bán kính 3 km quanh trung tâm Q.1",
    bounds = WebMercator.boundsAround(GeoPoint(10.7769, 106.7009), 3000.0),
    minZoom = 13,
    maxZoom = 16,
    previewCenter = GeoPoint(10.7769, 106.7009),
  )

  val HANOI = OfflineRegionPreset(
    id = "hanoi",
    label = "Hà Nội (Z13–Z16)",
    subtitle = "Bán kính 3 km quanh Hồ Gươm",
    bounds = WebMercator.boundsAround(GeoPoint(21.0285, 105.8542), 3000.0),
    minZoom = 13,
    maxZoom = 16,
    previewCenter = GeoPoint(21.0285, 105.8542),
  )

  val DANANG = OfflineRegionPreset(
    id = "danang",
    label = "Đà Nẵng (Z13–Z16)",
    subtitle = "Bán kính 3 km quanh Cầu Rồng",
    bounds = WebMercator.boundsAround(GeoPoint(16.0610, 108.2270), 3000.0),
    minZoom = 13,
    maxZoom = 16,
    previewCenter = GeoPoint(16.0610, 108.2270),
  )

  val CANTHO = OfflineRegionPreset(
    id = "cantho",
    label = "Cần Thơ (Z13–Z16)",
    subtitle = "Bán kính 3 km quanh Bến Ninh Kiều",
    bounds = WebMercator.boundsAround(GeoPoint(10.0341, 105.7883), 3000.0),
    minZoom = 13,
    maxZoom = 16,
    previewCenter = GeoPoint(10.0341, 105.7883),
  )

  val CURRENT_AREA = OfflineRegionPreset(
    id = "current_area",
    label = "Vùng đang xem (Z13–Z16)",
    subtitle = "Bán kính 3 km quanh tâm bản đồ hiện tại",
    bounds = null,
    minZoom = 13,
    maxZoom = 16,
  )

  val ALL = listOf(VIETNAM_OVERVIEW, CURRENT_AREA, HCMC, HANOI, DANANG, CANTHO)
}

object MapTileRepository {
  private val client = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(12, TimeUnit.SECONDS)
    .build()

  // Limit concurrent HTTP tile downloads so free tile servers don't drop/ban bursts (HTTP 429/403)
  private val fetchSemaphore = Semaphore(6)

  private val cache = object : LruCache<TileKey, Bitmap>(160) {}
  private val overlayCache = object : LruCache<String, Bitmap>(180) {}

  private fun tileFile(context: Context, key: TileKey): File =
    File(context.filesDir, "offline_tiles/${key.layer.folder}/${key.z}/${key.x}/${key.y}.png")

  private fun overlayFile(context: Context, type: HybridOverlayType, z: Int, x: Int, y: Int): File =
    File(context.filesDir, "overlay_tiles/${type.folder}/$z/$x/$y.png")

  fun getCached(key: TileKey): Bitmap? = synchronized(cache) { cache.get(key) }

  fun getCachedOverlay(type: HybridOverlayType, z: Int, x: Int, y: Int): Bitmap? {
    val id = "${type.folder}/$z/$x/$y"
    return synchronized(overlayCache) { overlayCache.get(id) }
  }

  /**
   * Ordered key-free fallback URLs per layer.
   * CARTO rastertiles were removed because basemaps.cartocdn.com now serves an
   * HTTP 200 "API KEY REQUIRED" placeholder PNG without a paid key.
   */
  private fun tileUrls(key: TileKey): List<String> = when (key.layer) {
    MapLayerMode.STREET -> listOf(
      "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/${key.z}/${key.y}/${key.x}",
      "https://server.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/${key.z}/${key.y}/${key.x}",
      "https://tile.openstreetmap.org/${key.z}/${key.x}/${key.y}.png",
    )
    MapLayerMode.SATELLITE -> listOf(
      "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/${key.z}/${key.y}/${key.x}",
      "https://services.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/${key.z}/${key.y}/${key.x}",
    )
  }

  @Volatile
  private var cartoPurgeChecked = false

  /** One-time cleanup of old cached CARTO "API KEY REQUIRED" tiles left from previous builds. */
  fun purgeStaleCartoCacheIfNeeded(context: Context) {
    if (cartoPurgeChecked) return
    synchronized(this) {
      if (cartoPurgeChecked) return
      cartoPurgeChecked = true
      val marker = File(context.filesDir, ".carto_purged_v1")
      if (marker.exists()) return
      runCatching {
        File(context.filesDir, "offline_tiles/${MapLayerMode.STREET.folder}").deleteRecursively()
        File(context.filesDir, "overlay_tiles/${HybridOverlayType.LABELS.folder}").deleteRecursively()
        synchronized(cache) { cache.evictAll() }
        synchronized(overlayCache) { overlayCache.evictAll() }
        marker.writeText("ok")
      }
    }
  }

  private fun normalizeKey(key: TileKey): TileKey? {
    val maxIndex = (1 shl key.z) - 1
    if (key.y < 0 || key.y > maxIndex) return null
    val wrappedX = ((key.x % (maxIndex + 1)) + (maxIndex + 1)) % (maxIndex + 1)
    return key.copy(x = wrappedX)
  }

  private fun isLikelyImage(contentType: String?, bytes: ByteArray): Boolean {
    if (bytes.size < 128) return false
    if (contentType != null && contentType.startsWith("image/", ignoreCase = true)) return true
    val b0 = bytes[0].toInt() and 0xFF
    val b1 = bytes[1].toInt() and 0xFF
    // PNG magic or JPEG magic or WebP RIFF magic
    val isPng = b0 == 0x89 && b1 == 0x50
    val isJpg = b0 == 0xFF && b1 == 0xD8
    val isRiff = b0 == 0x52 && b1 == 0x49
    return isPng || isJpg || isRiff
  }

  private fun downloadTileBytes(key: TileKey, userAgent: String): Pair<ByteArray, Bitmap>? {
    for (url in tileUrls(key)) {
      val result = runCatching {
        val req = Request.Builder()
          .url(url)
          .header("User-Agent", userAgent)
          .header("Accept", "image/png,image/jpeg,image/*;q=0.9,*/*;q=0.8")
          .build()
        client.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) return@runCatching null
          val bytes = resp.body?.bytes() ?: return@runCatching null
          if (!isLikelyImage(resp.header("Content-Type"), bytes)) return@runCatching null
          val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
          bytes to bmp
        }
      }.getOrNull()
      if (result != null) return result
    }
    return null
  }

  /** Memory cache -> persistent offline disk cache -> remote HTTP with fallback (validated before saving). */
  suspend fun fetchTile(context: Context, key: TileKey): Bitmap? = withContext(Dispatchers.IO) {
    purgeStaleCartoCacheIfNeeded(context)
    val norm = normalizeKey(key) ?: return@withContext null
    getCached(norm)?.let { return@withContext it }

    val disk = tileFile(context, norm)
    if (disk.exists()) {
      if (disk.length() > 128L) {
        val bmp = runCatching { BitmapFactory.decodeFile(disk.absolutePath) }.getOrNull()
        if (bmp != null) {
          synchronized(cache) { cache.put(norm, bmp) }
          return@withContext bmp
        }
      }
      // Remove corrupt/HTML error file left behind from an earlier failed fetch
      runCatching { disk.delete() }
    }

    fetchSemaphore.withPermit {
      getCached(norm)?.let { return@withPermit it }
      val pair = downloadTileBytes(norm, "CYDMapHUD/2.5 (Android Map Preview)") ?: return@withPermit null
      runCatching {
        disk.parentFile?.mkdirs()
        disk.writeBytes(pair.first)
      }
      synchronized(cache) { cache.put(norm, pair.second) }
      pair.second
    }
  }

  private fun overlayUrls(type: HybridOverlayType, z: Int, x: Int, y: Int): List<String> = when (type) {
    HybridOverlayType.ROADS -> listOf(
      "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Transportation/MapServer/tile/$z/$y/$x",
    )
    HybridOverlayType.LABELS -> listOf(
      "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/$z/$y/$x",
    )
  }

  /** Fetches transparent hybrid road/label overlay tiles for satellite mode (never mixed into SD export). */
  suspend fun fetchOverlayTile(
    context: Context,
    type: HybridOverlayType,
    z: Int,
    x: Int,
    y: Int,
  ): Bitmap? = withContext(Dispatchers.IO) {
    purgeStaleCartoCacheIfNeeded(context)
    val maxIndex = (1 shl z) - 1
    if (y < 0 || y > maxIndex) return@withContext null
    val wx = ((x % (maxIndex + 1)) + (maxIndex + 1)) % (maxIndex + 1)
    val id = "${type.folder}/$z/$wx/$y"
    synchronized(overlayCache) { overlayCache.get(id) }?.let { return@withContext it }

    val disk = overlayFile(context, type, z, wx, y)
    if (disk.exists() && disk.length() > 80L) {
      val bmp = runCatching { BitmapFactory.decodeFile(disk.absolutePath) }.getOrNull()
      if (bmp != null) {
        synchronized(overlayCache) { overlayCache.put(id, bmp) }
        return@withContext bmp
      }
      runCatching { disk.delete() }
    }

    fetchSemaphore.withPermit {
      synchronized(overlayCache) { overlayCache.get(id) }?.let { return@withPermit it }
      for (url in overlayUrls(type, z, wx, y)) {
        val pair = runCatching {
          val req = Request.Builder()
            .url(url)
            .header("User-Agent", "CYDMapHUD/2.5 (Android Hybrid Overlay)")
            .header("Accept", "image/png,image/*;q=0.9,*/*;q=0.8")
            .build()
          client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val bytes = resp.body?.bytes() ?: return@runCatching null
            if (!isLikelyImage(resp.header("Content-Type"), bytes)) return@runCatching null
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
            bytes to bmp
          }
        }.getOrNull()
        if (pair != null) {
          runCatching {
            disk.parentFile?.mkdirs()
            disk.writeBytes(pair.first)
          }
          synchronized(overlayCache) { overlayCache.put(id, pair.second) }
          return@withPermit pair.second
        }
      }
      null
    }
  }

  /** Downloads a bounded tile set politely into persistent offline disk storage. */
  suspend fun downloadRegion(
    context: Context,
    layer: MapLayerMode,
    preset: OfflineRegionPreset,
    centerFallback: GeoPoint,
    onProgress: (DownloadProgress) -> Unit,
  ): DownloadProgress = withContext(Dispatchers.IO) {
    val bounds = preset.bounds ?: WebMercator.boundsAround(centerFallback, 3000.0)
    val tiles = WebMercator.tilesForBounds(layer, bounds, preset.minZoom, preset.maxZoom, hardCap = 450)
    var done = 0
    var skipped = 0
    var failed = 0
    onProgress(DownloadProgress(active = true, label = preset.label, done = 0, total = tiles.size))

    for (key in tiles) {
      currentCoroutineContext().ensureActive()
      val norm = normalizeKey(key) ?: run {
        done++
        continue
      }
      val disk = tileFile(context, norm)
      if (disk.exists() && disk.length() > 128L) {
        skipped++
        done++
      } else {
        val ok = runCatching {
          val pair = downloadTileBytes(norm, "CYDMapHUD/2.5 (Android Offline Map Download)")
            ?: return@runCatching false
          disk.parentFile?.mkdirs()
          disk.writeBytes(pair.first)
          true
        }.getOrDefault(false)
        if (!ok) failed++
        done++
        delay(80L) // Polite spacing for free OSM / Esri tile servers
      }
      if (done % 3 == 0 || done == tiles.size) {
        onProgress(
          DownloadProgress(
            active = done < tiles.size,
            label = preset.label,
            done = done,
            total = tiles.size,
            skipped = skipped,
            failed = failed,
          )
        )
      }
    }
    val finalState = DownloadProgress(
      active = false,
      label = preset.label,
      done = done,
      total = tiles.size,
      skipped = skipped,
      failed = failed,
    )
    onProgress(finalState)
    finalState
  }

  suspend fun getOfflineStats(context: Context): OfflineCacheStats = withContext(Dispatchers.IO) {
    val root = File(context.filesDir, "offline_tiles")
    if (!root.exists()) return@withContext OfflineCacheStats()
    var count = 0
    var bytes = 0L
    root.walkTopDown().forEach { f ->
      if (f.isFile) {
        count++
        bytes += f.length()
      }
    }
    OfflineCacheStats(tileCount = count, sizeBytes = bytes)
  }

  suspend fun clearOfflineCache(context: Context) = withContext(Dispatchers.IO) {
    synchronized(cache) { cache.evictAll() }
    synchronized(overlayCache) { overlayCache.evictAll() }
    val root = File(context.filesDir, "offline_tiles")
    if (root.exists()) root.deleteRecursively()
    val overlayRoot = File(context.filesDir, "overlay_tiles")
    if (overlayRoot.exists()) overlayRoot.deleteRecursively()
  }

  /** Free public OSRM driving route API with turn-by-turn steps — stays inside APK (never sent to ESP32). */
  suspend fun fetchRoute(start: GeoPoint, end: GeoPoint): RouteResult? = withContext(Dispatchers.IO) {
    val url = "https://router.project-osrm.org/route/v1/driving/" +
      "${start.lon},${start.lat};${end.lon},${end.lat}?overview=full&geometries=geojson&steps=true"
    runCatching {
      val req = Request.Builder()
        .url(url)
        .header("User-Agent", "CYDMapHUD/2.5 (Android in-app route preview)")
        .build()
      client.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return@runCatching null
        val body = resp.body?.string() ?: return@runCatching null
        val json = JSONObject(body)
        if (json.optString("code") != "Ok") return@runCatching null
        val routes = json.optJSONArray("routes") ?: return@runCatching null
        if (routes.length() == 0) return@runCatching null
        val r0 = routes.getJSONObject(0)
        val dist = r0.optDouble("distance", 0.0)
        val dur = r0.optDouble("duration", 0.0)
        val coords = r0.getJSONObject("geometry").getJSONArray("coordinates")
        val pts = ArrayList<GeoPoint>(coords.length())
        for (i in 0 until coords.length()) {
          val pair = coords.getJSONArray(i)
          pts.add(GeoPoint(lat = pair.getDouble(1), lon = pair.getDouble(0)))
        }
        val steps = ArrayList<RouteStep>()
        val legs = r0.optJSONArray("legs")
        if (legs != null) {
          for (li in 0 until legs.length()) {
            val legSteps = legs.getJSONObject(li).optJSONArray("steps") ?: continue
            for (si in 0 until legSteps.length()) {
              val st = legSteps.getJSONObject(si)
              val maneuver = st.optJSONObject("maneuver") ?: continue
              val mType = maneuver.optString("type", "")
              val mod = maneuver.optString("modifier", "")
              val locArr = maneuver.optJSONArray("location")
              val loc = if (locArr != null && locArr.length() >= 2) {
                GeoPoint(lat = locArr.getDouble(1), lon = locArr.getDouble(0))
              } else {
                pts.firstOrNull() ?: start
              }
              val name = st.optString("name", "").trim()
              val stepDist = st.optDouble("distance", 0.0)
              val text = formatVietnameseStep(mType, mod, name)
              steps.add(RouteStep(text, name, stepDist, mType, mod, loc))
            }
          }
        }
        if (pts.size < 2) null else RouteResult(pts, dist, dur, steps)
      }
    }.getOrNull()
  }

  private fun formatVietnameseStep(type: String, modifier: String, street: String): String {
    val road = if (street.isNotBlank()) " vào $street" else ""
    val dir = when (modifier) {
      "sharp left" -> "rẽ gắt trái"
      "left" -> "rẽ trái"
      "slight left" -> "chếch trái"
      "sharp right" -> "rẽ gắt phải"
      "right" -> "rẽ phải"
      "slight right" -> "chếch phải"
      "uturn" -> "quay đầu"
      else -> "đi thẳng"
    }
    return when (type) {
      "depart" -> if (street.isNotBlank()) "Xuất phát theo $street" else "Xuất phát"
      "arrive" -> "Đã đến điểm đến"
      "roundabout", "rotary" -> "Vào vòng xuyến rồi $dir$road"
      "exit roundabout", "exit rotary" -> "Ra khỏi vòng xuyến$road"
      "fork" -> "Tại ngã rẽ, $dir$road"
      "merge" -> "Nhập làn ($dir)$road"
      "on ramp", "off ramp" -> "Đi nhánh đường ($dir)$road"
      "end of road" -> "Cuối đường, $dir$road"
      "new name", "continue" -> if (street.isNotBlank()) "Tiếp tục theo $street" else "Tiếp tục đi thẳng"
      "turn" -> dir.replaceFirstChar { it.uppercaseChar() } + road
      else -> dir.replaceFirstChar { it.uppercaseChar() } + road
    }
  }
}
