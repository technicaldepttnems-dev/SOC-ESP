package com.example.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lightweight, 100% offline, zero-dependency speed-limit sign reader tailored for
 * Gofa's `#speedSignLimitIcon` ImageView (a crisp red-ring white-interior circular
 * sign with bold black digits such as 20, 30, 40, 50, 60, 70, 80, 90, 100, 110, 120).
 *
 * Also handles the bottom-right corner overlap caused by Gofa's current-speed
 * badge (`#speedSignLayoutContent`) tucking against the speed-limit circle.
 */
object GofaSpeedSignReader {

  data class ReadResult(
    val speedLimit: Int?,
    val confidence: Float,
    val margin: Float,
    val redCoverage: Float,
    val debugSummary: String,
  )

  private const val NORM_W = 44
  private const val NORM_H = 30
  private const val DIGIT_W = 22
  private const val DIGIT_H = 30

  private val CANDIDATES = listOf(20, 30, 40, 50, 60, 70, 80, 90, 100, 110, 120)

  private data class Template(
    val label: String,
    val value: Int,
    val mask: FloatArray, // normalized to [0..1] in NORM_W x NORM_H
    val aspect: Float,    // tight crop width / height
    val digitCount: Int,
  )

  private data class DigitTemplate(
    val digit: Char,
    val mask: FloatArray, // DIGIT_W x DIGIT_H
    val aspect: Float,
  )

  @Volatile
  private var fullTemplates: List<Template>? = null

  @Volatile
  private var singleDigitTemplates: List<DigitTemplate>? = null

