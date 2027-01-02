// ============================================================================
// map_hud_ui.h — Fast True 16-bit RGB565 GOFA 2D Light Vector Map (uiStyle = 2)
// Anti-stutter pure-BLE renderer (~43KB reusable 16-bit strip, ZERO SD/Wi-Fi):
//   - Dirty-gated rendering + 18 FPS cap (eliminates SPI saturation & BLE lag!)
//   - Pre-projected road/route/label geometry once per frame (not per strip!)
//   - ZERO spr.readPixel() calls (pre-blended radar halo + 4-neighbor white halo)
//   - Street-level ~Z17 scale (0.80 px/m) for crisp roads + nearby VN street names
//   - Passed route behind vehicle in GREY (Google Maps) + vivid blue route ahead
//   - GOFA emerald-green chevron arrow + soft sage-green halo
//   - EXTRA-LARGE 70px GOFA speed-limit sign + compact speed chip + alert pills
// ============================================================================
#pragma once
#include <Arduino.h>
#include <TFT_eSPI.h>
#include <math.h>
#include "hud_ui.h"
#include "vn_font_13.h"
#include "gofa_draw.h"

class MapHudUiRenderer {
public:
    // GOFA 2D Light Navigation Palette (RGB565)
    static constexpr uint16_t COL_BG           = 0xEF5C; // #EDEBE8 warm cream light ground
    static constexpr uint16_t COL_BLOCK_FILL   = 0xE6FA; // #E4DED5 soft building footprint
    static constexpr uint16_t COL_BLOCK_EDGE   = 0xD678; // #D6CFC5 subtle block outline
    static constexpr uint16_t COL_ROAD_CASE    = 0xAD98; // #A8B4C4 crisp slate-blue casing
    static constexpr uint16_t COL_ROAD_MINOR   = 0xB61A; // #B4C0D0 lavender-grey side street
    static constexpr uint16_t COL_ROAD_SEC     = 0xFFFF; // #FFFFFF clean secondary street
    static constexpr uint16_t COL_ROAD_MAIN_C  = 0x2E32; // #2BC696 GOFA emerald-mint arterial stripe
    static constexpr uint16_t COL_ROAD_MAIN_BD = 0x8D37; // #8DA6BD deeper arterial casing
    static constexpr uint16_t COL_ROUTE_PASS_B = 0x7BEF; // #7B7D7B grey casing (driven route)
    static constexpr uint16_t COL_ROUTE_PASS   = 0xAD76; // #ACB0B5 Google Maps grey (driven route)
    static constexpr uint16_t COL_ROUTE_BD     = 0x0A33; // #0B479C deep blue route casing
    static constexpr uint16_t COL_ROUTE_FILL   = 0x1B9F; // #1A73E8 vivid royal blue active route
    static constexpr uint16_t COL_ROUTE_SHN    = 0x5D5F; // #5BAEFF soft center highlight
    static constexpr uint16_t COL_ARROW_GRN    = 0x03E9; // #007F4B GOFA emerald chevron
    static constexpr uint16_t COL_ARROW_SHADE  = 0x02E6; // #005D35 shaded right wing
    static constexpr uint16_t COL_ARROW_HALO   = 0xFFFF; // pure white halo around navigation arrow (zero green bleed!)
    static constexpr uint16_t COL_ARROW_SHADOW = 0x8430; // soft shadow on light map
    static constexpr uint16_t COL_CAM_RED      = 0xE907; // #EF233C camera pin dot
    static constexpr uint16_t COL_LABEL_TEXT   = 0x1925; // #1A242D crisp charcoal street name
    static constexpr uint16_t COL_LABEL_HALO   = 0xFFFF; // pure white street name halo
    static constexpr uint16_t COL_PILL_BG      = 0xFFFF; // clean white card background
    static constexpr uint16_t COL_PILL_BD      = 0xB639; // #B4C5CC crisp slate border
    static constexpr uint16_t COL_PILL_TEXT    = 0x10E3; // #141D1D crisp dark ink
    static constexpr uint16_t COL_PILL_MUTED   = 0x3B0D; // #3D616C muted maneuver label matching Classic HUD
    static constexpr uint16_t COL_GREEN_BOX    = 0x0C49; // #0F8A4D rounded green maneuver square matching Classic HUD
    static constexpr uint16_t COL_WHITE        = 0xFFFF;
    static constexpr uint16_t COL_RED          = 0xE105; // #E5222C overspeed red
    static constexpr uint16_t COL_INK          = 0x18E3;

    struct MapPalette {
        uint16_t bg;
        uint16_t blockFill;
        uint16_t blockEdge;
        uint16_t roadCase;
        uint16_t roadMinor;
        uint16_t roadSec;
        uint16_t roadMainC;
        uint16_t roadMainBd;
        uint16_t labelText;
        uint16_t labelHalo;
        uint16_t pillBg;
        uint16_t pillBd;
        uint16_t pillText;
        uint16_t pillMuted;
    };

    static MapPalette paletteFor(uint8_t mode) {
        if (mode == 1) {
            // Light Cyan (#DDF8FC) — synced with REPINAV
            return { 0xDFDF, 0xCF7E, 0x8E9B, 0x8D37, 0xBCEF, 0xFFFF, 0x0C96, 0x5B76, 0x09C9, 0xFFFF, 0xC79E, 0x8E9B, 0x09C9, 0x330E };
        }
        if (mode == 2) {
            // Dark Cyan (#062C36) — synced with REPINAV night cockpit
            return { 0x0166, 0x0A2A, 0x134F, 0x0A6B, 0x134F, 0x2416, 0x0C96, 0x134F, 0xF7FF, 0x0166, 0x0A2A, 0x134F, 0xF7FF, 0x8EDC };
        }
        // White (#FFFFFF) — default synced with REPINAV
        return { 0xFFFF, 0xEF5C, 0xCE79, 0xB61A, 0xDEDB, 0xFFFF, 0x2E32, 0x8D37, 0x1947, 0xFFFF, 0xFFFF, 0xCE79, 0x1947, 0x5B2E };
    }

    MapPalette    curPal          = paletteFor(0);
    uint8_t       lastBgMode      = 255;

    struct ProjSeg { int16_t x0, y0, x1, y1; uint8_t cls; };
    struct ProjPt  { int16_t x, y; };
    struct ProjLbl { int16_t x, y, tw; const char* text; };

