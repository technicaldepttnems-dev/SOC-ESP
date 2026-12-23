package com.example.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.model.ManeuverType
import com.example.model.RoadSignType
import java.text.Normalizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern

/**
 * Strictly read-only AccessibilityService that inspects ONLY Gofa (com.gofa.mobile),
 * VietMap Live, and WYN floating overlay bubbles / navigation windows because Gofa
 * draws its speed limit (`#speedSignLimitIcon`) as an ImageView with no text or
 * contentDescription, and displays camera/road-sign alerts inside `#trafficSignLayout`.
 *
 * On Android 11+ (API 30+), crops ONLY the `#speedSignLimitIcon` bounding box from
 * AccessibilityService.takeScreenshot() (never storing or sending full-screen pixels)
 * and decodes the speed-limit digits locally via GofaSpeedSignReader.
 *
 * Does NOT click/perform gestures, does NOT read any other app, and sends nothing off-device.
 */
class NavOverlayAccessibilityService : AccessibilityService() {

  companion object {
    @Volatile
    private var activeInstance: NavOverlayAccessibilityService? = null

    @Volatile
    private var lastSignReadDebug: String = "(chưa đọc ảnh biển tốc độ)"

    @Volatile
    private var lastDirReadDebug: String = "(chưa đọc mũi tên chỉ dẫn)"

    @Volatile
    private var lastTurnDistDebug: String = "(chưa có khoảng cách)"

    @Volatile
    private var lastRoadNameDebug: String = "(chưa có tên đường)"

    @Volatile
    private var lastTrafficSignDiag: String = "(trống)"

    @Volatile
    private var lastDecodedSpeedLimit: Int? = null

    @Volatile
    private var lastDecodedManeuver: ManeuverType? = null

    fun dumpGofaNow(): String {
      val svc = activeInstance ?: return "(Dịch vụ Trợ năng chưa kết nối — hãy bật Trợ năng cho CYD MapHUD trước)"
      svc.scanInteractiveWindows(force = true, forceScreenshot = true)
      val wins = runCatching { svc.windows }.getOrNull().orEmpty()
      val sb = StringBuilder()
      sb.appendLine("Total interactive windows: ${wins.size}")
      sb.appendLine("SignOCR: $lastSignReadDebug (active=${lastDecodedSpeedLimit ?: "-"})")
      sb.appendLine("DirOCR: $lastDirReadDebug (active=${lastDecodedManeuver?.labelVi ?: "-"})")
      sb.appendLine("TurnDist: $lastTurnDistDebug")
      sb.appendLine("RoadName: $lastRoadNameDebug")
      sb.appendLine("TrafficSignLayout: $lastTrafficSignDiag")
      var foundTarget = false
      var nodeBudget = 320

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
    if (node == null || depth > 24 || remaining <= 0) return remaining
    var left = remaining - 1
    val cls = node.className?.toString()?.substringAfterLast('.') ?: "View"
    val vid = node.viewIdResourceName?.substringAfter(":id/", "") ?: ""
    val txt = node.text?.toString()?.replace('\n', ' ')?.trim().orEmpty()
    val cd = node.contentDescription?.toString()?.replace('\n', ' ')?.trim().orEmpty()
    val r = Rect()
    runCatching { node.getBoundsInScreen(r) }
    val indent = "  ".repeat(depth.coerceAtMost(14))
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
    val className: String,
    val text: String,
    val contentDesc: String,
    val viewId: String,
    val rect: Rect,
    val area: Int,
    val centerY: Int,
  )

  private val validSpeedLimits = setOf(20, 30, 40, 50, 60, 70, 80, 90, 100, 110, 120)
  private val exactNumberPattern = Pattern.compile("^\\s*(\\d{1,3})\\s*$")
  private val distPattern = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(km|m)(?![/a-z])", Pattern.CASE_INSENSITIVE)

  private val mainHandler = Handler(Looper.getMainLooper())
  private val ocrExecutor = Executors.newSingleThreadExecutor()
  private val screenshotInFlight = AtomicBoolean(false)

  private var lastScanMs = 0L
  private var lastScreenshotMs = 0L
  private var lastSignature = ""
  private var lastEmitMs = 0L
  private var lastPendingOcrLimit: Int? = null
  private var lastAcceptedOcrLimit: Int? = null
  private var lastAcceptedOcrMs = 0L

  private var lastPendingManeuver: ManeuverType? = null
  private var lastAcceptedManeuver: ManeuverType? = null
  private var lastAcceptedManeuverMs = 0L

  private var lastParsedDistVal: Int? = null
  private var lastParsedDistUnit: String? = null
  private var lastParsedRoadName: String? = null

  private var lastSignIconPkg: String? = null
  private var lastSignIconRect: Rect? = null
  private var lastSignOverlapRect: Rect? = null
  private var lastDirIconRect: Rect? = null

  private val signPollRunnable = object : Runnable {
    override fun run() {
      val pkg = lastSignIconPkg
      val signRect = lastSignIconRect
      val dirRect = lastDirIconRect
      if (activeInstance != null && pkg != null && (signRect != null || dirRect != null)) {
        captureGofaVisuals(pkg, signRect, lastSignOverlapRect, dirRect, force = false)
        mainHandler.postDelayed(this, 1400L)
      }
    }
  }

  override fun onServiceConnected() {
    super.onServiceConnected()
    activeInstance = this
    NavigationNotificationHub.setAccessibilityConnected(true)
    scanInteractiveWindows(force = true, forceScreenshot = true)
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
    scanInteractiveWindows(force = false, forceScreenshot = false)
  }

  override fun onInterrupt() {
    // No ongoing speech/feedback to interrupt.
  }

  override fun onDestroy() {
    activeInstance = null
    mainHandler.removeCallbacks(signPollRunnable)
    ocrExecutor.shutdownNow()
    NavigationNotificationHub.setAccessibilityConnected(false)
    super.onDestroy()
  }

  private fun scanInteractiveWindows(force: Boolean, forceScreenshot: Boolean) {
    val now = SystemClock.elapsedRealtime()
    if (!force && now - lastScanMs < 350L) return
    lastScanMs = now

    val groupedRoots = linkedMapOf<String, MutableList<AccessibilityNodeInfo>>()
    val windowList = runCatching { windows }.getOrNull().orEmpty()
    for (win in windowList) {
      val root = runCatching { win.root }.getOrNull() ?: continue
      val pkg = root.packageName?.toString().orEmpty()
      if (!NavNotificationParser.isGofaPackage(pkg)) continue
      groupedRoots.getOrPut(pkg) { mutableListOf() }.add(root)
    }

    if (groupedRoots.isEmpty()) {
      val activeRoot = runCatching { rootInActiveWindow }.getOrNull()
      val pkg = activeRoot?.packageName?.toString().orEmpty()
      if (activeRoot != null && NavNotificationParser.isGofaPackage(pkg)) {
        groupedRoots.getOrPut(pkg) { mutableListOf() }.add(activeRoot)
      }
    }

    if (groupedRoots.isEmpty()) {
      lastSignIconPkg = null
      lastSignIconRect = null
      lastSignOverlapRect = null
      lastDirIconRect = null
      mainHandler.removeCallbacks(signPollRunnable)
      return
    }

    groupedRoots.forEach { (pkg, roots) ->
      processTargetPackage(pkg, roots, now, forceScreenshot)
    }
  }

  private fun processTargetPackage(
    pkg: String,
    roots: List<AccessibilityNodeInfo>,
    now: Long,
    forceScreenshot: Boolean,
  ) {
    val items = mutableListOf<NodeItem>()
    roots.forEach { root -> collectNodes(root, items, depth = 0) }
    if (items.isEmpty()) return

    // Locate Gofa's image-based speed limit icon, overlapping current-speed badge, and traffic sign layout
    val speedIconNode = items.firstOrNull {
      val id = it.viewId.substringAfter(":id/", "")
      id == "speedSignLimitIcon" && it.rect.width() >= 48 && it.rect.height() >= 48
    } ?: items.firstOrNull {
      // Fallback for compact floating bubble if Gofa uses a small overlay ImageView without the split-screen ID
      val w = it.rect.width()
      val h = it.rect.height()
      val id = it.viewId.substringAfter(":id/", "")
      val ratio = if (h > 0) w.toFloat() / h.toFloat() else 0f
      roots.size >= 1 &&
        it.className.endsWith("ImageView") &&
        (id.contains("speed", ignoreCase = true) || id.contains("limit", ignoreCase = true)) &&
        w in 60..540 && h in 60..540 && ratio in 0.78f..1.25f
    }

    val overlapNode = items.firstOrNull {
      it.viewId.substringAfter(":id/", "") == "speedSignLayoutContent" &&
        !it.rect.isEmpty
    }

    val dirIconNode = items.firstOrNull {
      it.viewId.substringAfter(":id/", "") == "imgDirection" &&
        it.rect.width() >= 36 && it.rect.height() >= 36
    }

    val instructionNode = items.firstOrNull {
      it.viewId.substringAfter(":id/", "") == "txtInstruction" &&
        it.text.isNotBlank()
    }
    val parsedTurnDist = instructionNode?.text?.let { parseTurnDistance(it) }
    if (parsedTurnDist != null) {
      lastParsedDistVal = parsedTurnDist.first
      lastParsedDistUnit = parsedTurnDist.second
      lastTurnDistDebug = "${instructionNode.text} -> ${parsedTurnDist.first} ${parsedTurnDist.second}"
    }

    val roadNameNode = items.firstOrNull {
      it.viewId.substringAfter(":id/", "") == "txtRoadName" &&
        it.text.isNotBlank()
    }
    val parsedRoadName = roadNameNode?.text
      ?.replace('\n', ' ')
      ?.trim()
      ?.takeIf { it.isNotBlank() }
      ?.let { Normalizer.normalize(it, Normalizer.Form.NFC).take(36) }
    if (parsedRoadName != null) {
      lastParsedRoadName = parsedRoadName
      lastRoadNameDebug = parsedRoadName
    }

    val trafficNode = items.firstOrNull {
      it.viewId.substringAfter(":id/", "") == "trafficSignLayout"
    }
    if (trafficNode != null) {
      lastTrafficSignDiag = if (trafficNode.rect.width() > 0 && trafficNode.rect.height() > 0) {
        "${trafficNode.rect.width()}x${trafficNode.rect.height()} @ [${trafficNode.rect.left},${trafficNode.rect.top}-${trafficNode.rect.right},${trafficNode.rect.bottom}]"
      } else {
        "0x0 (không có biển/camera phía trước)"
      }
    }

    val signRectCopy = speedIconNode?.let { Rect(it.rect) }
    val overlapRectCopy = overlapNode?.let { Rect(it.rect) }
    val dirRectCopy = dirIconNode?.let { Rect(it.rect) }

    if (signRectCopy != null || dirRectCopy != null) {
      val wasIdle = lastSignIconPkg == null
      lastSignIconPkg = pkg
      lastSignIconRect = signRectCopy
      lastSignOverlapRect = overlapRectCopy
      lastDirIconRect = dirRectCopy
      if (wasIdle) {
        mainHandler.removeCallbacks(signPollRunnable)
        mainHandler.postDelayed(signPollRunnable, 1400L)
      }
      captureGofaVisuals(pkg, signRectCopy, overlapRectCopy, dirRectCopy, forceScreenshot)
    } else {
      lastSignIconPkg = null
      lastSignIconRect = null
      lastSignOverlapRect = null
      lastDirIconRect = null
      mainHandler.removeCallbacks(signPollRunnable)
    }

    val appLabel = NavNotificationParser.alertAppLabel(pkg)
    val rawParts = items.flatMap { item ->
      buildList {
        if (item.text.isNotBlank()) add(item.text)
        if (item.contentDesc.isNotBlank() && item.contentDesc != item.text) add("cd:${item.contentDesc}")
        val shortId = item.viewId.substringAfter(":id/", "")
        if (shortId.isNotBlank() && (shortId.contains("speed") || shortId.contains("traffic") || shortId.contains("sign") || shortId.contains("cam") || shortId.contains("txt") || shortId.contains("Direction"))) {
          add("#$shortId")
        }
      }
    }.distinct().take(18)
    val rawDiag = rawParts.joinToString(" | ")
    val signature = "$pkg|w${roots.size}|ocr=${lastAcceptedOcrLimit ?: "-"}|dir=${lastAcceptedManeuver?.shortCode ?: "-"}|d=${parsedTurnDist?.first ?: "-"}${parsedTurnDist?.second ?: ""}|r=${parsedRoadName ?: ""}|$rawDiag"

    if (!forceScreenshot && signature == lastSignature && now - lastEmitMs < 2500L) return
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

    val baseParsed = NavNotificationParser.parseGofa(pkg, visibleText, descText, idText)
    val bubbleSpeedLimit = extractSpeedLimitFromBubbles(items)
    val ocrFresh = lastAcceptedOcrLimit?.takeIf { now - lastAcceptedOcrMs < 10_000L }
    val speedLimit = bubbleSpeedLimit ?: ocrFresh ?: baseParsed?.speedLimit

    val dirFresh = lastAcceptedManeuver?.takeIf { now - lastAcceptedManeuverMs < 10_000L }
    val maneuver = dirFresh ?: baseParsed?.maneuver
    val turnDistVal = parsedTurnDist?.first ?: baseParsed?.turnDistValue
    val turnDistUnit = parsedTurnDist?.second ?: baseParsed?.turnDistUnit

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
      if (maneuver != null) append("[${maneuver.labelVi}] ")
      if (turnDistVal != null && turnDistUnit != null) append("[${turnDistVal}${turnDistUnit}] ")
      if (parsedRoadName != null) append("[$parsedRoadName] ")
      if (signRectCopy != null) append("[$lastSignReadDebug] ")
      if (dirRectCopy != null) append("[$lastDirReadDebug] ")
      append(rawDiag)
    }
    NavigationNotificationHub.emitOverlayDiagnostic(
      pkg = pkg,
      appLabel = appLabel,
      summary = diagWithResult,
      timestamp = NavNotificationParser.nowText(),
    )

    if (speedLimit == null && cameraAlert == null && roadSign == null && maneuver == null && turnDistVal == null && parsedRoadName == null) return

    val summaryParts = buildList {
      if (speedLimit != null) add("Max $speedLimit km/h")
      if (maneuver != null) add(maneuver.labelVi)
      if (turnDistVal != null && turnDistUnit != null) add("$turnDistVal $turnDistUnit")
      if (parsedRoadName != null) add(parsedRoadName)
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
        turnDistValue = turnDistVal,
        turnDistUnit = turnDistUnit,
        streetLabel = parsedRoadName ?: baseParsed?.streetLabel,
        speedLimit = speedLimit,
        roadSign = roadSign,
        signDistMeters = if (roadSign != null) distMeters else null,
        cameraAlert = cameraAlert,
        cameraDistMeters = if (cameraAlert != null) distMeters else null,
      )
    )
  }

  private fun parseTurnDistance(raw: String): Pair<Int, String>? {
    val folded = NavNotificationParser.foldAscii(raw)
    val m = distPattern.matcher(folded)
    if (!m.find()) return null
    val num = m.group(1)?.replace(',', '.')?.toFloatOrNull() ?: return null
    val unit = m.group(2)?.lowercase().orEmpty()
    return when {
      unit == "km" && num % 1f != 0f -> (num * 1000f).toInt() to "m"
      unit == "km" -> num.toInt().coerceAtLeast(1) to "km"
      else -> num.toInt().coerceAtLeast(0) to "m"
    }
  }

  private fun captureGofaVisuals(
    pkg: String,
    iconRect: Rect?,
    overlapRect: Rect?,
    dirRect: Rect?,
    force: Boolean,
  ) {
    if (iconRect == null && dirRect == null) return
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      lastSignReadDebug = "Cần Android 11+ để đọc ảnh biển tốc độ"
      lastDirReadDebug = "Cần Android 11+ để đọc mũi tên chỉ dẫn"
      return
    }
    val now = SystemClock.elapsedRealtime()
    val minGap = if (force) 450L else 1100L
    if (now - lastScreenshotMs < minGap) return
    if (!screenshotInFlight.compareAndSet(false, true)) return
    lastScreenshotMs = now

    try {
      takeScreenshot(
        Display.DEFAULT_DISPLAY,
        ocrExecutor,
        object : TakeScreenshotCallback {
          override fun onSuccess(screenshot: ScreenshotResult) {
            try {
              val hb = screenshot.hardwareBuffer
              val cs = screenshot.colorSpace
              val hwBitmap = Bitmap.wrapHardwareBuffer(hb, cs)
              hb.close()
              if (hwBitmap == null) {
                lastSignReadDebug = "không tạo được bitmap"
                return
              }

              val swBitmap = try {
                hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
              } finally {
                hwBitmap.recycle()
              }
              if (swBitmap == null) {
                lastSignReadDebug = "không copy được bitmap"
                return
              }

              val finishNow = SystemClock.elapsedRealtime()
              var acceptedSpeed: Int? = null
              var acceptedDir: ManeuverType? = null
              var anyChanged = false

              try {
                // 1. Speed limit red-ring sign (#speedSignLimitIcon)
                if (iconRect != null) {
                  val pad = 4
                  val left = (iconRect.left - pad).coerceIn(0, swBitmap.width - 1)
                  val top = (iconRect.top - pad).coerceIn(0, swBitmap.height - 1)
                  val right = (iconRect.right + pad).coerceIn(left + 1, swBitmap.width)
                  val bottom = (iconRect.bottom + pad).coerceIn(top + 1, swBitmap.height)
                  val cropW = right - left
                  val cropH = bottom - top

                  val crop = Bitmap.createBitmap(swBitmap, left, top, cropW, cropH)
                  val localOverlap = overlapRect?.let { ov ->
                    val inter = Rect()
                    if (inter.setIntersect(ov, Rect(left, top, right, bottom))) {
                      inter.offset(-left, -top)
                      inter
                    } else {
                      null
                    }
                  }
                  val result = try {
                    GofaSpeedSignReader.readSpeedLimit(crop, localOverlap)
                  } finally {
                    if (crop !== swBitmap) crop.recycle()
                  }

                  val detected = result.speedLimit
                  acceptedSpeed = when {
                    detected != null && result.confidence >= 0.72f && result.margin >= 0.04f -> {
                      lastPendingOcrLimit = detected
                      detected
                    }
                    detected != null && detected == lastPendingOcrLimit && result.confidence >= 0.56f && result.margin >= 0.03f -> {
                      detected
                    }
                    else -> {
                      lastPendingOcrLimit = detected
                      null
                    }
                  }

                  lastSignReadDebug = if (acceptedSpeed != null) {
                    "OCR=$acceptedSpeed (${"%.2f".format(result.confidence)}) ${result.debugSummary}"
                  } else {
                    "OCR? ${result.debugSummary}"
                  }

                  if (acceptedSpeed != null) {
                    if (acceptedSpeed != lastAcceptedOcrLimit) anyChanged = true
                    lastAcceptedOcrLimit = acceptedSpeed
                    lastAcceptedOcrMs = finishNow
                    lastDecodedSpeedLimit = acceptedSpeed
                  }
                }

                // 2. Turn direction arrow (#imgDirection)
                if (dirRect != null) {
                  val pad = 4
                  val left = (dirRect.left - pad).coerceIn(0, swBitmap.width - 1)
                  val top = (dirRect.top - pad).coerceIn(0, swBitmap.height - 1)
                  val right = (dirRect.right + pad).coerceIn(left + 1, swBitmap.width)
                  val bottom = (dirRect.bottom + pad).coerceIn(top + 1, swBitmap.height)
                  val cropW = right - left
                  val cropH = bottom - top

                  val dirCrop = Bitmap.createBitmap(swBitmap, left, top, cropW, cropH)
                  val dirResult = try {
                    GofaDirectionArrowReader.readManeuver(dirCrop)
                  } finally {
                    if (dirCrop !== swBitmap) dirCrop.recycle()
                  }

                  val detectedDir = dirResult.maneuver
                  acceptedDir = when {
                    detectedDir != null && dirResult.confidence >= 0.65f && dirResult.margin >= 0.05f -> {
                      lastPendingManeuver = detectedDir
                      detectedDir
                    }
                    detectedDir != null && detectedDir == lastPendingManeuver && dirResult.confidence >= 0.50f && dirResult.margin >= 0.03f -> {
                      detectedDir
                    }
                    else -> {
                      lastPendingManeuver = detectedDir
                      null
                    }
                  }

                  lastDirReadDebug = if (acceptedDir != null) {
                    "Dir=${acceptedDir.shortCode} (${"%.2f".format(dirResult.confidence)}) ${dirResult.debugSummary}"
                  } else {
                    "Dir? ${dirResult.debugSummary}"
                  }

                  if (acceptedDir != null) {
                    if (acceptedDir != lastAcceptedManeuver) anyChanged = true
                    lastAcceptedManeuver = acceptedDir
                    lastAcceptedManeuverMs = finishNow
                    lastDecodedManeuver = acceptedDir
                  }
                }
              } finally {
                swBitmap.recycle()
              }

              val speedToEmit = acceptedSpeed ?: lastAcceptedOcrLimit?.takeIf { finishNow - lastAcceptedOcrMs < 10_000L }
              val dirToEmit = acceptedDir ?: lastAcceptedManeuver?.takeIf { finishNow - lastAcceptedManeuverMs < 10_000L }
              val distValToEmit = lastParsedDistVal
              val distUnitToEmit = lastParsedDistUnit

              if ((speedToEmit != null || dirToEmit != null) && (anyChanged || finishNow - lastEmitMs >= 2000L)) {
                lastEmitMs = finishNow
                val appLabel = NavNotificationParser.alertAppLabel(pkg)
                val ts = NavNotificationParser.nowText()
                val diagParts = buildList {
                  if (speedToEmit != null) add("Max $speedToEmit")
                  if (dirToEmit != null) add(dirToEmit.labelVi)
                  if (distValToEmit != null && distUnitToEmit != null) add("${distValToEmit}${distUnitToEmit}")
                  if (lastParsedRoadName != null) add(lastParsedRoadName!!)
                }
                val summary = diagParts.joinToString(" • ")
                NavigationNotificationHub.emitOverlayDiagnostic(
                  pkg = pkg,
                  appLabel = appLabel,
                  summary = "[${summary}] $lastSignReadDebug | $lastDirReadDebug",
                  timestamp = ts,
                )
                NavigationNotificationHub.emitUpdate(
                  ParsedNavUpdate(
                    source = "GOFA",
                    appLabel = appLabel,
                    packageName = pkg,
                    timestamp = ts,
                    rawSummary = "$summary (Gofa)",
                    maneuver = dirToEmit,
                    turnDistValue = distValToEmit,
                    turnDistUnit = distUnitToEmit,
                    streetLabel = lastParsedRoadName,
                    speedLimit = speedToEmit,
                  )
                )
              }
            } catch (e: Throwable) {
              lastSignReadDebug = "lỗi OCR: ${e.message ?: e.javaClass.simpleName}"
            } finally {
              screenshotInFlight.set(false)
            }
          }

          override fun onFailure(errorCode: Int) {
            lastSignReadDebug = "takeScreenshot lỗi #$errorCode"
            lastDirReadDebug = "takeScreenshot lỗi #$errorCode"
            screenshotInFlight.set(false)
          }
        },
      )
    } catch (e: Throwable) {
      lastSignReadDebug = "takeScreenshot exc: ${e.message ?: e.javaClass.simpleName}"
      screenshotInFlight.set(false)
    }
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
      if (item.area in 1200..350_000) {
        score += 5
      }
      candidates.add(Candidate(value = num, score = score, area = item.area, centerY = item.centerY))
    }

    if (candidates.isEmpty()) return null
    return candidates.maxWithOrNull(
      compareBy<Candidate> { it.score }
        .thenBy { it.area }
        .thenBy { -it.centerY }
    )?.value
  }

  private fun detectCameraHint(folded: String): RoadSignType? = when {
    folded.contains("redlight") || folded.contains("red light") || folded.contains("traffic light") || folded.contains("den do") -> RoadSignType.RED_LIGHT_CAM
    folded.contains("speedcam") || folded.contains("speed cam") || folded.contains("camera") || folded.contains("phat nguoi") -> RoadSignType.SPEED_CAM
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
    if (node == null || depth > 24 || out.size >= 280) return

    val cls = node.className?.toString().orEmpty()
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
      out.add(
        NodeItem(
          className = cls,
          text = txt,
          contentDesc = cd,
          viewId = vid,
          rect = rect,
          area = area,
          centerY = rect.centerY(),
        )
      )
    }

    val count = node.childCount
    for (i in 0 until count) {
      if (out.size >= 280) break
      val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
      collectNodes(child, out, depth + 1)
    }
  }
}
