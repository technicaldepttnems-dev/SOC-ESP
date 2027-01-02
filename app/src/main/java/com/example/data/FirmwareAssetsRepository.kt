package com.example.data

import android.content.Context
import com.example.model.CydHardwareVariant
import com.example.model.FirmwareFileInfo
import com.example.model.PinoutRow

class FirmwareAssetsRepository(private val context: Context) {
  fun loadFirmwareFiles(): List<FirmwareFileInfo> {
    val specs = listOf(
      Triple("main.cpp", "Chương trình chính & Vòng lặp 30FPS", "TFT_eSprite 8-bit, REPINAV 16-bit, XPT2046, LDR"),
      Triple("hud_ui.h", "UI HUD Core & Chủ đề màu", "Kiểu dữ liệu HudData, cảnh báo tốc độ vàng-cam-đỏ & icon cơ bản"),
      Triple("classic_hud_ui.h", "UI Classic HUD (Cyan sáng 16-bit)", "Biển tốc độ lớn giữa màn hình, chấm GOFA & thẻ chỉ đường bo tròn"),
      Triple("repinav_ui.h", "UI REPINAV (Nền trắng • Xe máy 16-bit)", "Khớp 100% giao diện REPINAV sáng & chuyển đổi nhanh"),
      Triple("map_hud_ui.h", "UI Map 2.5D (Android Auto style)", "Bản đồ 2.5D BLE thuần, banner xanh, tốc độ tròn & ETA"),
      Triple("repinav_scooter_bmp.h", "Ảnh xe máy RGB565 & chữ tiếng Việt", "Lưu PROGMEM Flash (0 KB heap RAM)"),
      Triple("vn_font_13.h", "Font tiếng Việt có dấu (229 ký tự)", "4-bit anti-aliased PROGMEM (8 KB) cho tên đường"),
      Triple("gofa_icons.h", "Ảnh 27 biển Gofa", "4-bit PROGMEM"),
      Triple("gofa_draw.h", "Vẽ biển & popup 3 giây", "Phóng to cảnh báo giữa màn hình"),
      Triple("comms_manager.h", "Bluetooth BLE Manager (OTA & AP trigger)", "GATT Server Nordic UART + BLE/AP OTA trigger"),
      Triple("ap_ota.h", "Wi-Fi AP Web OTA Server", "Chế độ AP CYD-HUD-OTA / 192.168.4.1 nạp nhanh"),
      Triple("gofa_hud_ble.h", "GOFA HUD Platform BLE (0x2A60)", "Nhận tốc độ/biển báo/chỉ đường + log hex protobuf"),
      Triple("touch_settings_ui.h", "Cài đặt cảm ứng & Bàn phím Wi-Fi", "Ghép nối BLE, quét Wi-Fi, đổi theme/UI & xoay"),
      Triple("platformio.ini", "Cấu hình PlatformIO & huge_app", "Tự động gọi script gộp file .bin tại 0x0"),
      Triple("post_build_merge.py", "Script gộp BIN nạp 0x0", "Gộp bootloader + partitions + boot_app0 + app"),
      Triple("User_Setup.h", "Cấu hình TFT_eSPI (Arduino IDE)", "Dùng khi biên dịch bằng Arduino IDE"),
      Triple("build-cyd-bin.yml", "GitHub Actions Cloud Build", "Tự build CYD_MapMirror_0x0.bin không cần cài IDE"),
    )
    return specs.map { (file, title, subtitle) ->
      val content = runCatching {
        context.assets.open("firmware/$file").bufferedReader().use { it.readText() }
      }.getOrElse { "// Không đọc được tài nguyên firmware/$file" }
      FirmwareFileInfo(
        fileName = file,
        title = title,
        subtitle = subtitle,
        mimeType = when {
          file.endsWith(".py") -> "text/x-python"
          file.endsWith(".yml") -> "text/yaml"
          file.endsWith(".ini") -> "text/plain"
          else -> "text/x-c"
        },
        content = content,
      )
    }
  }

  fun pinoutFor(variant: CydHardwareVariant): List<PinoutRow> {
    val driverNote = if (variant == CydHardwareVariant.ILI9341_MICRO) "ILI9341 240×320" else "ST7789 240×320 (BGR)"
    return listOf(
      PinoutRow("TFT LCD", "MOSI / MISO / SCLK", "GPIO 13 / 12 / 14", driverNote),
      PinoutRow("TFT LCD", "CS / DC / RST", "GPIO 15 / 2 / -1", "RST nối chung EN"),
      PinoutRow("Đèn nền", "TFT_BL (PWM)", "GPIO 21", "Active HIGH, điều khiển độ sáng"),
      PinoutRow("Cảm ứng", "CS / IRQ", "GPIO 33 / 36", "XPT2046 cảm ứng điện trở"),
      PinoutRow("Cảm ứng", "CLK / MOSI / MISO", "GPIO 25 / 32 / 39", "Bus VSPI riêng biệt"),
      PinoutRow("Cảm biến", "LDR Quang trở", "GPIO 34", "Auto-dim ánh sáng ban đêm"),
      PinoutRow("Đèn RGB", "R / G / B", "GPIO 4 / 16 / 17", "Active LOW báo trạng thái BLE/WF"),
      PinoutRow("Âm thanh", "Speaker (tùy chọn)", "GPIO 26", "Buzzer/Amp rời"),
    )
  }

  fun mergeCommand(): String =
    """python -m esptool --chip esp32 merge_bin -o CYD_MapMirror_0x0.bin --flash_mode dio --flash_freq 40m --flash_size 4MB 0x1000 bootloader.bin 0x8000 partitions.bin 0xe000 boot_app0.bin 0x10000 firmware.bin"""
}
