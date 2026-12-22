// ============================================================================
// repinav_ui.h — Pixel-Matched 16-bit RGB565 REPINAV Scooter HUD for CYD 2.8"
// Renders directly to TFT_eSPI (true 65,536 colors, 0 extra heap RAM):
//   - Pure white canvas (#FFFFFF) matching user screenshot 100%
//   - Anti-aliased "REPINAV" emerald brand logo + clock
//   - Solid crimson red circle speed-limit sign ("--" or active limit)
//   - Giant dark navy speed numeral + unit ("km/h")
//   - Right green Layers button (switch Classic <-> REPINAV) + Speaker mute btn
//   - Gradient sky-blue perspective lane lines + moving dashes + exact scooter BMP
//   - Bottom-left green Add-Location pin + crisp Vietnamese text + gray Gear btn
// ============================================================================
#pragma once
#include <Arduino.h>
#include <TFT_eSPI.h>
#include <math.h>
#include "hud_ui.h"
#include "repinav_scooter_bmp.h"

class RepinavUiRenderer {
public:
    // Palette (exact match to screenshot)
    static constexpr uint16_t COL_WHITE     = 0xFFFF; // #FFFFFF
    static constexpr uint16_t COL_GREEN     = 0x0C49; // #0F8A4D
    static constexpr uint16_t COL_RED       = 0xD145; // #D62828
    static constexpr uint16_t COL_HALO      = 0xEF7D; // #E8EDF2 soft shadow
    static constexpr uint16_t COL_NAVY      = 0x08A4; // #0B1320
    static constexpr uint16_t COL_SLATE     = 0x5B2E; // #5B6777
    static constexpr uint16_t COL_TEXT_DARK = 0x1947; // #1E293B
    static constexpr uint16_t COL_ICON_GRAY = 0x320A; // #334155
    static constexpr uint16_t COL_BTN_GRAY  = 0xF7BE; // #F1F5F9
    static constexpr uint16_t COL_DASH      = 0x8E9F; // #8FD0F8

    bool     needsFullRedraw = true;
    int32_t  lastSpeed       = -1;
    uint16_t lastLimit       = 0xFFFF;
    String   lastClock       = "";
    String   lastUnit        = "";
    String   lastStreet      = "";
    int32_t  lastDist        = -1;
    bool     lastMuted       = false;
    bool     lastActiveNav   = false;
    uint8_t  dashPhase       = 0;
    unsigned long lastDashMs = 0;

    void invalidate() {
        needsFullRedraw = true;
        lastSpeed = -1;
        lastLimit = 0xFFFF;
        lastClock = "";
        lastStreet = "\x01";
        lastDist = -1;
    }

    // Blend two RGB565 colors (t = 0..255)
    static uint16_t blend565(uint16_t c0, uint16_t c1, uint8_t t) {
        uint8_t r0 = (c0 >> 11) & 0x1F, g0 = (c0 >> 5) & 0x3F, b0 = c0 & 0x1F;
        uint8_t r1 = (c1 >> 11) & 0x1F, g1 = (c1 >> 5) & 0x3F, b1 = c1 & 0x1F;
        uint8_t r = r0 + (((int)r1 - r0) * t) / 255;
        uint8_t g = g0 + (((int)g1 - g0) * t) / 255;
        uint8_t b = b0 + (((int)b1 - b0) * t) / 255;
        return (r << 11) | (g << 5) | b;
    }

    // Draw anti-aliased 4-bit alpha text mask (PROGMEM) blended onto COL_WHITE
    static void drawAlpha4(TFT_eSPI& tft, int x, int y, int w, int h,
                           const uint8_t* data, uint16_t fgColor, uint16_t bgColor) {
        int totalPx = w * h;
        for (int i = 0; i < totalPx; i++) {
            uint8_t packed = pgm_read_byte(&data[i >> 1]);
            uint8_t a4 = (i & 1) ? (packed & 0x0F) : (packed >> 4);
            if (a4 == 0) continue;
            uint16_t col = (a4 == 15) ? fgColor : blend565(bgColor, fgColor, a4 * 17);
            tft.drawPixel(x + (i % w), y + (i / w), col);
        }
    }

