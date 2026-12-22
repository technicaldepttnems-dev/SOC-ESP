package com.example.hardware

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class WifiPingResult(
  val ok: Boolean,
  val latencyMs: Long = 0L,
  val statusJson: String = "",
  val error: String? = null,
)

class Esp32WifiClient {
  private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
  private val httpClient = OkHttpClient.Builder()
    .connectTimeout(2500, TimeUnit.MILLISECONDS)
    .readTimeout(2500, TimeUnit.MILLISECONDS)
    .writeTimeout(2500, TimeUnit.MILLISECONDS)
    .build()

  suspend fun pingStatus(ip: String, port: Int): WifiPingResult = withContext(Dispatchers.IO) {
    val start = System.currentTimeMillis()
    val url = "http://${ip.trim()}:$port/api/status"
    try {
      val req = Request.Builder().url(url).get().build()
      httpClient.newCall(req).execute().use { res ->
        val elapsed = System.currentTimeMillis() - start
        val body = res.body?.string().orEmpty()
        if (res.isSuccessful) {
          WifiPingResult(ok = true, latencyMs = elapsed, statusJson = body)
        } else {
          WifiPingResult(ok = false, latencyMs = elapsed, error = "HTTP ${res.code}")
        }
      }
    } catch (e: Exception) {
      WifiPingResult(ok = false, error = e.message ?: "Không phản hồi từ $ip")
    }
  }

  suspend fun postHudJson(ip: String, port: Int, json: String): Boolean = withContext(Dispatchers.IO) {
    val url = "http://${ip.trim()}:$port/api/hud"
    try {
      val req = Request.Builder()
        .url(url)
        .post(json.toRequestBody(jsonMediaType))
        .build()
      httpClient.newCall(req).execute().use { it.isSuccessful }
    } catch (_: Exception) {
      false
    }
  }

  suspend fun configureWifiSta(ip: String, port: Int, ssid: String, password: String): Boolean = withContext(Dispatchers.IO) {
    val url = "http://${ip.trim()}:$port/api/wifi"
    val body = org.json.JSONObject().apply {
      put("ssid", ssid)
      put("pass", password)
    }.toString()
    try {
      val req = Request.Builder()
        .url(url)
        .post(body.toRequestBody(jsonMediaType))
        .build()
      httpClient.newCall(req).execute().use { it.isSuccessful }
    } catch (_: Exception) {
      false
    }
  }
}
