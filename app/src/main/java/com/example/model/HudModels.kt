package com.example.model

import androidx.compose.ui.graphics.Color
import org.json.JSONObject

enum class ManeuverType(val code: Int, val labelVi: String, val shortCode: String) {
  STRAIGHT(0, "Đi thẳng", "UP"),
  SLIGHT_LEFT(1, "Chếch trái", "SL"),
  LEFT(2, "Rẽ trái", "L"),
  SHARP_LEFT(3, "Rẽ gắt trái", "SHL"),
  SLIGHT_RIGHT(4, "Chếch phải", "SR"),
  RIGHT(5, "Rẽ phải", "R"),
  SHARP_RIGHT(6, "Rẽ gắt phải", "SHR"),
  UTURN(7, "Quay đầu", "UT"),
  ROUNDABOUT(8, "Vòng xuyến", "RB"),
  ARRIVE(9, "Đến nơi", "DST");

  companion object {
    fun fromCode(code: Int): ManeuverType = entries.firstOrNull { it.code == code } ?: STRAIGHT
  }
}

enum class HudThemePreset(
  val code: Int,
  val label: String,
  val bg: Color,
  val surface: Color,
  val surfaceAlt: Color,
  val border: Color,
  val primary: Color,
  val secondary: Color,
  val warning: Color,
  val danger: Color,
  val textMain: Color,
  val textMuted: Color,
) {
  OBSIDIAN_CYAN(
    code = 0,
    label = "Cyan",
    bg = Color(0xFF040912),
    surface = Color(0xFF0D1625),
    surfaceAlt = Color(0xFF162238),
    border = Color(0xFF203454),
    primary = Color(0xFF22D3EE),
    secondary = Color(0xFF10B981),
    warning = Color(0xFFF59E0B),
    danger = Color(0xFFFB7185),
    textMain = Color(0xFFF8FAFC),
    textMuted = Color(0xFF8CA0BC),
  ),
  EMERALD_MOTO(
    code = 1,
    label = "Emerald",
    bg = Color(0xFF030D09),
    surface = Color(0xFF0B1C14),
    surfaceAlt = Color(0xFF132D21),
    border = Color(0xFF1F4734),
    primary = Color(0xFF34D399),
    secondary = Color(0xFF22D3EE),
    warning = Color(0xFFFBBF24),
    danger = Color(0xFFFB7185),
    textMain = Color(0xFFF0FDF4),
    textMuted = Color(0xFF86B59C),
  ),
  AMBER_NIGHT(
    code = 2,
    label = "Amber",
    bg = Color(0xFF0D0702),
    surface = Color(0xFF1C1006),
    surfaceAlt = Color(0xFF2D1B0C),
    border = Color(0xFF4F2F14),
    primary = Color(0xFFFBBF24),
    secondary = Color(0xFFF97316),
    warning = Color(0xFFFB7185),
    danger = Color(0xFFEF4444),
    textMain = Color(0xFFFFF7ED),
    textMuted = Color(0xFFC0936A),
  ),
  DAYLIGHT_PRO(
    code = 3,
    label = "Day",
    bg = Color(0xFFEAF0F7),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFDFE8F3),
    border = Color(0xFFC0CFE2),
    primary = Color(0xFF0284C7),
    secondary = Color(0xFF059669),
    warning = Color(0xFFD97706),
    danger = Color(0xFFE11D48),
    textMain = Color(0xFF0A1424),
    textMuted = Color(0xFF4B607A),
  );

  companion object {
    fun fromCode(code: Int): HudThemePreset = entries.firstOrNull { it.code == code } ?: OBSIDIAN_CYAN
  }
}

enum class CydTouchPage {
  HUD,
  SETTINGS,
  BLE_PAIR,
  WIFI_SETUP,
  DISPLAY,
}

enum class HudLayoutMode(val code: Int, val label: String) {
  CLASSIC(0, "Classic"),
  REPINAV(1, "REPINAV"),
  MAP(2, "Map 2.5D");

  companion object {
    fun fromCode(code: Int): HudLayoutMode = entries.firstOrNull { it.code == code } ?: REPINAV
  }
}

