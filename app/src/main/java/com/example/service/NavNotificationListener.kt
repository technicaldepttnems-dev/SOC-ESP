package com.example.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.model.GofaSigns
import com.example.model.ManeuverType
import com.example.model.RoadSignType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.regex.Pattern

data class ParsedNavUpdate(
  val source: String, // "MAPS" or "GOFA" (covers Gofa, VietMap Live, WYN)
  val appLabel: String = source,
  val packageName: String,
  val timestamp: String,
  val rawSummary: String,
  val maneuver: ManeuverType? = null,
  val turnDistValue: Int? = null,
  val turnDistUnit: String? = null,
  val turnDistText: String? = null,
  val streetLabel: String? = null,
  val etaText: String? = null,
  val remainText: String? = null,
  val speedLimit: Int? = null,
  val roadSign: RoadSignType? = null,
  val signDistMeters: Int? = null,
  val cameraAlert: RoadSignType? = null,
  val cameraDistMeters: Int? = null,
)

data class ListenerStatus(
  val serviceConnected: Boolean = false,
  val lastMapsUpdate: ParsedNavUpdate? = null,
  val lastGofaUpdate: ParsedNavUpdate? = null,
  val lastRawDiagnostic: String? = null,
  val lastSeenAlertPkg: String? = null,
  val lastSeenAlertTime: String? = null,
)

object NavigationNotificationHub {
  private val _status = MutableStateFlow(ListenerStatus())
  val status: StateFlow<ListenerStatus> = _status.asStateFlow()

  private val _latestEvent = MutableStateFlow<ParsedNavUpdate?>(null)
  val latestEvent: StateFlow<ParsedNavUpdate?> = _latestEvent.asStateFlow()

  private val _mapsActive = MutableStateFlow(false)
  val mapsActive: StateFlow<Boolean> = _mapsActive.asStateFlow()

  fun setMapsActive(active: Boolean) {
    _mapsActive.value = active
  }

  private val _lastFullDump = MutableStateFlow<String?>(null)
  val lastFullDump: StateFlow<String?> = _lastFullDump.asStateFlow()

  fun captureGofaFullDump(context: Context): String =
    captureAppFullDump(
      context = context,
      label = "com.gofa.mobile",
      matcher = { pkg -> pkg == "com.gofa.mobile" || NavNotificationParser.isGofaPackage(pkg) },
      emptyNotifHint = "Gofa/VietMap/WYN",
    )

  fun captureVietMapFullDump(context: Context): String =
    captureAppFullDump(
      context = context,
      label = "VietMap Live (vn.vietmap.live)",
      matcher = { pkg -> pkg.contains("vietmap", ignoreCase = true) },
      emptyNotifHint = "VietMap Live",
    )

  private fun captureAppFullDump(
    context: Context,
    label: String,
    matcher: (String) -> Boolean,
    emptyNotifHint: String,
  ): String {
    val sb = StringBuilder()
    sb.appendLine("=== CYD MapHUD • DUMP $label ===")
    sb.appendLine("Time: ${NavNotificationParser.nowText()}")
    sb.appendLine("NotifListener: granted=${isPermissionGranted(context)}, connected=${_status.value.serviceConnected}")
    sb.appendLine()
    sb.appendLine("--- [1] ACTIVE NOTIFICATIONS ---")
    sb.appendLine(NavNotificationListener.dumpNotifications(matcher, emptyNotifHint))
    val report = sb.toString().trim()
    _lastFullDump.value = report
    return report
  }

  private val _gofaSigns = MutableStateFlow(GofaSigns())
  val gofaSigns: StateFlow<GofaSigns> = _gofaSigns.asStateFlow()

  fun emitSigns(signs: GofaSigns) {
    _gofaSigns.value = signs
  }

  private var lastRebindMs = 0L

  fun tryRebindIfDisconnected(context: Context) {
    val now = System.currentTimeMillis()
    if (_status.value.serviceConnected || now - lastRebindMs < 15_000L) return
    lastRebindMs = now
    tryRebind(context)
  }

