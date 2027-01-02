// ============================================================================
// repinav_ui.h — Pixel-Matched 16-bit RGB565 REPINAV Scooter HUD for CYD 2.8"
// Updated:
//   - Larger solid crimson speed-limit circle (r=39 portrait, transparent text!)
//   - 100% English idle text ("Connect app & ESP32" / "Live Map")
//   - Navigation mode shows crisp turn arrow + BIG distance (NO street name!)
//   - Zero overlap with bottom circular pin & gear buttons
// ============================================================================
#pragma once
#include <Arduino.h>
#include <TFT_eSPI.h>
#include <math.h>
#include "hud_ui.h"
#include "repinav_scooter_bmp.h"
#include "vn_font_13.h"
#include "gofa_draw.h"

class RepinavUiRenderer {
public:
    static constexpr uint16_t COL_WHITE     = 0xFFFF; // #FFFFFF
    static constexpr uint16_t COL_GREEN     = 0x0C49; // #0F8A4D
    static constexpr uint16_t COL_RED       = 0xD145; // #D62828
    static constexpr uint16_t COL_HALO      = 0xEF7D; // #E8EDF2
    static constexpr uint16_t COL_NAVY      = 0x08A4; // #0B1320
    static constexpr uint16_t COL_SLATE     = 0x5B2E; // #5B6777
    static constexpr uint16_t COL_TEXT_DARK = 0x1947; // #1E293B
    static constexpr uint16_t COL_ICON_GRAY = 0x320A; // #334155
    static constexpr uint16_t COL_BTN_GRAY  = 0xF7BE; // #F1F5F9
    static constexpr uint16_t COL_DASH      = 0x8E9F; // #8FD0F8

    struct RepinavPalette {
        uint16_t bg;
        uint16_t halo;
        uint16_t speedNum;
        uint16_t textMain;
        uint16_t textMuted;
        uint16_t btnBg;
        uint16_t iconCol;
        uint16_t laneMain;
        uint16_t lanePale;
        uint16_t dash;
    };

    static RepinavPalette paletteFor(uint8_t mode) {
        if (mode == 1) {
            // Cyan nhat (#DDF8FC) — crisp daytime mode
            return { 0xDFDF, 0xBF7E, 0x0187, 0x09C9, 0x330E, 0xC79E, 0x0A4B, 0x0C96, 0x9F3E, 0x3DFA };
        }
        if (mode == 2) {
            // Cyan dam (#062C36) — calm night cockpit mode
            return { 0x0166, 0x0A6B, 0xE7FF, 0xF7FF, 0x8EDC, 0x0A2A, 0xCFBF, 0x269D, 0x0A6B, 0x675F };
        }
        // Trang (#FFFFFF) — default
        return { COL_WHITE, COL_HALO, COL_NAVY, COL_TEXT_DARK, COL_SLATE, COL_BTN_GRAY, COL_ICON_GRAY, 0x2CDD, 0xDF9F, COL_DASH };
    }

    RepinavPalette curPal    = paletteFor(0);
    uint8_t  lastBgMode      = 255;
    bool     needsFullRedraw = true;
    int32_t  lastSpeed       = -1;
    uint16_t lastLimit       = 0xFFFF;
    String   lastClock       = "";
    String   lastUnit        = "";
    uint8_t  lastManeuver    = 255;
    int32_t  lastDist        = -1;
    String   lastDistUnit    = "";
    String   lastDistText    = "";
    String   lastStreetVn    = "";
    String   lastEtaClock    = "";
    String   lastRemain      = "";
    int      streetScrollPx  = 0;
    unsigned long lastStreetScrollMs = 0;
    bool     lastMuted       = false;
    bool     lastActiveNav   = false;
    uint8_t  lastRoadSign    = 255;
    int32_t  lastSignDist    = -1;
    uint8_t  lastCamAlert    = 255;
    int32_t  lastCamDist     = -1;
    uint8_t  lastCornerMan   = 255;
    uint16_t lastBorderColor = 0;
    uint8_t  lastAlertLevel  = 0;
    uint8_t  dashPhase       = 0;
    int      lastCamIcon     = -1;
    int      lastSignIcon    = -1;
    int8_t   lastRightIcons[HudData::MAX_RIGHT_SIGNS] = {-1, -1, -1};
    int32_t  lastRightDists[HudData::MAX_RIGHT_SIGNS] = {0, 0, 0};
    uint8_t  lastRightCount  = 255;
    int8_t   lastLeftIcons[HudData::MAX_LEFT_CAMS] = {-1, -1};
    int32_t  lastLeftDists[HudData::MAX_LEFT_CAMS] = {0, 0};
    uint8_t  lastLeftCount   = 255;
    uint8_t  lastGofaConn    = 255;
    uint32_t lastMiniPathSeq = 0xFFFFFFFFUL;
    unsigned long lastDashMs = 0;

    void invalidate() {
        needsFullRedraw = true;
        lastBgMode = 255;
        lastSpeed = -1;
        lastLimit = 0xFFFF;
        lastClock = "";
        lastManeuver = 255;
        lastDist = -1;
        lastDistText = "";
        lastStreetVn = "";
        lastEtaClock = "";
        lastRemain = "";
        streetScrollPx = 0;
        lastRoadSign = 255;
        lastSignDist = -1;
        lastCamAlert = 255;
        lastCamDist = -1;
        lastCornerMan = 255;
        lastBorderColor = 0;
        lastAlertLevel = 0;
        lastGofaConn = 255;
        lastRightCount = 255;
        lastLeftCount = 255;
        lastMiniPathSeq = 0xFFFFFFFFUL;
    }

    static uint16_t blend565(uint16_t c0, uint16_t c1, uint8_t t) {
        uint8_t r0 = (c0 >> 11) & 0x1F, g0 = (c0 >> 5) & 0x3F, b0 = c0 & 0x1F;
        uint8_t r1 = (c1 >> 11) & 0x1F, g1 = (c1 >> 5) & 0x3F, b1 = c1 & 0x1F;
        uint8_t r = r0 + (((int)r1 - r0) * t) / 255;
        uint8_t g = g0 + (((int)g1 - g0) * t) / 255;
        uint8_t b = b0 + (((int)b1 - b0) * t) / 255;
        return (r << 11) | (g << 5) | b;
    }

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

    uint16_t roadBgAt(int y, int topY, int botY, uint8_t alertLevel) const {
        if (alertLevel == 0) return curPal.bg;
        int span = max(1, botY - topY);
        float t = constrain((float)(y - topY) / (float)span, 0.0f, 1.0f);
        // Smooth vertical alert gradient: soft tint at horizon -> vivid warning tone at bottom
        uint8_t mix = (uint8_t)(28.0f + t * 96.0f);
        uint16_t target = (alertLevel == 1) ? 0xFE60 : (alertLevel == 2) ? 0xFBE0 : 0xF8A6;
        return blend565(curPal.bg, target, mix);
    }

    static bool isNearWhite565(uint16_t c) {
        uint8_t r = (c >> 11) & 0x1F;
        uint8_t g = (c >> 5) & 0x3F;
        uint8_t b = c & 0x1F;
        // Near-white neutral background (catches pure white + faint anti-alias halo, preserves dark outlines)
        int maxRB = (r > b) ? r : b;
        int minRB = (r < b) ? r : b;
        return (r >= 26 && g >= 52 && b >= 26 && (maxRB - minRB) <= 3);
    }

    void drawRoadTrapezoid(TFT_eSPI& tft, int topY, int botY,
                           int topLX, int botLX, int topRX, int botRX, uint8_t alertLevel) const {
        int steps = botY - topY;
        if (steps <= 0) return;
        for (int i = 0; i <= steps; i++) {
            float t = (float)i / (float)steps;
            int y = topY + i;
            int lx = topLX + (int)roundf((botLX - topLX) * t);
            int rx = topRX + (int)roundf((botRX - topRX) * t);
            if (rx > lx) {
                tft.drawFastHLine(lx, y, rx - lx + 1, roadBgAt(y, topY, botY, alertLevel));
            }
        }
    }