    // Gradient sky-blue lane line from top (x0,y0) to bottom (x1,y1)
    static void drawGradientLaneLine(TFT_eSPI& tft, int x0, int y0, int x1, int y1, int baseWidth) {
        int steps = abs(y1 - y0);
        if (steps <= 0) return;
        const uint16_t cPale = 0xDF9F; // #DCF2FE
        const uint16_t cBlue = 0x2CDD; // #2998E8
        for (int i = 0; i <= steps; i++) {
            float t = (float)i / (float)steps;
            int x = x0 + (int)roundf((x1 - x0) * t);
            int y = y0 + i;
            // Peak vibrant sky blue around t = 0.62, fade softly at top and bottom tips
            float intensity;
            if (t < 0.62f) intensity = t / 0.62f;
            else intensity = 1.0f - ((t - 0.62f) / 0.38f) * 0.72f;
            uint8_t mix = (uint8_t)constrain((int)(intensity * 255.0f), 0, 255);
            uint16_t col = blend565(cPale, cBlue, mix);
            int halfW = (t < 0.25f) ? max(1, baseWidth / 2 - 1) : (baseWidth / 2);
            tft.drawFastHLine(x - halfW, y, halfW * 2 + 1, col);
        }
    }

    static void drawLayersIcon(TFT_eSPI& tft, int cx, int cy, uint16_t col, uint16_t bg) {
        // Top solid white diamond
        tft.fillTriangle(cx, cy - 8, cx - 9, cy - 2, cx + 9, cy - 2, col);
        tft.fillTriangle(cx, cy + 4, cx - 9, cy - 2, cx + 9, cy - 2, col);
        // Bottom chevron
        tft.drawLine(cx - 8, cy + 3, cx, cy + 8, col);
        tft.drawLine(cx - 8, cy + 4, cx, cy + 9, col);
        tft.drawLine(cx, cy + 8, cx + 8, cy + 3, col);
        tft.drawLine(cx, cy + 9, cx + 8, cy + 4, col);
        (void)bg;
    }

    static void drawSpeakerIcon(TFT_eSPI& tft, int cx, int cy, uint16_t col, bool muted) {
        tft.fillRect(cx - 7, cy - 3, 4, 6, col);
        tft.fillTriangle(cx - 4, cy - 3, cx - 4, cy + 3, cx + 2, cy - 8, col);
        tft.fillTriangle(cx - 4, cy + 3, cx + 2, cy - 8, cx + 2, cy + 8, col);
        if (muted) {
            tft.drawLine(cx + 4, cy - 4, cx + 10, cy + 4, COL_RED);
            tft.drawLine(cx + 5, cy - 4, cx + 10, cy + 3, COL_RED);
            tft.drawLine(cx + 10, cy - 4, cx + 4, cy + 4, COL_RED);
        } else {
            // TFT_eSPI: 0=6 o'clock clockwise, so 270=right (3 o'clock)
            tft.drawArc(cx + 2, cy, 6, 4, 225, 315, col, COL_BTN_GRAY, true);
            tft.drawArc(cx + 2, cy, 10, 8, 225, 315, col, COL_BTN_GRAY, true);
        }
    }

    static void drawAddPinIcon(TFT_eSPI& tft, int cx, int cy, uint16_t col, uint16_t bg) {
        // Green circle location pin + plus badge
        tft.fillCircle(cx - 1, cy - 2, 6, col);
        tft.fillTriangle(cx - 6, cy + 1, cx + 4, cy + 1, cx - 1, cy + 9, col);
        tft.fillCircle(cx - 1, cy - 2, 2, bg);
        // Tiny plus top-right
        tft.drawFastHLine(cx + 4, cy - 6, 5, col);
        tft.drawFastVLine(cx + 6, cy - 8, 5, col);
    }

