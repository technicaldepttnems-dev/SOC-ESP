package com.example.hardware

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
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

class Esp32WifiClient(private val context: Context) {
  private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
  private val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

  private val baseClient = OkHttpClient.Builder()
    .connectTimeout(3000, TimeUnit.MILLISECONDS)
    .readTimeout(3000, TimeUnit.MILLISECONDS)
    .writeTimeout(3000, TimeUnit.MILLISECONDS)
    .build()

  /**
   * On Android 10+, when connected to the ESP32 SoftAP ("CYD-MapHUD", no Internet),
   * Android routes HTTP traffic through mobile data unless we explicitly use the
   * active TRANSPORT_WIFI Network socketFactory.
   */
  private fun clientForHost(host: String): OkHttpClient {
    val isPrivateLan = host.startsWith("192.168.") || host.startsWith("10.") || host.startsWith("172.")
    val wifiNetwork = findActiveWifiNetwork()
    return if (isPrivateLan && wifiNetwork != null) {
      baseClient.newBuilder()
        .socketFactory(wifiNetwork.socketFactory)
        .build()
    } else {
      baseClient
    }
  }

  @Suppress("DEPRECATION")
  private fun findActiveWifiNetwork(): Network? {
    val cm = connectivityManager ?: return null
    return cm.allNetworks.firstOrNull { net ->
      cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }
  }

  suspend fun pingStatus(ip: String, port: Int): WifiPingResult = withContext(Dispatchers.IO) {
    val cleanIp = ip.trim()
    val start = System.currentTimeMillis()
    val url = "http://$cleanIp:$port/api/status"
    try {
      val req = Request.Builder().url(url).get().build()
      clientForHost(cleanIp).newCall(req).execute().use { res ->
        val elapsed = System.currentTimeMillis() - start
        val body = res.body?.string().orEmpty()
        if (res.isSuccessful) {
          WifiPingResult(ok = true, latencyMs = elapsed, statusJson = body)
        } else {
          WifiPingResult(ok = false, latencyMs = elapsed, error = "HTTP ${res.code}")
        }
      }
    } catch (e: Exception) {
      WifiPingResult(
        ok = false,
        error = "Không nối được $cleanIp (hãy nối Wi-Fi CYD-MapHUD hoặc cùng mạng 2.4GHz): ${e.message ?: "timeout"}",
      )
    }
  }

  suspend fun postHudJson(ip: String, port: Int, json: String): Boolean = withContext(Dispatchers.IO) {
    val cleanIp = ip.trim()
    val url = "http://$cleanIp:$port/api/hud"
    try {
      val req = Request.Builder()
        .url(url)
        .post(json.toRequestBody(jsonMediaType))
        .build()
      clientForHost(cleanIp).newCall(req).execute().use { it.isSuccessful }
    } catch (_: Exception) {
      false
    }
  }

  suspend fun configureWifiSta(ip: String, port: Int, ssid: String, password: String): Boolean = withContext(Dispatchers.IO) {
    val cleanIp = ip.trim()
    val url = "http://$cleanIp:$port/api/wifi"
    val body = org.json.JSONObject().apply {
      put("ssid", ssid)
      put("pass", password)
    }.toString()
    try {
      val req = Request.Builder()
        .url(url)
        .post(body.toRequestBody(jsonMediaType))
        .build()
      clientForHost(cleanIp).newCall(req).execute().use { it.isSuccessful }
    } catch (_: Exception) {
      false
    }
  }
}