    bool          needsFullRedraw = true;
    uint8_t       lastManeuver    = 255;
    int32_t       lastDist        = -1;
    String        lastDistUnit    = "";
    String        lastDistText    = "";
    String        lastStreetVn    = "";
    String        lastEtaClock    = "";
    String        lastRemain      = "";
    uint32_t      lastRoadSeq     = 0xFFFFFFFFUL;
    uint32_t      lastLabelSeq    = 0xFFFFFFFFUL;
    uint32_t      lastPathSeq     = 0xFFFFFFFFUL;
    uint32_t      lastPathZSeq    = 0xFFFFFFFFUL;
    int32_t       lastSpdInt      = -999;
    uint16_t      lastSpeedLimit  = 65535;
    int8_t        lastCamIcon     = -99;
    int32_t       lastCamDist     = -99;
    int8_t        lastSignIcon    = -99;
    int32_t       lastSignDist    = -99;
    uint8_t       lastLeftCamCnt  = 255;
    uint8_t       lastRightSgnCnt = 255;
    uint8_t       lastGofaConn    = 255;
    int           streetScrollPx  = 0;
    unsigned long lastStreetScrollMs = 0;
    float         scrollPhase     = 0.0f;
    float         drAheadM        = 0.0f; // smooth ego-motion advance between BLE map packets
    unsigned long lastAnimMs      = 0;
    unsigned long lastPushMs      = 0;

    // Reusable per-frame pre-projected buffers (zero heap allocs!)
    ProjSeg projRoads[HudData::MAX_MAP_ROADS];
    uint8_t projRoadCount = 0;
    ProjPt  projPath[HudData::MAX_MINI_PATH_PTS];
    uint8_t projPathCount = 0;
    ProjLbl projLabels[HudData::MAX_MAP_LABELS];
    uint8_t projLabelCount = 0;

    void invalidate() {
        needsFullRedraw = true;
        lastBgMode = 255;
        lastManeuver = 255;
        lastDist = -1;
        lastDistUnit = "";
        lastDistText = "";
        lastStreetVn = "";
        lastEtaClock = "";
        lastRemain = "";
        streetScrollPx = 0;
        lastRoadSeq = 0xFFFFFFFFUL;
        lastLabelSeq = 0xFFFFFFFFUL;
        lastPathSeq = 0xFFFFFFFFUL;
        lastPathZSeq = 0xFFFFFFFFUL;
        lastSpdInt = -999;
        lastSpeedLimit = 65535;
        lastGofaConn = 255;
        drAheadM = 0.0f;
    }

    static int speedLimitToGofaIcon(uint16_t lim) {
        switch (lim) {
            case 30: return 0;
            case 40: return 1;
            case 50: return 2;
            case 60: return 3;
            case 70: return 4;
            case 80: return 5;
            case 90: return 6;
            case 100: return 7;
            case 120: return 8;
            default: return -1;
        }
    }

    static String formatCompactDist(int32_t meters) {
        if (meters <= 0) return "";
        if (meters >= 1000) {
            char b[16];
            snprintf(b, sizeof(b), "%.1fkm", meters / 1000.0f);
            String s(b);
            s.replace('.', ',');
            return s;
        }
        return String(meters) + "m";
    }

    static uint16_t pillColorForGofa(int id) {
        if (id >= 23 && id <= 26) return 0xF280; // Vivid orange for cameras / red-light cams
        if (id == 11) return 0x2CDD;             // Blue for urban_start
        if (id == 10 || id == 12) return 0x320A; // Slate for end of restriction / urban_end
        return 0xD145;                           // Crimson for speed limits & bans
    }

    static void drawPillSprite(TFT_eSprite& spr, int cx, int topY, int pw, int ph, int32_t distMeters, uint16_t pillBg, int yOff) {
        if (distMeters <= 0) return;
        int py = topY - yOff;
        if (py + ph < 0 || py > spr.height()) return;
        int px = cx - pw / 2;
        spr.fillRoundRect(px, py, pw, ph, ph / 2, pillBg);
        String dStr = formatCompactDist(distMeters);
        spr.setTextDatum(MC_DATUM);
        spr.setTextColor(COL_WHITE, pillBg);
        spr.drawString(dStr, cx, py + ph / 2, 1);
    }

    // Fast strip-culled smooth quad segment (uniform width, zero dotted lines!)
    static void drawSmoothSeg(TFT_eSprite& spr, int x0, int y0, int x1, int y1, float halfW, uint16_t col, int yOff) {
        int sprH = spr.height();
        int pad = (int)halfW + 3;
        int minY = min(y0, y1) - pad;
        int maxY = max(y0, y1) + pad;
        if (maxY < yOff || minY >= yOff + sprH) return;

        int sy0 = y0 - yOff;
        int sy1 = y1 - yOff;
        float dx = (float)(x1 - x0);
        float dy = (float)(y1 - y0);
        float lenSq = dx * dx + dy * dy;
        int rCap = (int)lroundf(halfW);
        if (lenSq < 1.0f) {
            spr.fillCircle(x0, sy0, max(1, rCap), col);
            return;
        }
        float invLen = 1.0f / sqrtf(lenSq);
        float nx = (-dy * invLen) * halfW;
        float ny = (dx * invLen) * halfW;

        int ax = (int)lroundf(x0 + nx), ay = (int)lroundf(sy0 + ny);
        int bx = (int)lroundf(x0 - nx), by = (int)lroundf(sy0 - ny);
        int cx = (int)lroundf(x1 - nx), cy = (int)lroundf(sy1 - ny);
        int ex = (int)lroundf(x1 + nx), ey = (int)lroundf(sy1 + ny);

        spr.fillTriangle(ax, ay, bx, by, cx, cy, col);
        spr.fillTriangle(ax, ay, cx, cy, ex, ey, col);

        if (rCap >= 2) {
            if (sy0 >= -rCap && sy0 <= sprH + rCap) spr.fillCircle(x0, sy0, rCap, col);
            if (sy1 >= -rCap && sy1 <= sprH + rCap) spr.fillCircle(x1, sy1, rCap, col);
        }
    }