    // Draws scooter over white, cyan, or Yellow/Orange/Red gradient road while keeping scooter's white panels crisp!
    void drawScooterOverRoad(TFT_eSPI& tft, int sx, int sy, int sw, int sh,
                             const uint16_t* bmp, int topY, int botY, uint8_t alertLevel) const {
        if (alertLevel == 0 && curPal.bg == COL_WHITE) {
            tft.pushImage(sx, sy, sw, sh, bmp);
            return;
        }
        // Compact 1-bit background mask (max 65x112 = 7280 px -> 910 bytes static RAM)
        static uint8_t bgMask[920];
        int total = sw * sh;
        int bytes = (total + 7) >> 3;
        if (bytes > (int)sizeof(bgMask)) {
            tft.pushImage(sx, sy, sw, sh, bmp);
            return;
        }
        memset(bgMask, 0, bytes);
        auto getBg = [&](int x, int y) -> bool {
            int idx = y * sw + x;
            return (bgMask[idx >> 3] & (1 << (idx & 7))) != 0;
        };
        auto setBg = [&](int x, int y) {
            int idx = y * sw + x;
            bgMask[idx >> 3] |= (1 << (idx & 7));
        };
        auto isWhitePx = [&](int x, int y) -> bool {
            return isNearWhite565(pgm_read_word(&bmp[y * sw + x]));
        };

        // Seed outer border near-white pixels
        for (int x = 0; x < sw; x++) {
            if (isWhitePx(x, 0)) setBg(x, 0);
            if (isWhitePx(x, sh - 1)) setBg(x, sh - 1);
        }
        for (int y = 0; y < sh; y++) {
            if (isWhitePx(0, y)) setBg(0, y);
            if (isWhitePx(sw - 1, y)) setBg(sw - 1, y);
        }
        // Multi-pass flood propagation fills road around scooter & handlebar gaps, never inside fairing!
        for (int pass = 0; pass < 6; pass++) {
            bool any = false;
            for (int y = 1; y < sh - 1; y++) {
                for (int x = 1; x < sw - 1; x++) {
                    if (getBg(x, y) || !isWhitePx(x, y)) continue;
                    if (getBg(x - 1, y) || getBg(x, y - 1)) { setBg(x, y); any = true; }
                }
            }
            for (int y = sh - 2; y >= 1; y--) {
                for (int x = sw - 2; x >= 1; x--) {
                    if (getBg(x, y) || !isWhitePx(x, y)) continue;
                    if (getBg(x + 1, y) || getBg(x, y + 1)) { setBg(x, y); any = true; }
                }
            }
            if (!any) break;
        }
        // Push row-by-row via line buffer (~30x faster than per-pixel drawPixel over SPI!)
        uint16_t rowBuf[80];
        if (sw <= (int)(sizeof(rowBuf) / sizeof(rowBuf[0]))) {
            for (int y = 0; y < sh; y++) {
                uint16_t roadCol = roadBgAt(sy + y, topY, botY, alertLevel);
                for (int x = 0; x < sw; x++) {
                    rowBuf[x] = getBg(x, y) ? roadCol : pgm_read_word(&bmp[y * sw + x]);
                }
                tft.pushImage(sx, sy + y, sw, 1, rowBuf);
            }
        } else {
            for (int y = 0; y < sh; y++) {
                uint16_t roadCol = roadBgAt(sy + y, topY, botY, alertLevel);
                for (int x = 0; x < sw; x++) {
                    tft.drawPixel(sx + x, sy + y, getBg(x, y) ? roadCol : pgm_read_word(&bmp[y * sw + x]));
                }
            }
        }
    }

    // Sub-pixel anti-aliased gradient highway lane line (zero staircase edges!)
    void drawGradientLaneLine(TFT_eSPI& tft, int x0, int y0, int x1, int y1,
                              int baseWidth, uint8_t alertLevel = 0) const {
        int steps = abs(y1 - y0);
        if (steps <= 0) return;
        const uint16_t cPale = (alertLevel == 1) ? 0xFFF0 : (alertLevel == 2) ? 0xFED4 : (alertLevel == 3) ? 0xFD97 : curPal.lanePale;
        const uint16_t cMain = (alertLevel == 1) ? 0xE580 : (alertLevel == 2) ? 0xFBE0 : (alertLevel == 3) ? 0xF800 : curPal.laneMain;
        for (int i = 0; i <= steps; i++) {
            float t = (float)i / (float)steps;
            float xf = (float)x0 + ((float)(x1 - x0) * t);
            int y = y0 + i;
            float intensity = (t < 0.62f) ? (t / 0.62f) : (1.0f - ((t - 0.62f) / 0.38f) * 0.72f);
            uint8_t mix = (uint8_t)constrain((int)(intensity * 255.0f), 0, 255);
            uint16_t col = blend565(cPale, cMain, mix);
            float halfW = (t < 0.25f) ? max(1.0f, baseWidth * 0.38f) : (baseWidth * 0.5f);
            int leftI = (int)floorf(xf - halfW);
            int rightI = (int)ceilf(xf + halfW);
            for (int px = leftI; px <= rightI; px++) {
                float dist = fabsf((float)px - xf);
                float cov = constrain(halfW + 0.65f - dist, 0.0f, 1.0f);
                if (cov <= 0.02f) continue;
                uint16_t bgCol = curPal.bg;
                if (alertLevel > 0) {
                    bgCol = blend565(curPal.bg, roadBgAt(y, y0, y1, alertLevel), 128);
                }
                uint16_t outCol = (cov >= 0.98f) ? col : blend565(bgCol, col, (uint8_t)(cov * 255.0f));
                tft.drawPixel(px, y, outCol);
            }
        }
    }