  fun setConnected(connected: Boolean) {
    _status.update { it.copy(serviceConnected = connected) }
  }

  fun emitRawDiagnostic(pkg: String, appLabel: String, summary: String, timestamp: String, isAlertApp: Boolean) {
    val clean = summary.ifBlank { "(thông báo không có nội dung chữ)" }.take(120)
    _status.update {
      it.copy(
        lastRawDiagnostic = "$timestamp • $appLabel ($pkg): $clean",
        lastSeenAlertPkg = if (isAlertApp) pkg else it.lastSeenAlertPkg,
        lastSeenAlertTime = if (isAlertApp) timestamp else it.lastSeenAlertTime,
      )
    }
  }

  fun emitUpdate(update: ParsedNavUpdate) {
    _latestEvent.value = update
    _status.update {
      if (update.source == "MAPS") it.copy(lastMapsUpdate = update)
      else it.copy(lastGofaUpdate = update)
    }
  }

  fun isPermissionGranted(context: Context): Boolean {
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
    val target = ComponentName(context, NavNotificationListener::class.java).flattenToString()
    return flat.split(":").any { it.equals(target, ignoreCase = true) || it.contains(context.packageName) }
  }

  /**
   * Nudges Android (especially MIUI / HyperOS) to rebind NotificationListenerService
   * after the user grants permission or returns from Settings.
   */
  fun tryRebind(context: Context) {
    if (!isPermissionGranted(context)) return
    runCatching {
      NotificationListenerService.requestRebind(
        ComponentName(context, NavNotificationListener::class.java)
      )
    }
  }
}

object NavNotificationParser {
  private val DIST_PATTERN = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(km|m|ft|mi)(?![/a-z])", Pattern.CASE_INSENSITIVE)
  private val ETA_PATTERN = Pattern.compile("\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b")
  private val SPEED_LIMIT_KEYWORD_PATTERN = Pattern.compile(
    "(?:gioi han|toc do toi da|max|limit|bien|toc do)\\D{0,12}\\b(30|40|50|60|70|80|90|100|110|120)\\b",
    Pattern.CASE_INSENSITIVE,
  )
  private val SPEED_WITH_UNIT_PATTERN = Pattern.compile(
    "\\b(30|40|50|60|70|80|90|100|110|120)\\s*(?:km/h|kmh|km/g)\\b",
    Pattern.CASE_INSENSITIVE,
  )
  private val BARE_SPEED_PATTERN = Pattern.compile(
    "\\b(30|40|50|60|70|80|90|100|110|120)\\b(?!\\s*(?:m|km|ft|mi|phut|min|giay|sec|:))",
    Pattern.CASE_INSENSITIVE,
  )
  private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

  fun nowText(): String = timeFmt.format(Date())

  fun foldAscii(text: String): String {
    val replaced = text.replace('đ', 'd').replace('Đ', 'D')
    return Normalizer.normalize(replaced, Normalizer.Form.NFD)
      .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
      .lowercase(Locale.ROOT)
  }

  fun isGoogleMapsPackage(pkg: String): Boolean = pkg == "com.google.android.apps.maps"

  fun isGofaPackage(pkg: String): Boolean {
    val low = pkg.lowercase(Locale.ROOT)
    return low.contains("gofa") || low.contains("vietmap") || low.contains("wyn")
  }

  fun alertAppLabel(pkg: String): String {
    val low = pkg.lowercase(Locale.ROOT)
    return when {
      low.contains("vietmap") -> "VietMap Live"
      low.contains("gofa") -> "Gofa"
      low.contains("wyn") -> "WYN"
      else -> "Maps"
    }
  }