    static void drawGearIcon(TFT_eSPI& tft, int cx, int cy, uint16_t col, uint16_t bg) {
        tft.fillCircle(cx, cy, 6, col);
        for (int a = 0; a < 360; a += 45) {
            float rad = a * DEG_TO_RAD;
            tft.fillCircle(cx + (int)roundf(cosf(rad) * 7.0f), cy + (int)roundf(sinf(rad) * 7.0f), 2, col);
        }
        tft.fillCircle(cx, cy, 3, bg);
    }

    void drawSpeedLimitBadge(TFT_eSPI& tft, int cx, int cy, int r, uint16_t limit) {
        // Subtle outer soft gray shadow + crisp white halo + solid crimson circle
        tft.fillRect(cx - r - 4, cy - r - 4, (r + 4) * 2 + 1, (r + 4) * 2 + 1, COL_WHITE);
        tft.fillCircle(cx, cy + 1, r + 3, COL_HALO);
        tft.fillCircle(cx, cy, r + 1, COL_WHITE);
        tft.fillCircle(cx, cy, r - 1, COL_RED);
        if (limit == 0) {
            // Two crisp horizontal white dashes exactly like the screenshot ("--")
            tft.fillRoundRect(cx - 15, cy - 2, 12, 4, 1, COL_WHITE);
            tft.fillRoundRect(cx + 3, cy - 2, 12, 4, 1, COL_WHITE);
        } else {
            char buf[8];
            snprintf(buf, sizeof(buf), "%u", limit);
            tft.setTextDatum(MC_DATUM);
            tft.setTextColor(COL_WHITE, COL_RED);
            tft.drawString(buf, cx, cy + 1, (limit >= 100) ? 4 : 6);
        }
    }

    void drawRightButtons(TFT_eSPI& tft, int bx, int topY, int botY, int size, bool muted) {
        tft.fillRoundRect(bx, topY, size, size, 8, COL_GREEN);
        drawLayersIcon(tft, bx + size / 2, topY + size / 2, COL_WHITE, COL_GREEN);

        tft.fillRoundRect(bx, botY, size, size, 8, COL_BTN_GRAY);
        drawSpeakerIcon(tft, bx + size / 2 - 1, botY + size / 2, COL_GREEN, muted);
    }

    void drawBottomText(TFT_eSPI& tft, int w, int h, const HudData& data, bool activeNav) {
        int areaX = 40;
        int areaW = w - 80;
        int areaY = h - 42;
        tft.fillRect(areaX, areaY, areaW, 38, COL_WHITE);

        if (!activeNav) {
            int hx = (w - REPINAV_HINT_W) / 2;
            int sx = (w - REPINAV_SUB_W) / 2;
            drawAlpha4(tft, hx, areaY + 5, REPINAV_HINT_W, REPINAV_HINT_H, REPINAV_HINT_A4, COL_TEXT_DARK, COL_WHITE);
            drawAlpha4(tft, sx, areaY + 21, REPINAV_SUB_W, REPINAV_SUB_H, REPINAV_SUB_A4, COL_SLATE, COL_WHITE);
        } else {
            tft.setTextDatum(MC_DATUM);
            String line1;
            if (data.distValue > 0) {
                line1 = String(data.distValue) + " " + data.distUnit + " • " + data.street;
            } else {
                line1 = data.street;
            }
            if (line1.length() > 26) line1 = line1.substring(0, 25) + "~";
            tft.setTextColor(COL_TEXT_DARK, COL_WHITE);
            tft.drawString(line1, w / 2, areaY + 12, 2);

            String line2 = "ETA " + data.eta + "  |  " + data.remain;
            tft.setTextColor(COL_SLATE, COL_WHITE);
            tft.drawString(line2, w / 2, areaY + 28, 1);
        }
    }