    // Ultra-fast Vietnamese street name with crisp 4-neighbor white halo (ZERO spr.readPixel()!)
    static void vnDrawTextHaloSprite(TFT_eSprite& spr, int centerX, int centerY, int tw, int yOff,
                                     const char* s, uint16_t fgColor, uint16_t haloColor) {
        if (!s || s[0] == '\0') return;
        int sprW = spr.width();
        int sprH = spr.height();
        int baselineY = centerY + 4 - yOff;
        if (baselineY + 6 < 0 || baselineY - 14 >= sprH) return;

        int startX = centerX - tw / 2;
        if (startX < 4) startX = 4;
        if (startX + tw > sprW - 4) startX = max(4, sprW - 4 - tw);

        size_t len = strlen(s);
        VnGlyph g;

        // Pass 1: crisp 4-neighbor white halo (2.25x faster than 3x3!)
        size_t i = 0;
        int penX = startX;
        while (i < len) {
            uint32_t cp = vnNextUtf8(s, len, i);
            if (cp > 0xFFFF || !vnFindGlyph((uint16_t)cp, g)) { penX += 5; continue; }
            if (g.w > 0 && g.h > 0) {
                int gx = penX + g.xOff;
                int gy = baselineY + g.yOff;
                int total = (int)g.w * (int)g.h;
                for (int p = 0; p < total; p++) {
                    uint8_t packed = pgm_read_byte(&VN_FONT_13_BITMAPS[g.offset + (p >> 1)]);
                    uint8_t a4 = (p & 1) ? (packed & 0x0F) : (packed >> 4);
                    if (a4 < 4) continue;
                    int px = gx + (p % g.w);
                    int py = gy + (p / g.w);
                    if (py >= 0 && py < sprH) {
                        if (px >= 0 && px < sprW) spr.drawPixel(px, py, haloColor);
                        if (px > 0 && px - 1 < sprW) spr.drawPixel(px - 1, py, haloColor);
                        if (px + 1 >= 0 && px + 1 < sprW) spr.drawPixel(px + 1, py, haloColor);
                    }
                    if (px >= 0 && px < sprW) {
                        if (py > 0 && py - 1 < sprH) spr.drawPixel(px, py - 1, haloColor);
                        if (py + 1 >= 0 && py + 1 < sprH) spr.drawPixel(px, py + 1, haloColor);
                    }
                }
            }
            penX += g.xAdv;
            if (penX >= sprW - 2) break;
        }

        // Pass 2: anti-aliased dark Vietnamese glyphs blended directly against white halo (NO readPixel!)
        i = 0;
        penX = startX;
        while (i < len) {
            uint32_t cp = vnNextUtf8(s, len, i);
            if (cp > 0xFFFF || !vnFindGlyph((uint16_t)cp, g)) { penX += 5; continue; }
            if (g.w > 0 && g.h > 0) {
                int gx = penX + g.xOff;
                int gy = baselineY + g.yOff;
                int total = (int)g.w * (int)g.h;
                for (int p = 0; p < total; p++) {
                    uint8_t packed = pgm_read_byte(&VN_FONT_13_BITMAPS[g.offset + (p >> 1)]);
                    uint8_t a4 = (p & 1) ? (packed & 0x0F) : (packed >> 4);
                    if (a4 == 0) continue;
                    int px = gx + (p % g.w);
                    int py = gy + (p / g.w);
                    if (px < 0 || px >= sprW || py < 0 || py >= sprH) continue;
                    uint16_t col = (a4 >= 14) ? fgColor : vnBlend565(haloColor, fgColor, a4 * 17);
                    spr.drawPixel(px, py, col);
                }
            }
            penX += g.xAdv;
            if (penX >= sprW - 2) break;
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
            capsule(x0, y0, x1, y1, 1.0f);
        };
        auto quadCurve = [&](float x0, float y0, float ctrlX, float ctrlY, float x2, float y2) {
            constexpr int STEPS = 10;
            float px = x0, py = y0;
            for (int i = 1; i <= STEPS; i++) {
                float t = (float)i / (float)STEPS;
                float u = 1.0f - t;
                float qx = u * u * x0 + 2.0f * u * t * ctrlX + t * t * x2;
                float qy = u * u * y0 + 2.0f * u * t * ctrlY + t * t * y2;
                capsule(px, py, qx, qy, 1.0f);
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
                capsule(px, py, qx, qy, 0.95f);
                px = qx;
                py = qy;
            }
        };
        auto head = [&](float tx, float ty, float angDeg, float size = 5.4f) {
            float rad = angDeg * DEG_TO_RAD;
            float a1 = (angDeg + 142.0f) * DEG_TO_RAD;
            float a2 = (angDeg - 142.0f) * DEG_TO_RAD;
            int tipX = (int)lroundf(tx + cosf(rad) * 1.4f);
            int tipY = (int)lroundf(ty + sinf(rad) * 1.4f);
            int b1x  = (int)lroundf(tx + cosf(a1) * size);
            int b1y  = (int)lroundf(ty + sinf(a1) * size);
            int b2x  = (int)lroundf(tx + cosf(a2) * size);
            int b2y  = (int)lroundf(ty + sinf(a2) * size);
            tft.fillTriangle(tipX, tipY, b1x, b1y, b2x, b2y, col);
        };

        float rf = (float)r;
        float fy = (float)cy;
        switch (m) {
            case 0: // STRAIGHT
                tl(cx, fy + rf - 1.0f, cx, fy - rf + 4.0f);
                head(cx, fy - rf + 1.5f, -90.0f, 5.6f);
                break;
            case 1: // SLIGHT_LEFT
                tl(cx + 3.0f, fy + rf - 1.0f, cx + 3.0f, fy + 2.0f);
                quadCurve(cx + 3.0f, fy + 2.0f, cx + 3.0f, fy - 2.0f, cx - 2.0f, fy - 5.5f);
                head(cx - 4.2f, fy - 7.0f, -135.0f);
                break;
            case 2: // LEFT
                tl(cx + 4.2f, fy + rf - 1.0f, cx + 4.2f, fy + 1.0f);
                quadCurve(cx + 4.2f, fy + 1.0f, cx + 4.2f, fy - 4.0f, cx - 0.5f, fy - 4.0f);
                tl(cx - 0.5f, fy - 4.0f, cx - rf + 4.5f, fy - 4.0f);
                head(cx - rf + 2.0f, fy - 4.0f, 180.0f);
                break;
            case 3: // SHARP_LEFT
                tl(cx + 4.2f, fy + rf - 1.0f, cx + 4.2f, fy - 1.5f);
                quadCurve(cx + 4.2f, fy - 1.5f, cx + 4.2f, fy - 7.5f, cx - 1.2f, fy - 3.0f);
                tl(cx - 1.2f, fy - 3.0f, cx - rf + 4.5f, fy + 3.5f);
                head(cx - rf + 2.2f, fy + 5.2f, 135.0f);
                break;
            case 4: // SLIGHT_RIGHT
                tl(cx - 3.0f, fy + rf - 1.0f, cx - 3.0f, fy + 2.0f);
                quadCurve(cx - 3.0f, fy + 2.0f, cx - 3.0f, fy - 2.0f, cx + 2.0f, fy - 5.5f);
                head(cx + 4.2f, fy - 7.0f, -45.0f);
                break;
            case 5: // RIGHT
                tl(cx - 4.2f, fy + rf - 1.0f, cx - 4.2f, fy + 1.0f);
                quadCurve(cx - 4.2f, fy + 1.0f, cx - 4.2f, fy - 4.0f, cx + 0.5f, fy - 4.0f);
                tl(cx + 0.5f, fy - 4.0f, cx + rf - 4.5f, fy - 4.0f);
                head(cx + rf - 2.0f, fy - 4.0f, 0.0f);
                break;
            case 6: // SHARP_RIGHT
                tl(cx - 4.2f, fy + rf - 1.0f, cx - 4.2f, fy - 1.5f);
                quadCurve(cx - 4.2f, fy - 1.5f, cx - 4.2f, fy - 7.5f, cx + 1.2f, fy - 3.0f);
                tl(cx + 1.2f, fy - 3.0f, cx + rf - 4.5f, fy + 3.5f);
                head(cx + rf - 2.2f, fy + 5.2f, 45.0f);
                break;
            case 7: // UTURN
                tl(cx + 4.5f, fy + rf - 1.0f, cx + 4.5f, fy - 2.0f);
                arcCurve(cx, fy - 2.0f, 4.5f, 0.0f, -180.0f, 12);
                tl(cx - 4.5f, fy - 2.0f, cx - 4.5f, fy + 4.5f);
                head(cx - 4.5f, fy + rf - 1.8f, 90.0f);
                break;
            case 8: // ROUNDABOUT
                arcCurve(cx, fy, max(3.5f, rf - 3.5f), -130.0f, 195.0f, 18);
                head(cx - 2.0f, fy - r + 3.2f, 15.0f, 5.2f);
                break;
            default: // ARRIVE pin
                tft.fillCircle(cx, cy - 3, 5, col);
                tft.fillCircle(cx, cy - 3, 2, bgCol);
                tft.fillTriangle(cx - 4, cy + 1, cx + 4, cy + 1, cx, cy + r - 1, col);
                break;
        }
    }