    static void drawMiniArrow(TFT_eSPI& tft, int cx, int cy, int r, uint8_t m, uint16_t col, uint16_t bgCol) {
        auto tl = [&](float x0, float y0, float x1, float y1) {
            tft.drawWideLine(x0, y0, x1, y1, 2.4f, col, bgCol);
        };
        auto quadCurve = [&](float x0, float y0, float ctrlX, float ctrlY, float x2, float y2) {
            constexpr int STEPS = 8;
            float px = x0, py = y0;
            for (int i = 1; i <= STEPS; i++) {
                float t = (float)i / (float)STEPS;
                float u = 1.0f - t;
                float qx = u * u * x0 + 2.0f * u * t * ctrlX + t * t * x2;
                float qy = u * u * y0 + 2.0f * u * t * ctrlY + t * t * y2;
                tft.drawWideLine(px, py, qx, qy, 2.4f, col, bgCol);
                px = qx;
                py = qy;
            }
        };
        auto head = [&](float tx, float ty, float angDeg, float size = 5.4f) {
            float rad = angDeg * DEG_TO_RAD;
            float a1 = (angDeg + 148.0f) * DEG_TO_RAD;
            float a2 = (angDeg - 148.0f) * DEG_TO_RAD;
            int tipX = (int)lroundf(tx + cosf(rad) * 1.2f);
            int tipY = (int)lroundf(ty + sinf(rad) * 1.2f);
            int b1x  = (int)lroundf(tx + cosf(a1) * size);
            int b1y  = (int)lroundf(ty + sinf(a1) * size);
            int b2x  = (int)lroundf(tx + cosf(a2) * size);
            int b2y  = (int)lroundf(ty + sinf(a2) * size);
            tft.fillTriangle(tipX, tipY, b1x, b1y, b2x, b2y, col);
        };
        float rf = (float)r;
        switch (m) {
            case 0: // STRAIGHT
                tl(cx, cy + rf, cx, cy - rf + 3.0f);
                head(cx, cy - rf + 0.5f, -90.0f, 5.8f);
                break;
            case 1: // SLIGHT_LEFT (smooth curved bend)
                tl(cx + 3.0f, cy + rf, cx + 3.0f, cy + 2.0f);
                quadCurve(cx + 3.0f, cy + 2.0f, cx + 3.0f, cy - 2.0f, cx - 2.0f, cy - 5.5f);
                head(cx - 4.0f, cy - 6.8f, -135.0f);
                break;
            case 2: // LEFT (rounded elbow matching Map)
                tl(cx + 4.0f, cy + rf, cx + 4.0f, cy + 1.0f);
                quadCurve(cx + 4.0f, cy + 1.0f, cx + 4.0f, cy - 3.5f, cx - 0.5f, cy - 3.5f);
                tl(cx - 0.5f, cy - 3.5f, cx - rf + 4.0f, cy - 3.5f);
                head(cx - rf + 1.5f, cy - 3.5f, 180.0f);
                break;
            case 3: // SHARP_LEFT (rounded hairpin corner)
                tl(cx + 4.0f, cy + rf, cx + 4.0f, cy - 1.5f);
                quadCurve(cx + 4.0f, cy - 1.5f, cx + 4.0f, cy - 7.5f, cx - 1.0f, cy - 3.0f);
                tl(cx - 1.0f, cy - 3.0f, cx - rf + 4.0f, cy + 3.0f);
                head(cx - rf + 2.0f, cy + 5.0f, 135.0f);
                break;
            case 4: // SLIGHT_RIGHT (smooth curved bend)
                tl(cx - 3.0f, cy + rf, cx - 3.0f, cy + 2.0f);
                quadCurve(cx - 3.0f, cy + 2.0f, cx - 3.0f, cy - 2.0f, cx + 2.0f, cy - 5.5f);
                head(cx + 4.0f, cy - 6.8f, -45.0f);
                break;
            case 5: // RIGHT (rounded elbow matching Map)
                tl(cx - 4.0f, cy + rf, cx - 4.0f, cy + 1.0f);
                quadCurve(cx - 4.0f, cy + 1.0f, cx - 4.0f, cy - 3.5f, cx + 0.5f, cy - 3.5f);
                tl(cx + 0.5f, cy - 3.5f, cx + rf - 4.0f, cy - 3.5f);
                head(cx + rf - 1.5f, cy - 3.5f, 0.0f);
                break;
            case 6: // SHARP_RIGHT (rounded hairpin corner)
                tl(cx - 4.0f, cy + rf, cx - 4.0f, cy - 1.5f);
                quadCurve(cx - 4.0f, cy - 1.5f, cx - 4.0f, cy - 7.5f, cx + 1.0f, cy - 3.0f);
                tl(cx + 1.0f, cy - 3.0f, cx + rf - 4.0f, cy + 3.0f);
                head(cx + rf - 2.0f, cy + 5.0f, 45.0f);
                break;
            case 7: // UTURN (smooth arch)
                tl(cx + 4.0f, cy + rf, cx + 4.0f, cy - 2.0f);
                tft.drawArc(cx, cy - 2, 5, 3, 90, 270, col, bgCol, true);
                tl(cx - 4.0f, cy - 2.0f, cx - 4.0f, cy + 4.5f);
                head(cx - 4.0f, cy + rf - 1.5f, 90.0f);
                break;
            case 8: // ROUNDABOUT (circle + smooth rounded exit)
                tl(cx, cy + rf, cx, cy + 4.5f);
                tft.drawArc(cx, cy - 0.5f, 5, 3, 0, 360, col, bgCol, true);
                quadCurve(cx + 2.5f, cy - 3.5f, cx + 4.5f, cy - 5.5f, cx + rf - 2.5f, cy - rf + 3.0f);
                head(cx + rf - 1.0f, cy - rf + 1.5f, -45.0f, 4.8f);
                break;
            default: // ARRIVE pin
                tft.fillSmoothCircle(cx, cy - 2, 5, col, bgCol);
                tft.fillSmoothCircle(cx, cy - 2, 2, bgCol, col);
                tft.fillTriangle(cx - 4, cy + 1, cx + 4, cy + 1, cx, cy + r, col);
                break;
        }
    }

    static void drawLayersIcon(TFT_eSPI& tft, int cx, int cy, uint16_t col) {
        tft.fillTriangle(cx, cy - 8, cx - 9, cy - 2, cx + 9, cy - 2, col);
        tft.fillTriangle(cx, cy + 4, cx - 9, cy - 2, cx + 9, cy - 2, col);
        tft.drawLine(cx - 8, cy + 3, cx, cy + 8, col);
        tft.drawLine(cx - 8, cy + 4, cx, cy + 9, col);
        tft.drawLine(cx, cy + 8, cx + 8, cy + 3, col);
        tft.drawLine(cx, cy + 9, cx + 8, cy + 4, col);
    }

    void drawSpeakerIcon(TFT_eSPI& tft, int cx, int cy, uint16_t col, bool muted) const {
        tft.fillRect(cx - 7, cy - 3, 4, 6, col);
        tft.fillTriangle(cx - 4, cy - 3, cx - 4, cy + 3, cx + 2, cy - 8, col);
        tft.fillTriangle(cx - 4, cy + 3, cx + 2, cy - 8, cx + 2, cy + 8, col);
        if (muted) {
            tft.drawLine(cx + 4, cy - 4, cx + 10, cy + 4, COL_RED);
            tft.drawLine(cx + 5, cy - 4, cx + 10, cy + 3, COL_RED);
            tft.drawLine(cx + 10, cy - 4, cx + 4, cy + 4, COL_RED);
        } else {
            tft.drawArc(cx + 2, cy, 6, 4, 225, 315, col, curPal.btnBg, true);
            tft.drawArc(cx + 2, cy, 10, 8, 225, 315, col, curPal.btnBg, true);
        }
    }

    static void drawAddPinIcon(TFT_eSPI& tft, int cx, int cy, uint16_t col, uint16_t bg) {
        tft.fillCircle(cx - 1, cy - 2, 6, col);
        tft.fillTriangle(cx - 6, cy + 1, cx + 4, cy + 1, cx - 1, cy + 9, col);
        tft.fillCircle(cx - 1, cy - 2, 2, bg);
        tft.drawFastHLine(cx + 4, cy - 6, 5, col);
        tft.drawFastVLine(cx + 6, cy - 8, 5, col);
    }

    static void drawGearIcon(TFT_eSPI& tft, int cx, int cy, uint16_t col, uint16_t bg) {
        tft.fillSmoothCircle(cx, cy, 6, col, bg);
        for (int a = 0; a < 360; a += 45) {
            float rad = a * DEG_TO_RAD;
            tft.fillSmoothCircle(cx + (int)roundf(cosf(rad) * 7.0f), cy + (int)roundf(sinf(rad) * 7.0f), 2, col, bg);
        }
        tft.fillSmoothCircle(cx, cy, 3, bg, col);
    }

    // Razor-sharp anti-aliased crimson speed-limit badge with transparent text (zero box!)
    void drawSpeedLimitBadge(TFT_eSPI& tft, int cx, int cy, int r, uint16_t limit) {
        int ex0 = max(4, cx - r - 2);
        int ey0 = max(4, cy - r - 2);
        int ew = (cx + r + 3) - ex0;
        int eh = (cy + r + 3) - ey0;
        tft.fillRect(ex0, ey0, ew, eh, curPal.bg);
        if (gofaSpeedIcon(limit) >= 0) {
            gofaDrawIcon(tft, gofaSpeedIcon(limit), cx, cy, r * 2 + 2, curPal.bg);
            return;
        }
        tft.fillSmoothCircle(cx, cy + 1, r + 3, curPal.halo, curPal.bg);
        tft.fillSmoothCircle(cx, cy, r + 1, COL_WHITE, curPal.halo);
        tft.fillSmoothCircle(cx, cy, r - 1, COL_RED, COL_WHITE);
        if (limit == 0) {
            tft.fillSmoothRoundRect(cx - 17, cy - 2, 13, 4, 1, COL_WHITE, COL_RED);
            tft.fillSmoothRoundRect(cx + 4, cy - 2, 13, 4, 1, COL_WHITE, COL_RED);
        } else {
            char buf[8];
            snprintf(buf, sizeof(buf), "%u", limit);
            tft.setTextDatum(MC_DATUM);
            tft.setTextColor(COL_WHITE); // transparent bg — never draws square!
            tft.drawString(buf, cx, cy + 2, (limit >= 100) ? 4 : 6);
        }
    }

    // Erase tightly around a circular badge + bottom pill BELOW it so lane lines & red border are never touched
    void eraseAlertSlot(TFT_eSPI& tft, int screenW, int cx, int cy, int r) {
        int pw = max(38, (int)roundf(r * 1.95f));
        int ph = 17;
        int ex0 = max(4, cx - max(r, pw / 2) - 2);
        int ex1 = min(screenW - 4, cx + max(r, pw / 2) + 2);
        int ey0 = max(4, cy - r - 2);
        int ey1 = cy + r + 3 + ph + 2;
        tft.fillRect(ex0, ey0, ex1 - ex0, ey1 - ey0, curPal.bg);
    }

