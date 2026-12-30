package com.example.map

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit

data class PlaceSearchResult(
  val name: String,
  val subtitle: String,
  val point: GeoPoint,
)

/**
 * Vietnamese-first destination search (Nominatim VN + Photon merged with diacritic-insensitive
 * ranking), plus silent Google Maps link / short-link (maps.app.goo.gl) coordinate resolver.
 * Never opens the external Google Maps app.
 */
object MapSearchRepository {
  private val client = OkHttpClient.Builder()
    .followRedirects(true)
    .followSslRedirects(true)
    .connectTimeout(8, TimeUnit.SECONDS)
    .readTimeout(10, TimeUnit.SECONDS)
    .build()

  private val httpUrlRegex = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
  private val dataCoordsRegex = Regex("""!3d(-?\d{1,2}\.\d{3,})!4d(-?\d{1,3}\.\d{3,})""")
  private val atCoordsRegex = Regex("""@(-?\d{1,2}\.\d{3,}),(-?\d{1,3}\.\d{3,})""")
  private val queryCoordsRegex = Regex("""[?&](?:q|query|ll|destination|daddr)=(-?\d{1,2}\.\d{3,})(?:,|%2C|\s+)(-?\d{1,3}\.\d{3,})""", RegexOption.IGNORE_CASE)
  private val bareCoordsRegex = Regex("""(-?\d{1,2}\.\d{3,})\s*[,;\s]\s*(-?\d{1,3}\.\d{3,})""")
  private val placePathRegex = Regex("""/maps/place/([^/?#]+)""", RegexOption.IGNORE_CASE)

  private fun foldVi(input: String): String {
    val replaced = input.replace('đ', 'd').replace('Đ', 'D')
    val nfd = Normalizer.normalize(replaced, Normalizer.Form.NFD)
    return nfd.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").lowercase(Locale.US).trim()
  }

  suspend fun searchPlaces(
    query: String,
    biasCenter: GeoPoint,
  ): List<PlaceSearchResult> = withContext(Dispatchers.IO) {
    val trimmed = query.trim()
    if (trimmed.length < 2) return@withContext emptyList()

    // 1. Direct coordinates or pasted Google Maps link (including short maps.app.goo.gl links)
    resolveGoogleMapsInput(trimmed, biasCenter)?.let { resolved ->
      return@withContext listOf(resolved)
    }

    // 2. Query BOTH Nominatim (strong Vietnamese diacritics & addressdetails) and Photon (fast fuzzy autocomplete)
    val (nominatim, photon) = coroutineScope {
      val nJob = async { queryNominatim(trimmed) }
      val pJob = async { queryPhoton(trimmed, biasCenter) }
      nJob.await() to pJob.await()
    }

    // Merge unique results & rank Vietnamese exact/folded matches + nearby distance first
    val qFolded = foldVi(trimmed)
    val merged = ArrayList<PlaceSearchResult>()
    for (item in (nominatim + photon)) {
      val dup = merged.any {
        WebMercator.haversineMeters(it.point, item.point) < 40.0 &&
          foldVi(it.name) == foldVi(item.name)
      }
      if (!dup) merged.add(item)
    }

    merged.sortedByDescending { item ->
      val nameFold = foldVi(item.name)
      val subFold = foldVi(item.subtitle)
      val matchScore = when {
        nameFold == qFolded -> 100.0
        nameFold.startsWith(qFolded) -> 80.0
        nameFold.contains(qFolded) -> 60.0
        subFold.contains(qFolded) -> 35.0
        else -> 10.0
      }
      val distKm = WebMercator.haversineMeters(biasCenter, item.point) / 1000.0
      val proximityBonus = (20.0 - distKm.coerceAtMost(20.0)) * 0.8
      matchScore + proximityBonus
    }.take(7)
  }

  /**
   * Extracts exact coordinates & readable name from a pasted Google Maps link,
   * short link (follows redirects silently), or plain lat,lon pair.
   */
  suspend fun resolveGoogleMapsInput(
    rawInput: String,
    biasCenter: GeoPoint,
  ): PlaceSearchResult? = withContext(Dispatchers.IO) {
    val trimmed = rawInput.trim()

    extractCoordsFromUrlOrText(trimmed)?.let { (pt, label) ->
      return@withContext PlaceSearchResult(
        name = label ?: "Điểm đến từ Google Maps",
        subtitle = String.format(Locale.US, "%.5f, %.5f", pt.lat, pt.lon),
        point = pt,
      )
    }

    val urlMatch = httpUrlRegex.find(trimmed)?.value ?: return@withContext null
    val finalUrl = resolveRedirectUrl(urlMatch) ?: urlMatch
    extractCoordsFromUrlOrText(finalUrl)?.let { (pt, label) ->
      return@withContext PlaceSearchResult(
        name = label ?: "Điểm đến từ Google Maps",
        subtitle = String.format(Locale.US, "%.5f, %.5f", pt.lat, pt.lon),
        point = pt,
      )
    }

    extractPlaceNameFromUrl(finalUrl)?.let { name ->
      val hits = queryNominatim(name).ifEmpty { queryPhoton(name, biasCenter) }
      if (hits.isNotEmpty()) return@withContext hits.first()
    }
    null
  }