enum class RepinavBgMode(val code: Int, val label: String, val swatch: Color) {
  WHITE(0, "Trắng", Color(0xFFFFFFFF)),
  CYAN_LIGHT(1, "Cyan nhạt", Color(0xFFDDF8FC)),
  CYAN_DARK(2, "Cyan đậm", Color(0xFF062C36));

  companion object {
    fun fromCode(code: Int): RepinavBgMode = entries.firstOrNull { it.code == code } ?: WHITE
  }
}

enum class TransportMode(val label: String) {
  BLE("BLE GATT"),
  WIFI("Wi-Fi HTTP"),
}

enum class CydHardwareVariant(val title: String, val driver: String, val usbLabel: String) {
  ILI9341_MICRO(
    title = "ESP32-2432S028 (Micro-USB)",
    driver = "ILI9341_2_DRIVER",
    usbLabel = "1 cổng Micro-USB • Phổ biến nhất",
  ),
  ST7789_DUAL(
    title = "ESP32-2432S028R (Dual-USB)",
    driver = "ST7789_DRIVER",
    usbLabel = "2 cổng (USB-C + Micro-USB)",
  ),
}

sealed interface EspConnectionState {
  data object Disconnected : EspConnectionState
  data object Scanning : EspConnectionState
  data class Connecting(val target: String) : EspConnectionState
  data class Connected(val name: String, val address: String, val transport: TransportMode, val rssi: Int? = null) : EspConnectionState
  data class Error(val message: String) : EspConnectionState
}

data class BleDeviceItem(
  val name: String,
  val address: String,
  val rssi: Int,
  val isMapHud: Boolean,
)

data class EspWifiScanItem(
  val ssid: String,
  val rssi: Int,
)

data class PacketLogEntry(
  val timestamp: String,
  val transport: String,
  val direction: String, // "TX" or "RX"
  val payload: String,
  val ok: Boolean,
)

data class DestinationTarget(
  val label: String,
  val latitude: Double? = null,
  val longitude: Double? = null,
  val rawSource: String = "",
)

data class GpsTelemetry(
  val hasFix: Boolean = false,
  val isTracking: Boolean = false,
  val latitude: Double? = null,
  val longitude: Double? = null,
  val speedKmh: Float = 0f,
  val headingDeg: Float = 0f,
  val accuracyMeters: Float? = null,
  val altitudeMeters: Double? = null,
  val sourceLabel: String = "Chưa có tín hiệu GPS",
)

enum class RoadSignType(val code: Int, val labelVi: String, val shortLabel: String) {
  NONE(0, "Không cảnh báo", "An toàn"),
  SPEED_CAM(1, "Camera tốc độ", "Cam TĐ"),
  RED_LIGHT_CAM(2, "Camera đèn đỏ", "Cam ĐĐ"),
  RESIDENTIAL_IN(3, "Vào khu dân cư", "Vào KDC"),
  RESIDENTIAL_OUT(4, "Hết khu dân cư", "Hết KDC"),
  NO_OVERTAKE(5, "Cấm vượt", "Cấm vượt"),
  END_NO_OVERTAKE(6, "Hết cấm vượt", "Hết CV"),
  SHARP_TURN(7, "Khúc cua gấp", "Cua gấp"),
  SCHOOL_ZONE(8, "Khu trường học", "Trường học"),
  END_SPEED_LIMIT(9, "Hết giới hạn tốc độ", "Hết GHTĐ"),
  END_ALL_RESTRICTIONS(10, "Hết mọi lệnh cấm", "Hết cấm"),
  NO_ENTRY(11, "Cấm đi ngược chiều", "Cấm vào"),
  NO_LEFT_TURN(12, "Cấm rẽ trái", "Cấm trái"),
  NO_RIGHT_TURN(13, "Cấm rẽ phải", "Cấm phải"),
  NO_UTURN(14, "Cấm quay đầu", "Cấm QĐ"),
  NO_PARKING(15, "Cấm đỗ xe", "Cấm đỗ");

  fun isCameraAlert(): Boolean = (this == SPEED_CAM || this == RED_LIGHT_CAM)

  companion object {
    fun fromCode(code: Int): RoadSignType = entries.firstOrNull { it.code == code } ?: NONE
  }
}

