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
 * displays speed limits and camera/road-sign alerts in floating overlay bubbles rather
 * than putting text inside Android status-bar notifications.
 *
 * Groups ALL overlay windows belonging to the same package before ranking so Gofa's
 * larger red speed-limit bubble (e.g., "50") always beats its smaller green current-speed
 * bubble (e.g., "0" or "60"), even when rendered as two separate overlay windows.
 *
 * Does NOT click/perform gestures, does NOT read any other app, and sends nothing off-device.
 */
class NavOverlayAccessibilityService : AccessibilityService() {

  companion object {
    @Volatile
    private var activeInstance: NavOverlayAccessibilityService? = null

    fun dumpGofaNow(): String {
      val svc = activeInstance ?: return "(Dịch vụ Trợ năng chưa kết nối — hãy bật Trợ năng cho CYD MapHUD trước)"
      val wins = runCatching { svc.windows }.getOrNull().orEmpty()
      val sb = StringBuilder()
      sb.appendLine("Total interactive windows: ${wins.size}")
      var foundTarget = false
      var nodeBudget = 240

      wins.forEachIndexed { idx, win ->
        val root = runCatching { win.root }.getOrNull()
        val pkg = root?.packageName?.toString().orEmpty()
        val wType = when (win.type) {
          android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION -> "APP"
          android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "IME"
          android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM -> "SYS"
          android.view.accessibility.AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> "A11Y_OVERLAY"
          android.view.accessibility.AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER -> "DIVIDER"
          else -> "TYPE_${win.type}"
        }
        val b = Rect()
        runCatching { win.getBoundsInScreen(b) }
        sb.appendLine("Win #$idx [$wType] pkg=${pkg.ifBlank { "?" }} title=${win.title ?: ""} bounds=[${b.left},${b.top}-${b.right},${b.bottom}]")
        if (root != null && (pkg == "com.gofa.mobile" || NavNotificationParser.isGofaPackage(pkg))) {
          foundTarget = true
          nodeBudget = svc.dumpTree(root, sb, depth = 1, remaining = nodeBudget)
        }
      }

      if (!foundTarget) {
        val activeRoot = runCatching { svc.rootInActiveWindow }.getOrNull()
        val activePkg = activeRoot?.packageName?.toString().orEmpty()
        sb.appendLine("ActiveRoot pkg=${activePkg.ifBlank { "?" }}")
        if (activeRoot != null && (activePkg == "com.gofa.mobile" || NavNotificationParser.isGofaPackage(activePkg))) {
          foundTarget = true
          svc.dumpTree(activeRoot, sb, depth = 1, remaining = nodeBudget)
        }
      }

      if (!foundTarget) {
        sb.appendLine("-> Chưa thấy cửa sổ/bong bóng nào của com.gofa.mobile đang hiển thị trên màn hình.")
      }
      return sb.toString().trim()
    }
  }

  private fun dumpTree(node: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int, remaining: Int): Int {
    if (node == null || depth > 14 || remaining <= 0) return remaining
    var left = remaining - 1
    val cls = node.className?.toString()?.substringAfterLast('.') ?: "View"
    val vid = node.viewIdResourceName?.substringAfter(":id/", "") ?: ""
    val txt = node.text?.toString()?.replace('\n', ' ')?.trim().orEmpty()
    val cd = node.contentDescription?.toString()?.replace('\n', ' ')?.trim().orEmpty()
    val r = Rect()
    runCatching { node.getBoundsInScreen(r) }
    val indent = "  ".repeat(depth.coerceAtMost(8))
    sb.append(indent).append(cls)
    if (vid.isNotEmpty()) sb.append(" #").append(vid)
    if (txt.isNotEmpty()) sb.append(" text=\"").append(txt.take(60)).append('"')
    if (cd.isNotEmpty()) sb.append(" cd=\"").append(cd.take(60)).append('"')
    sb.append(" [").append(r.left).append(',').append(r.top).append('-')
      .append(r.right).append(',').append(r.bottom).append(' ')
      .append(r.width()).append('x').append(r.height()).append(']')
    sb.appendLine()

    val count = node.childCount
    for (i in 0 until count) {
      if (left <= 0) {
        sb.append(indent).appendLine("... (đã cắt bớt)")
        break
      }
      val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
      left = dumpTree(child, sb, depth + 1, left)
    }
    return left
  }

  private data class NodeItem(
    val text: String,
    val contentDesc: String,
    val viewId: String,
    val area: Int,
    val centerY: Int,
  )

  private val validSpeedLimits = setOf(20, 30, 40, 50, 60, 70, 80, 90, 100, 110, 120)
  private val exactNumberPattern = Pattern.compile("^\\s*(\\d{1,3})\\s*$")
  private val distPattern = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(km|m)(?![/a-z])", Pattern.CASE_INSENSITIVE)

  private var lastScanMs = 0L
  private var lastSignature = ""
  private var lastEmitMs = 0L

  override fun onServiceConnected() {
    super.onServiceConnected()
    activeInstance = this
    NavigationNotificationHub.setAccessibilityConnected(true)
    scanInteractiveWindows(force = true)
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    val now = SystemClock.elapsedRealtime()
    if (now - lastScanMs < 350L) return
    val eventPkg = event?.packageName?.toString().orEmpty()
    if (event != null &&
      event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED &&
      eventPkg.isNotBlank() &&
      !NavNotificationParser.isGofaPackage(eventPkg) &&
      now - lastScanMs < 800L
    ) {
      return
    }
    scanInteractiveWindows(force = false)
  }

  override fun onInterrupt() {
    // No ongoing speech/feedback to interrupt.
  }

  override fun onDestroy() {
    activeInstance = null
    NavigationNotificationHub.setAccessibilityConnected(false)
    super.onDestroy()
  }

