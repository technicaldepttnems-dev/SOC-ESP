// ============================================================================
// User_Setup.h — Drop-in TFT_eSPI setup for Arduino IDE (ESP32-2432S028 CYD)
// Replace Documents/Arduino/libraries/TFT_eSPI/User_Setup.h with this file.
// ============================================================================

#define USER_SETUP_INFO "ESP32_2432S028_CYD_MapHUD"

// Display driver: use ILI9341_2_DRIVER for Micro-USB CYD (most common)
// Switch to ST7789_DRIVER for Dual-USB (USB-C + Micro) CYD boards.
#define ILI9341_2_DRIVER
// #define ST7789_DRIVER
// #define TFT_RGB_ORDER TFT_BGR
// #define TFT_INVERSION_OFF

#define TFT_WIDTH  240
#define TFT_HEIGHT 320

// ESP32-2432S028 HSPI TFT Pin Mapping
#define TFT_MISO 12
#define TFT_MOSI 13
#define TFT_SCLK 14
#define TFT_CS   15
#define TFT_DC    2
#define TFT_RST  -1
#define TFT_BL   21
#define TFT_BACKLIGHT_ON HIGH

// Touch controller CS (on separate HSPI/VSPI pins: CLK=25, MISO=39, MOSI=32)
#define TOUCH_CS 33

#define LOAD_GLCD
#define LOAD_FONT2
#define LOAD_FONT4
#define LOAD_FONT6
#define LOAD_FONT7
#define LOAD_GFXFF
#define SMOOTH_FONT

#define SPI_FREQUENCY       55000000
#define SPI_READ_FREQUENCY  20000000
#define SPI_TOUCH_FREQUENCY  2500000