    static inline int vehicleScreenY(int mapH) {
        return mapH - 58;
    }

    // True WebMercator Z17 2D heading-up projection (~1.16 m/px -> ~372m x 235m street-level view at lat 10-21 deg)
    static void project2D(float rightM, float aheadM, int w, int mapH, int& outX, int& outY) {
        int vehX = w / 2;
        int vehY = vehicleScreenY(mapH);
        float pxPerM = (w > mapH) ? 0.86f : 0.80f;
        outX = vehX + (int)lroundf(rightM * pxPerM);
        outY = vehY - (int)lroundf(aheadM * pxPerM);
    }

    // Fast GOFA emerald-green chevron arrow + pure white halo border (zero green bleed!)
    static void drawGofaGreenArrow(TFT_eSprite& spr, int cx, int cy, int yOff) {
        int sy = cy - yOff;
        if (sy < -32 || sy > (int)spr.height() + 32) return;
        spr.fillCircle(cx, sy, 22, COL_ARROW_HALO);
        spr.fillTriangle(cx, sy - 11, cx - 12, sy + 12, cx, sy + 7, COL_ARROW_SHADOW);
        spr.fillTriangle(cx, sy - 11, cx + 12, sy + 12, cx, sy + 7, COL_ARROW_SHADOW);
        spr.fillTriangle(cx, sy - 15, cx - 13, sy + 11, cx, sy + 5, COL_WHITE);
        spr.fillTriangle(cx, sy - 15, cx + 13, sy + 11, cx, sy + 5, COL_WHITE);
        spr.fillTriangle(cx, sy - 11, cx - 9, sy + 8, cx, sy + 3, COL_ARROW_GRN);
        spr.fillTriangle(cx, sy - 11, cx + 9, sy + 8, cx, sy + 3, COL_ARROW_SHADE);
    }

    // Classic HUD style 2-line bottom turn card: [green rounded square + white arrow] | dist + maneuver / street | ETA + remaining km
    void drawBottomTurnPill(TFT_eSPI& tft, int w, int h, int barH, const HudData& data, int scrollPx = 0, uint8_t bgMode = 0) {
        MapPalette pal = paletteFor(bgMode);
        int pillY = h - barH - 3;
        int mapBottom = h - barH - 6;
        if (mapBottom < 100) mapBottom = 100;
        tft.fillRect(0, mapBottom, w, h - mapBottom, pal.bg);
        int bx = 8, by = pillY, bw = w - 16, bh = barH;
        tft.fillSmoothRoundRect(bx, by, bw, bh, 11, pal.pillBd, pal.bg);
        tft.fillSmoothRoundRect(bx + 1, by + 1, bw - 2, bh - 2, 10, pal.pillBg, pal.pillBd);

        int boxSz = min(34, bh - 10);
        int boxX = bx + 6;
        int boxY = by + (bh - boxSz) / 2;
        tft.fillSmoothRoundRect(boxX, boxY, boxSz, boxSz, 8, COL_GREEN_BOX, pal.pillBg);
        drawCurvedArrowTft(tft, boxX + boxSz / 2, boxY + boxSz / 2, boxSz / 2 - 5,
                           data.maneuver, COL_WHITE, COL_GREEN_BOX);

        // Right column matching Classic HUD: ETA/clock on top, remaining distance below
        bool hasEta = (data.eta.length() > 0 && data.eta != "--:--" && data.eta != "00:00");
        String timeStr = hasEta ? data.eta : data.clockText;
        String remStr = (data.remain.length() > 0 && data.remain != "--") ? data.remain : "";
        remStr.replace('.', ',');
        int rightColW = (timeStr.length() > 0 || remStr.length() > 0) ? 56 : 8;
        if (timeStr.length() > 0 || remStr.length() > 0) {
            int rightX = bx + bw - 9;
            tft.setTextDatum(MR_DATUM);
            tft.setTextPadding(0);
            if (timeStr.length() > 0) {
                tft.setTextColor(pal.pillText, pal.pillBg);
                tft.drawString(timeStr, rightX, by + bh / 2 - 9, 2);
            }
            if (remStr.length() > 0) {
                tft.setTextColor(pal.pillMuted, pal.pillBg);
                tft.drawString(remStr, rightX, by + bh / 2 + 10, 2);
            }
        }

        int midX = boxX + boxSz + 9;
        int midMaxX = bx + bw - rightColW - 6;
        int topBaseY = by + bh / 2 - 5;
        int botBaseY = by + bh / 2 + 13;

        String dStr = data.formattedDist();
        int dw = vnMeasureText(dStr);
        // Crisp single-pass VN_FONT_13 matching Classic HUD (zero double-stroke blur!)
        vnDrawText(tft, midX, topBaseY, midX, midMaxX, dStr, pal.pillText, pal.pillBg);

        if (midX + dw + 7 < midMaxX) {
            String mLabel = String(maneuverLabelVi(data.maneuver));
            vnDrawText(tft, midX + dw + 7, topBaseY, midX + dw + 6, midMaxX, mLabel, pal.pillMuted, pal.pillBg);
        }

        String street = (data.streetVn.length() > 0) ? data.streetVn : data.street;
        if (street.length() == 0) street = (data.distValue > 0 || data.distText.length() > 0) ? "Đi theo lộ trình" : "Chưa có lộ trình";
        vnDrawText(tft, midX - scrollPx, botBaseY, midX, midMaxX, street, pal.pillText, pal.pillBg);
    }

