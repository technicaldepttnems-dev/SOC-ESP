# ESP32-2432S028 (CYD 2.8") — MapHUD Firmware v2.0

Bộ mã nguồn firmware sẵn sàng build tự động trên **GitHub Actions** để tạo file `.bin` nạp **1 lần tại địa chỉ `0x0`** qua [esptool-js](https://espressif.github.io/esptool-js/).

## Cấu trúc thư mục
- `src/main.cpp` — Vòng lặp chính 30 FPS (`TFT_eSprite` 8-bit chống nháy), cảm ứng `XPT2046`, tự giảm sáng LDR, đèn RGB trạng thái.
- `src/hud_ui.h` — Giao diện HUD cao cấp: đồng hồ tốc độ cung tròn, mũi tên & khoảng cách ngã rẽ, la bàn số xoay mượt.
- `src/comms_manager.h` — Kết nối **BLE GATT** (`ESP32-CYD-HUD`) + **Wi-Fi AP/STA** + Web Portal cấu hình (`http://192.168.4.1`).
- `src/touch_settings_ui.h` — Giao diện cài đặt cảm ứng trực quan (ghép nối BLE, quét Wi-Fi, bàn phím mini nhập mật khẩu, đổi theme & xoay màn hình).
- `platformio.ini` — Cấu hình cho cả 2 bản phần cứng `cyd_ili9341` (1 cổng Micro-USB) và `cyd_st7789` (2 cổng USB-C + Micro).
- `post_build_merge.py` — Tự động gộp `bootloader.bin` (`0x1000`) + `partitions.bin` (`0x8000`) + `boot_app0.bin` (`0xe000`) + `firmware.bin` (`0x10000`) thành 1 file `*_0x0.bin`.

## Cách lấy file `.bin` bằng GitHub Actions (không cần cài IDE)
1. Push repository này lên GitHub.
2. Mở tab **Actions** → chọn workflow **Build ESP32-2432S028 BIN (0x0)** (chạy tự động hoặc bấm **Run workflow**).
3. Chờ build xong (~2 phút), tải artifact **CYD_MapMirror_0x0_Bins**:
   - `CYD_MapMirror_cyd_ili9341_0x0.bin` (CYD 1 cổng Micro-USB)
   - `CYD_MapMirror_cyd_st7789_0x0.bin` (CYD 2 cổng USB-C + Micro)
4. Mở **https://espressif.github.io/esptool-js/** bằng Chrome/Edge → **Connect** (921600 baud) → nhập **Flash Address: `0x0`** → chọn file `.bin` → bấm **Program**.
