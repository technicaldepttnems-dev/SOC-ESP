package com.example.hardware

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Lightweight LAN HTTP client that pushes 320x240 JPEG frames directly to the
 * ESP32-2432S028 over the phone's Mobile Hotspot (e.g. 192.168.43.x / 10.x.x.x).
 * Uses default socket routing (no WifiNetwork binding) because Android's own
 * Hotspot AP interface serves the ESP32 directly even while 4G/5G stays active.
 */
class EspWifiMapClient {
  private val jpegMediaType = "image/jpeg".toMediaType()
  private val httpClient = OkHttpClient.Builder()
    .connectTimeout(1600, TimeUnit.MILLISECONDS)
    .writeTimeout(2200, TimeUnit.MILLISECONDS)
    .readTimeout(2200, TimeUnit.MILLISECONDS)
    .retryOnConnectionFailure(false)
    .build()

  suspend fun postJpegFrame(espIp: String, jpegBytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
    val cleanIp = espIp.trim()
    if (cleanIp.isEmpty() || jpegBytes.size < 200) return@withContext false

    val url = "http://$cleanIp/api/map_frame"
    val body = okhttp3.MultipartBody.Builder()
      .setType(okhttp3.MultipartBody.FORM)
      .addFormDataPart(
        name = "frame",
        filename = "frame.jpg",
        body = jpegBytes.toRequestBody(jpegMediaType),
      )
      .build()

    runCatching {
      val req = Request.Builder()
        .url(url)
        .post(body)
        .build()
      httpClient.newCall(req).execute().use { resp ->
        resp.isSuccessful
      }
    }.getOrDefault(false)
  }
}