    void drawLaneDashes(TFT_eSPI& tft, int topY, int botY, int topLX, int botLX, int topRX, int botRX,
                        float speed, uint8_t phase, bool eraseOnly) {
        uint16_t col = eraseOnly ? COL_WHITE : COL_DASH;
        for (int idx = 0; idx < 2; idx++) {
            float tStart = (idx == 0) ? 0.24f : 0.72f;
            if (speed > 2.0f) {
                tStart = fmodf(tStart + (phase * 0.05f), 0.90f);
            }
            float tEnd = tStart + 0.12f;
            int y0 = topY + (int)((botY - topY) * tStart);
            int y1 = topY + (int)((botY - topY) * tEnd);
            int lx0 = topLX + (int)((botLX - topLX) * tStart) + 10;
            int lx1 = topLX + (int)((botLX - topLX) * tEnd) + 12;
            int rx0 = topRX + (int)((botRX - topRX) * tStart) - 10;
            int rx1 = topRX + (int)((botRX - topRX) * tEnd) - 12;
            tft.drawLine(lx0, y0, lx1, y1, col);
            tft.drawLine(lx0 + 1, y0, lx1 + 1, y1, col);
            tft.drawLine(rx0, y0, rx1, y1, col);
            tft.drawLine(rx0 - 1, y0, rx1 - 1, y1, col);
        }
    }