  private fun ensureTemplates() {
    if (fullTemplates != null && singleDigitTemplates != null) return
    synchronized(this) {
      if (fullTemplates != null && singleDigitTemplates != null) return

      val typefaces = listOf(
        Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD),
        Typeface.create("sans-serif-condensed", Typeface.BOLD),
        Typeface.create(Typeface.DEFAULT_BOLD, Typeface.BOLD),
      ).distinct()

      val spacings = listOf(0f, -0.05f)
      val scaleXs = listOf(0.62f, 0.78f, 1.0f)

      val builtFull = mutableListOf<Template>()
      for (v in CANDIDATES) {
        val label = v.toString()
        for (tf in typefaces) {
          for (sx in scaleXs) {
            for (ls in spacings) {
              val rendered = renderTextMask(label, tf, ls, sx, NORM_W, NORM_H) ?: continue
              builtFull.add(
                Template(
                  label = label,
                  value = v,
                  mask = rendered.first,
                  aspect = rendered.second,
                  digitCount = label.length,
                )
              )
            }
          }
        }
      }

      val builtDigits = mutableListOf<DigitTemplate>()
      for (ch in '0'..'9') {
        for (tf in typefaces) {
          for (sx in scaleXs) {
            val rendered = renderTextMask(ch.toString(), tf, 0f, sx, DIGIT_W, DIGIT_H) ?: continue
            builtDigits.add(
              DigitTemplate(
                digit = ch,
                mask = rendered.first,
                aspect = rendered.second,
              )
            )
          }
        }
      }

      fullTemplates = builtFull
      singleDigitTemplates = builtDigits
    }
  }

  private fun renderTextMask(
    text: String,
    typeface: Typeface,
    letterSpacing: Float,
    scaleX: Float,
    outW: Int,
    outH: Int,
  ): Pair<FloatArray, Float>? {
    val size = 180
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    canvas.drawColor(Color.WHITE)

    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.BLACK
      this.typeface = typeface
      textSize = 72f
      textAlign = Paint.Align.CENTER
      this.letterSpacing = letterSpacing
      textScaleX = scaleX
    }
    val fm = paint.fontMetrics
    val baseline = size / 2f - (fm.ascent + fm.descent) / 2f
    canvas.drawText(text, size / 2f, baseline, paint)

    val px = IntArray(size * size)
    bmp.getPixels(px, 0, size, 0, 0, size, size)
    bmp.recycle()

    var minX = size
    var minY = size
    var maxX = -1
    var maxY = -1
    for (y in 0 until size) {
      val row = y * size
      for (x in 0 until size) {
        val c = px[row + x]
        val luma = (Color.red(c) + Color.green(c) + Color.blue(c)) / 3
        if (luma < 140) {
          if (x < minX) minX = x
          if (x > maxX) maxX = x
          if (y < minY) minY = y
          if (y > maxY) maxY = y
        }
      }
    }
    if (maxX <= minX || maxY <= minY) return null

    val bw = (maxX - minX + 1).toFloat()
    val bh = (maxY - minY + 1).toFloat()
    val aspect = bw / bh
    val mask = resampleGrayMask(px, size, size, minX, minY, maxX, maxY, outW, outH) { c ->
      val luma = (Color.red(c) + Color.green(c) + Color.blue(c)) / 3f
      ((255f - luma) / 255f).coerceIn(0f, 1f)
    }
    return mask to aspect
  }

  private fun resampleGrayMask(
    src: IntArray,
    srcW: Int,
    srcH: Int,
    minX: Int,
    minY: Int,
    maxX: Int,
    maxY: Int,
    outW: Int,
    outH: Int,
    intensity: (Int) -> Float,
  ): FloatArray {
    val out = FloatArray(outW * outH)
    val bw = (maxX - minX + 1).coerceAtLeast(1)
    val bh = (maxY - minY + 1).coerceAtLeast(1)
    for (oy in 0 until outH) {
      val y0 = minY + (oy * bh) / outH
      val y1 = (minY + ((oy + 1) * bh) / outH).coerceAtLeast(y0 + 1).coerceAtMost(srcH)
      for (ox in 0 until outW) {
        val x0 = minX + (ox * bw) / outW
        val x1 = (minX + ((ox + 1) * bw) / outW).coerceAtLeast(x0 + 1).coerceAtMost(srcW)
        var sum = 0f
        var cnt = 0
        for (sy in y0 until y1) {
          val row = sy * srcW
          for (sx in x0 until x1) {
            sum += intensity(src[row + sx])
            cnt++
          }
        }
        out[oy * outW + ox] = if (cnt > 0) sum / cnt else 0f
      }
    }
    return out
  }

  private fun resampleBinaryMask(
    bin: BooleanArray,
    srcW: Int,
    minX: Int,
    minY: Int,
    maxX: Int,
    maxY: Int,
    outW: Int,
    outH: Int,
  ): FloatArray {
    val out = FloatArray(outW * outH)
    val bw = (maxX - minX + 1).coerceAtLeast(1)
    val bh = (maxY - minY + 1).coerceAtLeast(1)
    for (oy in 0 until outH) {
      val y0 = minY + (oy * bh) / outH
      val y1 = (minY + ((oy + 1) * bh) / outH).coerceAtLeast(y0 + 1)
      for (ox in 0 until outW) {
        val x0 = minX + (ox * bw) / outW
        val x1 = (minX + ((ox + 1) * bw) / outW).coerceAtLeast(x0 + 1)
        var sum = 0f
        var cnt = 0
        for (sy in y0 until y1) {
          val row = sy * srcW
          for (sx in x0 until x1) {
            if (bin[row + sx]) sum += 1f
            cnt++
          }
        }
        out[oy * outW + ox] = if (cnt > 0) sum / cnt else 0f
      }
    }
    return out
  }

  fun readSpeedLimit(rawCrop: Bitmap, excludeLocalRect: Rect? = null): ReadResult {
    ensureTemplates()

    val srcW = rawCrop.width
    val srcH = rawCrop.height
    if (srcW < 36 || srcH < 36) {
      return ReadResult(null, 0f, 0f, 0f, "crop quá nhỏ ${srcW}x${srcH}")
    }

    val maxDim = 128
    val scale = maxDim.toFloat() / max(srcW, srcH).toFloat()
    val w = (srcW * scale).roundToInt().coerceIn(36, maxDim)
    val h = (srcH * scale).roundToInt().coerceIn(36, maxDim)
    val scaled = if (srcW != w || srcH != h) {
      Bitmap.createScaledBitmap(rawCrop, w, h, true)
    } else {
      rawCrop
    }

    val pixels = IntArray(w * h)
    scaled.getPixels(pixels, 0, w, 0, 0, w, h)
    if (scaled !== rawCrop) scaled.recycle()

    // Map optional overlap rect (e.g. Gofa current-speed green bubble) into scaled coordinates
    val exLeft: Int
    val exTop: Int
    val exRight: Int
    val exBottom: Int
    val hasExclude = excludeLocalRect != null && !excludeLocalRect.isEmpty
    if (hasExclude) {
      exLeft = ((excludeLocalRect!!.left * scale) - 3f).toInt().coerceIn(0, w)
      exTop = ((excludeLocalRect.top * scale) - 3f).toInt().coerceIn(0, h)
      exRight = ((excludeLocalRect.right * scale) + 3f).toInt().coerceIn(0, w)
      exBottom = ((excludeLocalRect.bottom * scale) + 3f).toInt().coerceIn(0, h)
    } else {
      exLeft = w
      exTop = h
      exRight = -1
      exBottom = -1
    }

    fun isExcluded(x: Int, y: Int): Boolean =
      hasExclude && x in exLeft until exRight && y in exTop until exBottom

    // Step 1: Locate red border pixels (excluding overlap bubble)
    var redMinX = w
    var redMinY = h
    var redMaxX = -1
    var redMaxY = -1
    var redCount = 0
    val isRed = BooleanArray(w * h)

    for (y in 0 until h) {
      val row = y * w
      for (x in 0 until w) {
        if (isExcluded(x, y)) continue
        val c = pixels[row + x]
        val r = Color.red(c)
        val g = Color.green(c)
        val b = Color.blue(c)
        if (r >= 145 && r > g * 1.55f && r > b * 1.55f && (r - max(g, b)) >= 55) {
          isRed[row + x] = true
          redCount++
          if (x < redMinX) redMinX = x
          if (x > redMaxX) redMaxX = x
          if (y < redMinY) redMinY = y
          if (y > redMaxY) redMaxY = y
        }
      }
    }

    if (redCount < 60 || redMaxX - redMinX < w * 0.45f || redMaxY - redMinY < h * 0.45f) {
      return ReadResult(null, 0f, 0f, 0f, "không thấy viền đỏ (red=$redCount)")
    }

    // Fit circle center & radius robustly even if bottom-right arc is clipped by current-speed bubble
    val estW = (redMaxX - redMinX + 1).toFloat()
    val estH = (redMaxY - redMinY + 1).toFloat()
    val cx = (redMinX + redMaxX) / 2f
    val cy = (redMinY + redMaxY) / 2f
    val outerR = min(estW, estH) / 2f

    // Verify red ring presence along 36 angular samples (skipping excluded overlap angles)
    var arcChecked = 0
    var arcHit = 0
    for (i in 0 until 36) {
      val angle = i * (2.0 * PI / 36.0)
      val ca = cos(angle).toFloat()
      val sa = sin(angle).toFloat()
      // Check sample band r = 0.72..0.98 of outerR
      val checkX = (cx + ca * outerR * 0.85f).roundToInt()
      val checkY = (cy + sa * outerR * 0.85f).roundToInt()
      if (checkX !in 0 until w || checkY !in 0 until h) continue
      if (isExcluded(checkX, checkY)) continue
      arcChecked++
      var foundRed = false
      for (t in 0..4) {
        val rr = outerR * (0.72f + t * 0.065f)
        val sx = (cx + ca * rr).roundToInt().coerceIn(0, w - 1)
        val sy = (cy + sa * rr).roundToInt().coerceIn(0, h - 1)
        if (isRed[sy * w + sx]) {
          foundRed = true
          break
        }
      }
      if (foundRed) arcHit++
    }
    val redCoverage = if (arcChecked > 0) arcHit.toFloat() / arcChecked.toFloat() else 0f
    if (redCoverage < 0.45f) {
      return ReadResult(null, 0f, 0f, redCoverage, "viền đỏ thấp=${"%.2f".format(redCoverage)}")
    }

    // Measure exact inner white radius along the 4 cardinal rays inside the red ring
    fun rayInnerWhiteDist(dx: Float, dy: Float): Float {
      var d = outerR * 0.2f
      val maxD = outerR * 0.92f
      while (d < maxD) {
        val sx = (cx + dx * d).roundToInt()
        val sy = (cy + dy * d).roundToInt()
        if (sx !in 0 until w || sy !in 0 until h) break
        if (isRed[sy * w + sx]) return d
        d += 1f
      }
      return outerR * 0.70f
    }
    val leftIn = rayInnerWhiteDist(-1f, 0f)
    val rightIn = rayInnerWhiteDist(1f, 0f)
    val topIn = rayInnerWhiteDist(0f, -1f)
    val botIn = rayInnerWhiteDist(0f, 1f)
    val innerR = (min(min(leftIn, rightIn), min(topIn, botIn)) * 0.93f).coerceAtLeast(outerR * 0.45f)

    // Step 2: Gather luminance stats strictly inside the white disk
    val lumas = ArrayList<Int>(2000)
    val innerR2 = innerR * innerR
    val yStart = max(0, (cy - innerR).toInt())
    val yEnd = min(h - 1, (cy + innerR).toInt())
    val xStart = max(0, (cx - innerR).toInt())
    val xEnd = min(w - 1, (cx + innerR).toInt())

    for (y in yStart..yEnd) {
      val dy = y - cy
      val row = y * w
      for (x in xStart..xEnd) {
        if (isExcluded(x, y)) continue
        val dx = x - cx
        if (dx * dx + dy * dy > innerR2) continue
        if (isRed[row + x]) continue
        val c = pixels[row + x]
        val l = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)).roundToInt()
        lumas.add(l)
      }
    }
    if (lumas.size < 120) {
      return ReadResult(null, 0f, 0f, redCoverage, "vùng trắng quá nhỏ=${lumas.size}")
    }
    lumas.sort()
    val p05 = lumas[(lumas.size * 0.05f).toInt().coerceIn(0, lumas.lastIndex)]
    val p90 = lumas[(lumas.size * 0.90f).toInt().coerceIn(0, lumas.lastIndex)]
    val contrast = p90 - p05
    if (contrast < 80) {
      return ReadResult(null, 0f, 0f, redCoverage, "tương phản thấp=$contrast")
    }
    val thresh = p05 + contrast * 0.52f

    // Build binary dark-digit mask inside inner circle (ignoring stray reddish pixels)
    val dark = BooleanArray(w * h)
    for (y in yStart..yEnd) {
      val dy = y - cy
      val row = y * w
      for (x in xStart..xEnd) {
        if (isExcluded(x, y)) continue
        val dx = x - cx
        if (dx * dx + dy * dy > innerR2) continue
        val c = pixels[row + x]
        val r = Color.red(c)
        val g = Color.green(c)
        val b = Color.blue(c)
        if (r - max(g, b) > 45) continue // ignore red ring anti-alias
        val l = 0.299f * r + 0.587f * g + 0.114f * b
        if (l <= thresh) {
          dark[row + x] = true
        }
      }
    }

    // Remove isolated single-pixel specks
    val clean = BooleanArray(w * h)
    var dMinX = w
    var dMinY = h
    var dMaxX = -1
    var dMaxY = -1
    var darkCount = 0
    for (y in (yStart + 1) until yEnd) {
      val row = y * w
      for (x in (xStart + 1) until xEnd) {
        if (!dark[row + x]) continue
        var n = 0
        if (dark[row - w + x - 1]) n++
        if (dark[row - w + x]) n++
        if (dark[row - w + x + 1]) n++
        if (dark[row + x - 1]) n++
        if (dark[row + x + 1]) n++
        if (dark[row + w + x - 1]) n++
        if (dark[row + w + x]) n++
        if (dark[row + w + x + 1]) n++
        if (n >= 2) {
          clean[row + x] = true
          darkCount++
          if (x < dMinX) dMinX = x
          if (x > dMaxX) dMaxX = x
          if (y < dMinY) dMinY = y
          if (y > dMaxY) dMaxY = y
        }
      }
    }

    val dw = dMaxX - dMinX + 1
    val dh = dMaxY - dMinY + 1
    if (darkCount < 35 || dw < 10 || dh < 14) {
      return ReadResult(null, 0f, 0f, redCoverage, "chữ quá nhỏ ${dw}x${dh} px=$darkCount")
    }

    val aspect = dw.toFloat() / dh.toFloat()
    val fillRatio = darkCount.toFloat() / (dw * dh).toFloat()
    if (aspect !in 0.42f..2.65f || fillRatio !in 0.14f..0.75f) {
      return ReadResult(
        null,
        0f,
        0f,
        redCoverage,
        "hình dạng lạ ${dw}x${dh} ar=${"%.2f".format(aspect)} fill=${"%.2f".format(fillRatio)}",
      )
    }

    // Step 3: Full-number template matching + aspect-ratio compatibility
    val normMask = resampleBinaryMask(clean, w, dMinX, dMinY, dMaxX, dMaxY, NORM_W, NORM_H)
    val fullBestPerVal = mutableMapOf<Int, Float>()
    for (tpl in fullTemplates.orEmpty()) {
      val sim = combinedSimilarity(normMask, tpl.mask)
      val arDiff = abs(aspect - tpl.aspect) / max(aspect, tpl.aspect)
      val arPenalty = if (arDiff > 0.18f) (arDiff - 0.18f) * 0.90f else 0f
      val score = (sim - arPenalty).coerceIn(0f, 1f)
      val prev = fullBestPerVal[tpl.value] ?: -1f
      if (score > prev) fullBestPerVal[tpl.value] = score
    }

    // Step 4: Per-digit split matching (strongly separates leading digit in 30/50/60/80/90 & 100/110/120)
    val digitSegments = segmentColumns(clean, w, dMinX, dMinY, dMaxX, dMaxY)
    val digitBonusPerVal = mutableMapOf<Int, Float>()
    if (digitSegments.size == 2 || digitSegments.size == 3) {
      val segScores = digitSegments.map { (sx0, sx1) ->
        matchSingleDigit(clean, w, sx0, dMinY, sx1, dMaxY)
      }
      for (v in CANDIDATES) {
        val label = v.toString()
        if (label.length != segScores.size) continue
        var weightedSum = 0f
        var weightTotal = 0f
        for (i in label.indices) {
          val ch = label[i]
          // Leading digit(s) carry extra weight because every VN limit ends in '0'
          val weight = when {
            label.length == 2 && i == 0 -> 2.4f
            label.length == 3 && i == 1 -> 2.4f
            else -> 1.0f
          }
          weightedSum += (segScores[i][ch] ?: 0f) * weight
          weightTotal += weight
        }
        digitBonusPerVal[v] = if (weightTotal > 0f) weightedSum / weightTotal else 0f
      }
    }

    val ranked = CANDIDATES.map { v ->
      val fullScore = fullBestPerVal[v] ?: 0f
      val digitScore = digitBonusPerVal[v]
      val finalScore = if (digitScore != null) {
        fullScore * 0.45f + digitScore * 0.55f
      } else {
        fullScore
      }
      v to finalScore
    }.sortedByDescending { it.second }

    val best = ranked[0]
    val second = ranked.getOrNull(1) ?: (0 to 0f)
    val margin = best.second - second.second
    val top3 = ranked.take(3).joinToString(" ") { "${it.first}:${"%.2f".format(it.second)}" }
    val diag = "red=${"%.2f".format(redCoverage)} box=${dw}x${dh} seg=${digitSegments.size} [$top3]"

    return if (best.second >= 0.52f) {
      ReadResult(best.first, best.second, margin, redCoverage, diag)
    } else {
      ReadResult(null, best.second, margin, redCoverage, "thấp $diag")
    }
  }

  private fun segmentColumns(
    bin: BooleanArray,
    srcW: Int,
    minX: Int,
    minY: Int,
    maxX: Int,
    maxY: Int,
  ): List<Pair<Int, Int>> {
    val colCount = IntArray(maxX - minX + 1)
    for (x in minX..maxX) {
      var cnt = 0
      for (y in minY..maxY) {
        if (bin[y * srcW + x]) cnt++
      }
      colCount[x - minX] = cnt
    }
    val segments = mutableListOf<Pair<Int, Int>>()
    var inSeg = false
    var segStart = 0
    for (i in colCount.indices) {
      if (colCount[i] > 0 && !inSeg) {
        inSeg = true
        segStart = minX + i
      } else if (colCount[i] == 0 && inSeg) {
        inSeg = false
        val segEnd = minX + i - 1
        if (segEnd - segStart + 1 >= 2) {
          segments.add(segStart to segEnd)
        }
      }
    }
    if (inSeg) {
      val segEnd = maxX
      if (segEnd - segStart + 1 >= 2) {
        segments.add(segStart to segEnd)
      }
    }
    return segments
  }

  private fun matchSingleDigit(
    bin: BooleanArray,
    srcW: Int,
    minX: Int,
    minY: Int,
    maxX: Int,
    maxY: Int,
  ): Map<Char, Float> {
    // Tight vertical crop per individual digit
    var tMinY = maxY
    var tMaxY = minY
    for (y in minY..maxY) {
      for (x in minX..maxX) {
        if (bin[y * srcW + x]) {
          if (y < tMinY) tMinY = y
          if (y > tMaxY) tMaxY = y
        }
      }
    }
    if (tMaxY <= tMinY) return emptyMap()
    val aspect = (maxX - minX + 1).toFloat() / (tMaxY - tMinY + 1).toFloat()
    val mask = resampleBinaryMask(bin, srcW, minX, tMinY, maxX, tMaxY, DIGIT_W, DIGIT_H)

    val out = mutableMapOf<Char, Float>()
    for (tpl in singleDigitTemplates.orEmpty()) {
      val sim = combinedSimilarity(mask, tpl.mask)
      val arDiff = abs(aspect - tpl.aspect) / max(aspect, tpl.aspect)
      val arPenalty = if (arDiff > 0.22f) (arDiff - 0.22f) * 0.95f else 0f
      val score = (sim - arPenalty).coerceIn(0f, 1f)
      val prev = out[tpl.digit] ?: -1f
      if (score > prev) out[tpl.digit] = score
    }
    return out
  }

  /**
   * Combines Cosine similarity + soft Dice overlap for robustness against
   * slightly thinner/thicker traffic-sign font strokes.
   */
  private fun combinedSimilarity(a: FloatArray, b: FloatArray): Float {
    var dot = 0f
    var na = 0f
    var nb = 0f
    var inter = 0f
    var sumA = 0f
    var sumB = 0f
    for (i in a.indices) {
      val av = a[i]
      val bv = b[i]
      dot += av * bv
      na += av * av
      nb += bv * bv
      inter += min(av, bv)
      sumA += av
      sumB += bv
    }
    if (na <= 1e-5f || nb <= 1e-5f) return 0f
    val cosine = dot / (sqrt(na) * sqrt(nb))
    val dice = (2f * inter) / (sumA + sumB)
    return (cosine * 0.55f + dice * 0.45f).coerceIn(0f, 1f)
  }
}