data class GofaSimBadge(
  val iconId: Int,
  val distanceMeters: Int = 0,
)

enum class VehicleMode(val code: Int, val label: String) {
  MOTORCYCLE(0, "Xe máy"),
  CAR(1, "Ô tô");

  /**
   * Quy đổi tốc độ tối đa GOFA (ô tô con) sang quy định xe mô tô / xe máy VN
   * (Thông tư 38/2024/TT-BGTVT):
   * - <= 70 km/h: giữ nguyên (30, 40, 50, 60, 70)
   * - 80 km/h (ngoài KDC, đường 2 chiều / 1 làn): giới hạn 60 km/h
   * - >= 90 km/h (ngoài KDC đường đôi / cao tốc): giới hạn tối đa 70 km/h
   */
  fun applySpeedLimit(gofaLimit: Int): Int {
    if (gofaLimit <= 0 || this == CAR) return gofaLimit
    return when {
      gofaLimit >= 90 -> 70
      gofaLimit >= 80 -> 60
      else -> gofaLimit
    }
  }

  companion object {
    fun fromCode(code: Int): VehicleMode = if (code == 1) CAR else MOTORCYCLE
  }
}

data class HudState(
  val maneuver: ManeuverType = ManeuverType.STRAIGHT,
  val distanceValue: Int = 0,
  val distanceUnit: String = "m",
  val distanceText: String = "",
  val distanceProgress: Float = 0f,
  val speedValue: Int = 0,
  val speedUnit: String = "km/h",
  val speedLimit: Int = 60,
  val rawSpeedLimit: Int = 60,
  val vehicleMode: VehicleMode = VehicleMode.MOTORCYCLE,
  val roadSign: RoadSignType = RoadSignType.NONE,
  val signDistanceMeters: Int = 0,
  val cameraAlert: RoadSignType = RoadSignType.NONE,
  val cameraDistanceMeters: Int = 0,
  val camIcon: Int = -1,
  val signIcon: Int = -1,
  val rightSigns: List<GofaSimBadge> = emptyList(),
  val leftCameras: List<GofaSimBadge> = emptyList(),
  val gofaSimActive: Boolean = false,
  val headingDeg: Float = 0f,
  val bearingDeg: Float = -1f,
  val streetLabel: String = "Chưa chọn điểm đến",
  val etaText: String = "--:--",
  val remainingText: String = "--",
  val gpsLive: Boolean = false,
  val themePreset: HudThemePreset = HudThemePreset.OBSIDIAN_CYAN,
  val brightness: Int = 88,
  val rotation: Int = 1, // 1 = 90° Landscape (320x240)
  val autoDimLdr: Boolean = false,
  val layoutMode: HudLayoutMode = HudLayoutMode.REPINAV,
  val voiceMuted: Boolean = false,
  val touchEnabled: Boolean = false,
  val repinavBg: RepinavBgMode = RepinavBgMode.WHITE,
  val clockText: String = "00:00",
  val bleEnabledOnCyd: Boolean = true,
  val wifiModeOnCyd: Int = 0,
  val cydIp: String = "BLE",
) {
  fun isLandscape(): Boolean = (rotation == 1 || rotation == 3)

  fun formattedDistanceVi(): String {
    if (distanceText.isNotBlank()) return distanceText.replace('.', ',')
    if (distanceValue <= 0) return "--"
    return "$distanceValue $distanceUnit"
  }

  fun toCompactJson(asciiStreet: String, streetUtf8: String = ""): String {
    return JSONObject().apply {
      put("t", "hud")
      put("m", maneuver.code)
      put("d", distanceValue)
      put("du", distanceUnit)
      if (distanceText.isNotBlank()) put("dt", distanceText.replace('.', ','))
      put("dp", String.format(java.util.Locale.US, "%.2f", distanceProgress.coerceIn(0f, 1f)).toDouble())
      put("s", speedValue)
      put("u", speedUnit)
      put("sl", speedLimit)
      put("sg", roadSign.code)
      put("sd", signDistanceMeters)
      put("cm", cameraAlert.code)
      put("cd", cameraDistanceMeters)
      put("ci", camIcon)
      put("si", signIcon)
      put("h", String.format(java.util.Locale.US, "%.1f", headingDeg).toDouble())
      put("b", String.format(java.util.Locale.US, "%.1f", bearingDeg).toDouble())
      put("st", asciiStreet.take(28))
      put("sv", streetUtf8.take(36))
      put("eta", etaText)
      put("rm", remainingText)
      put("gps", if (gpsLive) 1 else 0)
      put("th", themePreset.code)
      put("br", brightness)
      put("rt", rotation)
      put("ad", if (autoDimLdr) 1 else 0)
      put("ui", layoutMode.code)
      put("vm", if (voiceMuted) 1 else 0)
      put("tc", if (touchEnabled) 1 else 0)
      put("rb", repinavBg.code)
      put("vh", vehicleMode.code)
      put("cl", clockText)
    }.toString()
  }

  /** Payload sent over BLE UART to ESP32: Google Maps turn-by-turn + display settings only (GOFA owns speed/signs). */
  fun toNavOnlyJson(asciiStreet: String, streetUtf8: String = "", navActive: Boolean = true): String {
    return JSONObject().apply {
      put("t", "hud")
      put("nav", if (navActive) 1 else 0)
      put("m", maneuver.code)
      put("d", distanceValue)
      put("du", distanceUnit)
      if (distanceText.isNotBlank()) put("dt", distanceText.replace('.', ','))
      put("dp", String.format(java.util.Locale.US, "%.2f", distanceProgress.coerceIn(0f, 1f)).toDouble())
      put("h", String.format(java.util.Locale.US, "%.1f", headingDeg).toDouble())
      put("b", String.format(java.util.Locale.US, "%.1f", bearingDeg).toDouble())
      put("st", asciiStreet.take(28))
      put("sv", streetUtf8.take(36))
      put("eta", etaText)
      put("rm", remainingText)
      put("th", themePreset.code)
      put("br", brightness)
      put("rt", rotation)
      put("ad", if (autoDimLdr) 1 else 0)
      put("ui", layoutMode.code)
      put("vm", if (voiceMuted) 1 else 0)
      put("tc", if (touchEnabled) 1 else 0)
      put("rb", repinavBg.code)
      put("vh", vehicleMode.code)
    }.toString()
  }
}