    // Shared compact pill placed COMPLETELY BELOW a REPINAV alert badge (zero icon overlap!)
    void drawAlertPill(TFT_eSPI& tft, int cx, int cy, int r, int32_t distMeters, uint16_t pillBg) {
        if (distMeters <= 0) return;
        char distBuf[16];
        if (distMeters >= 1000) snprintf(distBuf, sizeof(distBuf), "%.1fkm", distMeters / 1000.0f);
        else snprintf(distBuf, sizeof(distBuf), "%ldm", (long)distMeters);
        int pw = max(38, (int)roundf(r * 1.95f));
        int ph = 17;
        int px = cx - pw / 2;
        int py = cy + r + 3;
        tft.fillSmoothRoundRect(px, py, pw, ph, ph / 2, pillBg, curPal.bg);
        gofaText(tft, String(distBuf), cx, py + ph / 2, COL_WHITE, pillBg);
    }

    // LEFT slot (under red speed limit): ONLY SPEED_CAM and RED_LIGHT_CAM (full icon + pill BELOW)
    void drawLeftCameraSlot(TFT_eSPI& tft, int screenW, int cx, int cy, int r, uint8_t sign, int32_t distMeters) {
        eraseAlertSlot(tft, screenW, cx, cy, r);
        const uint16_t PILL_ORANGE = 0xF440; // #F58A07
        if (sign == SIGN_SPEED_CAM) {
            HudUiRenderer::drawCctvCameraIcon(tft, cx, cy, r);
            drawAlertPill(tft, cx, cy, r, distMeters, PILL_ORANGE);
        } else if (sign == SIGN_RED_LIGHT_CAM) {
            const uint16_t RING_ORANGE = 0xEA63; // #EA4E1B
            const uint16_t BLACK       = 0x0000;
            const uint16_t RED         = 0xE084;
            const uint16_t AMBER       = 0xFFE0;
            int ringW = max(3, r / 5);
            tft.fillSmoothCircle(cx, cy, r, RING_ORANGE, curPal.bg);
            tft.fillSmoothCircle(cx, cy, r - ringW, COL_WHITE, RING_ORANGE);
            int th = (int)roundf(r * 1.15f);
            int tw = max(8, (int)roundf(r * 0.56f));
            tft.fillSmoothRoundRect(cx - tw / 2, cy - th / 2, tw, th, 3, BLACK, COL_WHITE);
            int lr = max(2, r / 7);
            tft.fillSmoothCircle(cx, cy - th / 3, lr, RED, BLACK);
            tft.fillSmoothCircle(cx, cy, lr, AMBER, BLACK);
            tft.fillSmoothCircle(cx, cy + th / 3, lr, 0x07E0, BLACK);
            drawAlertPill(tft, cx, cy, r, distMeters, PILL_ORANGE);
        }
    }

    // RIGHT slot (under speaker button, enlarged): ALL non-camera traffic signs
    void drawRightSignSlot(TFT_eSPI& tft, int screenW, int cx, int cy, int r,
                           uint8_t sign, uint16_t speedLimit, int32_t distMeters) {
        eraseAlertSlot(tft, screenW, cx, cy, r);
        if (sign == SIGN_NONE || sign == SIGN_SPEED_CAM || sign == SIGN_RED_LIGHT_CAM) return;

        HudUiRenderer::drawScaledNonCamSign(tft, cx, cy, r, sign, speedLimit);

        uint16_t pillBg = 0x2CDD; // Blue default
        if (sign == SIGN_NO_OVERTAKE || sign == SIGN_NO_ENTRY ||
            sign == SIGN_NO_LEFT_TURN || sign == SIGN_NO_RIGHT_TURN ||
            sign == SIGN_NO_UTURN || sign == SIGN_NO_PARKING) {
            pillBg = 0xD145; // Red ban pill
        } else if (sign == SIGN_SHARP_TURN || sign == SIGN_SCHOOL_ZONE) {
            pillBg = 0xF440; // Amber warning pill
        } else if (sign == SIGN_END_SPEED_LIMIT || sign == SIGN_END_ALL_RESTRICTIONS ||
                   sign == SIGN_END_NO_OVERTAKE) {
            pillBg = 0x320A; // Slate end-of-restriction pill
        }
        drawAlertPill(tft, cx, cy, r, distMeters, pillBg);
    }

    // Compact rounded pill placed centered at (cx, topY)
    void drawPillAt(TFT_eSPI& tft, int cx, int topY, int pw, int ph, int32_t distMeters, uint16_t pillBg) {
        if (distMeters <= 0) return;
        char distBuf[16];
        if (distMeters >= 1000) snprintf(distBuf, sizeof(distBuf), "%.1fkm", distMeters / 1000.0f);
        else snprintf(distBuf, sizeof(distBuf), "%ldm", (long)distMeters);
        int px = cx - pw / 2;
        tft.fillSmoothRoundRect(px, topY, pw, ph, ph / 2, pillBg, curPal.bg);
        gofaText(tft, String(distBuf), cx, topY + ph / 2, COL_WHITE, pillBg);
    }

    static uint16_t pillColorForGofa(int id) {
        if (id >= 23 && id <= 26) return 0xF280; // Vivid orange for cameras / red-light cams
        if (id == 11) return 0x2CDD;             // Blue for urban_start
        if (id == 10 || id == 12) return 0x320A; // Slate for end of restriction / urban_end
        return 0xD145;                           // Crimson for speed limits & bans
    }

    void drawGofaAdaptiveRightColumn(TFT_eSPI& tft, int w, int h, bool landscape,
                                     const int8_t* icons, const int32_t* dists, uint8_t count,
                                     uint8_t fallbackSign, uint16_t speedLimit, int32_t fallbackDist) {
        // Erase reclaimed right column cleanly without touching road lines or overspeed border
        int ex0 = landscape ? 240 : 165;
        int ex1 = w - 5;
        int ey0 = landscape ? 6 : 8;
        int ey1 = h - (landscape ? 6 : 8);
        tft.fillRect(ex0, ey0, ex1 - ex0, ey1 - ey0, curPal.bg);

        if (count == 0) {
            if (fallbackSign != SIGN_NONE && fallbackSign != SIGN_SPEED_CAM && fallbackSign != SIGN_RED_LIGHT_CAM) {
                int cx = landscape ? 277 : 200;
                int cy = landscape ? 112 : 152;
                int r  = landscape ? 34 : 32;
                drawRightSignSlot(tft, w, cx, cy, r, fallbackSign, speedLimit, fallbackDist);
            }
            return;
        }

        int cx = landscape ? 277 : 200;
        int n = min<int>(count, HudData::MAX_RIGHT_SIGNS);
        int diam = 70;
        int cyArr[3] = {112, 112, 112};
        int pillW = 54;
        int pillH = 16;

        if (landscape) {
            if (n == 1) {
                diam = 70; pillW = 58; pillH = 17;
                cyArr[0] = 112;
            } else if (n == 2) {
                diam = 56; pillW = 52; pillH = 16;
                cyArr[0] = 64; cyArr[1] = 166;
            } else {
                diam = 46; pillW = 48; pillH = 15;
                cyArr[0] = 36; cyArr[1] = 112; cyArr[2] = 188;
            }
        } else {
            if (n == 1) {
                diam = 66; pillW = 56; pillH = 17;
                cyArr[0] = 152;
            } else if (n == 2) {
                diam = 56; pillW = 52; pillH = 16;
                cyArr[0] = 96; cyArr[1] = 214;
            } else {
                diam = 48; pillW = 48; pillH = 15;
                cyArr[0] = 68; cyArr[1] = 152; cyArr[2] = 236;
            }
        }

        for (int i = 0; i < n; i++) {
            int id = icons[i];
            int cy = cyArr[i];
            gofaDrawIcon(tft, id, cx, cy, diam, curPal.bg);
            if (dists[i] > 0) {
                drawPillAt(tft, cx, cy + diam / 2 + 3, pillW, pillH, dists[i], pillColorForGofa(id));
            }
        }
    }

