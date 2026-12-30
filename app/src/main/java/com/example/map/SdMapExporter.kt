package com.example.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class SdExportResult(
  val tileCount: Int,
  val sizeBytes: Long,
)

/**
 * Converts cached PNG/JPEG map tiles (2D Satellite / Street) into exact 256x256
 * big-endian RGB565 .raw files (131,072 bytes each) packaged as a ready-to-unzip
 * ZIP for the ESP32 CYD MicroSD slot: SD:/tiles/{sat|osm}/{z}/{x}/{y}.raw
 */
object SdMapExporter {
  private const val TILE_PX = 256

  suspend fun exportCachedLayerToZip(
    context: Context,
    destUri: Uri,
    layer: MapLayerMode,
    onProgress: (done: Int, total: Int) -> Unit,
  ): SdExportResult = withContext(Dispatchers.IO) {
    val root = File(context.filesDir, "offline_tiles/${layer.folder}")
    if (!root.exists()) return@withContext SdExportResult(0, 0L)

    val pngFiles = root.walkTopDown().filter { it.isFile && it.extension.equals("png", ignoreCase = true) }.toList()
    if (pngFiles.isEmpty()) return@withContext SdExportResult(0, 0L)

    val outStream = context.contentResolver.openOutputStream(destUri)
      ?: return@withContext SdExportResult(0, 0L)

    val pxBuf = IntArray(TILE_PX * TILE_PX)
    val rawBuf = ByteArray(TILE_PX * TILE_PX * 2)
    var exported = 0
    var totalBytes = 0L

    ZipOutputStream(outStream.buffered()).use { zip ->
      // Add helpful README directly inside the root of the SD card ZIP
      val readme = """
        CYD MapHUD — Goi ban do MicroSD RGB565 (${layer.label})
        Giai nen thu muc "tiles/" vao thu muc goc cua the nho MicroSD (FAT32).
        Duong dan tile: /tiles/${layer.folder}/{z}/{x}/{y}.raw (256x256 big-endian RGB565, 128 KB/o).
        Luu y: Chi hoat dong khi tat cam ung (Touch OFF) vi khe SD va cam ung dung chung VSPI tren CYD 2.8".
      """.trimIndent().toByteArray(Charsets.UTF_8)
      zip.putNextEntry(ZipEntry("README_SD_MAP.txt"))
      zip.write(readme)
      zip.closeEntry()

      pngFiles.forEachIndexed { idx, file ->
        val rel = file.relativeTo(root).invariantSeparatorsPath // "{z}/{x}/{y}.png"
        val entryPath = "tiles/${layer.folder}/" + rel.removeSuffix(".png") + ".raw"
        val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        if (decoded != null) {
          val bmp = if (decoded.width == TILE_PX && decoded.height == TILE_PX) {
            decoded
          } else {
            Bitmap.createScaledBitmap(decoded, TILE_PX, TILE_PX, true).also {
              if (decoded !== it) decoded.recycle()
            }
          }
          bmp.getPixels(pxBuf, 0, TILE_PX, 0, 0, TILE_PX, TILE_PX)
          if (bmp !== decoded) bmp.recycle() else decoded.recycle()

          // Pack ARGB8888 -> big-endian RGB565
          var o = 0
          for (p in pxBuf) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val rgb565 = ((r and 0xF8) shl 8) or ((g and 0xFC) shl 3) or (b ushr 3)
            rawBuf[o++] = (rgb565 ushr 8).toByte()
            rawBuf[o++] = (rgb565 and 0xFF).toByte()
          }
          zip.putNextEntry(ZipEntry(entryPath))
          zip.write(rawBuf)
          zip.closeEntry()
          exported++
          totalBytes += rawBuf.size
        }
        if ((idx + 1) % 5 == 0 || idx + 1 == pngFiles.size) {
          onProgress(idx + 1, pngFiles.size)
        }
      }
    }
    SdExportResult(exported, totalBytes)
  }
}