data class FirmwareFileInfo(
  val fileName: String,
  val title: String,
  val subtitle: String,
  val mimeType: String,
  val content: String,
)

data class PinoutRow(
  val subsystem: String,
  val signal: String,
  val gpio: String,
  val note: String,
)

sealed interface OtaState {
  data object Idle : OtaState
  data object Preparing : OtaState
  data class Sending(
    val progressPct: Int,
    val sentKb: Int,
    val totalKb: Int,
    val statusText: String,
  ) : OtaState
  data object Verifying : OtaState
  data class Success(val message: String) : OtaState
  data class Error(val message: String) : OtaState
}

data class ApOtaInfo(
  val active: Boolean = false,
  val ssid: String = Esp32Protocol.AP_OTA_SSID,
  val password: String = Esp32Protocol.AP_OTA_PASS,
  val url: String = Esp32Protocol.AP_OTA_URL,
  val statusText: String = "",
)

object Esp32Protocol {
  const val BLE_DEVICE_NAME = "ESP32-CYD-HUD"
  const val SERVICE_UUID = "6E400001-B5A3-F393-E0A9-E50E24DCCA9E"
  const val CHAR_UUID_RX = "6E400002-B5A3-F393-E0A9-E50E24DCCA9E"
  const val CHAR_UUID_TX = "6E400003-B5A3-F393-E0A9-E50E24DCCA9E"
  const val CHAR_UUID_OTA_DATA = "6E400004-B5A3-F393-E0A9-E50E24DCCA9E"
  const val ESPTOOL_JS_URL = "https://espressif.github.io/esptool-js/"
  const val MAX_OTA_BYTES = 1_966_080 // 1.875 MB (min_spiffs.csv dual-OTA slot)
  const val MIN_OTA_BYTES = 50_000
  const val AP_OTA_SSID = "CYD-HUD-OTA"
  const val AP_OTA_PASS = "12345678"
  const val AP_OTA_URL = "http://192.168.4.1"
}