    void drawGofaAdaptiveLeftCameras(TFT_eSPI& tft, int w, bool landscape,
                                     const int8_t* icons, const int32_t* dists, uint8_t count,
                                     uint8_t fallbackCam, int32_t fallbackDist) {
        // Erase green rectangle area (under enlarged speed-limit circle, above turn-arrow circle)
        int ex0 = 5;
        int ex1 = landscape ? 92 : 92;
        int ey0 = landscape ? 114 : 120;
        int ey1 = landscape ? 198 : 272;
        tft.fillRect(ex0, ey0, ex1 - ex0, ey1 - ey0, curPal.bg);

        if (count == 0) {
            if (fallbackCam == SIGN_SPEED_CAM || fallbackCam == SIGN_RED_LIGHT_CAM) {
                int cx = 48;
                int cy = landscape ? 148 : 188;
                int r  = landscape ? 27 : 30;
                drawLeftCameraSlot(tft, w, cx, cy, r, fallbackCam, fallbackDist);
            }
            return;
        }

        int n = min<int>(count, HudData::MAX_LEFT_CAMS);
        if (landscape) {
            if (n == 1) {
                gofaDrawIcon(tft, icons[0], 48, 148, 56, curPal.bg);
                if (dists[0] > 0) {
                    drawPillAt(tft, 48, 148 + 28 + 3, 52, 16, dists[0], pillColorForGofa(icons[0]));
                }
            } else {
                const int cxs[2] = {26, 70};
                for (int i = 0; i < 2; i++) {
                    gofaDrawIcon(tft, icons[i], cxs[i], 148, 38, curPal.bg);
                    if (dists[i] > 0) {
                        drawPillAt(tft, cxs[i], 148 + 19 + 3, 40, 15, dists[i], pillColorForGofa(icons[i]));
                    }
                }
            }
        } else {
            if (n == 1) {
                gofaDrawIcon(tft, icons[0], 48, 188, 62, curPal.bg);
                if (dists[0] > 0) {
                    drawPillAt(tft, 48, 188 + 31 + 3, 54, 17, dists[0], pillColorForGofa(icons[0]));
                }
            } else {
                const int cys[2] = {154, 232};
                for (int i = 0; i < 2; i++) {
                    gofaDrawIcon(tft, icons[i], 48, cys[i], 48, curPal.bg);
                    if (dists[i] > 0) {
                        drawPillAt(tft, 48, cys[i] + 24 + 3, 48, 15, dists[i], pillColorForGofa(icons[i]));
                    }
                }
            }
        }
    }

    static const char* maneuverLabelVi(uint8_t m) {
        switch (m) {
            case 0: return "Đi thẳng";
            case 1: return "Chếch trái";
            case 2: return "Rẽ trái";
            case 3: return "Ngoặt trái";
            case 4: return "Chếch phải";
            case 5: return "Rẽ phải";
            case 6: return "Ngoặt phải";
            case 7: return "Quay đầu";
            case 8: return "Vòng xuyến";
            case 9: return "Đến nơi";
            default: return "Dẫn đường";
        }
    }

    static void drawCurvedArrowTft(TFT_eSPI& tft, int cx, int cy, int r, uint8_t m, uint16_t col, uint16_t bgCol) {
        auto capsule = [&](float x0, float y0, float x1, float y1, float halfW) {
            float dx = x1 - x0;
            float dy = y1 - y0;
            float lenSq = dx * dx + dy * dy;
            int rc = max(1, (int)lroundf(halfW));
            if (lenSq < 0.04f) {
                tft.fillCircle((int)lroundf(x0), (int)lroundf(y0), rc, col);
                return;
            }
            float inv = 1.0f / sqrtf(lenSq);
            float nx = (-dy * inv) * halfW;
            float ny = (dx * inv) * halfW;
            int ax  = (int)lroundf(x0 + nx), ay  = (int)lroundf(y0 + ny);
            int bx  = (int)lroundf(x0 - nx), by  = (int)lroundf(y0 - ny);
            int cxp = (int)lroundf(x1 - nx), cyp = (int)lroundf(y1 - ny);
            int dxp = (int)lroundf(x1 + nx), dyp = (int)lroundf(y1 + ny);
            tft.fillTriangle(ax, ay, bx, by, cxp, cyp, col);
            tft.fillTriangle(ax, ay, cxp, cyp, dxp, dyp, col);
            tft.fillCircle((int)lroundf(x0), (int)lroundf(y0), rc, col);
            tft.fillCircle((int)lroundf(x1), (int)lroundf(y1), rc, col);
        };
        auto tl = [&](float x0, float y0, float x1, float y1) {
            capsule(x0, y0, x1, y1, 0.95f);
        };
        auto quadCurve = [&](float x0, float y0, float ctrlX, float ctrlY, float x2, float y2) {
            constexpr int STEPS = 10;
            float px = x0, py = y0;
            for (int i = 1; i <= STEPS; i++) {
                float t = (float)i / (float)STEPS;
                float u = 1.0f - t;
                float qx = u * u * x0 + 2.0f * u * t * ctrlX + t * t * x2;
                float qy = u * u * y0 + 2.0f * u * t * ctrlY + t * t * y2;
                capsule(px, py, qx, qy, 0.95f);
                px = qx;
                py = qy;
            }
        };
        auto arcCurve = [&](float acx, float acy, float rad, float startDeg, float endDeg, int steps) {
            float a0 = startDeg * DEG_TO_RAD;
            float px = acx + cosf(a0) * rad;
            float py = acy + sinf(a0) * rad;
            for (int i = 1; i <= steps; i++) {
                float deg = startDeg + (endDeg - startDeg) * ((float)i / (float)steps);
                float a = deg * DEG_TO_RAD;
                float qx = acx + cosf(a) * rad;
                float qy = acy + sinf(a) * rad;
                capsule(px, py, qx, qy, 0.9f);
                px = qx;
                py = qy;
            }
        };
        auto head = [&](float tx, float ty, float angDeg, float size = 5.2f) {
            float rad = angDeg * DEG_TO_RAD;
            float a1 = (angDeg + 142.0f) * DEG_TO_RAD;
            float a2 = (angDeg - 142.0f) * DEG_TO_RAD;
            int tipX = (int)lroundf(tx + cosf(rad) * 1.3f);
            int tipY = (int)lroundf(ty + sinf(rad) * 1.3f);
            int b1x  = (int)lroundf(tx + cosf(a1) * size);
            int b1y  = (int)lroundf(ty + sinf(a1) * size);
            int b2x  = (int)lroundf(tx + cosf(a2) * size);
            int b2y  = (int)lroundf(ty + sinf(a2) * size);
            tft.fillTriangle(tipX, tipY, b1x, b1y, b2x, b2y, col);
        };

        float rf = (float)r;
        float fy = (float)cy;
        switch (m) {
            case 0:
                tl(cx, fy + rf - 1.0f, cx, fy - rf + 3.8f);
                head(cx, fy - rf + 1.4f, -90.0f, 5.4f);
                break;
            case 1:
                tl(cx + 2.8f, fy + rf - 1.0f, cx + 2.8f, fy + 1.8f);
                quadCurve(cx + 2.8f, fy + 1.8f, cx + 2.8f, fy - 1.8f, cx - 1.8f, fy - 5.0f);
                head(cx - 3.8f, fy - 6.4f, -135.0f);
                break;
            case 2:
                tl(cx + 3.8f, fy + rf - 1.0f, cx + 3.8f, fy + 1.0f);
                quadCurve(cx + 3.8f, fy + 1.0f, cx + 3.8f, fy - 3.5f, cx - 0.5f, fy - 3.5f);
                tl(cx - 0.5f, fy - 3.5f, cx - rf + 4.0f, fy - 3.5f);
                head(cx - rf + 1.8f, fy - 3.5f, 180.0f);
                break;
            case 3:
                tl(cx + 3.8f, fy + rf - 1.0f, cx + 3.8f, fy - 1.5f);
                quadCurve(cx + 3.8f, fy - 1.5f, cx + 3.8f, fy - 6.8f, cx - 1.0f, fy - 2.8f);
                tl(cx - 1.0f, fy - 2.8f, cx - rf + 4.0f, fy + 3.2f);
                head(cx - rf + 2.0f, fy + 4.8f, 135.0f);
                break;
            case 4:
                tl(cx - 2.8f, fy + rf - 1.0f, cx - 2.8f, fy + 1.8f);
                quadCurve(cx - 2.8f, fy + 1.8f, cx - 2.8f, fy - 1.8f, cx + 1.8f, fy - 5.0f);
                head(cx + 3.8f, fy - 6.4f, -45.0f);
                break;
            case 5:
                tl(cx - 3.8f, fy + rf - 1.0f, cx - 3.8f, fy + 1.0f);
                quadCurve(cx - 3.8f, fy + 1.0f, cx - 3.8f, fy - 3.5f, cx + 0.5f, fy - 3.5f);
                tl(cx + 0.5f, fy - 3.5f, cx + rf - 4.0f, fy - 3.5f);
                head(cx + rf - 1.8f, fy - 3.5f, 0.0f);
                break;
            case 6:
                tl(cx - 3.8f, fy + rf - 1.0f, cx - 3.8f, fy - 1.5f);
                quadCurve(cx - 3.8f, fy - 1.5f, cx - 3.8f, fy - 6.8f, cx + 1.0f, fy - 2.8f);
                tl(cx + 1.0f, fy - 2.8f, cx + rf - 4.0f, fy + 3.2f);
                head(cx + rf - 2.0f, fy + 4.8f, 45.0f);
                break;
            case 7:
                tl(cx + 4.0f, fy + rf - 1.0f, cx + 4.0f, fy - 2.0f);
                arcCurve(cx, fy - 2.0f, 4.0f, 0.0f, -180.0f, 12);
                tl(cx - 4.0f, fy - 2.0f, cx - 4.0f, fy + 4.2f);
                head(cx - 4.0f, fy + rf - 1.6f, 90.0f);
                break;
            case 8:
                arcCurve(cx, fy, max(3.5f, rf - 3.5f), -130.0f, 195.0f, 18);
                head(cx - 2.0f, fy - r + 3.0f, 15.0f, 4.8f);
                break;
            default:
                tft.fillCircle(cx, cy - 2, 4, col);
                tft.fillCircle(cx, cy - 2, 1, bgCol);
                tft.fillTriangle(cx - 4, cy + 1, cx + 4, cy + 1, cx, cy + r - 1, col);
                break;
        }
    }

