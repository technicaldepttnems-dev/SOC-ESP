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
    String   lastStreetVn    = "";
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
    uint8_t  lastGofaConn    = 255;
    unsigned long lastDashMs = 0;

    void invalidate() {
        needsFullRedraw = true;
        lastBgMode = 255;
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
        lastAlertLevel = 0;
        lastGofaConn = 255;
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
        // Draw pixel-by-pixel with exact per-row alert gradient on background only
        for (int y = 0; y < sh; y++) {
            uint16_t roadCol = roadBgAt(sy + y, topY, botY, alertLevel);
            for (int x = 0; x < sw; x++) {
                if (getBg(x, y)) {
                    tft.drawPixel(sx + x, sy + y, roadCol);
                } else {
                    tft.drawPixel(sx + x, sy + y, pgm_read_word(&bmp[y * sw + x]));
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
        auto tl = [&](int x0, int y0, int x1, int y1) {
            tft.drawWideLine(x0, y0, x1, y1, 3, col, bgCol);
        };
        auto head = [&](int tx, int ty, float angDeg) {
            float a1 = (angDeg + 145.0f) * DEG_TO_RAD;
            float a2 = (angDeg - 145.0f) * DEG_TO_RAD;
            tft.fillTriangle(tx, ty,
                tx + (int)(cosf(a1) * 7), ty + (int)(sinf(a1) * 7),
                tx + (int)(cosf(a2) * 7), ty + (int)(sinf(a2) * 7), col);
        };
        switch (m) {
            case 0: tl(cx, cy + r, cx, cy - r + 4); head(cx, cy - r, -90); break;
            case 1: tl(cx + 3, cy + r, cx + 3, cy); tl(cx + 3, cy, cx - r + 4, cy - r + 4); head(cx - r + 2, cy - r + 2, -135); break;
            case 2: tl(cx + 4, cy + r, cx + 4, cy - 3); tl(cx + 4, cy - 3, cx - r + 5, cy - 3); head(cx - r + 1, cy - 3, 180); break;
            case 3: tl(cx + 4, cy + r, cx + 4, cy - 5); tl(cx + 4, cy - 5, cx - r + 4, cy + 4); head(cx - r + 2, cy + 6, 135); break;
            case 4: tl(cx - 3, cy + r, cx - 3, cy); tl(cx - 3, cy, cx + r - 4, cy - r + 4); head(cx + r - 2, cy - r + 2, -45); break;
            case 5: tl(cx - 4, cy + r, cx - 4, cy - 3); tl(cx - 4, cy - 3, cx + r - 5, cy - 3); head(cx + r - 1, cy - 3, 0); break;
            case 6: tl(cx - 4, cy + r, cx - 4, cy - 5); tl(cx - 4, cy - 5, cx + r - 4, cy + 4); head(cx + r - 2, cy + 6, 45); break;
            case 7: tl(cx + 4, cy + r, cx + 4, cy - 3); tft.drawArc(cx, cy - 3, 5, 3, 90, 270, col, bgCol, true); tl(cx - 4, cy - 3, cx - 4, cy + 4); head(cx - 4, cy + r - 1, 90); break;
            case 8: tft.drawArc(cx, cy - 1, 6, 4, 0, 360, col, bgCol, true); tl(cx + 4, cy - 4, cx + r - 2, cy - r + 2); head(cx + r, cy - r, -45); break;
            default: tft.fillCircle(cx, cy - 2, 6, col); tft.fillCircle(cx, cy - 2, 2, bgCol); tft.fillTriangle(cx - 4, cy, cx + 4, cy, cx, cy + r, col); break;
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
        tft.fillRect(cx - r - 4, cy - r - 4, (r + 4) * 2 + 1, (r + 4) * 2 + 1, curPal.bg);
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

    void drawRightButtons(TFT_eSPI& tft, int bx, int topY, int botY, int size, bool muted) {
        tft.fillSmoothRoundRect(bx, topY, size, size, 8, COL_GREEN, curPal.bg);
        drawLayersIcon(tft, bx + size / 2, topY + size / 2, COL_WHITE);

        tft.fillSmoothRoundRect(bx, botY, size, size, 8, curPal.btnBg, curPal.bg);
        drawSpeakerIcon(tft, bx + size / 2 - 1, botY + size / 2, COL_GREEN, muted);
    }

    void drawBottomText(TFT_eSPI& tft, int w, int h, const HudData& data, bool activeNav, int scrollPx) {
        int areaX = 44;
        int areaW = w - 88;
        int areaY = h - 44;
        int clipX0 = 46;
        int clipX1 = w - 45;
        tft.fillRect(areaX, areaY, areaW, 40, curPal.bg);

        bool hasStreet = (data.streetVn.length() > 0);
        if (!activeNav && !hasStreet) {
            int hx = (w - REPINAV_HINT_W) / 2;
            int sx = (w - REPINAV_SUB_W) / 2;
            drawAlpha4(tft, hx, areaY + 7, REPINAV_HINT_W, REPINAV_HINT_H, REPINAV_HINT_A4, curPal.textMain, curPal.bg);
            drawAlpha4(tft, sx, areaY + 23, REPINAV_SUB_W, REPINAV_SUB_H, REPINAV_SUB_A4, curPal.textMuted, curPal.bg);
        } else if (activeNav && hasStreet) {
            char dBuf[20];
            snprintf(dBuf, sizeof(dBuf), "%ld %s", (long)data.distValue, data.distUnit.c_str());
            vnDrawText(tft, clipX0, areaY + 14, clipX0, clipX1, String(dBuf), curPal.textMain, curPal.bg);
            vnDrawText(tft, clipX0 - scrollPx, h - 13, clipX0, clipX1, data.streetVn, curPal.textMain, curPal.bg);
        } else if (activeNav) {
            char dBuf[20];
            snprintf(dBuf, sizeof(dBuf), "%ld %s", (long)data.distValue, data.distUnit.c_str());
            gofaText(tft, String(dBuf), w / 2, areaY + 20, curPal.textMain, curPal.bg);
        } else {
            vnDrawText(tft, clipX0 - scrollPx, h - 20, clipX0, clipX1, data.streetVn, curPal.textMain, curPal.bg);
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

    void drawCenterRoadZone(TFT_eSPI& tft, int w, bool landscape, uint8_t alertLevel) {
        if (!landscape) {
            drawRoadTrapezoid(tft, 134, 266, 86, 16, 154, 224, alertLevel);
            drawGradientLaneLine(tft, 86, 134, 16, 266, 5, alertLevel);
            drawGradientLaneLine(tft, 154, 134, 224, 266, 5, alertLevel);
            int sx = (w - REPINAV_SCOOTER_P_W) / 2;
            drawScooterOverRoad(tft, sx, 156, REPINAV_SCOOTER_P_W, REPINAV_SCOOTER_P_H,
                                REPINAV_SCOOTER_PORTRAIT, 134, 266, alertLevel);
        } else {
            drawRoadTrapezoid(tft, 96, 194, 128, 80, 192, 240, alertLevel);
            drawGradientLaneLine(tft, 128, 96, 80, 194, 5, alertLevel);
            drawGradientLaneLine(tft, 192, 96, 240, 194, 5, alertLevel);
            int sx = (w - REPINAV_SCOOTER_L_W) / 2;
            drawScooterOverRoad(tft, sx, 108, REPINAV_SCOOTER_L_W, REPINAV_SCOOTER_L_H,
                                REPINAV_SCOOTER_LANDSCAPE, 96, 194, alertLevel);
        }
    }

    void render(TFT_eSPI& tft, int w, int h, const HudData& data,
                float smoothSpeed, bool voiceMuted, uint8_t bgMode = 0) {
        bool landscape = (w > h);
        int32_t spd = (int32_t)roundf(max(0.0f, smoothSpeed));
        bool activeNav = (data.distValue > 0);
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

            drawCenterRoadZone(tft, w, landscape, alertLevel);

            if (!landscape) {
                tft.fillSmoothCircle(w - 23, h - 25, 16, curPal.btnBg, curPal.bg);
                drawGearIcon(tft, w - 23, h - 25, curPal.iconCol, curPal.btnBg);
                drawRightButtons(tft, w - 42, 38, 78, 34, voiceMuted);
            } else {
                tft.fillSmoothCircle(w - 23, h - 23, 15, curPal.btnBg, curPal.bg);
                drawGearIcon(tft, w - 23, h - 23, curPal.iconCol, curPal.btnBg);
                drawRightButtons(tft, w - 42, 34, 72, 34, voiceMuted);
            }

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
            needsFullRedraw = false;
        } else if (alertLevel != lastAlertLevel) {
            drawCenterRoadZone(tft, w, landscape, alertLevel);
            // Force side alert slots to repaint cleanly over road edges
            lastCamAlert = 255;
            lastRoadSign = 255;
            lastAlertLevel = alertLevel;
        }

        // Top-left GOFA connection indicator dot (Green = connected, Red = disconnected)
        uint8_t curGofaConn = data.gofaConnected ? 1 : 0;
        if (curGofaConn != lastGofaConn) {
            int dotX = landscape ? 48 : 46;
            int dotY = 16;
            uint16_t dotCol = curGofaConn ? 0x262B : 0xEA28; // #22C55E green / #EF4444 red
            tft.fillSmoothCircle(dotX, dotY, 9, curPal.halo, curPal.bg);
            tft.fillSmoothCircle(dotX, dotY, 7, dotCol, curPal.halo);
            lastGofaConn = curGofaConn;
        }

        // Centered clock only (REPINAV wordmark removed)
        if (data.clockText != lastClock) {
            tft.fillRect(w / 2 - 36, 6, 72, 20, curPal.bg);
            gofaText(tft, data.clockText, w / 2, 16, curPal.textMain, curPal.bg);
            lastClock = data.clockText;
        }

        bool limitChanged = (data.speedLimit != lastLimit);
        if (limitChanged) {
            if (!landscape) drawSpeedLimitBadge(tft, 46, 75, 38, data.speedLimit);
            else            drawSpeedLimitBadge(tft, 48, 69, 35, data.speedLimit);
            lastLimit = data.speedLimit;
        }

        // Independent simultaneous alert slots (full icon + distance pill COMPLETELY BELOW icon):
        // - LEFT (under red speed limit): ONLY SPEED_CAM & RED_LIGHT_CAM (hidden when inactive)
        // - RIGHT (under speaker icon, enlarged): ALL other road signs (hidden when inactive)
        uint8_t curCam = (data.cameraAlert == SIGN_SPEED_CAM || data.cameraAlert == SIGN_RED_LIGHT_CAM)
                             ? data.cameraAlert : SIGN_NONE;
        if (data.camIcon >= 0) curCam = SIGN_SPEED_CAM;
        int32_t curCamDist = (curCam != SIGN_NONE) ? data.cameraDist : 0;
        uint8_t curSign = (data.roadSign != SIGN_NONE &&
                           data.roadSign != SIGN_SPEED_CAM &&
                           data.roadSign != SIGN_RED_LIGHT_CAM)
                              ? data.roadSign : SIGN_NONE;
        int32_t curSignDist = (curSign != SIGN_NONE || data.signIcon >= 0) ? data.signDist : 0;

        if (curCam != lastCamAlert || curCamDist != lastCamDist || data.camIcon != lastCamIcon) {
            lastCamIcon = data.camIcon;
            if (data.camIcon >= 0) {
                int cx = landscape ? 44 : 34, cy = landscape ? 138 : 142;
                eraseAlertSlot(tft, w, cx, cy, 24);
                gofaDrawIcon(tft, data.camIcon, cx, cy, 46, curPal.bg);
                drawAlertPill(tft, cx, cy, 23, curCamDist, 0x8B04);
            } else if (!landscape) drawLeftCameraSlot(tft, w, 34, 142, 20, curCam, curCamDist);
            else            drawLeftCameraSlot(tft, w, 44, 138, 26, curCam, curCamDist);
            lastCamAlert = curCam;
            lastCamDist = curCamDist;
        }

        if (curSign != lastRoadSign || curSignDist != lastSignDist || data.signIcon != lastSignIcon ||
            (curSign == SIGN_END_SPEED_LIMIT && limitChanged)) {
            lastSignIcon = data.signIcon;
            if (data.signIcon >= 0) {
                int cx = landscape ? 282 : 207, cy = 138;
                eraseAlertSlot(tft, w, cx, cy, 24);
                gofaDrawIcon(tft, data.signIcon, cx, cy, 46, curPal.bg);
                drawAlertPill(tft, cx, cy, 23, curSignDist, 0x8B04);
            } else if (!landscape) drawRightSignSlot(tft, w, 207, 138, 22, curSign, data.speedLimit, curSignDist);
            else            drawRightSignSlot(tft, w, 282, 138, 27, curSign, data.speedLimit, curSignDist);
            lastRoadSign = curSign;
            lastSignDist = curSignDist;
        }

        // Bottom-left green circle: LIVE turn-by-turn navigation arrow (always updates!)
        if (data.maneuver != lastCornerMan) {
            if (!landscape) {
                tft.fillSmoothCircle(23, h - 25, 16, COL_GREEN, curPal.bg);
                drawMiniArrow(tft, 23, h - 25, 9, data.maneuver, COL_WHITE, COL_GREEN);
            } else {
                tft.fillSmoothCircle(23, h - 23, 15, COL_GREEN, curPal.bg);
                drawMiniArrow(tft, 23, h - 23, 9, data.maneuver, COL_WHITE, COL_GREEN);
            }
            lastCornerMan = data.maneuver;
        }

        if (spd != lastSpeed || data.speedUnit != lastUnit) {
            char sBuf[8];
            snprintf(sBuf, sizeof(sBuf), "%ld", (long)spd);
            if (!landscape) {
                tft.fillRect(92, 42, 100, 78, curPal.bg);
                tft.setTextDatum(MC_DATUM);
                tft.setTextColor(curPal.speedNum);
                tft.drawString(sBuf, 142, 69, 6);
                gofaText(tft, data.speedUnit, 142, 106, curPal.textMain, curPal.bg);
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

        if (voiceMuted != lastMuted) {
            if (!landscape) drawRightButtons(tft, w - 42, 38, 78, 34, voiceMuted);
            else            drawRightButtons(tft, w - 42, 34, 72, 34, voiceMuted);
            lastMuted = voiceMuted;
        }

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
        if (data.streetVn.length() > 0) {
            int availW = w - 91;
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
            int availW = w - 91;
            int textW = vnMeasureText(data.streetVn);
            if (textW > availW) {
                int maxScroll = textW - availW + 6;
                clampedScroll = min(streetScrollPx, maxScroll);
            }
        }

        if (activeNav != lastActiveNav || streetChanged || scrollDirty ||
            (activeNav && (data.maneuver != lastManeuver || data.distValue != lastDist || data.distUnit != lastDistUnit))) {
            drawBottomText(tft, w, h, data, activeNav, clampedScroll);
            lastActiveNav = activeNav;
            lastManeuver = data.maneuver;
            lastDist = data.distValue;
            lastDistUnit = data.distUnit;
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
