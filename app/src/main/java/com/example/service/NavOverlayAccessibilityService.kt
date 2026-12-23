package com.example.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.model.RoadSignType
import java.util.regex.Pattern

/**
 * Strictly read-only AccessibilityService that inspects ONLY Gofa (com.gofa.mobile),
 * VietMap Live, and WYN floating overlay bubbles / navigation windows because Gofa
 * displays speed limits and camera/road-sign alerts in an overlay bubble rather than
 * putting text inside Android status-bar notifications.
 *
 * Does NOT click/perform gestures, does NOT read any other app, and sends nothing off-device.
 */
class NavOverlayAccessibilityService : AccessibilityService() {

  private data class NodeItem(
    val text: String,
    val contentDesc: String,
    val viewId: String,
    val area: Int,
  )

  private val validSpeedLimits = setOf(20, 30, 40, 50, 60, 70, 80, 90, 100, 110, 120)
  private val exactNumberPattern = Pattern.compile("^\\s*(\\d{1,3})\\s*$")
  private val distPattern = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(km|m)(?![/a-z])", Pattern.CASE_INSENSITIVE)

  private var lastScanMs = 0L
  private var lastSignature = ""
  private var lastEmitMs = 0L

  override fun onServiceConnected() {
    super.onServiceConnected()
    NavigationNotificationHub.setAccessibilityConnected(true)
    scanInteractiveWindows(force = true)
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    val now = SystemClock.elapsedRealtime()
    if (now - lastScanMs < 350L) return
    val eventPkg = event?.packageName?.toString().orEmpty()
    // Fast-path: if event explicitly comes from another regular app and isn't a window-list change,
    // still scan interactive overlay windows throttled (Gofa bubble may update while Maps/HUD is active).
    if (event != null &&
      event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED &&
      eventPkg.isNotBlank() &&
      !NavNotificationParser.isGofaPackage(eventPkg) &&
      now - lastScanMs < 900L
    ) {
      return
    }
    scanInteractiveWindows(force = false)
  }

  override fun onInterrupt() {
    // No ongoing speech/feedback to interrupt.
  }

  override fun onDestroy() {
    NavigationNotificationHub.setAccessibilityConnected(false)
    super.onDestroy()
  }

  private fun scanInteractiveWindows(force: Boolean) {
    val now = SystemClock.elapsedRealtime()
    if (!force && now - lastScanMs < 350L) return
    lastScanMs = now

    val windowList = runCatching { windows }.getOrNull().orEmpty()
    var matchedAny = false

    for (win in windowList) {
      val root = runCatching { win.root }.getOrNull() ?: continue
      val pkg = root.packageName?.toString().orEmpty()
      if (!NavNotificationParser.isGofaPackage(pkg)) continue
      matchedAny = true
      processTargetRoot(pkg, root, now)
    }

    // Fallback: check active window root if windows list didn't expose overlay
    if (!matchedAny) {
      val activeRoot = runCatching { rootInActiveWindow }.getOrNull() ?: return
      val pkg = activeRoot.packageName?.toString().orEmpty()
      if (NavNotificationParser.isGofaPackage(pkg)) {
        processTargetRoot(pkg, activeRoot, now)
      }
    }
  }

