package com.example.data

import android.content.Intent
import android.net.Uri
import com.example.model.DestinationTarget
import java.text.Normalizer
import java.util.regex.Pattern

object GoogleMapsShareParser {
  private val COORD_PATTERN = Pattern.compile("(-?\\d{1,2}\\.\\d{3,})\\s*,\\s*(-?\\d{1,3}\\.\\d{3,})")

  fun parseIntent(intent: Intent?): DestinationTarget? {
    if (intent == null) return null
    return when (intent.action) {
      Intent.ACTION_VIEW -> parseGeoUri(intent.data)
      Intent.ACTION_SEND -> {
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
          ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
          ?: return null
        parseSharedText(text)
      }
      else -> null
    }
  }

  private fun parseGeoUri(uri: Uri?): DestinationTarget? {
    uri ?: return null
    val raw = uri.toString()
    val schemePart = uri.schemeSpecificPart ?: return null
    val queryLabel = runCatching { uri.getQueryParameter("q") }.getOrNull()
    val matcher = COORD_PATTERN.matcher(schemePart)
    val lat: Double?
    val lng: Double?
    if (matcher.find()) {
      lat = matcher.group(1)?.toDoubleOrNull()
      lng = matcher.group(2)?.toDoubleOrNull()
    } else {
      lat = null
      lng = null
    }
    val label = when {
      !queryLabel.isNullOrBlank() -> queryLabel.substringAfter("(").substringBefore(")").trim()
      lat != null && lng != null -> String.format(java.util.Locale.US, "%.4f, %.4f", lat, lng)
      else -> schemePart.take(40)
    }
    return DestinationTarget(label = label.ifBlank { "Điểm đến Google Maps" }, latitude = lat, longitude = lng, rawSource = raw)
  }

  fun parseSharedText(rawText: String): DestinationTarget {
    val clean = rawText.trim()
    val matcher = COORD_PATTERN.matcher(clean)
    val lat: Double?
    val lng: Double?
    if (matcher.find()) {
      lat = matcher.group(1)?.toDoubleOrNull()
      lng = matcher.group(2)?.toDoubleOrNull()
    } else {
      lat = null
      lng = null
    }

    val firstLine = clean
      .lineSequence()
      .map { it.trim() }
      .firstOrNull { it.isNotEmpty() && !it.startsWith("http", ignoreCase = true) }
      ?.replace(Regex("^(Dropped pin|Ghim đã thả)\\s*", RegexOption.IGNORE_CASE), "")
      ?.take(48)

    val label = when {
      !firstLine.isNullOrBlank() -> firstLine
      lat != null && lng != null -> String.format(java.util.Locale.US, "%.4f, %.4f", lat, lng)
      else -> clean.substringBefore("https://").trim().ifBlank { "Liên kết Google Maps" }.take(40)
    }
    return DestinationTarget(label = label, latitude = lat, longitude = lng, rawSource = clean)
  }

  fun buildGoogleMapsLaunchUri(target: DestinationTarget): Uri {
    return if (target.latitude != null && target.longitude != null) {
      Uri.parse("google.navigation:q=${target.latitude},${target.longitude}")
    } else {
      Uri.parse("https://www.google.com/maps/search/?api=1&query=${Uri.encode(target.label)}")
    }
  }

  fun toAsciiHud(input: String): String {
    val replaced = input
      .replace('đ', 'd')
      .replace('Đ', 'D')
    val normalized = Normalizer.normalize(replaced, Normalizer.Form.NFD)
    return normalized
      .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
      .replace(Regex("[^\\x20-\\x7E]"), "")
      .trim()
      .ifBlank { "CYD MapHUD" }
  }
}
