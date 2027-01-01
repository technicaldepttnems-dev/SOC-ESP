package com.example.map

import android.content.Context
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.floor

enum class VectorRoadClass(val rank: Int) {
  SERVICE(0),
  LOCAL(1),
  SECONDARY(2),
  PRIMARY(3),
  MOTORWAY(4),
}

data class VectorRoad(
  val points: List<GeoPoint>,
  val roadClass: VectorRoadClass,
  val name: String,
)

data class VectorWater(
  val points: List<GeoPoint>,
  val isPolygon: Boolean,
)

data class VectorPark(
  val points: List<GeoPoint>,
)

data class VectorTileData(
  val roads: List<VectorRoad> = emptyList(),
  val waters: List<VectorWater> = emptyList(),
  val parks: List<VectorPark> = emptyList(),
  val buildings: List<BuildingFootprint> = emptyList(),
) {
  val isEmpty: Boolean
    get() = roads.isEmpty() && waters.isEmpty() && parks.isEmpty() && buildings.isEmpty()
}

data class VectorCacheStats(
  val cellCount: Int = 0,
  val buildingCount: Int = 0,
  val roadCount: Int = 0,
  val sizeBytes: Long = 0L,
) {
  val sizeMb: Double get() = sizeBytes / (1024.0 * 1024.0)
}

data class VectorDownloadProgress(
  val active: Boolean = false,
  val label: String = "",
  val done: Int = 0,
  val total: Int = 0,
  val skipped: Int = 0,
  val failed: Int = 0,
)

data class OfflineVectorPreset(
  val id: String,
  val label: String,
  val subtitle: String,
  val center: GeoPoint?, // null = use current map viewport center
  val gridRadius: Int = 1, // 1 => 3x3 cells (~2.7 x 2.7 km)
)

object OfflineVectorPresets {
  val CURRENT_AREA = OfflineVectorPreset(
    id = "vec_current",
    label = "Vùng đang xem",
    subtitle = "~2.7×2.7 km quanh tâm",
    center = null,
    gridRadius = 1,
  )
  val HCMC = OfflineVectorPreset(
    id = "vec_hcmc",
    label = "TP.HCM (Q.1)",
    subtitle = "Trung tâm ~2.7×2.7 km",
    center = GeoPoint(10.7769, 106.7009),
    gridRadius = 1,
  )
  val HANOI = OfflineVectorPreset(
    id = "vec_hanoi",
    label = "Hà Nội",
    subtitle = "Hoàn Kiếm ~2.7×2.7 km",
    center = GeoPoint(21.0285, 105.8542),
    gridRadius = 1,
  )
  val DANANG = OfflineVectorPreset(
    id = "vec_danang",
    label = "Đà Nẵng",
    subtitle = "Cầu Rồng ~2.7×2.7 km",
    center = GeoPoint(16.0610, 108.2270),
    gridRadius = 1,
  )
  val CANTHO = OfflineVectorPreset(
    id = "vec_cantho",
    label = "Cần Thơ",
    subtitle = "Ninh Kiều ~2.7×2.7 km",
    center = GeoPoint(10.0341, 105.7883),
    gridRadius = 1,
  )

  val ALL = listOf(CURRENT_AREA, HCMC, HANOI, DANANG, CANTHO)
}

/**
 * Real OpenStreetMap Overpass 2.5D Vector Map Repository.
 * Downloads compact vector cells (roads + Vietnamese street names + rivers + parks +
 * 3D extruded building footprints) and caches them persistently on disk for offline
 * Google Maps-style 2.5D navigation inside the APK — zero API keys required.
 */
object VectorMapRepository {
  // ~890 m per cell (0.008 deg): small JSON files, fast download, smooth offline driving
  private const val CELL_DEG = 0.008
  private const val DIR_NAME = "offline_vector"
  private const val MAX_RENDER_BUILDINGS = 220

  private val client = OkHttpClient.Builder()
    .connectTimeout(12, TimeUnit.SECONDS)
    .readTimeout(25, TimeUnit.SECONDS)
    .build()

  private val endpoints = listOf(
    "https://overpass-api.de/api/interpreter",
    "https://overpass.kumi.systems/api/interpreter",
    "https://overpass.openstreetmap.ru/api/interpreter",
  )

  private val memCache = object : LruCache<String, VectorTileData>(24) {}

  fun cellCoords(point: GeoPoint): Pair<Int, Int> {
    val gLat = floor(point.lat / CELL_DEG).toInt()
    val gLon = floor(point.lon / CELL_DEG).toInt()
    return gLat to gLon
  }

