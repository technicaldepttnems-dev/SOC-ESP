package com.example.service

import kotlin.math.abs

/**
 * So khớp ảnh biển cắt từ bong bóng Gofa với bộ ảnh mẫu (Kotlin thuần, ARGB IntArray).
 * [exclude] = {left, top, right, bottom} trong toạ độ ảnh cắt: vùng bị nhãn khoảng cách
 * hoặc vòng tốc độ hiện tại che.
 */
object GofaIconClassifier {
  private const val N = 48

  class Template(val id: Int, pixels: IntArray, width: Int, height: Int) {
    val px = IntArray(N * N) { i ->
      val x = ((i % N) + 0.5f) / N
      val y = ((i / N) + 0.5f) / N
      pixels[(y * height).toInt() * width + (x * width).toInt()]
    }
  }

  data class Match(val id: Int, val error: Float, val margin: Float) {
    val accepted: Boolean get() = id >= 0 && error < 34f && margin > 1.5f
  }

  fun classify(
    crop: IntArray,
    w: Int,
    h: Int,
    templates: List<Template>,
    exclude: IntArray? = null,
  ): Match {
    if (w < 24 || h < 24 || templates.isEmpty()) return Match(-1, 999f, 0f)
    val best = FloatArray(templates.size) { 999f }
    val sample = IntArray(N * N)
    val valid = BooleanArray(N * N)
    for (scale in floatArrayOf(0.94f, 0.97f, 1f, 1.03f)) {
      for (dx in floatArrayOf(-0.02f, 0f, 0.02f)) {
        for (dy in floatArrayOf(-0.02f, 0f, 0.02f)) {
          for (i in 0 until N * N) {
            var r = 0
            var g = 0
            var b = 0
            var count = 0
            for (sub in 0 until 4) {
              val u = ((i % N) + 0.25f + 0.5f * (sub and 1)) / N
              val v = ((i / N) + 0.25f + 0.5f * (sub shr 1)) / N
              val x = (((u - 0.5f) * scale + 0.5f + dx) * w).toInt()
              val y = (((v - 0.5f) * scale + 0.5f + dy) * h).toInt()
              if (x < 0 || y < 0 || x >= w || y >= h) continue
              if (exclude != null && x >= exclude[0] && y >= exclude[1] && x < exclude[2] && y < exclude[3]) continue
              val c = crop[y * w + x]
              r += (c shr 16) and 255
              g += (c shr 8) and 255
              b += c and 255
              count++
            }
            valid[i] = count == 4
            if (count == 4) sample[i] = ((r / 4) shl 16) or ((g / 4) shl 8) or (b / 4)
          }
          templates.forEachIndexed { t, tpl ->
            var sum = 0L
            var n = 0
            for (i in 0 until N * N) {
              val p = tpl.px[i]
              if (!valid[i] || (p ushr 24) < 200) continue
              val s = sample[i]
              sum += abs(((p shr 16) and 255) - ((s shr 16) and 255)) +
                abs(((p shr 8) and 255) - ((s shr 8) and 255)) +
                abs((p and 255) - (s and 255))
              n++
            }
            if (n > N * N / 3) {
              val e = sum / (3f * n)
              if (e < best[t]) best[t] = e
            }
          }
        }
      }
    }
    val order = best.indices.sortedBy { best[it] }
    val first = order[0]
    val margin = if (order.size > 1) best[order[1]] - best[first] else 99f
    return Match(templates[first].id, best[first], margin)
  }
}
