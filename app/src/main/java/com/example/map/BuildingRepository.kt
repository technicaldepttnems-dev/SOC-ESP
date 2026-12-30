package com.example.map

import android.content.Context
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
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

/** Real OpenStreetMap building footprint with estimated height (meters) for 3D extrusion. */
data class BuildingFootprint(
  val points: List<GeoPoint>,
  val heightMeters: Float,
  val centroid: GeoPoint,
)

/**
 * Fetches real 3D building footprints from the public OpenStreetMap Overpass API
 * with persistent on-disk JSON caching so revisited areas render 3D buildings offline.
 */
object BuildingRepository {
  private val client = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(16, TimeUnit.SECONDS)
    .build()

  private val endpoints = listOf(
    "https://overpass-api.de/api/interpreter",
    "https://overpass.kumi.systems/api/interpreter",
  )

  private val memCache = object : LruCache<String, List<BuildingFootprint>>(16) {}

  // Snap viewport center to ~450 m grid cells so panning slightly reuses cached buildings
  fun cellKey(center: GeoPoint): String {
    val gLat = floor(center.lat / 0.004).toInt()
    val gLon = floor(center.lon / 0.004).toInt()
    return "${gLat}_${gLon}"
  }

  private fun cacheFile(context: Context, key: String): File =
    File(context.filesDir, "offline_buildings/$key.json")

  suspend fun fetchBuildingsAround(
    context: Context,
    center: GeoPoint,
    maxBuildings: Int = 140,
  ): List<BuildingFootprint> = withContext(Dispatchers.IO) {
    val key = cellKey(center)
    synchronized(memCache) { memCache.get(key) }?.let { return@withContext it }

    val disk = cacheFile(context, key)
    if (disk.exists() && disk.length() > 8L) {
      val cached = runCatching { parseOverpassJson(disk.readText(), center, maxBuildings) }.getOrNull()
      if (cached != null) {
        synchronized(memCache) { memCache.put(key, cached) }
        return@withContext cached
      }
      runCatching { disk.delete() }
    }

    // Query bounding box ~650 m around cell center
    val cellLat = floor(center.lat / 0.004) * 0.004 + 0.002
    val cellLon = floor(center.lon / 0.004) * 0.004 + 0.002
    val south = String.format(Locale.US, "%.5f", cellLat - 0.0032)
    val north = String.format(Locale.US, "%.5f", cellLat + 0.0032)
    val west = String.format(Locale.US, "%.5f", cellLon - 0.0032)
    val east = String.format(Locale.US, "%.5f", cellLon + 0.0032)
    val ql = "[out:json][timeout:12];way[\"building\"]($south,$west,$north,$east);out tags geom 180;"
    val formBody = "data=" + URLEncoder.encode(ql, "UTF-8")

    for (endpoint in endpoints) {
      val raw = runCatching {
        val req = Request.Builder()
          .url(endpoint)
          .header("User-Agent", "CYDMapHUD/2.5 (Android 3D Building Preview)")
          .post(formBody.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
          .build()
        client.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) return@runCatching null
          resp.body?.string()
        }
      }.getOrNull() ?: continue

      val parsed = runCatching { parseOverpassJson(raw, center, maxBuildings) }.getOrNull()
      if (parsed != null) {
        runCatching {
          disk.parentFile?.mkdirs()
          disk.writeText(raw)
        }
        synchronized(memCache) { memCache.put(key, parsed) }
        return@withContext parsed
      }
    }
    emptyList()
  }

  private fun parseOverpassJson(
    raw: String,
    center: GeoPoint,
    maxBuildings: Int,
  ): List<BuildingFootprint> {
    val root = JSONObject(raw)
    val elements: JSONArray = root.optJSONArray("elements") ?: return emptyList()
    val list = ArrayList<BuildingFootprint>()
    for (i in 0 until elements.length()) {
      val el = elements.optJSONObject(i) ?: continue
      val geom = el.optJSONArray("geometry") ?: continue
      if (geom.length() < 3) continue
      val pts = ArrayList<GeoPoint>(geom.length())
      var sumLat = 0.0
      var sumLon = 0.0
      // Drop closing duplicate vertex if present
      val rawCount = geom.length()
      val first = geom.getJSONObject(0)
      val last = geom.getJSONObject(rawCount - 1)
      val endIdx = if (rawCount > 3 &&
        first.optDouble("lat") == last.optDouble("lat") &&
        first.optDouble("lon") == last.optDouble("lon")
      ) rawCount - 1 else rawCount
      if (endIdx < 3) continue

      for (j in 0 until endIdx) {
        val g = geom.getJSONObject(j)
        val lat = g.optDouble("lat")
        val lon = g.optDouble("lon")
        pts.add(GeoPoint(lat, lon))
        sumLat += lat
        sumLon += lon
      }
      val tags = el.optJSONObject("tags")
      val height = parseHeightMeters(tags)
      list.add(
        BuildingFootprint(
          points = pts,
          heightMeters = height,
          centroid = GeoPoint(sumLat / endIdx, sumLon / endIdx),
        )
      )
    }
    return list
      .sortedBy { WebMercator.haversineMeters(center, it.centroid) }
      .take(maxBuildings)
  }

  private fun parseHeightMeters(tags: JSONObject?): Float {
    if (tags == null) return 9.5f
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
    // Slight deterministic height variation by building class so skyline reads naturally
    return when (tags.optString("building", "").lowercase(Locale.US)) {
      "skyscraper", "tower" -> 42f
      "apartments", "commercial", "hotel", "office" -> 22f
      "hospital", "university", "school", "retail", "mall" -> 14f
      "warehouse", "industrial" -> 8.5f
      "house", "residential" -> 7.5f
      else -> 10.5f
    }
  }

  suspend fun clearCache(context: Context) = withContext(Dispatchers.IO) {
    synchronized(memCache) { memCache.evictAll() }
    val root = File(context.filesDir, "offline_buildings")
    if (root.exists()) root.deleteRecursively()
  }
}