  private fun processTargetRoot(pkg: String, root: AccessibilityNodeInfo, now: Long) {
    val items = mutableListOf<NodeItem>()
    collectNodes(root, items, depth = 0)
    if (items.isEmpty()) return

    val appLabel = NavNotificationParser.alertAppLabel(pkg)
    val rawParts = items.flatMap { item ->
      buildList {
        if (item.text.isNotBlank()) add(item.text)
        if (item.contentDesc.isNotBlank() && item.contentDesc != item.text) add("cd:${item.contentDesc}")
        val shortId = item.viewId.substringAfter(":id/", "")
        if (shortId.isNotBlank()) add("#$shortId")
      }
    }.distinct().take(18)
    val rawDiag = rawParts.joinToString(" | ")
    val signature = "$pkg|$rawDiag"

    if (signature == lastSignature && now - lastEmitMs < 2500L) return
    lastSignature = signature
    lastEmitMs = now

    NavigationNotificationHub.emitOverlayDiagnostic(
      pkg = pkg,
      appLabel = appLabel,
      summary = rawDiag,
      timestamp = NavNotificationParser.nowText(),
    )

    // Combine visible text + contentDescriptions for text-based rule matching
    val visibleText = items.mapNotNull { it.text.takeIf(String::isNotBlank) }.joinToString(" | ")
    val descText = items.mapNotNull { it.contentDesc.takeIf(String::isNotBlank) }.joinToString(" | ")
    val idText = items.mapNotNull { it.viewId.substringAfter(":id/", "").takeIf(String::isNotBlank) }
      .joinToString(" | ")
      .replace('_', ' ')
      .replace('-', ' ')
    val combinedForParsing = listOf(visibleText, descText, idText)
      .filter { it.isNotBlank() }
      .joinToString(" | ")

    val baseParsed = NavNotificationParser.parseGofa(pkg, visibleText, descText, idText)

    // Smart speed-limit extraction specifically for floating bubble badges (e.g., Gofa red "50" circle vs green "0" circle)
    var speedLimit = baseParsed?.speedLimit
    if (speedLimit == null) {
      speedLimit = extractSpeedLimitFromBubbles(items)
    }

    // Extra icon/viewId-based camera & road-sign detection if text wasn't explicit
    val foldedAll = NavNotificationParser.foldAscii(combinedForParsing)
    val cameraAlert = baseParsed?.cameraAlert ?: detectCameraHint(foldedAll)
    val roadSign = baseParsed?.roadSign ?: detectRoadSignHint(foldedAll)

    // Extract distance if camera or road sign is present
    var distMeters = baseParsed?.cameraDistMeters ?: baseParsed?.signDistMeters
    if (distMeters == null && (cameraAlert != null || roadSign != null)) {
      val dm = distPattern.matcher(NavNotificationParser.foldAscii(visibleText))
      if (dm.find()) {
        val n = dm.group(1)?.replace(',', '.')?.toFloatOrNull()
        val u = dm.group(2)?.lowercase().orEmpty()
        if (n != null) {
          distMeters = if (u == "km") (n * 1000f).toInt() else n.toInt()
        }
      }
    }

    val maneuver = baseParsed?.maneuver
    if (speedLimit == null && cameraAlert == null && roadSign == null && maneuver == null) return

    val summaryParts = buildList {
      if (speedLimit != null) add("Max $speedLimit km/h")
      if (cameraAlert != null) add(if (cameraAlert == RoadSignType.RED_LIGHT_CAM) "Camera đèn đỏ" else "Camera phạt nguội")
      if (roadSign != null) add(roadSign.name)
      if (distMeters != null) add("${distMeters}m")
    }

    NavigationNotificationHub.emitUpdate(
      ParsedNavUpdate(
        source = "GOFA",
        appLabel = appLabel,
        packageName = pkg,
        timestamp = NavNotificationParser.nowText(),
        rawSummary = summaryParts.joinToString(" • ").ifBlank { visibleText.take(96) },
        maneuver = maneuver,
        turnDistValue = baseParsed?.turnDistValue,
        turnDistUnit = baseParsed?.turnDistUnit,
        speedLimit = speedLimit,
        roadSign = roadSign,
        signDistMeters = if (roadSign != null) distMeters else null,
        cameraAlert = cameraAlert,
        cameraDistMeters = if (cameraAlert != null) distMeters else null,
      )
    )
  }