  private fun cellKey(gLat: Int, gLon: Int): String = "${gLat}_${gLon}"

  private fun cellFile(context: Context, key: String): File =
    File(context.filesDir, "$DIR_NAME/$key.json")

  /** Instant offline-only load of all cached cells around [center] (no network calls). */
  suspend fun loadCachedAround(
    context: Context,
    center: GeoPoint,
    ringRadius: Int = 1,
  ): VectorTileData = withContext(Dispatchers.IO) {
    val (cLat, cLon) = cellCoords(center)
    val roads = ArrayList<VectorRoad>()
    val waters = ArrayList<VectorWater>()
    val parks = ArrayList<VectorPark>()
    val buildings = ArrayList<BuildingFootprint>()
    val seenRoadKeys = HashSet<String>()
    val seenBuildingKeys = HashSet<String>()

    for (dy in -ringRadius..ringRadius) {
      for (dx in -ringRadius..ringRadius) {
        val data = loadCellFromMemoryOrDisk(context, cLat + dy, cLon + dx) ?: continue
        for (r in data.roads) {
          val first = r.points.firstOrNull() ?: continue
          val last = r.points.lastOrNull() ?: continue
          val rk = "${r.name}:${(first.lat * 1e5).toInt()}:${(last.lon * 1e5).toInt()}"
          if (seenRoadKeys.add(rk)) roads.add(r)
        }
        waters.addAll(data.waters)
        parks.addAll(data.parks)
        for (b in data.buildings) {
          val bk = "${(b.centroid.lat * 1e5).toInt()}:${(b.centroid.lon * 1e5).toInt()}"
          if (seenBuildingKeys.add(bk)) buildings.add(b)
        }
      }
    }

    val sortedBuildings = buildings
      .sortedBy { WebMercator.haversineMeters(center, it.centroid) }
      .take(MAX_RENDER_BUILDINGS)

    val sortedRoads = roads.sortedBy { it.roadClass.rank }
    VectorTileData(
      roads = sortedRoads,
      waters = waters,
      parks = parks,
      buildings = sortedBuildings,
    )
  }

  /**
   * Offline-first loader: returns cached surrounding vector cells immediately, and if the
   * center cell is missing on disk, fetches it from OpenStreetMap Overpass and saves it.
   */
  suspend fun fetchAround(
    context: Context,
    center: GeoPoint,
    ringRadius: Int = 1,
  ): VectorTileData = withContext(Dispatchers.IO) {
    val (cLat, cLon) = cellCoords(center)
    val centerData = loadCellFromMemoryOrDisk(context, cLat, cLon)
    if (centerData == null) {
      downloadCell(context, cLat, cLon, skipIfExists = true)
    }
    loadCachedAround(context, center, ringRadius)
  }

  /** Batch downloads a square grid of OSM 2.5D vector cells for offline navigation. */
  suspend fun downloadPreset(
    context: Context,
    preset: OfflineVectorPreset,
    centerFallback: GeoPoint,
    onProgress: (VectorDownloadProgress) -> Unit,
  ): VectorDownloadProgress = withContext(Dispatchers.IO) {
    val targetCenter = preset.center ?: centerFallback
    val (cLat, cLon) = cellCoords(targetCenter)
    val cells = ArrayList<Pair<Int, Int>>()
    for (dy in -preset.gridRadius..preset.gridRadius) {
      for (dx in -preset.gridRadius..preset.gridRadius) {
        cells.add((cLat + dy) to (cLon + dx))
      }
    }
    // Center cell first so the area right under the vehicle is ready immediately
    cells.sortBy { (gLat, gLon) ->
      val dLat = gLat - cLat
      val dLon = gLon - cLon
      dLat * dLat + dLon * dLon
    }

    var done = 0
    var skipped = 0
    var failed = 0
    onProgress(
      VectorDownloadProgress(
        active = true,
        label = preset.label,
        done = 0,
        total = cells.size,
      )
    )

    for ((gLat, gLon) in cells) {
      currentCoroutineContext().ensureActive()
      val key = cellKey(gLat, gLon)
      val disk = cellFile(context, key)
      if (disk.exists() && disk.length() > 32L) {
        skipped++
        done++
      } else {
        val ok = downloadCell(context, gLat, gLon, skipIfExists = false)
        if (!ok) failed++
        done++
        if (done < cells.size) delay(350L) // Polite spacing for public Overpass servers
      }
      onProgress(
        VectorDownloadProgress(
          active = done < cells.size,
          label = preset.label,
          done = done,
          total = cells.size,
          skipped = skipped,
          failed = failed,
        )
      )
    }

    VectorDownloadProgress(
      active = false,
      label = preset.label,
      done = done,
      total = cells.size,
      skipped = skipped,
      failed = failed,
    )
  }

