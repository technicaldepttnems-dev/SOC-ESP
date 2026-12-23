package com.example.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.example.model.ManeuverType
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Lightweight, 100% offline, zero-dependency turn-arrow classifier tailored for
 * Gofa's `#imgDirection` ImageView (crisp white vector turn arrow on dark green).
 *
 * Uses runtime-rendered canonical vector arrow templates (including rounded-elbow
 * variants matching Gofa's icon style) combined with soft Dice + Cosine similarity
 * and aspect-ratio compatibility.
 */
object GofaDirectionArrowReader {

  data class ReadResult(
    val maneuver: ManeuverType?,
    val confidence: Float,
    val margin: Float,
    val debugSummary: String,
  )

  private const val GRID = 28

  private data class ArrowTemplate(
    val maneuver: ManeuverType,
    val mask: FloatArray,
    val aspect: Float,
  )

  @Volatile
  private var templates: List<ArrowTemplate>? = null

  private fun ensureTemplates() {
    if (templates != null) return
    synchronized(this) {
      if (templates != null) return
      val built = mutableListOf<ArrowTemplate>()

      fun add(maneuver: ManeuverType, mirrorX: Boolean = false, drawFn: (Canvas, Paint, Paint) -> Unit) {
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        if (mirrorX) {
          canvas.scale(-1f, 1f, size / 2f, size / 2f)
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = Color.WHITE
          style = Paint.Style.STROKE
          strokeWidth = 14f
          strokeCap = Paint.Cap.ROUND
          strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = Color.WHITE
          style = Paint.Style.FILL
        }
        drawFn(canvas, stroke, fill)

        val maskAndAspect = extractNormalizedMask(bmp, size, size)
        bmp.recycle()
        if (maskAndAspect != null) {
          built.add(ArrowTemplate(maneuver, maskAndAspect.first, maskAndAspect.second))
        }
      }

      // 1. STRAIGHT (upward arrow)
      add(ManeuverType.STRAIGHT) { c, s, f ->
        c.drawLine(64f, 110f, 64f, 34f, s)
        val head = Path().apply {
          moveTo(64f, 14f)
          lineTo(36f, 48f)
          lineTo(92f, 48f)
          close()
        }
        c.drawPath(head, f)
      }

      // 2. LEFT (90° left turn — both sharp-elbow and rounded-elbow variants matching Gofa)
      val drawLeftSharp: (Canvas, Paint, Paint) -> Unit = { c, s, f ->
        val p = Path().apply {
          moveTo(86f, 110f)
          lineTo(86f, 52f)
          lineTo(36f, 52f)
        }
        c.drawPath(p, s)
        val head = Path().apply {
          moveTo(16f, 52f)
          lineTo(48f, 26f)
          lineTo(48f, 78f)
          close()
        }
        c.drawPath(head, f)
      }
      val drawLeftRounded: (Canvas, Paint, Paint) -> Unit = { c, s, f ->
        val p = Path().apply {
          moveTo(86f, 110f)
          lineTo(86f, 72f)
          quadTo(86f, 48f, 62f, 48f)
          lineTo(36f, 48f)
        }
        c.drawPath(p, s)
        val head = Path().apply {
          moveTo(16f, 48f)
          lineTo(48f, 22f)
          lineTo(48f, 74f)
          close()
        }
        c.drawPath(head, f)
      }
      // Variant 3: stem rises then slight diagonal shoulder left (like Gofa's screenshot arrow)
      val drawLeftGofa: (Canvas, Paint, Paint) -> Unit = { c, s, f ->
        val p = Path().apply {
          moveTo(84f, 110f)
          lineTo(84f, 68f)
          quadTo(84f, 40f, 54f, 38f)
          lineTo(34f, 38f)
        }
        c.drawPath(p, s)
        val head = Path().apply {
          moveTo(16f, 38f)
          lineTo(46f, 16f)
          lineTo(46f, 60f)
          close()
        }
        c.drawPath(head, f)
      }
      add(ManeuverType.LEFT, false, drawLeftSharp)
      add(ManeuverType.LEFT, false, drawLeftRounded)
      add(ManeuverType.LEFT, false, drawLeftGofa)
      add(ManeuverType.RIGHT, true, drawLeftSharp)
      add(ManeuverType.RIGHT, true, drawLeftRounded)
      add(ManeuverType.RIGHT, true, drawLeftGofa)

      // 3. SLIGHT_LEFT / SLIGHT_RIGHT (~40° diagonal)
      val drawSlightLeft: (Canvas, Paint, Paint) -> Unit = { c, s, f ->
        val p = Path().apply {
          moveTo(82f, 110f)
          lineTo(82f, 72f)
          lineTo(42f, 32f)
        }
        c.drawPath(p, s)
        val head = Path().apply {
          moveTo(24f, 14f)
          lineTo(66f, 24f)
          lineTo(34f, 56f)
          close()
        }
        c.drawPath(head, f)
      }
      add(ManeuverType.SLIGHT_LEFT, false, drawSlightLeft)
      add(ManeuverType.SLIGHT_RIGHT, true, drawSlightLeft)

      // 4. SHARP_LEFT / SHARP_RIGHT (angled back downward)
      val drawSharpLeft: (Canvas, Paint, Paint) -> Unit = { c, s, f ->
        val p = Path().apply {
          moveTo(88f, 108f)
          lineTo(88f, 30f)
          lineTo(34f, 76f)
        }
        c.drawPath(p, s)
        val head = Path().apply {
          moveTo(18f, 90f)
          lineTo(28f, 50f)
          lineTo(58f, 84f)
          close()
        }
        c.drawPath(head, f)
      }
      add(ManeuverType.SHARP_LEFT, false, drawSharpLeft)
      add(ManeuverType.SHARP_RIGHT, true, drawSharpLeft)

      // 5. UTURN (180° left U-turn & right U-turn variants)
      val drawUturn: (Canvas, Paint, Paint) -> Unit = { c, s, f ->
        val p = Path().apply {
          moveTo(88f, 108f)
          lineTo(88f, 48f)
          quadTo(88f, 18f, 62f, 18f)
          quadTo(36f, 18f, 36f, 48f)
          lineTo(36f, 74f)
        }
        c.drawPath(p, s)
        val head = Path().apply {
          moveTo(36f, 96f)
          lineTo(14f, 64f)
          lineTo(58f, 64f)
          close()
        }
        c.drawPath(head, f)
      }
      add(ManeuverType.UTURN, false, drawUturn)
      add(ManeuverType.UTURN, true, drawUturn)

      // 6. ROUNDABOUT (circle + entry stem + exit arrow)
      add(ManeuverType.ROUNDABOUT) { c, s, f ->
        c.drawCircle(64f, 56f, 24f, s)
        c.drawLine(64f, 112f, 64f, 80f, s)
        c.drawLine(82f, 40f, 100f, 24f, s)
        val head = Path().apply {
          moveTo(110f, 14f)
          lineTo(82f, 20f)
          lineTo(104f, 42f)
          close()
        }
        c.drawPath(head, f)
      }
      add(ManeuverType.ROUNDABOUT) { c, s, f ->
        c.drawCircle(64f, 60f, 24f, s)
        c.drawLine(64f, 112f, 64f, 84f, s)
        c.drawLine(64f, 36f, 64f, 20f, s)
        val head = Path().apply {
          moveTo(64f, 10f)
          lineTo(44f, 30f)
          lineTo(84f, 30f)
          close()
        }
        c.drawPath(head, f)
      }

      // 7. ARRIVE (location pin)
      add(ManeuverType.ARRIVE) { c, _, f ->
        val pin = Path().apply {
          moveTo(64f, 112f)
          cubicTo(30f, 76f, 26f, 52f, 26f, 42f)
          cubicTo(26f, 20f, 43f, 10f, 64f, 10f)
          cubicTo(85f, 10f, 102f, 20f, 102f, 42f)
          cubicTo(102f, 52f, 98f, 76f, 64f, 112f)
          close()
        }
        c.drawPath(pin, f)
        val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        c.drawCircle(64f, 44f, 15f, hole)
      }

      templates = built
    }
  }

  private fun extractNormalizedMask(bmp: Bitmap, w: Int, h: Int): Pair<FloatArray, Float>? {
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    val bin = BooleanArray(w * h)
    var minX = w
    var minY = h
    var maxX = -1
    var maxY = -1
    for (y in 0 until h) {
      val row = y * w
      for (x in 0 until w) {
        val c = px[row + x]
        if (Color.red(c) > 128) {
          bin[row + x] = true
          if (x < minX) minX = x
          if (x > maxX) maxX = x
          if (y < minY) minY = y
          if (y > maxY) maxY = y
        }
      }
    }
    if (maxX <= minX || maxY <= minY) return null
    val aspect = (maxX - minX + 1).toFloat() / (maxY - minY + 1).toFloat()
    val mask = resampleBinary(bin, w, minX, minY, maxX, maxY)
    return mask to aspect
  }

  private fun resampleBinary(
    bin: BooleanArray,
    srcW: Int,
    minX: Int,
    minY: Int,
    maxX: Int,
    maxY: Int,
  ): FloatArray {
    val out = FloatArray(GRID * GRID)
    val bw = (maxX - minX + 1).coerceAtLeast(1)
    val bh = (maxY - minY + 1).coerceAtLeast(1)
    for (oy in 0 until GRID) {
      val y0 = minY + (oy * bh) / GRID
      val y1 = (minY + ((oy + 1) * bh) / GRID).coerceAtLeast(y0 + 1)
      for (ox in 0 until GRID) {
        val x0 = minX + (ox * bw) / GRID
        val x1 = (minX + ((ox + 1) * bw) / GRID).coerceAtLeast(x0 + 1)
        var sum = 0f
        var cnt = 0
        for (sy in y0 until y1) {
          val row = sy * srcW
          for (sx in x0 until x1) {
            if (bin[row + sx]) sum += 1f
            cnt++
          }
        }
        out[oy * GRID + ox] = if (cnt > 0) sum / cnt else 0f
      }
    }
    return out
  }

  fun readManeuver(rawCrop: Bitmap): ReadResult {
    ensureTemplates()
    val srcW = rawCrop.width
    val srcH = rawCrop.height
    if (srcW < 28 || srcH < 28) {
      return ReadResult(null, 0f, 0f, "crop nhỏ ${srcW}x${srcH}")
    }

    val maxDim = 96
    val scale = maxDim.toFloat() / max(srcW, srcH).toFloat()
    val w = (srcW * scale).roundToInt().coerceIn(28, maxDim)
    val h = (srcH * scale).roundToInt().coerceIn(28, maxDim)
    val scaled = if (srcW != w || srcH != h) {
      Bitmap.createScaledBitmap(rawCrop, w, h, true)
    } else {
      rawCrop
    }

    val px = IntArray(w * h)
    scaled.getPixels(px, 0, w, 0, 0, w, h)
    if (scaled !== rawCrop) scaled.recycle()

    // Compute adaptive luminance stats across the icon (ignore outer 2px border)
    val lumas = ArrayList<Int>(w * h)
    for (y in 2 until h - 2) {
      val row = y * w
      for (x in 2 until w - 2) {
        val c = px[row + x]
        val l = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)).roundToInt()
        lumas.add(l)
      }
    }
    if (lumas.size < 200) {
      return ReadResult(null, 0f, 0f, "vùng trống")
    }
    lumas.sort()
    val p15 = lumas[(lumas.size * 0.15f).toInt().coerceIn(0, lumas.lastIndex)]
    val p97 = lumas[(lumas.size * 0.97f).toInt().coerceIn(0, lumas.lastIndex)]
    val contrast = p97 - p15
    if (contrast < 75 || p97 < 170) {
      return ReadResult(null, 0f, 0f, "tương phản thấp=$contrast p97=$p97")
    }
    val thresh = p15 + contrast * 0.56f

    val white = BooleanArray(w * h)
    for (y in 2 until h - 2) {
      val row = y * w
      for (x in 2 until w - 2) {
        val c = px[row + x]
        val r = Color.red(c)
        val g = Color.green(c)
        val b = Color.blue(c)
        val l = 0.299f * r + 0.587f * g + 0.114f * b
        // White foreground (low saturation, high luma)
        val spread = max(r, max(g, b)) - min(r, min(g, b))
        if (l >= thresh && spread <= 65) {
          white[row + x] = true
        }
      }
    }

    // Remove isolated specks and find tight bounding box
    val clean = BooleanArray(w * h)
    var minX = w
    var minY = h
    var maxX = -1
    var maxY = -1
    var whiteCount = 0
    for (y in 3 until h - 3) {
      val row = y * w
      for (x in 3 until w - 3) {
        if (!white[row + x]) continue
        var n = 0
        if (white[row - w + x]) n++
        if (white[row + w + x]) n++
        if (white[row + x - 1]) n++
        if (white[row + x + 1]) n++
        if (n >= 2) {
          clean[row + x] = true
          whiteCount++
          if (x < minX) minX = x
          if (x > maxX) maxX = x
          if (y < minY) minY = y
          if (y > maxY) maxY = y
        }
      }
    }

    val dw = maxX - minX + 1
    val dh = maxY - minY + 1
    if (whiteCount < 45 || dw < 10 || dh < 10) {
      return ReadResult(null, 0f, 0f, "mũi tên quá nhỏ ${dw}x${dh}")
    }
    val aspect = dw.toFloat() / dh.toFloat()
    val fill = whiteCount.toFloat() / (dw * dh).toFloat()
    if (aspect !in 0.35f..2.2f || fill !in 0.10f..0.82f) {
      return ReadResult(null, 0f, 0f, "dáng lạ ${dw}x${dh} f=${"%.2f".format(fill)}")
    }

    val mask = resampleBinary(clean, w, minX, minY, maxX, maxY)
    val bestByType = mutableMapOf<ManeuverType, Float>()
    for (tpl in templates.orEmpty()) {
      val sim = combinedSimilarity(mask, tpl.mask)
      val arDiff = abs(aspect - tpl.aspect) / max(aspect, tpl.aspect)
      val arPenalty = if (arDiff > 0.25f) (arDiff - 0.25f) * 0.70f else 0f
      val score = (sim - arPenalty).coerceIn(0f, 1f)
      val prev = bestByType[tpl.maneuver] ?: -1f
      if (score > prev) bestByType[tpl.maneuver] = score
    }

    val ranked = bestByType.entries.sortedByDescending { it.value }
    if (ranked.isEmpty()) return ReadResult(null, 0f, 0f, "no templates")
    val best = ranked[0]
    val second = ranked.getOrNull(1)
    val margin = best.value - (second?.value ?: 0f)
    val top3 = ranked.take(3).joinToString(" ") { "${it.key.shortCode}:${"%.2f".format(it.value)}" }

    return if (best.value >= 0.48f) {
      ReadResult(best.key, best.value, margin, "[$top3]")
    } else {
      ReadResult(null, best.value, margin, "thấp [$top3]")
    }
  }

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