  private fun resolveRedirectUrl(url: String): String? = runCatching {
    val req = Request.Builder()
      .url(url)
      .header("User-Agent", "Mozilla/5.0 (Android) CYDMapHUD/2.5")
      .get()
      .build()
    client.newCall(req).execute().use { resp ->
      resp.request.url.toString()
    }
  }.getOrNull()

  private fun extractCoordsFromUrlOrText(input: String): Pair<GeoPoint, String?>? {
    val decoded = runCatching { URLDecoder.decode(input, "UTF-8") }.getOrDefault(input)
    val label = extractPlaceNameFromUrl(decoded)

    val match = dataCoordsRegex.find(decoded)
      ?: queryCoordsRegex.find(decoded)
      ?: atCoordsRegex.find(decoded)
      ?: if (!decoded.startsWith("http", ignoreCase = true)) bareCoordsRegex.find(decoded) else null

    if (match != null) {
      val lat = match.groupValues[1].toDoubleOrNull() ?: return null
      val lon = match.groupValues[2].toDoubleOrNull() ?: return null
      if (lat in -90.0..90.0 && lon in -180.0..180.0) {
        return GeoPoint(lat, lon) to label
      }
    }
    return null
  }

  private fun extractPlaceNameFromUrl(url: String): String? {
    val raw = placePathRegex.find(url)?.groupValues?.get(1) ?: return null
    val clean = runCatching { URLDecoder.decode(raw, "UTF-8") }
      .getOrDefault(raw)
      .replace('+', ' ')
      .trim()
    return clean.takeIf { it.length >= 2 }
  }

  private fun queryPhoton(query: String, bias: GeoPoint): List<PlaceSearchResult> {
    val enc = URLEncoder.encode(query, "UTF-8")
    val url = "https://photon.komoot.io/api/?q=$enc&limit=8&lat=${bias.lat}&lon=${bias.lon}"
    return runCatching {
      val req = Request.Builder()
        .url(url)
        .header("User-Agent", "CYDMapHUD/2.5 (Android Vietnam destination search)")
        .build()
      client.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return@runCatching emptyList()
        val body = resp.body?.string() ?: return@runCatching emptyList()
        val features = JSONObject(body).optJSONArray("features") ?: return@runCatching emptyList()
        val out = ArrayList<PlaceSearchResult>()
        for (i in 0 until features.length()) {
          val f = features.optJSONObject(i) ?: continue
          val geom = f.optJSONObject("geometry") ?: continue
          val coords = geom.optJSONArray("coordinates") ?: continue
          if (coords.length() < 2) continue
          val lon = coords.optDouble(0)
          val lat = coords.optDouble(1)
          val props = f.optJSONObject("properties") ?: continue
          val country = props.optString("countrycode", "").uppercase(Locale.US)
          if (country.isNotBlank() && country != "VN") continue
          val name = props.optString("name").ifBlank {
            listOfNotNull(
              props.optString("housenumber").takeIf { it.isNotBlank() },
              props.optString("street").takeIf { it.isNotBlank() },
            ).joinToString(" ")
          }.ifBlank { continue }
          val subtitle = listOf(
            props.optString("street"),
            props.optString("district"),
            props.optString("city").ifBlank { props.optString("state") },
          ).filter { it.isNotBlank() && !it.equals(name, ignoreCase = true) }
            .distinct()
            .joinToString(", ")
          out.add(PlaceSearchResult(name = name, subtitle = subtitle.ifBlank { "Việt Nam" }, point = GeoPoint(lat, lon)))
        }
        out
      }
    }.getOrDefault(emptyList())
  }

  private fun queryNominatim(query: String): List<PlaceSearchResult> {
    val enc = URLEncoder.encode(query, "UTF-8")
    val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&countrycodes=vn&accept-language=vi&addressdetails=1&limit=7&q=$enc"
    return runCatching {
      val req = Request.Builder()
        .url(url)
        .header("User-Agent", "CYDMapHUD/2.5 (Android Vietnam destination search)")
        .build()
      client.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return@runCatching emptyList()
        val body = resp.body?.string() ?: return@runCatching emptyList()
        val arr = JSONArray(body)
        val out = ArrayList<PlaceSearchResult>(arr.length())
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val lat = obj.optString("lat").toDoubleOrNull() ?: continue
          val lon = obj.optString("lon").toDoubleOrNull() ?: continue
          val display = obj.optString("display_name")
          val title = obj.optString("name").ifBlank { display.substringBefore(",").trim() }
          val addr = obj.optJSONObject("address")
          val subtitle = if (addr != null) {
            listOf(
              addr.optString("road"),
              addr.optString("suburb").ifBlank { addr.optString("quarter") },
              addr.optString("city_district").ifBlank { addr.optString("county") },
              addr.optString("city").ifBlank { addr.optString("state") },
            ).filter { it.isNotBlank() && !it.equals(title, ignoreCase = true) }
              .distinct()
              .joinToString(", ")
          } else {
            display.substringAfter(",", "").trim()
          }
          out.add(PlaceSearchResult(name = title, subtitle = subtitle.ifBlank { "Việt Nam" }, point = GeoPoint(lat, lon)))
        }
        out
      }
    }.getOrDefault(emptyList())
  }
}