  private fun parseManeuver(folded: String): ManeuverType? = when {
    folded.contains("quay dau") || folded.contains("u-turn") || folded.contains("u turn") -> ManeuverType.UTURN
    folded.contains("vong xuyen") || folded.contains("vong xoay") || folded.contains("roundabout") || folded.contains("bung binh") || folded.contains("loi ra thu") -> ManeuverType.ROUNDABOUT
    folded.contains("re gat trai") || folded.contains("re ngoat trai") || folded.contains("re ngoat sang trai") || folded.contains("sharp left") -> ManeuverType.SHARP_LEFT
    folded.contains("re gat phai") || folded.contains("re ngoat phai") || folded.contains("re ngoat sang phai") || folded.contains("sharp right") -> ManeuverType.SHARP_RIGHT
    folded.contains("chech trai") || folded.contains("chech sang trai") || folded.contains("di ve ben trai") || folded.contains("giu ben trai") || folded.contains("slight left") || folded.contains("keep left") -> ManeuverType.SLIGHT_LEFT
    folded.contains("chech phai") || folded.contains("chech sang phai") || folded.contains("di ve ben phai") || folded.contains("giu ben phai") || folded.contains("slight right") || folded.contains("keep right") -> ManeuverType.SLIGHT_RIGHT
    folded.contains("re trai") || folded.contains("re sang trai") || folded.contains("turn left") -> ManeuverType.LEFT
    folded.contains("re phai") || folded.contains("re sang phai") || folded.contains("turn right") -> ManeuverType.RIGHT
    folded.contains("den noi") || folded.contains("da den") || folded.contains("arriving") || folded.contains("destination") -> ManeuverType.ARRIVE
    folded.contains("di thang") || folded.contains("di tiep") || folded.contains("tiep tuc") || folded.contains("huong ve") || folded.contains("continue") || folded.contains("head ") -> ManeuverType.STRAIGHT
    else -> null
  }

  fun normalizeSpaces(input: String): String =
    input
      .replace('\u00A0', ' ')
      .replace('\u202F', ' ')
      .replace('\u2009', ' ')
      .replace('\u2007', ' ')
      .replace("\u200B", "")
      .replace("\uFEFF", "")
      .replace(Regex("\\s+"), " ")
      .trim()

  private val STREET_SPLIT_REGEX = Regex(
    "(?:\\bvào\\s+|\\blên\\s+|\\bsang\\s+|đi tiếp trên\\s+|tiếp tục trên\\s+|\\btrên\\s+|về hướng\\s+|về phía\\s+|\\bonto\\s+|\\btowards?\\s+|\\bvia\\s+|\\bon\\s+)(.+)$",
    RegexOption.IGNORE_CASE,
  )

  private fun extractStreetName(title: String, text: String): String {
    val candidates = listOf(text.trim(), title.trim()).filter { it.isNotEmpty() }
    for (c in candidates) {
      val m = STREET_SPLIT_REGEX.find(c)
      if (m != null) {
        val part = m.groupValues[1].trim()
        if (part.isNotBlank()) return part.take(48)
      }
    }
    // Fallback to text (unless it is only a distance like "250 m" or ETA metadata), else title
    val pureDistRegex = Regex("^\\d+(?:[.,]\\d+)?\\s*(?:km|m|ft|mi)$", RegexOption.IGNORE_CASE)
    return candidates.firstOrNull { !pureDistRegex.matches(it) && !it.contains("•") && !it.contains("·") }
      ?.take(48)
      ?: candidates.firstOrNull()?.take(48).orEmpty()
  }