    void drawBottomText(TFT_eSPI& tft, int w, int h, const HudData& data, bool activeNav, int scrollPx) {
        bool landscape = (w > h);
        int areaX = 46;
        int rightEdge = landscape ? 240 : 168;
        int areaW = max(80, rightEdge - areaX);
        int areaY = h - 44;
        int clipX0 = areaX + 2;
        int centerX = (areaX + rightEdge) / 2;
        tft.fillRect(areaX, areaY, areaW, 40, curPal.bg);

        // ETA / clock & remaining distance matching Classic HUD
        bool hasEta = (data.eta.length() > 0 && data.eta != "--:--" && data.eta != "00:00");
        String timeStr = hasEta ? data.eta : data.clockText;
        String remStr = (data.remain.length() > 0 && data.remain != "--") ? data.remain : "";
        remStr.replace('.', ',');
        bool showRightInline = landscape && (timeStr.length() > 0 || remStr.length() > 0);
        int clipX1 = showRightInline ? (rightEdge - 56) : (rightEdge - 2);

        if (timeStr.length() > 0 || remStr.length() > 0) {
            int rX = landscape ? (rightEdge - 2) : (w - 8);
            int rTopY = landscape ? (areaY + 11) : (h - 32);
            int rBotY = landscape ? (h - 13) : (h - 13);
            if (!landscape) {
                tft.fillRect(rightEdge + 2, h - 42, w - rightEdge - 4, 38, curPal.bg);
            }
            tft.setTextDatum(MR_DATUM);
            tft.setTextPadding(0);
            if (timeStr.length() > 0) {
                tft.setTextColor(curPal.textMain, curPal.bg);
                tft.drawString(timeStr, rX, rTopY, 2);
            }
            if (remStr.length() > 0) {
                tft.setTextColor(curPal.textMuted, curPal.bg);
                tft.drawString(remStr, rX, rBotY, 2);
            }
        }

        bool hasStreet = (data.streetVn.length() > 0);
        bool hasDist = (data.distValue > 0 || data.distText.length() > 0);
        if (!hasDist && !hasStreet) {
            int hx = centerX - REPINAV_HINT_W / 2;
            int sx = centerX - REPINAV_SUB_W / 2;
            if (hx < areaX) hx = areaX;
            if (sx < areaX) sx = areaX;
            if (showRightInline) {
                hx = clipX0;
                sx = clipX0;
            }
            drawAlpha4(tft, hx, areaY + 7, REPINAV_HINT_W, REPINAV_HINT_H, REPINAV_HINT_A4, curPal.textMain, curPal.bg);
            drawAlpha4(tft, sx, areaY + 23, REPINAV_SUB_W, REPINAV_SUB_H, REPINAV_SUB_A4, curPal.textMuted, curPal.bg);
            return;
        }

        // Unified crisp single-pass layout matching street name font & size (VN_FONT_13)
        String dStr = data.formattedDist();
        int dw = vnMeasureText(dStr);
        int topBaseY = areaY + 14;
        vnDrawText(tft, clipX0, topBaseY, clipX0, clipX1, dStr, curPal.textMain, curPal.bg);
        if (clipX0 + dw + 7 < clipX1) {
            String mLabel = String(maneuverLabelVi(data.maneuver));
            vnDrawText(tft, clipX0 + dw + 7, topBaseY, clipX0 + dw + 6, clipX1, mLabel, curPal.textMuted, curPal.bg);
        }
        if (hasStreet) {
            vnDrawText(tft, clipX0 - scrollPx, h - 12, clipX0, clipX1, data.streetVn, curPal.textMain, curPal.bg);
        } else {
            String sub = "Đi theo lộ trình";
            vnDrawText(tft, clipX0, h - 12, clipX0, clipX1, sub, curPal.textMuted, curPal.bg);
        }
    }

    void drawLaneDashes(TFT_eSPI& tft, int topY, int botY, int topLX, int botLX, int topRX, int botRX,
                        float speed, uint8_t phase, bool eraseOnly, uint8_t alertLevel) {
        const uint16_t dashCol = (alertLevel == 1) ? 0xFFF4 : (alertLevel == 2) ? 0xFF5A : (alertLevel == 3) ? 0xFEB6 : curPal.dash;
        for (int idx = 0; idx < 2; idx++) {
            float tStart = (idx == 0) ? 0.24f : 0.72f;
            if (speed > 2.0f) tStart = fmodf(tStart + (phase * 0.05f), 0.90f);
            float tEnd = tStart + 0.12f;
            int y0 = topY + (int)((botY - topY) * tStart);
            int y1 = topY + (int)((botY - topY) * tEnd);
            int lx0 = topLX + (int)((botLX - topLX) * tStart) + 10;
            int lx1 = topLX + (int)((botLX - topLX) * tEnd) + 12;
            int rx0 = topRX + (int)((botRX - topRX) * tStart) - 10;
            int rx1 = topRX + (int)((botRX - topRX) * tEnd) - 12;
            uint16_t col = eraseOnly ? roadBgAt((y0 + y1) / 2, topY, botY, alertLevel) : dashCol;
            tft.drawLine(lx0, y0, lx1, y1, col);
            tft.drawLine(lx0 + 1, y0, lx1 + 1, y1, col);
            tft.drawLine(rx0, y0, rx1, y1, col);
            tft.drawLine(rx0 - 1, y0, rx1 - 1, y1, col);
        }
    }