  private fun loadCellFromMemoryOrDisk(context: Context, gLat: Int, gLon: Int): VectorTileData? {
    val key = cellKey(gLat, gLon)
    synchronized(memCache) { memCache.get(key) }?.let { return it }
    val disk = cellFile(context, key)
    if (!disk.exists() || disk.length() < 16L) return null
    val parsed = runCatching { parseOverpassCell(disk.readText()) }.getOrNull()
    if (parsed != null) {
      synchronized(memCache) { memCache.put(key, parsed) }
      return parsed
    }
    runCatching { disk.delete() }
    return null
  }

  private fun downloadCell(
    context: Context,
    gLat: Int,
    gLon: Int,
    skipIfExists: Boolean,
  ): Boolean {
    val key = cellKey(gLat, gLon)
    val disk = cellFile(context, key)
    if (skipIfExists && disk.exists() && disk.length() > 32L) return true

    // Slight overlap margin (0.0005 deg) prevents road/river hairline gaps between adjacent cells
    val pad = 0.0005
    val south = String.format(Locale.US, "%.5f", gLat * CELL_DEG - pad)
    val north = String.format(Locale.US, "%.5f", (gLat + 1) * CELL_DEG + pad)
    val west = String.format(Locale.US, "%.5f", gLon * CELL_DEG - pad)
    val east = String.format(Locale.US, "%.5f", (gLon + 1) * CELL_DEG + pad)

    val ql = buildString {
      append("[out:json][timeout:18];(")
      append("way[\"highway\"]($south,$west,$north,$east);")
      append("way[\"building\"]($south,$west,$north,$east);")
      append("way[\"natural\"=\"water\"]($south,$west,$north,$east);")
      append("way[\"waterway\"~\"river|canal|stream|riverbank\"]($south,$west,$north,$east);")
      append("way[\"leisure\"=\"park\"]($south,$west,$north,$east);")
      append(");out tags geom 950;")
    }
    val formBody = "data=" + URLEncoder.encode(ql, "UTF-8")

    for (endpoint in endpoints) {
      val raw = runCatching {
        val req = Request.Builder()
          .url(endpoint)
          .header("User-Agent", "CYDMapHUD/2.8 (Android Offline 2.5D Vector Map)")
          .post(formBody.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
          .build()
        client.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) return@runCatching null
          resp.body?.string()
        }
      }.getOrNull() ?: continue

      val parsed = runCatching { parseOverpassCell(raw) }.getOrNull() ?: continue
      runCatching {
        disk.parentFile?.mkdirs()
        disk.writeText(raw)
      }
      synchronized(memCache) { memCache.put(key, parsed) }
      return true
    }
    return false
  }

  private fun parseOverpassCell(raw: String): VectorTileData {
    val root = JSONObject(raw)
    val elements: JSONArray = root.optJSONArray("elements") ?: return VectorTileData()

    val roads = ArrayList<VectorRoad>()
    val waters = ArrayList<VectorWater>()
    val parks = ArrayList<VectorPark>()
    val buildings = ArrayList<BuildingFootprint>()

    for (i in 0 until elements.length()) {
      val el = elements.optJSONObject(i) ?: continue
      val tags = el.optJSONObject("tags") ?: continue
      val geom = el.optJSONArray("geometry") ?: continue
      if (geom.length() < 2) continue

      val highway = tags.optString("highway", "")
      if (highway.isNotBlank()) {
        val roadClass = classifyRoad(highway) ?: continue
        val pts = extractPoints(geom, dropClosingDuplicate = false)
        if (pts.size >= 2) {
          roads.add(
            VectorRoad(
              points = pts,
              roadClass = roadClass,
              name = tags.optString("name", "").trim(),
            )
          )
        }
        continue
      }

      if (tags.has("building")) {
        val pts = extractPoints(geom, dropClosingDuplicate = true)
        if (pts.size >= 3) {
          var sumLat = 0.0
          var sumLon = 0.0
          for (p in pts) {
            sumLat += p.lat
            sumLon += p.lon
          }
          buildings.add(
            BuildingFootprint(
              points = pts,
              heightMeters = parseBuildingHeight(tags),
              centroid = GeoPoint(sumLat / pts.size, sumLon / pts.size),
            )
          )
        }
        continue
      }

      val natural = tags.optString("natural", "")
      val waterway = tags.optString("waterway", "")
      if (natural == "water" || waterway == "riverbank") {
        val pts = extractPoints(geom, dropClosingDuplicate = true)
        if (pts.size >= 3) {
          waters.add(VectorWater(points = pts, isPolygon = true))
        }
        continue
      }
      if (waterway.isNotBlank()) {
        val pts = extractPoints(geom, dropClosingDuplicate = false)
        if (pts.size >= 2) {
          waters.add(VectorWater(points = pts, isPolygon = false))
        }
        continue
      }

      if (tags.optString("leisure", "") == "park") {
        val pts = extractPoints(geom, dropClosingDuplicate = true)
        if (pts.size >= 3) {
          parks.add(VectorPark(points = pts))
        }
      }
    }

    return VectorTileData(
      roads = roads.sortedBy { it.roadClass.rank },
      waters = waters,
      parks = parks,
      buildings = buildings,
    )
  }

  private fun extractPoints(geom: JSONArray, dropClosingDuplicate: Boolean): List<GeoPoint> {
    val rawCount = geom.length()
    if (rawCount < 2) return emptyList()
    val first = geom.getJSONObject(0)
    val last = geom.getJSONObject(rawCount - 1)
    val endIdx = if (dropClosingDuplicate && rawCount > 3 &&
      first.optDouble("lat") == last.optDouble("lat") &&
      first.optDouble("lon") == last.optDouble("lon")
    ) rawCount - 1 else rawCount
    val pts = ArrayList<GeoPoint>(endIdx)
    for (j in 0 until endIdx) {
      val g = geom.getJSONObject(j)
      pts.add(GeoPoint(g.optDouble("lat"), g.optDouble("lon")))
    }
    return pts
  }

  private fun classifyRoad(highway: String): VectorRoadClass? = when (highway.lowercase(Locale.US)) {
    "motorway", "motorway_link", "trunk", "trunk_link" -> VectorRoadClass.MOTORWAY
    "primary", "primary_link" -> VectorRoadClass.PRIMARY
    "secondary", "secondary_link", "tertiary", "tertiary_link" -> VectorRoadClass.SECONDARY
    "residential", "unclassified", "living_street", "road" -> VectorRoadClass.LOCAL
    "service", "track", "pedestrian" -> VectorRoadClass.SERVICE
    else -> null // skip tiny footways/steps/cycleways to keep 2.5D roads crisp and uncluttered
  }

  private fun parseBuildingHeight(tags: JSONObject): Float {
    val rawH = tags.optString("height", "")
    if (rawH.isNotBlank()) {
      val clean = rawH.lowercase(Locale.US)
        .replace("meters", "")
        .replace("meter", "")
        .replace("m", "")
        .trim()
      clean.toFloatOrNull()?.let { return it.coerceIn(3.5f, 180f) }
    }
    val rawLevels = tags.optString("building:levels", "")
    if (rawLevels.isNotBlank()) {
      rawLevels.trim().toFloatOrNull()?.let { return (it * 3.5f + 1.5f).coerceIn(3.5f, 180f) }
    }
    return when (tags.optString("building", "").lowercase(Locale.US)) {
      "skyscraper", "tower" -> 42f
      "apartments", "commercial", "hotel", "office" -> 22f
      "hospital", "university", "school", "retail", "mall" -> 14f
      "warehouse", "industrial" -> 8.5f
      "house", "residential" -> 7.5f
      else -> 10.5f
    }
  }

  suspend fun getCacheStats(context: Context): VectorCacheStats = withContext(Dispatchers.IO) {
    val root = File(context.filesDir, DIR_NAME)
    if (!root.exists()) return@withContext VectorCacheStats()
    var cells = 0
    var buildings = 0
    var roads = 0
    var bytes = 0L
    root.listFiles()?.forEach { f ->
      if (f.isFile && f.name.endsWith(".json")) {
        cells++
        bytes += f.length()
        val parsed = runCatching { parseOverpassCell(f.readText()) }.getOrNull()
        if (parsed != null) {
          buildings += parsed.buildings.size
          roads += parsed.roads.size
        }
      }
    }
    VectorCacheStats(
      cellCount = cells,
      buildingCount = buildings,
      roadCount = roads,
      sizeBytes = bytes,
    )
  }

  suspend fun clearCache(context: Context) = withContext(Dispatchers.IO) {
    synchronized(memCache) { memCache.evictAll() }
    val root = File(context.filesDir, DIR_NAME)
    if (root.exists()) root.deleteRecursively()
  }
}