  fun parseGoogleMaps(pkg: String, rawTitle: String, rawText: String, rawSubText: String): ParsedNavUpdate? {
    val title = normalizeSpaces(rawTitle)
    val text = normalizeSpaces(rawText)
    val subText = normalizeSpaces(rawSubText)
    val combined = listOf(title, text, subText).filter { it.isNotBlank() }.joinToString(" | ")
    if (combined.isBlank()) return null
    val primaryText = listOf(title, text).filter { it.isNotBlank() }.joinToString(" ")
    val foldedPrimary = foldAscii(primaryText)
    val foldedAll = foldAscii(combined)

    // Search distance in title first, then text (Unicode NBSP/NNBSP already normalized to ASCII space)
    var distVal: Int? = null
    var distUnit: String? = null
    var distText: String? = null
    for (candidate in listOf(title, text)) {
      if (candidate.isBlank()) continue
      val dm = DIST_PATTERN.matcher(candidate)
      if (dm.find()) {
        val rawNum = dm.group(1)
        val numStr = rawNum?.replace(',', '.')
        val num = numStr?.toFloatOrNull()
        val unit = dm.group(2)?.lowercase(Locale.ROOT) ?: "m"
        if (num != null) {
          if (unit == "km" && num < 1.0f) {
            distVal = (num * 1000f).toInt().coerceAtLeast(1)
            distUnit = "m"
            distText = "$distVal m"
          } else if (unit == "km" || unit == "mi") {
            distVal = Math.round(num).coerceAtLeast(1)
            distUnit = unit
            distText = if (rawNum != null && (rawNum.contains(',') || rawNum.contains('.'))) {
              String.format(Locale.US, "%.1f %s", num, unit).replace('.', ',')
            } else {
              "$distVal $unit"
            }
          } else {
            distVal = num.toInt()
            distUnit = unit
            distText = "$distVal $unit"
          }
          break
        }
      }
    }

    val maneuver = parseManeuver(foldedPrimary) ?: parseManeuver(foldedAll)

    val metaText = "$subText $text"
    val etaMatcher = ETA_PATTERN.matcher(metaText)
    val eta = if (etaMatcher.find()) etaMatcher.group(0) else null

    var remain: String? = null
    val remMatcher = DIST_PATTERN.matcher(subText)
    if (remMatcher.find()) {
      remain = remMatcher.group(0)?.replace('.', ',')
    }

    val cleanStreet = extractStreetName(title, text)

    return ParsedNavUpdate(
      source = "MAPS",
      appLabel = "Google Maps",
      packageName = pkg,
      timestamp = nowText(),
      rawSummary = combined.take(96),
      maneuver = maneuver,
      turnDistValue = distVal,
      turnDistUnit = distUnit,
      turnDistText = distText,
      streetLabel = cleanStreet,
      etaText = eta,
      remainText = remain,
    )
  }