    void drawMiniRoutePath(TFT_eSPI& tft, int cx, int cy, int minX, int maxX, int minY, int maxY,
                           const HudData& data, uint16_t bgCol) const {
        if (data.miniPathCount < 2) return;
        const uint16_t colCasing = 0xFFFF;
        const uint16_t colCore   = (curPal.bg == COL_WHITE) ? 0x0439 : 0x05DF; // Vivid sky/route blue
        const uint16_t colDest   = 0x15E8; // Emerald dot

        // Draw slender white casing first, then crisp 1px route core, clipped inside road trapezoid
        for (int pass = 0; pass < 2; pass++) {
            uint16_t col = (pass == 0) ? colCasing : colCore;
            for (int i = 0; i < (int)data.miniPathCount - 1; i++) {
                int x0 = constrain(cx + (int)data.miniPathX[i], minX, maxX);
                int y0 = constrain(cy + (int)data.miniPathY[i], minY, maxY);
                int x1 = constrain(cx + (int)data.miniPathX[i + 1], minX, maxX);
                int y1 = constrain(cy + (int)data.miniPathY[i + 1], minY, maxY);
                tft.drawLine(x0, y0, x1, y1, col);
                if (pass == 0) {
                    tft.drawLine(x0 - 1, y0, x1 - 1, y1, col);
                    tft.drawLine(x0 + 1, y0, x1 + 1, y1, col);
                    tft.drawLine(x0, y0 - 1, x1, y1 - 1, col);
                    tft.drawLine(x0, y0 + 1, x1, y1 + 1, col);
                }
            }
        }
        int lastIdx = (int)data.miniPathCount - 1;
        int ex = constrain(cx + (int)data.miniPathX[lastIdx], minX + 4, maxX - 4);
        int ey = constrain(cy + (int)data.miniPathY[lastIdx], minY + 4, maxY - 4);
        int px = constrain(cx + (int)data.miniPathX[lastIdx - 1], minX + 4, maxX - 4);
        int py = constrain(cy + (int)data.miniPathY[lastIdx - 1], minY + 4, maxY - 4);
        float dx = (float)(ex - px);
        float dy = (float)(ey - py);
        float len = sqrtf(dx * dx + dy * dy);
        if (len > 3.0f) {
            dx /= len;
            dy /= len;
            int lx = ex + (int)roundf((-dx * 0.6f - dy * 0.7f) * 7.0f);
            int ly = ey + (int)roundf((-dy * 0.6f + dx * 0.7f) * 7.0f);
            int rx = ex + (int)roundf((-dx * 0.6f + dy * 0.7f) * 7.0f);
            int ry = ey + (int)roundf((-dy * 0.6f - dx * 0.7f) * 7.0f);
            tft.drawLine(ex, ey, lx, ly, colCore);
            tft.drawLine(ex, ey, rx, ry, colCore);
        } else {
            tft.fillSmoothCircle(ex, ey, 4, colCasing, bgCol);
            tft.fillSmoothCircle(ex, ey, 2, colDest, colCasing);
        }
    }

    void drawCenterRoadZone(TFT_eSPI& tft, int w, bool landscape, uint8_t alertLevel, const HudData& data) {
        if (!landscape) {
            drawRoadTrapezoid(tft, 134, 266, 86, 16, 154, 224, alertLevel);
            drawGradientLaneLine(tft, 86, 134, 16, 266, 5, alertLevel);
            drawGradientLaneLine(tft, 154, 134, 224, 266, 5, alertLevel);
            if (data.miniPathCount >= 2) {
                drawMiniRoutePath(tft, w / 2, 206, 36, w - 36, 140, 260, data, curPal.bg);
            }
            int sx = (w - REPINAV_SCOOTER_P_W) / 2;
            drawScooterOverRoad(tft, sx, 156, REPINAV_SCOOTER_P_W, REPINAV_SCOOTER_P_H,
                                REPINAV_SCOOTER_PORTRAIT, 134, 266, alertLevel);
        } else {
            drawRoadTrapezoid(tft, 96, 194, 128, 80, 192, 240, alertLevel);
            drawGradientLaneLine(tft, 128, 96, 80, 194, 5, alertLevel);
            drawGradientLaneLine(tft, 192, 96, 240, 194, 5, alertLevel);
            if (data.miniPathCount >= 2) {
                drawMiniRoutePath(tft, w / 2, 150, 96, w - 96, 100, 190, data, curPal.bg);
            }
            int sx = (w - REPINAV_SCOOTER_L_W) / 2;
            drawScooterOverRoad(tft, sx, 108, REPINAV_SCOOTER_L_W, REPINAV_SCOOTER_L_H,
                                REPINAV_SCOOTER_LANDSCAPE, 96, 194, alertLevel);
        }
    }