  private fun scanInteractiveWindows(force: Boolean) {
    val now = SystemClock.elapsedRealtime()
    if (!force && now - lastScanMs < 350L) return
    lastScanMs = now

    // Group ALL matching overlay windows by package so separate red-limit & green-speed
    // floating bubbles from Gofa are always evaluated together!
    val groupedRoots = linkedMapOf<String, MutableList<AccessibilityNodeInfo>>()
    val windowList = runCatching { windows }.getOrNull().orEmpty()
    for (win in windowList) {
      val root = runCatching { win.root }.getOrNull() ?: continue
      val pkg = root.packageName?.toString().orEmpty()
      if (!NavNotificationParser.isGofaPackage(pkg)) continue
      groupedRoots.getOrPut(pkg) { mutableListOf() }.add(root)
    }

    // Fallback: check active window root if windows list didn't expose overlay
    if (groupedRoots.isEmpty()) {
      val activeRoot = runCatching { rootInActiveWindow }.getOrNull() ?: return
      val pkg = activeRoot.packageName?.toString().orEmpty()
      if (NavNotificationParser.isGofaPackage(pkg)) {
        groupedRoots.getOrPut(pkg) { mutableListOf() }.add(activeRoot)
      }
    }

    groupedRoots.forEach { (pkg, roots) ->
      processTargetPackage(pkg, roots, now)
    }
  }

  private fun processTargetPackage(pkg: String, roots: List<AccessibilityNodeInfo>, now: Long) {
    val items = mutableListOf<NodeItem>()
    roots.forEach { root -> collectNodes(root, items, depth = 0) }
    if (items.isEmpty()) return

    val appLabel = NavNotificationParser.alertAppLabel(pkg)
    val rawParts = items.flatMap { item ->
      buildList {
        if (item.text.isNotBlank()) add(item.text)
        if (item.contentDesc.isNotBlank() && item.contentDesc != item.text) add("cd:${item.contentDesc}")
        val shortId = item.viewId.substringAfter(":id/", "")
        if (shortId.isNotBlank()) add("#$shortId")
      }
    }.distinct().take(20)
    val rawDiag = rawParts.joinToString(" | ")
    val signature = "$pkg|w${roots.size}|$rawDiag"

    if (signature == lastSignature && now - lastEmitMs < 2500L) return
    lastSignature = signature
    lastEmitMs = now

    val visibleText = items.mapNotNull { it.text.takeIf(String::isNotBlank) }.joinToString(" | ")
    val descText = items.mapNotNull { it.contentDesc.takeIf(String::isNotBlank) }.joinToString(" | ")
    val idText = items.mapNotNull { it.viewId.substringAfter(":id/", "").takeIf(String::isNotBlank) }
      .joinToString(" | ")
      .replace('_', ' ')
      .replace('-', ' ')
    val combinedForParsing = listOf(visibleText, descText, idText)
      .filter { it.isNotBlank() }
      .joinToString(" | ")

    // Prefer explicit keyword/km/h parsing first, then Gofa floating-bubble geometry ranking
    val baseParsed = NavNotificationParser.parseGofa(pkg, visibleText, descText, idText)
    val bubbleSpeedLimit = extractSpeedLimitFromBubbles(items)
    val speedLimit = bubbleSpeedLimit ?: baseParsed?.speedLimit

    val foldedAll = NavNotificationParser.foldAscii(combinedForParsing)
    val cameraAlert = baseParsed?.cameraAlert ?: detectCameraHint(foldedAll)
    val roadSign = baseParsed?.roadSign ?: detectRoadSignHint(foldedAll)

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

    val diagWithResult = buildString {
      if (speedLimit != null) append("[Max $speedLimit] ")
      append(rawDiag)
    }
    NavigationNotificationHub.emitOverlayDiagnostic(
      pkg = pkg,
      appLabel = appLabel,
      summary = diagWithResult,
      timestamp = NavNotificationParser.nowText(),
    )

    val maneuver = baseParsed?.maneuver
    if (speedLimit == null && cameraAlert == null && roadSign == null && maneuver == null) return

    val summaryParts = buildList {
      if (speedLimit != null) add("Max $speedLimit km/h")
      if (cameraAlert != null) add(if (cameraAlert == RoadSignType.RED_LIGHT_CAM) "Camera đèn đỏ" else "Camera phạt nguội")
      if (roadSign != null) add(roadSign.labelVi)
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
    data class Candidate(val value: Int, val score: Int, val area: Int, val centerY: Int)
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
      // Valid badge area window avoids accidentally preferring status text over real circular badges
      if (item.area in 1200..350_000) {
        score += 5
      }
      candidates.add(Candidate(value = num, score = score, area = item.area, centerY = item.centerY))
    }

    if (candidates.isEmpty()) return null
    // On Gofa's floating overlay, the red speed-limit circle ("50") is both larger in area
    // AND sits higher on screen than the smaller green current-speed circle ("0").
    return candidates.maxWithOrNull(
      compareBy<Candidate> { it.score }
        .thenBy { it.area }
        .thenBy { -it.centerY }
    )?.value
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
    if (node == null || depth > 8 || out.size >= 100) return

    val txt = node.text?.toString()?.replace('\n', ' ')?.trim().orEmpty()
    val cd = node.contentDescription?.toString()?.replace('\n', ' ')?.trim().orEmpty()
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
        if (pArea in area..350_000) area = pArea
      }
      out.add(NodeItem(text = txt, contentDesc = cd, viewId = vid, area = area, centerY = rect.centerY()))
    }

    val count = node.childCount
    for (i in 0 until count) {
      if (out.size >= 100) break
      val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
      collectNodes(child, out, depth + 1)
    }
  }
}