  fun parseGofa(pkg: String, title: String, text: String, subText: String): ParsedNavUpdate? {
    val combined = listOf(title, text, subText).filter { it.isNotBlank() }.joinToString(" | ")
    if (combined.isBlank()) return null
    val folded = foldAscii(combined)

    // Speed limit extraction: explicit keyword -> km/h unit -> safe bare number (never swallows distance like "300 m")
    var speedLimit: Int? = null
    val kwMatcher = SPEED_LIMIT_KEYWORD_PATTERN.matcher(folded)
    if (kwMatcher.find()) {
      speedLimit = kwMatcher.group(1)?.toIntOrNull()
    }
    if (speedLimit == null) {
      val unitMatcher = SPEED_WITH_UNIT_PATTERN.matcher(folded)
      if (unitMatcher.find()) {
        speedLimit = unitMatcher.group(1)?.toIntOrNull()
      }
    }
    if (speedLimit == null) {
      val bareMatcher = BARE_SPEED_PATTERN.matcher(folded)
      if (bareMatcher.find()) {
        speedLimit = bareMatcher.group(1)?.toIntOrNull()
      }
    }

    // Independent camera / traffic-light alert detection (shown on LEFT in REPINAV)
    val cameraAlert = when {
      folded.contains("den do") || folded.contains("vuot den") || folded.contains("den giao thong") || folded.contains("red light") -> RoadSignType.RED_LIGHT_CAM
      folded.contains("camera") || folded.contains("phat nguoi") || folded.contains("speed cam") -> RoadSignType.SPEED_CAM
      else -> null
    }

    // Independent non-camera traffic sign detection (shown on RIGHT in REPINAV)
    val roadSign = when {
      folded.contains("het moi lenh cam") || folded.contains("het tat ca") || folded.contains("het lenh cam") || folded.contains("end of all") -> RoadSignType.END_ALL_RESTRICTIONS
      folded.contains("het gioi han") || folded.contains("het han che toc do") || folded.contains("end speed limit") -> RoadSignType.END_SPEED_LIMIT
      folded.contains("cam di nguoc chieu") || folded.contains("nguoc chieu") || folded.contains("no entry") -> RoadSignType.NO_ENTRY
      folded.contains("cam re trai") || folded.contains("no left") -> RoadSignType.NO_LEFT_TURN
      folded.contains("cam re phai") || folded.contains("no right") -> RoadSignType.NO_RIGHT_TURN
      folded.contains("cam quay dau") || folded.contains("no u-turn") || folded.contains("no uturn") -> RoadSignType.NO_UTURN
      folded.contains("cam do xe") || folded.contains("cam dau xe") || folded.contains("no parking") -> RoadSignType.NO_PARKING
      folded.contains("het khu") && folded.contains("dan cu") -> RoadSignType.RESIDENTIAL_OUT
      folded.contains("khu") && folded.contains("dan cu") -> RoadSignType.RESIDENTIAL_IN
      folded.contains("het cam vuot") -> RoadSignType.END_NO_OVERTAKE
      folded.contains("cam vuot") -> RoadSignType.NO_OVERTAKE
      folded.contains("truong hoc") || folded.contains("school") -> RoadSignType.SCHOOL_ZONE
      folded.contains("khuc cua") || folded.contains("duong cong") || folded.contains("sharp turn") -> RoadSignType.SHARP_TURN
      else -> null
    }

    // Distance to alert/camera or turn (lookahead excludes "km/h")
    var signDist: Int? = null
    var turnDistVal: Int? = null
    var turnDistUnit: String? = null
    var turnDistText: String? = null
    val dm = DIST_PATTERN.matcher(folded)
    if (dm.find()) {
      val rawNum = dm.group(1)
      val n = rawNum?.replace(',', '.')?.toFloatOrNull()
      val u = dm.group(2)?.lowercase(Locale.ROOT) ?: "m"
      if (n != null) {
        signDist = if (u == "km") (n * 1000f).toInt() else n.toInt()
        if (u == "km" && n < 1.0f) {
          turnDistVal = (n * 1000f).toInt().coerceAtLeast(1)
          turnDistUnit = "m"
          turnDistText = "$turnDistVal m"
        } else if (u == "km" || u == "mi") {
          turnDistVal = Math.round(n).coerceAtLeast(1)
          turnDistUnit = u
          turnDistText = if (rawNum != null && (rawNum.contains(',') || rawNum.contains('.'))) {
            String.format(Locale.US, "%.1f %s", n, u).replace('.', ',')
          } else {
            "$turnDistVal $u"
          }
        } else {
          turnDistVal = n.toInt()
          turnDistUnit = u
          turnDistText = "$turnDistVal $u"
        }
      }
    }

    // VietMap Live / Gofa / WYN may also emit turn-by-turn maneuvers directly
    val maneuver = parseManeuver(folded)

    if (speedLimit == null && roadSign == null && cameraAlert == null && maneuver == null) return null

    return ParsedNavUpdate(
      source = "GOFA",
      appLabel = alertAppLabel(pkg),
      packageName = pkg,
      timestamp = nowText(),
      rawSummary = combined.take(96),
      maneuver = maneuver,
      turnDistValue = if (maneuver != null) turnDistVal else null,
      turnDistUnit = if (maneuver != null) turnDistUnit else null,
      turnDistText = if (maneuver != null) turnDistText else null,
      speedLimit = speedLimit,
      roadSign = roadSign,
      signDistMeters = if (roadSign != null) signDist else null,
      cameraAlert = cameraAlert,
      cameraDistMeters = if (cameraAlert != null) signDist else null,
    )
  }
}