  private fun extractSpeedLimitFromBubbles(items: List<NodeItem>): Int? {
    data class Candidate(val value: Int, val score: Int, val area: Int)
    val candidates = mutableListOf<Candidate>()

    for (item in items) {
      val m = exactNumberPattern.matcher(item.text)
      if (!m.matches()) continue
      val num = m.group(1)?.toIntOrNull() ?: continue
      if (num !in validSpeedLimits) continue

      val meta = NavNotificationParser.foldAscii("${item.contentDesc} ${item.viewId}")
      val isExplicitCurrent = meta.contains("current") ||
        meta.contains("cur_speed") ||
        meta.contains("curspeed") ||
        meta.contains("gps_speed") ||
        meta.contains("my_speed") ||
        meta.contains("toc do hien tai") ||
        meta.contains("speedometer")
      if (isExplicitCurrent) continue

      var score = 0
      if (meta.contains("limit") || meta.contains("max") || meta.contains("sign") || meta.contains("gioi han") || meta.contains("toi da")) {
        score += 100
      }
      if (num in setOf(30, 40, 50, 60, 70, 80, 90, 100, 110, 120)) {
        score += 10
      }
      // On Gofa's floating overlay, the speed-limit circle (e.g., red "50") is visibly larger than the current-speed circle (e.g., green "0").
      candidates.add(Candidate(value = num, score = score, area = item.area))
    }

    if (candidates.isEmpty()) return null
    return candidates.maxWithOrNull(compareBy<Candidate> { it.score }.thenBy { it.area })?.value
  }

  private fun detectCameraHint(folded: String): RoadSignType? = when {
    folded.contains("redlight") || folded.contains("red light") || folded.contains("traffic light") || folded.contains("den do") -> RoadSignType.RED_LIGHT_CAM
    folded.contains("speedcam") || folded.contains("speed cam") || folded.contains("camera") || folded.contains("cam ") || folded.contains("phat nguoi") -> RoadSignType.SPEED_CAM
    else -> null
  }

  private fun detectRoadSignHint(folded: String): RoadSignType? = when {
    folded.contains("end all") || folded.contains("het lenh cam") -> RoadSignType.END_ALL_RESTRICTIONS
    folded.contains("end speed") || folded.contains("het gioi han") -> RoadSignType.END_SPEED_LIMIT
    folded.contains("end overtake") || folded.contains("end no overtake") || folded.contains("het cam vuot") -> RoadSignType.END_NO_OVERTAKE
    folded.contains("no overtake") || folded.contains("cam vuot") -> RoadSignType.NO_OVERTAKE
    folded.contains("end residential") || folded.contains("residential out") || folded.contains("het khu") -> RoadSignType.RESIDENTIAL_OUT
    folded.contains("residential") || folded.contains("dan cu") || folded.contains("urban") -> RoadSignType.RESIDENTIAL_IN
    folded.contains("no entry") || folded.contains("nguoc chieu") -> RoadSignType.NO_ENTRY
    folded.contains("no left") || folded.contains("cam re trai") -> RoadSignType.NO_LEFT_TURN
    folded.contains("no right") || folded.contains("cam re phai") -> RoadSignType.NO_RIGHT_TURN
    folded.contains("no u turn") || folded.contains("no uturn") || folded.contains("cam quay dau") -> RoadSignType.NO_UTURN
    folded.contains("no parking") || folded.contains("cam do") -> RoadSignType.NO_PARKING
    folded.contains("school") || folded.contains("truong hoc") -> RoadSignType.SCHOOL_ZONE
    else -> null
  }

  private fun collectNodes(node: AccessibilityNodeInfo?, out: MutableList<NodeItem>, depth: Int) {
    if (node == null || depth > 8 || out.size >= 80) return

    val txt = node.text?.toString()?.trim().orEmpty()
    val cd = node.contentDescription?.toString()?.trim().orEmpty()
    val vid = node.viewIdResourceName?.trim().orEmpty()

    if (txt.isNotEmpty() || cd.isNotEmpty() || vid.isNotEmpty()) {
      val rect = Rect()
      runCatching { node.getBoundsInScreen(rect) }
      var area = rect.width().coerceAtLeast(0) * rect.height().coerceAtLeast(0)
      val parent = runCatching { node.parent }.getOrNull()
      if (parent != null && parent.childCount <= 2) {
        val pRect = Rect()
        runCatching { parent.getBoundsInScreen(pRect) }
        val pArea = pRect.width().coerceAtLeast(0) * pRect.height().coerceAtLeast(0)
        if (pArea in area..400_000) area = pArea
      }
      out.add(NodeItem(text = txt, contentDesc = cd, viewId = vid, area = area))
    }

    val count = node.childCount
    for (i in 0 until count) {
      if (out.size >= 80) break
      val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
      collectNodes(child, out, depth + 1)
    }
  }
}