    // Pre-projects roads, route points, and collision-free Vietnamese labels ONCE per frame
    void prepareFrame(int w, int mapH, const HudData& data, float drOffsetM) {
        // 1. Roads
        projRoadCount = 0;
        float sc = (data.mapRoadScale >= 1.0f) ? data.mapRoadScale : 3.0f;
        for (uint8_t i = 0; i < data.mapRoadCount && i < HudData::MAX_MAP_ROADS; i++) {
            const auto& seg = data.mapRoads[i];
            int x0, y0, x1, y1;
            project2D(seg.x0 * sc, seg.y0 * sc - drOffsetM, w, mapH, x0, y0);
            project2D(seg.x1 * sc, seg.y1 * sc - drOffsetM, w, mapH, x1, y1);
            if ((y0 < -18 && y1 < -18) || (y0 > mapH + 18 && y1 > mapH + 18)) continue;
            if ((x0 < -18 && x1 < -18) || (x0 > w + 18 && x1 > w + 18)) continue;
            projRoads[projRoadCount++] = {(int16_t)x0, (int16_t)y0, (int16_t)x1, (int16_t)y1, seg.cls};
        }

        // 2. Street-level Z17 route polyline (`mpathz` preferred; falls back to `mpath` if older APK)
        projPathCount = 0;
        if (data.miniPathZCount >= 2) {
            float zsc = (data.miniPathZScale >= 1.0f) ? data.miniPathZScale : 3.0f;
            for (uint8_t i = 0; i < data.miniPathZCount && i < HudData::MAX_MINI_PATH_PTS; i++) {
                int px, py;
                project2D(data.miniPathZX[i] * zsc, -data.miniPathZY[i] * zsc - drOffsetM, w, mapH, px, py);
                projPath[projPathCount++] = {(int16_t)px, (int16_t)py};
            }
        } else {
            constexpr float MPATH_M_PER_UNIT = 4.545f;
            for (uint8_t i = 0; i < data.miniPathCount && i < HudData::MAX_MINI_PATH_PTS; i++) {
                int px, py;
                project2D(data.miniPathX[i] * MPATH_M_PER_UNIT, -data.miniPathY[i] * MPATH_M_PER_UNIT - drOffsetM, w, mapH, px, py);
                projPath[projPathCount++] = {(int16_t)px, (int16_t)py};
            }
        }

        // 3. Collision-free Vietnamese street labels
        struct PlacedBox { int x0, y0, x1, y1; };
        PlacedBox placed[12];
        int placedCnt = 0;
        placed[placedCnt++] = {0, 0, 86, (data.speedLimit > 0) ? 168 : 42}; // top-left GOFA dot + sign + speed + left cam
        placed[placedCnt++] = {w - 66, 0, w, 190};                         // right REPINAV adaptive sign column
        int vy = vehicleScreenY(mapH);
        placed[placedCnt++] = {w / 2 - 28, vy - 26, w / 2 + 28, vy + 24};  // vehicle arrow zone

        auto boxOverlaps = [&](int x0, int y0, int x1, int y1) {
            for (int k = 0; k < placedCnt; k++) {
                if (x0 < placed[k].x1 && x1 > placed[k].x0 && y0 < placed[k].y1 && y1 > placed[k].y0) return true;
            }
            return false;
        };

        projLabelCount = 0;
        if (data.mapLabelCount > 0) {
            float lsc = (data.mapLabelScale >= 1.0f) ? data.mapLabelScale : 3.0f;
            for (uint8_t i = 0; i < data.mapLabelCount && projLabelCount < HudData::MAX_MAP_LABELS; i++) {
                const auto& lb = data.mapLabels[i];
                if (lb.name[0] == '\0') continue;
                int lx, ly;
                project2D(lb.x * lsc, lb.y * lsc - drOffsetM, w, mapH, lx, ly);
                if (ly < 14 || ly > mapH - 14) continue;
                int tw = vnMeasureText(String(lb.name));
                int x0 = constrain(lx - tw / 2, 4, max(4, w - 4 - tw)) - 3;
                int x1 = x0 + tw + 6;
                int y0 = ly - 9;
                int y1 = ly + 9;
                if (boxOverlaps(x0, y0, x1, y1)) continue;
                if (placedCnt < 12) placed[placedCnt++] = {x0, y0, x1, y1};
                projLabels[projLabelCount++] = {(int16_t)lx, (int16_t)ly, (int16_t)tw, lb.name};
            }
        }
    }