    void render(TFT_eSPI& tft, int w, int h, const HudData& data,
                float smoothSpeed, bool voiceMuted) {
        bool landscape = (w > h);
        int32_t spd = (int32_t)roundf(max(0.0f, smoothSpeed));
        bool activeNav = (data.distValue > 0) ||
                         (data.street.length() > 0 &&
                          !data.street.startsWith("Cho Google") &&
                          !data.street.startsWith("Chua chon") &&
                          !data.street.startsWith("San sang"));

        bool prevSwap = tft.getSwapBytes();
        tft.setSwapBytes(true);

        if (needsFullRedraw) {
            tft.fillScreen(COL_WHITE);

            // Header: centered REPINAV emerald logo + clock to its right
            int brandX = (w - REPINAV_BRAND_W) / 2 - 20;
            drawAlpha4(tft, brandX, 6, REPINAV_BRAND_W, REPINAV_BRAND_H, REPINAV_BRAND_A4, COL_GREEN, COL_WHITE);

            if (!landscape) {
                // === PORTRAIT 240x320 (Exact 100% screenshot layout) ===
                drawGradientLaneLine(tft, 86, 134, 16, 266, 5);
                drawGradientLaneLine(tft, 154, 134, 224, 266, 5);

                // Exact 16-bit RGB565 white scooter bitmap centered cleanly
                int sx = (w - REPINAV_SCOOTER_P_W) / 2;
                int sy = 156;
                tft.pushImage(sx, sy, REPINAV_SCOOTER_P_W, REPINAV_SCOOTER_P_H, REPINAV_SCOOTER_PORTRAIT);

                // Bottom-left green Add-Location pin button
                tft.fillCircle(23, h - 25, 16, COL_GREEN);
                drawAddPinIcon(tft, 23, h - 25, COL_WHITE, COL_GREEN);

                // Bottom-right gray Gear button
                tft.fillCircle(w - 23, h - 25, 16, COL_BTN_GRAY);
                drawGearIcon(tft, w - 23, h - 25, COL_ICON_GRAY, COL_BTN_GRAY);

                drawRightButtons(tft, w - 42, 38, 78, 34, voiceMuted);
            } else {
                // === LANDSCAPE 320x240 (Balanced matching light REPINAV layout) ===
                drawGradientLaneLine(tft, 128, 96, 80, 194, 5);
                drawGradientLaneLine(tft, 192, 96, 240, 194, 5);

                int sx = (w - REPINAV_SCOOTER_L_W) / 2;
                int sy = 108;
                tft.pushImage(sx, sy, REPINAV_SCOOTER_L_W, REPINAV_SCOOTER_L_H, REPINAV_SCOOTER_LANDSCAPE);

                tft.fillCircle(23, h - 23, 15, COL_GREEN);
                drawAddPinIcon(tft, 23, h - 23, COL_WHITE, COL_GREEN);

                tft.fillCircle(w - 23, h - 23, 15, COL_BTN_GRAY);
                drawGearIcon(tft, w - 23, h - 23, COL_ICON_GRAY, COL_BTN_GRAY);

                drawRightButtons(tft, w - 42, 34, 72, 34, voiceMuted);
            }

            // Force dynamic fields to redraw cleanly
            lastSpeed = -1;
            lastLimit = 0xFFFF;
            lastClock = "";
            lastStreet = "\x01";
            lastMuted = voiceMuted;
            lastActiveNav = !activeNav;
            needsFullRedraw = false;
        }

        // Dynamic clock (top right of REPINAV logo)
        if (data.clockText != lastClock) {
            int brandX = (w - REPINAV_BRAND_W) / 2 - 20;
            int clkX = brandX + REPINAV_BRAND_W + 4;
            tft.fillRect(clkX, 8, 48, 18, COL_WHITE);
            tft.setTextDatum(ML_DATUM);
            tft.setTextColor(COL_SLATE, COL_WHITE);
            tft.drawString(data.clockText, clkX, 17, 2);
            lastClock = data.clockText;
        }

        // Dynamic speed limit solid red badge
        if (data.speedLimit != lastLimit) {
            if (!landscape) drawSpeedLimitBadge(tft, 42, 74, 33, data.speedLimit);
            else            drawSpeedLimitBadge(tft, 44, 68, 30, data.speedLimit);
            lastLimit = data.speedLimit;
        }

        // Dynamic big navy speed numeral + unit
        if (spd != lastSpeed || data.speedUnit != lastUnit) {
            char sBuf[8];
            snprintf(sBuf, sizeof(sBuf), "%ld", (long)spd);
            if (!landscape) {
                tft.fillRect(82, 42, 108, 78, COL_WHITE);
                tft.setTextDatum(MC_DATUM);
                tft.setTextColor(COL_NAVY, COL_WHITE);
                tft.drawString(sBuf, 128, 69, 6);
                tft.setTextColor(COL_SLATE, COL_WHITE);
                tft.drawString(data.speedUnit, 128, 106, 2);
            } else {
                tft.fillRect(108, 30, 104, 62, COL_WHITE);
                tft.setTextDatum(MC_DATUM);
                tft.setTextColor(COL_NAVY, COL_WHITE);
                tft.drawString(sBuf, 160, 54, 6);
                tft.setTextColor(COL_SLATE, COL_WHITE);
                tft.drawString(data.speedUnit, 160, 82, 2);
            }
            lastSpeed = spd;
            lastUnit = data.speedUnit;
        }

        // Dynamic mute icon state
        if (voiceMuted != lastMuted) {
            if (!landscape) drawRightButtons(tft, w - 42, 38, 78, 34, voiceMuted);
            else            drawRightButtons(tft, w - 42, 34, 72, 34, voiceMuted);
            lastMuted = voiceMuted;
        }

        // Dynamic perspective lane dashes (static screenshot positions when stopped; smooth scroll when moving)
        unsigned long now = millis();
        if (now - lastDashMs >= (spd > 2 ? 90UL : 500UL)) {
            if (!landscape) {
                drawLaneDashes(tft, 134, 266, 86, 16, 154, 224, spd, dashPhase, true);
                if (spd > 2) dashPhase = (dashPhase + 1) % 18;
                drawLaneDashes(tft, 134, 266, 86, 16, 154, 224, spd, dashPhase, false);
            } else {
                drawLaneDashes(tft, 96, 194, 128, 80, 192, 240, spd, dashPhase, true);
                if (spd > 2) dashPhase = (dashPhase + 1) % 18;
                drawLaneDashes(tft, 96, 194, 128, 80, 192, 240, spd, dashPhase, false);
            }
            lastDashMs = now;
        }

        // Dynamic bottom line (exact Vietnamese bitmap when idle, live Maps info when active)
        if (activeNav != lastActiveNav || (activeNav && (data.street != lastStreet || data.distValue != lastDist))) {
            drawBottomText(tft, w, h, data, activeNav);
            lastActiveNav = activeNav;
            lastStreet = data.street;
            lastDist = data.distValue;
        }

        tft.setSwapBytes(prevSwap);
    }
};