class NavNotificationListener : NotificationListenerService() {
  companion object {
    @Volatile
    private var activeInstance: NavNotificationListener? = null

    /**
     * Checks live status-bar notifications for active Google Maps navigation.
     * Returns null when the listener is not bound so callers avoid falsely dropping Maps.
     */
    fun refreshActiveMapsNow(reemit: Boolean = false): Boolean? {
      val svc = activeInstance ?: return null
      val list = runCatching { svc.activeNotifications }.getOrNull() ?: return null
      val mapsSbns = list.filter { sbn ->
        NavNotificationParser.isGoogleMapsPackage(sbn.packageName.orEmpty())
      }
      var found = false
      for (sbn in mapsSbns) {
        val (t, x, s) = svc.extractMapsNotificationFields(sbn) ?: continue
        val parsed = NavNotificationParser.parseGoogleMaps(sbn.packageName.orEmpty(), t, x, s) ?: continue
        if (svc.isMapsNavNotification(sbn, parsed)) {
          found = true
          if (reemit) {
            svc.processNotification(sbn)
          }
          break
        }
      }
      NavigationNotificationHub.setMapsActive(found)
      return found
    }

    fun dumpGofaNotifications(): String = dumpNotifications(
      matcher = { pkg -> pkg == "com.gofa.mobile" || NavNotificationParser.isGofaPackage(pkg) },
      emptyHint = "Gofa/VietMap/WYN",
    )

    fun dumpNotifications(
      matcher: (String) -> Boolean,
      emptyHint: String,
    ): String {
      val svc = activeInstance ?: return "(NotificationListener chưa kết nối)"
      val list = runCatching { svc.activeNotifications }.getOrNull()
        ?: return "(Không đọc được danh sách activeNotifications)"
      val matched = list.filter { sbn -> matcher(sbn.packageName.orEmpty()) }
      if (matched.isEmpty()) {
        return "(Không có thông báo đang hiển thị từ $emptyHint; tổng ${list.size} thông báo)"
      }
      return buildString {
        matched.forEachIndexed { idx, sbn ->
          val n = sbn.notification
          appendLine("Notif #$idx: pkg=${sbn.packageName} id=${sbn.id} tag=${sbn.tag}")
          appendLine("  channel=${n.channelId} cat=${n.category} ongoing=${sbn.isOngoing}")
          appendLine("  ticker=${n.tickerText}")
          appendLine("  hasContentView=${n.contentView != null} hasBigContentView=${n.bigContentView != null}")
          val extras = n.extras
          if (extras != null) {
            for (key in extras.keySet().sorted()) {
              val value = runCatching { extras.get(key) }.getOrNull()
              val formatted = when (value) {
                is Array<*> -> value.joinToString(" | ") { it?.toString().orEmpty() }
                else -> value?.toString().orEmpty()
              }.take(140)
              if (formatted.isNotBlank()) {
                appendLine("  extra[$key]=$formatted")
              }
            }
          }
        }
      }.trim()
    }
  }

  private fun isMapsNavNotification(sbn: StatusBarNotification, parsed: ParsedNavUpdate): Boolean {
    val folded = NavNotificationParser.foldAscii(parsed.rawSummary)
    val looksNonNav = folded.contains("ngoai tuyen") ||
      folded.contains("offline") ||
      folded.contains("danh gia") ||
      folded.contains("dong gop") ||
      folded.contains("dong thoi gian") ||
      folded.contains("timeline") ||
      folded.contains("dang tai ban do")
    if (looksNonNav) return false
    val isNavCat = sbn.notification?.category == Notification.CATEGORY_NAVIGATION
    return isNavCat || sbn.isOngoing || parsed.maneuver != null || parsed.turnDistValue != null || parsed.etaText != null
  }