    // Draws one horizontal strip [yOff .. yOff + spr.height()) using pre-projected frame geometry
    void drawBand(TFT_eSprite& spr, int w, int mapH, int yOff, const HudData& data, int32_t spdInt) {
        int bandH = spr.height();
        spr.fillSprite(curPal.bg);

        // 1. REPINAV-synced GOFA Z17 street-level road network
        if (projRoadCount > 0) {
            for (uint8_t i = 0; i < projRoadCount; i++) {
                const auto& s = projRoads[i];
                float hw = (s.cls <= 1) ? 5.6f : ((s.cls == 2) ? 3.8f : ((s.cls == 3) ? 2.6f : 1.9f));
                uint16_t casCol = (s.cls <= 1) ? curPal.roadMainBd : curPal.roadCase;
                drawSmoothSeg(spr, s.x0, s.y0, s.x1, s.y1, hw + 1.2f, casCol, yOff);
            }
            for (uint8_t i = 0; i < projRoadCount; i++) {
                const auto& s = projRoads[i];
                if (s.cls <= 1) {
                    drawSmoothSeg(spr, s.x0, s.y0, s.x1, s.y1, 4.4f, curPal.roadMainC, yOff);
                    drawSmoothSeg(spr, s.x0, s.y0, s.x1, s.y1, 1.4f, COL_WHITE, yOff);
                } else if (s.cls == 2) {
                    drawSmoothSeg(spr, s.x0, s.y0, s.x1, s.y1, 3.0f, curPal.roadSec, yOff);
                } else if (s.cls == 3) {
                    drawSmoothSeg(spr, s.x0, s.y0, s.x1, s.y1, 1.9f, curPal.roadSec, yOff);
                } else {
                    drawSmoothSeg(spr, s.x0, s.y0, s.x1, s.y1, 1.3f, curPal.roadMinor, yOff);
                }
            }
        } else {
            // Street-level Z17 urban block fallback grid (~74m city blocks)
            int gridStep = 64;
            int blockShift = (int)lroundf(scrollPhase * 0.86f) % gridStep;
            for (int row = -1; row < 4; row++) {
                int byTop = vehicleScreenY(mapH) - (row * gridStep - blockShift) - 52;
                int dy = byTop - yOff;
                if (dy + 42 >= 0 && dy <= bandH) {
                    spr.fillRoundRect(w / 2 - 134, dy, 60, 42, 4, curPal.blockFill);
                    spr.drawRoundRect(w / 2 - 134, dy, 60, 42, 4, curPal.blockEdge);
                    spr.fillRoundRect(w / 2 - 58, dy, 42, 42, 4, curPal.blockFill);
                    spr.drawRoundRect(w / 2 - 58, dy, 42, 42, 4, curPal.blockEdge);
                    spr.fillRoundRect(w / 2 + 16, dy, 46, 42, 4, curPal.blockFill);
                    spr.drawRoundRect(w / 2 + 16, dy, 46, 42, 4, curPal.blockEdge);
                    spr.fillRoundRect(w / 2 + 78, dy, 58, 42, 4, curPal.blockFill);
                    spr.drawRoundRect(w / 2 + 78, dy, 58, 42, 4, curPal.blockEdge);
                }
            }
            for (int lane = -2; lane <= 2; lane++) {
                if (lane == 0) continue;
                int x0, y0, x1, y1;
                project2D(lane * 72.0f, -100.0f, w, mapH, x0, y0);
                project2D(lane * 72.0f, 220.0f, w, mapH, x1, y1);
                drawSmoothSeg(spr, x0, y0, x1, y1, 3.6f, curPal.roadCase, yOff);
                drawSmoothSeg(spr, x0, y0, x1, y1, 2.4f, (abs(lane) == 1) ? curPal.roadSec : curPal.roadMinor, yOff);
            }
            for (int r = -1; r < 4; r++) {
                float aheadM = r * 74.0f - fmodf(scrollPhase, 74.0f);
                int x0, y0, x1, y1;
                project2D(-210.0f, aheadM, w, mapH, x0, y0);
                project2D(210.0f, aheadM, w, mapH, x1, y1);
                drawSmoothSeg(spr, x0, y0, x1, y1, 3.8f, curPal.roadCase, yOff);
                drawSmoothSeg(spr, x0, y0, x1, y1, 2.6f, (r % 2 == 0) ? curPal.roadSec : curPal.roadMinor, yOff);
            }
            int ax0, ay0, ax1, ay1;
            project2D(0.0f, -100.0f, w, mapH, ax0, ay0);
            project2D(0.0f, 220.0f, w, mapH, ax1, ay1);
            drawSmoothSeg(spr, ax0, ay0, ax1, ay1, 6.8f, curPal.roadMainBd, yOff);
            drawSmoothSeg(spr, ax0, ay0, ax1, ay1, 5.0f, curPal.roadMainC, yOff);
            drawSmoothSeg(spr, ax0, ay0, ax1, ay1, 1.5f, COL_WHITE, yOff);
        }

        // 2. Split Route Polyline: PASSED in GREY (Google Maps) + ACTIVE ahead in vivid BLUE (-20% slimmer!)
        if (projPathCount >= 2) {
            uint8_t activeSplit = (data.miniPathZCount >= 2) ? data.miniPathZSplit : data.miniPathSplit;
            uint8_t split = min((uint8_t)(projPathCount - 1), activeSplit);
            if (split > 0) {
                for (uint8_t i = 0; i < split; i++) {
                    drawSmoothSeg(spr, projPath[i].x, projPath[i].y, projPath[i + 1].x, projPath[i + 1].y, 5.4f, COL_ROUTE_PASS_B, yOff);
                }
                for (uint8_t i = 0; i < split; i++) {
                    drawSmoothSeg(spr, projPath[i].x, projPath[i].y, projPath[i + 1].x, projPath[i + 1].y, 3.9f, COL_ROUTE_PASS, yOff);
                }
            }
            if (split + 1 < projPathCount) {
                for (uint8_t i = split; i + 1 < projPathCount; i++) {
                    drawSmoothSeg(spr, projPath[i].x, projPath[i].y, projPath[i + 1].x, projPath[i + 1].y, 4.7f, COL_ROUTE_BD, yOff);
                }
                for (uint8_t i = split; i + 1 < projPathCount; i++) {
                    drawSmoothSeg(spr, projPath[i].x, projPath[i].y, projPath[i + 1].x, projPath[i + 1].y, 3.4f, COL_ROUTE_FILL, yOff);
                }
                for (uint8_t i = split; i + 1 < projPathCount; i++) {
                    drawSmoothSeg(spr, projPath[i].x, projPath[i].y, projPath[i + 1].x, projPath[i + 1].y, 1.0f, COL_ROUTE_SHN, yOff);
                }
            }
        } else {
            int px0, py0, px1, py1, ax0, ay0, ax1, ay1;
            project2D(0.0f, -90.0f, w, mapH, px0, py0);
            project2D(0.0f, 0.0f, w, mapH, px1, py1);
            drawSmoothSeg(spr, px0, py0, px1, py1, 5.4f, COL_ROUTE_PASS_B, yOff);
            drawSmoothSeg(spr, px0, py0, px1, py1, 3.9f, COL_ROUTE_PASS, yOff);

            project2D(0.0f, 0.0f, w, mapH, ax0, ay0);
            project2D(0.0f, 190.0f, w, mapH, ax1, ay1);
            drawSmoothSeg(spr, ax0, ay0, ax1, ay1, 4.7f, COL_ROUTE_BD, yOff);
            drawSmoothSeg(spr, ax0, ay0, ax1, ay1, 3.4f, COL_ROUTE_FILL, yOff);
            drawSmoothSeg(spr, ax0, ay0, ax1, ay1, 1.0f, COL_ROUTE_SHN, yOff);
        }

        // 3. Pre-filtered Vietnamese nearby street names (halo synced with bgMode, ZERO readPixel!)
        if (projLabelCount > 0) {
            for (uint8_t i = 0; i < projLabelCount; i++) {
                const auto& lb = projLabels[i];
                vnDrawTextHaloSprite(spr, lb.x, lb.y, lb.tw, yOff, lb.text, curPal.labelText, curPal.labelHalo);
            }
        } else {
            String st = (data.streetVn.length() > 0) ? data.streetVn : data.street;
            if (st.length() > 0) {
                int lx, ly;
                project2D(0.0f, 95.0f, w, mapH, lx, ly);
                int tw = vnMeasureText(st);
                vnDrawTextHaloSprite(spr, lx, ly, tw, yOff, st.c_str(), curPal.labelText, curPal.labelHalo);
            }
        }

        // 4. Camera pin dot ahead (scaled for Z17 street-level view)
        if ((data.leftCamCount > 0 || data.camIcon >= 0) && data.cameraDist > 0 && data.cameraDist <= 600) {
            float aheadM = 28.0f + min(116.0f, (float)data.cameraDist * 0.35f);
            int px, py;
            project2D(0.0f, aheadM, w, mapH, px, py);
            int sy = py - yOff;
            if (sy >= -10 && sy <= bandH + 10) {
                spr.fillCircle(px, sy, 7, COL_WHITE);
                spr.fillCircle(px, sy, 5, COL_CAM_RED);
                spr.fillCircle(px, sy, 2, COL_WHITE);
            }
        }

        // 5. GOFA emerald-green chevron arrow + soft sage-green halo
        drawGofaGreenArrow(spr, w / 2, vehicleScreenY(mapH), yOff);

        // 6. Top-left: GOFA connection status dot ON top of speed-limit sign (matching REPINAV!)
        int lcx = 42;
        int dotY = 10 - yOff;
        if (dotY + 8 >= 0 && dotY - 8 <= bandH) {
            uint16_t dotCol = data.gofaConnected ? 0x262B : 0xEA28; // #22C55E green / #EF4444 red
            spr.fillCircle(lcx, dotY, 7, 0xEF7D);
            spr.fillCircle(lcx, dotY, 5, dotCol);
        }

        // Top-left: Large 66px GOFA speed-limit sign IN-SPRITE
        if (data.speedLimit > 0) {
            int lcy = 48 - yOff;
            if (lcy + 36 >= 0 && lcy - 36 <= bandH) {
                int iconId = speedLimitToGofaIcon(data.speedLimit);
                spr.fillCircle(lcx, lcy + 2, 33, 0xBDF7);
                if (iconId >= 0) {
                    gofaDrawIconSpriteAA(spr, iconId, lcx, lcy, 66, curPal.bg);
                } else {
                    spr.fillCircle(lcx, lcy, 33, COL_RED);
                    spr.fillCircle(lcx, lcy, 25, COL_WHITE);
                    spr.setTextDatum(MC_DATUM);
                    spr.setTextColor(COL_INK, COL_WHITE);
                    char lmBuf[8];
                    snprintf(lmBuf, sizeof(lmBuf), "%u", (unsigned)data.speedLimit);
                    uint8_t lmFont = (data.speedLimit >= 100) ? 2 : 4;
                    spr.drawString(lmBuf, lcx, lcy + 1, lmFont);
                }
            }
            // Re-stamp tiny GOFA connection dot right over the top border of the speed-limit sign
            if (dotY + 8 >= 0 && dotY - 8 <= bandH) {
                uint16_t dotCol = data.gofaConnected ? 0x262B : 0xEA28;
                spr.fillCircle(lcx, dotY, 7, COL_WHITE);
                spr.fillCircle(lcx, dotY, 5, dotCol);
            }
        }

        // Compact high-contrast speed pill below sign
        bool overSpd = (data.speedLimit > 0 && spdInt > (int32_t)data.speedLimit);
        int spY = ((data.speedLimit > 0) ? 84 : 22) - yOff;
        int spW = 62, spH = 20, spX = 11;
        if (spY + spH >= 0 && spY <= bandH) {
            uint16_t spBg = overSpd ? COL_RED : curPal.pillBg;
            uint16_t spBd = overSpd ? COL_WHITE : curPal.pillBd;
            uint16_t spFg = overSpd ? COL_WHITE : curPal.pillText;
            spr.fillRoundRect(spX, spY, spW, spH, 8, spBg);
            spr.drawRoundRect(spX, spY, spW, spH, 8, spBd);
            spr.setTextDatum(MC_DATUM);
            spr.setTextColor(spFg, spBg);
            char spBuf[16];
            snprintf(spBuf, sizeof(spBuf), "%ld km", (long)spdInt);
            spr.drawString(spBuf, spX + spW / 2, spY + spH / 2, 1);
        }

        // 7A. LEFT column (under speed pill): Borderless REPINAV-style cameras with orange distance pills
        int8_t camIds[HudData::MAX_LEFT_CAMS] = {-1, -1};
        int32_t camDists[HudData::MAX_LEFT_CAMS] = {0, 0};
        int camCnt = 0;
        for (int i = 0; i < data.leftCamCount && camCnt < HudData::MAX_LEFT_CAMS; i++) {
            if (data.leftCamIcons[i] >= 0) {
                camIds[camCnt] = data.leftCamIcons[i];
                camDists[camCnt] = data.leftCamDists[i] > 0 ? data.leftCamDists[i] : data.cameraDist;
                camCnt++;
            }
        }
        if (camCnt == 0 && data.camIcon >= 0) {
            camIds[0] = data.camIcon;
            camDists[0] = data.cameraDist;
            camCnt = 1;
        }
        int camBaseY = (data.speedLimit > 0) ? 132 : 76;
        if (camCnt == 1) {
            int diam = 44;
            int cy = camBaseY;
            if (cy + diam / 2 - yOff >= -4 && cy - diam / 2 - yOff <= bandH + 4) {
                gofaDrawIconSprite(spr, camIds[0], lcx, cy - yOff, diam, curPal.bg);
            }
            if (camDists[0] > 0) {
                drawPillSprite(spr, lcx, cy + diam / 2 + 2, 48, 15, camDists[0], pillColorForGofa(camIds[0]), yOff);
            }
        } else if (camCnt >= 2) {
            const int cxs[2] = {24, 62};
            int diam = 34;
            int cy = camBaseY;
            for (int i = 0; i < 2; i++) {
                if (cy + diam / 2 - yOff >= -4 && cy - diam / 2 - yOff <= bandH + 4) {
                    gofaDrawIconSprite(spr, camIds[i], cxs[i], cy - yOff, diam, curPal.bg);
                }
                if (camDists[i] > 0) {
                    drawPillSprite(spr, cxs[i], cy + diam / 2 + 2, 36, 14, camDists[i], pillColorForGofa(camIds[i]), yOff);
                }
            }
        }

        // 7B. RIGHT column: Borderless REPINAV-style adaptive 1/2/3 traffic signs with colored distance pills
        int8_t sgnIds[HudData::MAX_RIGHT_SIGNS] = {-1, -1, -1};
        int32_t sgnDists[HudData::MAX_RIGHT_SIGNS] = {0, 0, 0};
        int sgnCnt = 0;
        for (int i = 0; i < data.rightSignCount && sgnCnt < HudData::MAX_RIGHT_SIGNS; i++) {
            if (data.rightSignIcons[i] >= 0) {
                sgnIds[sgnCnt] = data.rightSignIcons[i];
                sgnDists[sgnCnt] = data.rightSignDists[i] > 0 ? data.rightSignDists[i] : data.signDist;
                sgnCnt++;
            }
        }
        if (sgnCnt == 0 && data.signIcon >= 0) {
            sgnIds[0] = data.signIcon;
            sgnDists[0] = data.signDist;
            sgnCnt = 1;
        }
        if (sgnCnt > 0) {
            int rcx = w - 34;
            int diam = 58, pillW = 50, pillH = 15;
            int cyArr[3] = {54, 120, 156};
            if (sgnCnt == 1) {
                diam = 58; pillW = 50; pillH = 15;
                cyArr[0] = 56;
            } else if (sgnCnt == 2) {
                diam = 48; pillW = 46; pillH = 15;
                cyArr[0] = 42; cyArr[1] = 122;
            } else {
                diam = 40; pillW = 44; pillH = 14;
                cyArr[0] = 28; cyArr[1] = 92; cyArr[2] = 156;
            }
            for (int i = 0; i < sgnCnt; i++) {
                int cy = cyArr[i];
                if (cy + diam / 2 - yOff >= -4 && cy - diam / 2 - yOff <= bandH + 4) {
                    gofaDrawIconSprite(spr, sgnIds[i], rcx, cy - yOff, diam, curPal.bg);
                }
                if (sgnDists[i] > 0) {
                    drawPillSprite(spr, rcx, cy + diam / 2 + 2, pillW, pillH, sgnDists[i], pillColorForGofa(sgnIds[i]), yOff);
                }
            }
        }
    }