    void render(TFT_eSPI& tft, int w, int h, const HudData& data,
                float smoothSpeed, bool voiceMuted, uint8_t bgMode = 0) {
        bool landscape = (w > h);
        int32_t spd = (int32_t)roundf(max(0.0f, smoothSpeed));
        bool activeNav = (data.distValue > 0 || data.streetVn.length() > 0 || data.maneuver != 0);
        uint8_t mode = (bgMode <= 2) ? bgMode : 0;
        if (mode != lastBgMode) {
            curPal = paletteFor(mode);
            lastBgMode = mode;
            needsFullRedraw = true;
        }

        bool prevSwap = tft.getSwapBytes();
        tft.setSwapBytes(true);

        uint8_t alertLevel = HudUiRenderer::speedAlertLevel(spd, data.speedLimit);

        if (needsFullRedraw) {
            tft.fillScreen(curPal.bg);

            drawCenterRoadZone(tft, w, landscape, alertLevel, data);
            // Right-side layers, speaker, and bottom-right gear buttons removed to make room for GOFA signs!

            lastSpeed = -1;
            lastLimit = 0xFFFF;
            lastClock = "";
            lastManeuver = 255;
            lastDist = -1;
            lastStreetVn = "";
            streetScrollPx = 0;
            lastRoadSign = 255;
            lastSignDist = -1;
            lastCamAlert = 255;
            lastCamDist = -1;
            lastCornerMan = 255;
            lastBorderColor = 0;
            lastAlertLevel = alertLevel;
            lastMuted = voiceMuted;
            lastActiveNav = !activeNav;
            lastGofaConn = 255;
            lastRightCount = 255;
            lastLeftCount = 255;
            lastMiniPathSeq = data.miniPathSeq;
            needsFullRedraw = false;
        } else if (alertLevel != lastAlertLevel || data.miniPathSeq != lastMiniPathSeq) {
            drawCenterRoadZone(tft, w, landscape, alertLevel, data);
            // Force side alert slots to repaint cleanly over road edges
            lastCamAlert = 255;
            lastRoadSign = 255;
            lastLeftCount = 255;
            lastRightCount = 255;
            lastAlertLevel = alertLevel;
            lastMiniPathSeq = data.miniPathSeq;
        }

        // Top-left GOFA connection indicator dot (Green = connected, Red = disconnected)
        uint8_t curGofaConn = data.gofaConnected ? 1 : 0;
        if (curGofaConn != lastGofaConn) {
            int dotX = 48;
            int dotY = landscape ? 13 : 14;
            uint16_t dotCol = curGofaConn ? 0x262B : 0xEA28; // #22C55E green / #EF4444 red
            tft.fillSmoothCircle(dotX, dotY, 8, curPal.halo, curPal.bg);
            tft.fillSmoothCircle(dotX, dotY, 6, dotCol, curPal.halo);
            lastGofaConn = curGofaConn;
        }

        // Centered clock only (REPINAV wordmark removed)
        if (data.clockText != lastClock) {
            int clockCx = landscape ? 160 : (w / 2);
            tft.fillRect(clockCx - 36, 5, 72, 20, curPal.bg);
            gofaText(tft, data.clockText, clockCx, 15, curPal.textMain, curPal.bg);
            lastClock = data.clockText;
        }

        bool limitChanged = (data.speedLimit != lastLimit);
        if (limitChanged) {
            if (!landscape) drawSpeedLimitBadge(tft, 48, 74, 43, data.speedLimit);
            else            drawSpeedLimitBadge(tft, 48, 69, 41, data.speedLimit);
            lastLimit = data.speedLimit;
        }

        // Build effective left camera list (prefer GOFA multi-slot array, fallback to legacy fields)
        int8_t effLeftIcons[HudData::MAX_LEFT_CAMS] = {-1, -1};
        int32_t effLeftDists[HudData::MAX_LEFT_CAMS] = {0, 0};
        uint8_t effLeftCount = 0;
        if (data.leftCamCount > 0) {
            effLeftCount = min<uint8_t>(data.leftCamCount, HudData::MAX_LEFT_CAMS);
            for (int i = 0; i < effLeftCount; i++) {
                effLeftIcons[i] = data.leftCamIcons[i];
                effLeftDists[i] = data.leftCamDists[i];
            }
        } else if (data.camIcon >= 0) {
            effLeftCount = 1;
            effLeftIcons[0] = data.camIcon;
            effLeftDists[0] = data.cameraDist;
        }
        uint8_t curCam = (data.cameraAlert == SIGN_SPEED_CAM || data.cameraAlert == SIGN_RED_LIGHT_CAM)
                             ? data.cameraAlert : SIGN_NONE;
        int32_t curCamDist = (curCam != SIGN_NONE) ? data.cameraDist : 0;

        bool leftDirty = (effLeftCount != lastLeftCount || curCam != lastCamAlert || curCamDist != lastCamDist);
        if (!leftDirty) {
            for (int i = 0; i < effLeftCount; i++) {
                if (effLeftIcons[i] != lastLeftIcons[i] || effLeftDists[i] != lastLeftDists[i]) {
                    leftDirty = true;
                    break;
                }
            }
        }
        if (leftDirty) {
            drawGofaAdaptiveLeftCameras(tft, w, landscape, effLeftIcons, effLeftDists, effLeftCount, curCam, curCamDist);
            lastLeftCount = effLeftCount;
            for (int i = 0; i < HudData::MAX_LEFT_CAMS; i++) {
                lastLeftIcons[i] = effLeftIcons[i];
                lastLeftDists[i] = effLeftDists[i];
            }
            lastCamAlert = curCam;
            lastCamDist = curCamDist;
            lastCamIcon = data.camIcon;
        }

        // Build effective right GOFA signs list (1 big, 2 medium, 3 compact)
        int8_t effRightIcons[HudData::MAX_RIGHT_SIGNS] = {-1, -1, -1};
        int32_t effRightDists[HudData::MAX_RIGHT_SIGNS] = {0, 0, 0};
        uint8_t effRightCount = 0;
        if (data.rightSignCount > 0) {
            effRightCount = min<uint8_t>(data.rightSignCount, HudData::MAX_RIGHT_SIGNS);
            for (int i = 0; i < effRightCount; i++) {
                effRightIcons[i] = data.rightSignIcons[i];
                effRightDists[i] = data.rightSignDists[i];
            }
        } else if (data.signIcon >= 0) {
            effRightCount = 1;
            effRightIcons[0] = data.signIcon;
            effRightDists[0] = data.signDist;
        }
        uint8_t curSign = (data.roadSign != SIGN_NONE &&
                           data.roadSign != SIGN_SPEED_CAM &&
                           data.roadSign != SIGN_RED_LIGHT_CAM)
                              ? data.roadSign : SIGN_NONE;
        int32_t curSignDist = (curSign != SIGN_NONE) ? data.signDist : 0;

        bool rightDirty = (effRightCount != lastRightCount || curSign != lastRoadSign || curSignDist != lastSignDist ||
                           (curSign == SIGN_END_SPEED_LIMIT && limitChanged));
        if (!rightDirty) {
            for (int i = 0; i < effRightCount; i++) {
                if (effRightIcons[i] != lastRightIcons[i] || effRightDists[i] != lastRightDists[i]) {
                    rightDirty = true;
                    break;
                }
            }
        }
        if (rightDirty) {
            drawGofaAdaptiveRightColumn(tft, w, h, landscape, effRightIcons, effRightDists, effRightCount,
                                        curSign, data.speedLimit, curSignDist);
            lastRightCount = effRightCount;
            for (int i = 0; i < HudData::MAX_RIGHT_SIGNS; i++) {
                lastRightIcons[i] = effRightIcons[i];
                lastRightDists[i] = effRightDists[i];
            }
            lastRoadSign = curSign;
            lastSignDist = curSignDist;
            lastSignIcon = data.signIcon;
        }

        // Bottom-left rounded green square: LIVE turn-by-turn navigation arrow matching Classic HUD
        if (data.maneuver != lastCornerMan) {
            int boxSz = landscape ? 32 : 34;
            int bx = 8;
            int by = h - boxSz - (landscape ? 8 : 9);
            tft.fillSmoothRoundRect(bx, by, boxSz, boxSz, 8, COL_GREEN, curPal.bg);
            drawCurvedArrowTft(tft, bx + boxSz / 2, by + boxSz / 2, boxSz / 2 - 5, data.maneuver, COL_WHITE, COL_GREEN);
            lastCornerMan = data.maneuver;
        }

        if (spd != lastSpeed || data.speedUnit != lastUnit) {
            char sBuf[8];
            snprintf(sBuf, sizeof(sBuf), "%ld", (long)spd);
            if (!landscape) {
                tft.fillRect(92, 42, 72, 78, curPal.bg);
                tft.setTextDatum(MC_DATUM);
                tft.setTextColor(curPal.speedNum);
                tft.drawString(sBuf, 128, 69, 6);
                gofaText(tft, data.speedUnit, 128, 106, curPal.textMain, curPal.bg);
            } else {
                tft.fillRect(108, 30, 104, 62, curPal.bg);
                tft.setTextDatum(MC_DATUM);
                tft.setTextColor(curPal.speedNum);
                tft.drawString(sBuf, 160, 54, 6);
                gofaText(tft, data.speedUnit, 160, 82, curPal.textMain, curPal.bg);
            }
            lastSpeed = spd;
            lastUnit = data.speedUnit;
        }

        lastMuted = voiceMuted;

        unsigned long now = millis();
        if (now - lastDashMs >= (spd > 2 ? 90UL : 500UL)) {
            if (!landscape) {
                drawLaneDashes(tft, 134, 266, 86, 16, 154, 224, spd, dashPhase, true, alertLevel);
                if (spd > 2) dashPhase = (dashPhase + 1) % 18;
                drawLaneDashes(tft, 134, 266, 86, 16, 154, 224, spd, dashPhase, false, alertLevel);
            } else {
                drawLaneDashes(tft, 96, 194, 128, 80, 192, 240, spd, dashPhase, true, alertLevel);
                if (spd > 2) dashPhase = (dashPhase + 1) % 18;
                drawLaneDashes(tft, 96, 194, 128, 80, 192, 240, spd, dashPhase, false, alertLevel);
            }
            lastDashMs = now;
        }

        bool streetChanged = (data.streetVn != lastStreetVn);
        if (streetChanged) {
            streetScrollPx = 0;
            lastStreetScrollMs = now;
        }
        bool scrollDirty = false;
        bool hasEta = (data.eta.length() > 0 && data.eta != "--:--" && data.eta != "00:00");
        String timeStr = hasEta ? data.eta : data.clockText;
        String remStr = (data.remain.length() > 0 && data.remain != "--") ? data.remain : "";
        bool showRightInline = landscape && (timeStr.length() > 0 || remStr.length() > 0);
        int availW = showRightInline ? (240 - 46 - 58) : ((landscape ? 236 : 162) - 48);
        if (data.streetVn.length() > 0) {
            int textW = vnMeasureText(data.streetVn);
            if (textW > availW) {
                int maxScroll = textW - availW + 6;
                if (now - lastStreetScrollMs >= 140UL) {
                    lastStreetScrollMs = now;
                    streetScrollPx += 2;
                    if (streetScrollPx > maxScroll + 16) streetScrollPx = 0;
                    scrollDirty = true;
                }
            } else if (streetScrollPx != 0) {
                streetScrollPx = 0;
                scrollDirty = true;
            }
        }
        int clampedScroll = 0;
        if (data.streetVn.length() > 0) {
            int textW = vnMeasureText(data.streetVn);
            if (textW > availW) {
                int maxScroll = textW - availW + 6;
                clampedScroll = min(streetScrollPx, maxScroll);
            }
        }

        if (activeNav != lastActiveNav || streetChanged || scrollDirty ||
            data.maneuver != lastManeuver ||
            data.distValue != lastDist || data.distUnit != lastDistUnit ||
            data.distText != lastDistText ||
            timeStr != lastEtaClock || remStr != lastRemain) {
            drawBottomText(tft, w, h, data, activeNav, clampedScroll);
            lastActiveNav = activeNav;
            lastManeuver = data.maneuver;
            lastDist = data.distValue;
            lastDistUnit = data.distUnit;
            lastDistText = data.distText;
            lastEtaClock = timeStr;
            lastRemain = remStr;
            lastStreetVn = data.streetVn;
        }

        // Flash color-coded border around entire screen: Yellow (-5), Orange (-2), Red (> limit)
        uint16_t borderColor = (alertLevel > 0 && ((millis() / HudUiRenderer::alertBlinkMs(alertLevel)) % 2 == 0))
                                   ? HudUiRenderer::alertColor565(alertLevel) : 0;
        if (borderColor != lastBorderColor) {
            HudUiRenderer::drawOverspeedBorder(tft, w, h, 4, borderColor != 0 ? borderColor : curPal.bg);
            lastBorderColor = borderColor;
        }

        tft.setSwapBytes(prevSwap);
    }
};
