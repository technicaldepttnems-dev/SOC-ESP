package com.example.hardware

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class EspWifiMapStatus(
  val ip: String,
  val frames: Int,
  val heapBytes: Int,
  val bufCapBytes: Int,
  val rssiDbm: Int,
  val err: String,
)

sealed class EspWifiPostResult {
  data object Ok : EspWifiPostResult()
  data class HttpError(val code: Int, val err: String) : EspWifiPostResult()
  data class NetworkError(val message: String) : EspWifiPostResult()
}

/**
 * Lightweight LAN HTTP client that pushes compact 320x240 JPEG frames directly to
 * ESP32-2432S028 over the phone's Mobile Hotspot (e.g. 192.168.43.x / 10.x.x.x).
 *
 * Key stability fixes for ESP32 Arduino WebServer + BLE coexistence:
 * - Forces HTTP/1.1 + Connection: close + zero-idle ConnectionPool so OkHttp NEVER
 *   reuses a dead half-closed keep-alive socket (the #1 cause of 2-second freezes!).
 * - Uses default socket routing so Android's Hotspot AP reaches ESP32 LAN IP while
 *   4G/5G stays active for map tiles and OSRM routing.
 */
class EspWifiMapClient {
  private val jpegMediaType = "image/jpeg".toMediaType()
  private val httpClient = OkHttpClient.Builder()
    .protocols(listOf(Protocol.HTTP_1_1))
    .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
    .connectTimeout(2500, TimeUnit.MILLISECONDS)
    .writeTimeout(3500, TimeUnit.MILLISECONDS)
    .readTimeout(3500, TimeUnit.MILLISECONDS)
    .callTimeout(5000, TimeUnit.MILLISECONDS)
    .retryOnConnectionFailure(false)
    .build()

  suspend fun postJpegFrame(espIp: String, jpegBytes: ByteArray): EspWifiPostResult =
    withContext(Dispatchers.IO) {
      val cleanIp = espIp.trim()
      if (cleanIp.isEmpty() || jpegBytes.size < 200) {
        return@withContext EspWifiPostResult.NetworkError("Thiếu IP ESP32")
      }

      val url = "http://$cleanIp/api/map_frame"
      val body = MultipartBody.Builder()
        .setType(MultipartBody.FORM)
        .addFormDataPart(
          name = "frame",
          filename = "frame.jpg",
          body = jpegBytes.toRequestBody(jpegMediaType),
        )
        .build()

      try {
        val req = Request.Builder()
          .url(url)
          .header("Connection", "close")
          .post(body)
          .build()
        httpClient.newCall(req).execute().use { resp ->
          if (resp.isSuccessful) {
            EspWifiPostResult.Ok
          } else {
            val text = resp.body?.string().orEmpty()
            val errCode = runCatching { JSONObject(text).optString("err") }.getOrDefault("")
            EspWifiPostResult.HttpError(resp.code, errCode)
          }
        }
      } catch (e: Exception) {
        EspWifiPostResult.NetworkError(e.message ?: "Hết thời gian chờ")
      }
    }

  suspend fun probeStatus(espIp: String): EspWifiMapStatus? = withContext(Dispatchers.IO) {
    val cleanIp = espIp.trim()
    if (cleanIp.isEmpty()) return@withContext null
    val url = "http://$cleanIp/api/map_status"
    runCatching {
      val req = Request.Builder()
        .url(url)
        .header("Connection", "close")
        .get()
        .build()
      httpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return@use null
        val obj = JSONObject(resp.body?.string().orEmpty())
        EspWifiMapStatus(
          ip = obj.optString("ip", cleanIp),
          frames = obj.optInt("frames", 0),
          heapBytes = obj.optInt("heap", 0),
          bufCapBytes = obj.optInt("bufCap", 0),
          rssiDbm = obj.optInt("rssi", 0),
          err = obj.optString("err", ""),
        )
      }
    }.getOrNull()
  }
}