    void render(TFT_eSPI& tft, TFT_eSprite& spr, int w, int h, const HudData& data, float smoothSpd, uint8_t bgMode = 0) {
        if (bgMode != lastBgMode) {
            curPal = paletteFor(bgMode);
            lastBgMode = bgMode;
            needsFullRedraw = true;
        }
        int barH = 44;
        int mapH = h - barH - 6;
        if (mapH < 100) mapH = 100;

        unsigned long now = millis();
        float dt = (lastAnimMs == 0) ? 0.05f : min(0.15f, (now - lastAnimMs) / 1000.0f);
        lastAnimMs = now;
        int32_t spdInt = (int32_t)lroundf(max(0.0f, smoothSpd));
        String streetNow = (data.streetVn.length() > 0) ? data.streetVn : data.street;

        bool hasLiveMap = (data.mapRoadCount > 0 || data.miniPathCount >= 2 || data.miniPathZCount >= 2);
        bool freshGeo = (data.mapRoadSeq != lastRoadSeq || data.miniPathZSeq != lastPathZSeq || data.miniPathSeq != lastPathSeq);
        if (!hasLiveMap && smoothSpd >= 2.0f) {
            scrollPhase = fmodf(scrollPhase + (smoothSpd / 3.6f) * dt, 22000.0f);
            drAheadM = 0.0f;
        } else if (hasLiveMap) {
            if (freshGeo) {
                drAheadM = 0.0f;
            } else if (smoothSpd >= 2.0f) {
                drAheadM = min(10.0f, drAheadM + (smoothSpd / 3.6f) * dt);
            } else if (drAheadM > 0.0f) {
                drAheadM = max(0.0f, drAheadM - dt * 6.0f);
            }
        }

        uint8_t curGofaConn = data.gofaConnected ? 1 : 0;
        bool stateDirty = needsFullRedraw ||
            data.mapRoadSeq != lastRoadSeq ||
            data.mapLabelSeq != lastLabelSeq ||
            data.miniPathSeq != lastPathSeq ||
            data.miniPathZSeq != lastPathZSeq ||
            spdInt != lastSpdInt ||
            data.speedLimit != lastSpeedLimit ||
            data.camIcon != lastCamIcon ||
            data.cameraDist != lastCamDist ||
            data.signIcon != lastSignIcon ||
            data.signDist != lastSignDist ||
            data.leftCamCount != lastLeftCamCnt ||
            data.rightSignCount != lastRightSgnCnt ||
            curGofaConn != lastGofaConn;

        bool streetChanged = (streetNow != lastStreetVn);
        if (streetChanged) {
            streetScrollPx = 0;
            lastStreetScrollMs = now;
        }
        bool hasEta = (data.eta.length() > 0 && data.eta != "--:--" && data.eta != "00:00");
        String timeStr = hasEta ? data.eta : data.clockText;
        String remStr = (data.remain.length() > 0 && data.remain != "--") ? data.remain : "";
        int rightColW = (timeStr.length() > 0 || remStr.length() > 0) ? 56 : 8;
        int pillAvailW = (w - 16) - (6 + min(34, barH - 10) + 9) - rightColW - 6;
        bool scrollDirty = false;
        int clampedScroll = 0;
        if (streetNow.length() > 0 && pillAvailW > 20) {
            int tw = vnMeasureText(streetNow);
            if (tw > pillAvailW) {
                int maxScroll = tw - pillAvailW + 6;
                if (now - lastStreetScrollMs >= 130UL) {
                    lastStreetScrollMs = now;
                    streetScrollPx += 2;
                    if (streetScrollPx > maxScroll + 18) streetScrollPx = 0;
                    scrollDirty = true;
                }
                clampedScroll = min(streetScrollPx, maxScroll);
            } else if (streetScrollPx != 0) {
                streetScrollPx = 0;
                scrollDirty = true;
            }
        }

        bool barDirty = needsFullRedraw ||
            data.maneuver != lastManeuver ||
            data.distValue != lastDist ||
            data.distUnit != lastDistUnit ||
            data.distText != lastDistText ||
            timeStr != lastEtaClock ||
            remStr != lastRemain ||
            streetChanged ||
            scrollDirty;

        // Dirty-gated throttling stops SPI saturation while gliding smoothly at ~25 FPS while moving!
        bool wantLiveMotion = (hasLiveMap && smoothSpd >= 2.0f && drAheadM < 9.9f);
        unsigned long minInterval = hasLiveMap ? 40UL : 70UL;
        bool wantFallbackAnim = (!hasLiveMap && spdInt >= 2);
        bool doMapPush = (needsFullRedraw || ((stateDirty || wantLiveMotion || wantFallbackAnim) && (now - lastPushMs >= minInterval)));

        if (doMapPush && spr.created()) {
            prepareFrame(w, mapH, data, drAheadM);
            int stripH = (int)spr.height();
            for (int yOff = 0; yOff < mapH; yOff += stripH) {
                int drawH = min(stripH, mapH - yOff);
                drawBand(spr, w, mapH, yOff, data, spdInt);
                spr.pushSprite(0, yOff, 0, 0, w, drawH);
            }
            lastPushMs = now;
            lastRoadSeq = data.mapRoadSeq;
            lastLabelSeq = data.mapLabelSeq;
            lastPathSeq = data.miniPathSeq;
            lastPathZSeq = data.miniPathZSeq;
            lastSpdInt = spdInt;
            lastSpeedLimit = data.speedLimit;
            lastCamIcon = data.camIcon;
            lastCamDist = data.cameraDist;
            lastSignIcon = data.signIcon;
            lastSignDist = data.signDist;
            lastLeftCamCnt = data.leftCamCount;
            lastRightSgnCnt = data.rightSignCount;
            lastGofaConn = curGofaConn;
        }

        if (barDirty) {
            drawBottomTurnPill(tft, w, h, barH, data, clampedScroll, bgMode);
            lastManeuver = data.maneuver;
            lastDist = data.distValue;
            lastDistUnit = data.distUnit;
            lastDistText = data.distText;
            lastEtaClock = timeStr;
            lastRemain = remStr;
            lastStreetVn = streetNow;
        }

        needsFullRedraw = false;
    }
};