  private fun extractMapsNotificationFields(sbn: StatusBarNotification): Triple<String, String, String>? {
    val notification = sbn.notification ?: return null
    val extras = notification.extras ?: return null
    val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
      ?: extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()
      ?: ""
    val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
    val linesText = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
      ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
      ?.joinToString(" | ")
      .orEmpty()
    val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
      .ifBlank { bigText }
      .ifBlank { linesText }
      .ifBlank { notification.tickerText?.toString().orEmpty() }
    val subText = listOfNotNull(
      extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
      extras.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString(),
      extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString(),
    ).map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" | ")
    if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0 && title.isBlank() && text.isBlank()) {
      return null
    }
    return Triple(title, text, subText)
  }

  private fun hasAnyActiveMapsNav(): Boolean {
    val list = runCatching { activeNotifications }.getOrNull() ?: return false
    return list.any { sbn ->
      val pkg = sbn.packageName.orEmpty()
      if (!NavNotificationParser.isGoogleMapsPackage(pkg)) return@any false
      val (t, x, s) = extractMapsNotificationFields(sbn) ?: return@any false
      val parsed = NavNotificationParser.parseGoogleMaps(pkg, t, x, s) ?: return@any false
      isMapsNavNotification(sbn, parsed)
    }
  }

  override fun onListenerConnected() {
    runCatching { com.example.runtime.HudRuntime.init(applicationContext) }
    super.onListenerConnected()
    activeInstance = this
    NavigationNotificationHub.setConnected(true)
    // Read already-active navigation notifications immediately (useful if Maps started first)
    var foundMapsNav = false
    runCatching {
      activeNotifications?.forEach {
        if (processNotification(it)) foundMapsNav = true
      }
    }
    NavigationNotificationHub.setMapsActive(foundMapsNav)
  }

  override fun onListenerDisconnected() {
    super.onListenerDisconnected()
    activeInstance = null
    NavigationNotificationHub.setConnected(false)
    NavigationNotificationHub.setMapsActive(false)
  }

  override fun onDestroy() {
    activeInstance = null
    super.onDestroy()
  }

  override fun onNotificationPosted(sbn: StatusBarNotification?) {
    processNotification(sbn)
  }

  private val alertKeys = mutableSetOf<String>()
  private var alertGoneMs = 0L

  /** Gofa vừa được mở lại (thông báo mới sau khi vắng ít nhất 8 giây). */
  private fun onAlertAppSeen(key: String) {
    val reopened = alertKeys.isEmpty() &&
      (alertGoneMs == 0L || android.os.SystemClock.elapsedRealtime() - alertGoneMs >= 8_000L)
    alertKeys.add(key)
    if (reopened) {
      com.example.runtime.HudRuntime.resumeForGofa(applicationContext)
    }
  }

  override fun onNotificationRemoved(sbn: StatusBarNotification?) {
    super.onNotificationRemoved(sbn)
    val pkg = sbn?.packageName.orEmpty()
    if (NavNotificationParser.isGoogleMapsPackage(pkg) && !hasAnyActiveMapsNav()) {
      NavigationNotificationHub.setMapsActive(false)
    }
    val key = sbn?.key ?: return
    if (alertKeys.remove(key) && alertKeys.isEmpty()) {
      alertGoneMs = android.os.SystemClock.elapsedRealtime()
    }
  }

  private fun processNotification(sbn: StatusBarNotification?): Boolean {
    sbn ?: return false
    val pkg = sbn.packageName ?: return false
    // APK only forwards Google Maps turn-by-turn directions; GOFA connects directly to ESP32 over BLE.
    if (!NavNotificationParser.isGoogleMapsPackage(pkg)) return false

    val (title, text, subText) = extractMapsNotificationFields(sbn) ?: return false

    val combinedRaw = listOf(title, text, subText)
      .map { NavNotificationParser.normalizeSpaces(it) }
      .filter { it.isNotBlank() }
      .joinToString(" | ")
    NavigationNotificationHub.emitRawDiagnostic(
      pkg = pkg,
      appLabel = "Google Maps",
      summary = combinedRaw,
      timestamp = NavNotificationParser.nowText(),
      isAlertApp = false,
    )

    val parsed = NavNotificationParser.parseGoogleMaps(pkg, title, text, subText) ?: return false
    if (!isMapsNavNotification(sbn, parsed)) return false
    NavigationNotificationHub.setMapsActive(true)
    NavigationNotificationHub.emitUpdate(parsed)
    return true
  }
}
