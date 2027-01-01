// ============================================================================
// map_hud_ui.h — True 16-bit RGB565 GOFA 2D Light Vector Map Mode (uiStyle = 2)
// Pure-BLE rendering (ZERO SD card, ZERO Wi-Fi, ~45KB reusable 16-bit strip):
//   - Flat top-down heading-up 2D light-mode map (matches GOFA 2D screenshot!)
//   - Zoomed-out view (~360-400m ahead) so nearby streets & Vietnamese names show
//   - Crisp slate/white streets + emerald-mint arterial stripe + soft city blocks
//   - Passed route segment in GREY (Google Maps style) + vivid blue active route
//   - In-sprite Vietnamese nearby street names (`mlbl`) with crisp white halo
//   - GOFA emerald-green chevron arrow + soft sage-green radar halo
//   - Top-left: EXTRA-LARGE 70px 2x2 supersampled GOFA speed-limit sign + speed pill
//   - Top-right: crisp light rounded GOFA camera/warning pills + distance below
//   - Bottom: crisp light rounded turn pill (emerald arrow + distance + VN street)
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
    static constexpr uint16_t COL_WATER        = 0x8E9E; // #8AD3F4 soft sky blue water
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
    static constexpr uint16_t COL_ARROW_HALO   = 0xAE55; // #ADCBAA soft sage-green halo
    static constexpr uint16_t COL_ARROW_SHADOW = 0x4A69; // #4A4D4A soft drop shadow
    static constexpr uint16_t COL_CAM_RED      = 0xE907; // #EF233C camera pin dot
    static constexpr uint16_t COL_LABEL_TEXT   = 0x1925; // #1A242D crisp charcoal street name
    static constexpr uint16_t COL_LABEL_HALO   = 0xFFFF; // pure white street name halo
    static constexpr uint16_t COL_PILL_BG      = 0xFFFF; // clean white card background
    static constexpr uint16_t COL_PILL_BD      = 0xB639; // #B4C5CC crisp slate border
    static constexpr uint16_t COL_PILL_TEXT    = 0x10E3; // #141D1D crisp dark ink
    static constexpr uint16_t COL_PILL_MUTED   = 0x52AA; // #525552 secondary slate text
    static constexpr uint16_t COL_WHITE        = 0xFFFF;
    static constexpr uint16_t COL_RED          = 0xE105; // #E5222C overspeed red
    static constexpr uint16_t COL_INK          = 0x18E3;

    bool     needsFullRedraw = true;
    uint8_t  lastManeuver    = 255;
    int32_t  lastDist        = -1;
    String   lastDistUnit    = "";
    String   lastStreetVn    = "";
    float    scrollPhase     = 0.0f;
    unsigned long lastAnimMs = 0;

    void invalidate() {
        needsFullRedraw = true;
        lastManeuver = 255;
        lastDist = -1;
        lastDistUnit = "";
        lastStreetVn = "";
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
            snprintf(b, sizeof(b), "%.1f km", meters / 1000.0f);
            return String(b);
        }
        return String(meters) + " m";
    }

    // Crisp smooth quad polygon segment (uniform width, zero dotted lines!)
    static void drawSmoothSeg(TFT_eSprite& spr, int x0, int y0, int x1, int y1, float halfW, uint16_t col, int yOff) {
        int sy0 = y0 - yOff;
        int sy1 = y1 - yOff;
        int sprH = spr.height();
        int pad = (int)ceilf(halfW) + 2;
        if ((sy0 < -pad && sy1 < -pad) || (sy0 > sprH + pad && sy1 > sprH + pad)) return;

        float dx = (float)(x1 - x0);
        float dy = (float)(y1 - y0);
        float len = sqrtf(dx * dx + dy * dy);
        if (len < 0.8f) {
            spr.fillCircle(x0, sy0, (int)lroundf(halfW), col);
            return;
        }
        float nx = (-dy / len) * halfW;
        float ny = (dx / len) * halfW;

        int ax = (int)lroundf(x0 + nx), ay = (int)lroundf(sy0 + ny);
        int bx = (int)lroundf(x0 - nx), by = (int)lroundf(sy0 - ny);
        int cx = (int)lroundf(x1 - nx), cy = (int)lroundf(sy1 - ny);
        int ex = (int)lroundf(x1 + nx), ey = (int)lroundf(sy1 + ny);

        spr.fillTriangle(ax, ay, bx, by, cx, cy, col);
        spr.fillTriangle(ax, ay, cx, cy, ex, ey, col);

        int rCap = (int)lroundf(halfW);
        if (rCap >= 2) {
            if (sy0 >= -rCap && sy0 <= sprH + rCap) spr.fillCircle(x0, sy0, rCap, col);
            if (sy1 >= -rCap && sy1 <= sprH + rCap) spr.fillCircle(x1, sy1, rCap, col);
        }
    }

    // Blends a translucent-style circle straight onto the 16-bit strip sprite (used for GOFA radar halo!)
    static void drawAlphaCircleSprite(TFT_eSprite& spr, int cx, int cy, int r, uint16_t tint, uint8_t alpha, int yOff) {
        int syc = cy - yOff;
        int sprW = spr.width();
        int sprH = spr.height();
        int y0 = max(0, syc - r);
        int y1 = min(sprH - 1, syc + r);
        int x0 = max(0, cx - r);
        int x1 = min(sprW - 1, cx + r);
        int rSq = r * r;
        for (int y = y0; y <= y1; y++) {
            int dy = y - syc;
            for (int x = x0; x <= x1; x++) {
                int dx = x - cx;
                if (dx * dx + dy * dy <= rSq) {
                    uint16_t bg = spr.readPixel(x, y);
                    spr.drawPixel(x, y, vnBlend565(bg, tint, alpha));
                }
            }
        }
    }

    // Draws UTF-8 Vietnamese street label straight into TFT_eSprite with crisp 1px white halo (ZERO flicker!)
    static void vnDrawTextHaloSprite(TFT_eSprite& spr, int centerX, int centerY, int yOff,
                                     const char* s, uint16_t fgColor, uint16_t haloColor) {
        if (!s || s[0] == '\0') return;
        String text(s);
        int tw = vnMeasureText(text);
        int sprW = spr.width();
        int sprH = spr.height();
        int startX = centerX - tw / 2;
        if (startX < 4) startX = 4;
        if (startX + tw > sprW - 4) startX = max(4, sprW - 4 - tw);
        int baselineY = centerY + 4 - yOff;
        // Fast strip reject
        if (baselineY + 6 < 0 || baselineY - 14 > sprH) return;

        size_t len = text.length();
        VnGlyph g;

        // Pass 1: crisp white halo ring around visible glyph pixels
        size_t i = 0;
        int penX = startX;
        while (i < len) {
            uint32_t cp = vnNextUtf8(text.c_str(), len, i);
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
                    for (int oy = -1; oy <= 1; oy++) {
                        int hy = py + oy;
                        if (hy < 0 || hy >= sprH) continue;
                        for (int ox = -1; ox <= 1; ox++) {
                            int hx = px + ox;
                            if (hx >= 0 && hx < sprW) {
                                spr.drawPixel(hx, hy, haloColor);
                            }
                        }
                    }
                }
            }
            penX += g.xAdv;
            if (penX >= sprW - 2) break;
        }

        // Pass 2: crisp anti-aliased dark Vietnamese foreground blended onto halo/map
        i = 0;
        penX = startX;
        while (i < len) {
            uint32_t cp = vnNextUtf8(text.c_str(), len, i);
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
                    uint16_t col = (a4 == 15) ? fgColor : vnBlend565(spr.readPixel(px, py), fgColor, a4 * 17);
                    spr.drawPixel(px, py, col);
                }
            }
            penX += g.xAdv;
            if (penX >= sprW - 2) break;
        }
    }

    static void drawTurnArrow(TFT_eSPI& tft, uint8_t m, int cx, int cy, uint16_t col) {
        auto thickLine = [&](int x0, int y0, int x1, int y1, int r) {
            int dx = abs(x1 - x0), dy = abs(y1 - y0);
            int steps = max(dx, dy);
            if (steps == 0) { tft.fillCircle(x0, y0, r, col); return; }
            for (int i = 0; i <= steps; i++) {
                tft.fillCircle(x0 + ((x1 - x0) * i) / steps, y0 + ((y1 - y0) * i) / steps, r, col);
            }
        };
        if (m == 1 || m == 2 || m == 3) {
            thickLine(cx + 3, cy + 9, cx + 3, cy, 1);
            thickLine(cx + 3, cy, cx - 1, cy - 4, 1);
            thickLine(cx - 1, cy - 4, cx - 6, cy - 4, 1);
            tft.fillTriangle(cx - 11, cy - 4, cx - 4, cy - 9, cx - 4, cy + 1, col);
        } else if (m == 4 || m == 5 || m == 6) {
            thickLine(cx - 3, cy + 9, cx - 3, cy, 1);
            thickLine(cx - 3, cy, cx + 1, cy - 4, 1);
            thickLine(cx + 1, cy - 4, cx + 6, cy - 4, 1);
            tft.fillTriangle(cx + 11, cy - 4, cx + 4, cy - 9, cx + 4, cy + 1, col);
        } else if (m == 7) {
            thickLine(cx + 4, cy + 9, cx + 4, cy - 4, 1);
            thickLine(cx + 4, cy - 4, cx - 4, cy - 4, 1);
            thickLine(cx - 4, cy - 4, cx - 4, cy + 4, 1);
            tft.fillTriangle(cx - 4, cy + 9, cx - 9, cy + 2, cx + 1, cy + 2, col);
        } else if (m == 8) {
            tft.drawCircle(cx, cy + 1, 5, col);
            thickLine(cx, cy + 9, cx, cy + 6, 1);
            thickLine(cx + 4, cy - 3, cx + 8, cy - 7, 1);
            tft.fillTriangle(cx + 10, cy - 9, cx + 4, cy - 8, cx + 9, cy - 3, col);
        } else if (m == 9) {
            tft.fillCircle(cx, cy - 2, 5, col);
            tft.fillTriangle(cx - 4, cy + 1, cx + 4, cy + 1, cx, cy + 9, col);
            tft.fillCircle(cx, cy - 2, 2, COL_PILL_BG);
        } else {
            thickLine(cx, cy + 9, cx, cy - 3, 1);
            tft.fillTriangle(cx, cy - 10, cx - 6, cy - 2, cx + 6, cy - 2, col);
        }
    }

    // Zoomed-out flat 2D top-down heading-up projection (~340-380m ahead so nearby street names fit!)
    static inline int vehicleScreenY(int mapH) {
        return mapH - 60;
    }

    static void project2D(float rightM, float aheadM, int w, int mapH, int& outX, int& outY) {
        int vehX = w / 2;
        int vehY = vehicleScreenY(mapH);
        float pxPerM = (w > mapH) ? 0.54f : 0.58f; // smaller Z -> wide clear view of surrounding streets
        outX = vehX + (int)lroundf(rightM * pxPerM);
        outY = vehY - (int)lroundf(aheadM * pxPerM);
    }

    // GOFA emerald-green chevron arrow with crisp white outline & soft sage-green radar halo
    static void drawGofaGreenArrow(TFT_eSprite& spr, int cx, int cy, int yOff) {
        int sy = cy - yOff;
        if (sy < -34 || sy > spr.height() + 34) return;
        drawAlphaCircleSprite(spr, cx, cy, 24, COL_ARROW_HALO, 108, yOff);
        // Subtle shadow offset
        spr.fillTriangle(cx, sy - 11, cx - 12, sy + 12, cx, sy + 7, COL_ARROW_SHADOW);
        spr.fillTriangle(cx, sy - 11, cx + 12, sy + 12, cx, sy + 7, COL_ARROW_SHADOW);
        // Crisp white border
        spr.fillTriangle(cx, sy - 15, cx - 13, sy + 11, cx, sy + 5, COL_WHITE);
        spr.fillTriangle(cx, sy - 15, cx + 13, sy + 11, cx, sy + 5, COL_WHITE);
        // GOFA emerald green chevron fill
        spr.fillTriangle(cx, sy - 11, cx - 9, sy + 8, cx, sy + 3, COL_ARROW_GRN);
        spr.fillTriangle(cx, sy - 11, cx + 9, sy + 8, cx, sy + 3, COL_ARROW_SHADE);
    }

    void drawBottomTurnPill(TFT_eSPI& tft, int w, int h, int barH, const HudData& data) {
        int pillY = h - barH - 4;
        tft.fillRect(0, pillY - 2, w, h - pillY + 2, COL_BG);
        int bx = 8, by = pillY, bw = w - 16, bh = barH;
        tft.fillRoundRect(bx, by, bw, bh, 10, COL_PILL_BG);
        tft.drawRoundRect(bx, by, bw, bh, 10, COL_PILL_BD);

        drawTurnArrow(tft, data.maneuver, bx + 20, by + bh / 2, COL_ARROW_GRN);

        String distText = (data.distValue > 0)
            ? (String(data.distValue) + " " + (data.distUnit.length() > 0 ? data.distUnit : "m"))
            : "";
        String street = (data.streetVn.length() > 0) ? data.streetVn : data.street;
        if (street.length() == 0) street = (data.distValue > 0) ? "Đi theo lộ trình" : "Chưa có lộ trình";

        int textX = bx + 38;
        int cy = by + bh / 2;
        if (distText.length() > 0) {
            tft.setTextDatum(ML_DATUM);
            tft.setTextColor(COL_PILL_TEXT, COL_PILL_BG);
            tft.drawString(distText, textX, cy, 2);
            textX += (int)distText.length() * 9 + 10;
        }
        vnDrawText(tft, textX, cy + 5, textX, bx + bw - 8, street, COL_PILL_TEXT, COL_PILL_BG);
    }

    // Draws one horizontal strip [yOff .. yOff + spr.height()) in crisp 16-bit RGB565 GOFA 2D light mode
    void drawBand(TFT_eSprite& spr, int w, int mapH, int yOff, const HudData& data, int32_t spdInt) {
        int bandH = spr.height();
        spr.fillSprite(COL_BG);

        // 1. Light-mode GOFA street network (real BLE OSM `mroad` OR clean zoomed-out city grid)
        if (data.mapRoadCount > 0) {
            float sc = (data.mapRoadScale >= 1.0f) ? data.mapRoadScale : 2.0f;
            // Pass A: crisp cool slate casing
            for (uint8_t i = 0; i < data.mapRoadCount; i++) {
                const auto& seg = data.mapRoads[i];
                int x0, y0, x1, y1;
                project2D(seg.x0 * sc, seg.y0 * sc, w, mapH, x0, y0);
                project2D(seg.x1 * sc, seg.y1 * sc, w, mapH, x1, y1);
                float hw = (seg.cls <= 1) ? 5.6f : ((seg.cls == 2) ? 4.0f : 2.4f);
                uint16_t casCol = (seg.cls <= 1) ? COL_ROAD_MAIN_BD : COL_ROAD_CASE;
                drawSmoothSeg(spr, x0, y0, x1, y1, hw + 1.2f, casCol, yOff);
            }
            // Pass B: bright white secondary streets, lavender-grey residential, emerald-mint arterials
            for (uint8_t i = 0; i < data.mapRoadCount; i++) {
                const auto& seg = data.mapRoads[i];
                int x0, y0, x1, y1;
                project2D(seg.x0 * sc, seg.y0 * sc, w, mapH, x0, y0);
                project2D(seg.x1 * sc, seg.y1 * sc, w, mapH, x1, y1);
                if (seg.cls <= 1) {
                    drawSmoothSeg(spr, x0, y0, x1, y1, 4.2f, COL_ROAD_MAIN_C, yOff);
                    drawSmoothSeg(spr, x0, y0, x1, y1, 1.4f, COL_WHITE, yOff);
                } else if (seg.cls == 2) {
                    drawSmoothSeg(spr, x0, y0, x1, y1, 2.8f, COL_ROAD_SEC, yOff);
                } else {
                    drawSmoothSeg(spr, x0, y0, x1, y1, 1.7f, COL_ROAD_MINOR, yOff);
                }
            }
        } else {
            // Subtle flat light-beige city blocks (zoomed-out scale showing wide neighborhood)
            int gridStep = 64; // ~110m blocks
            int blockShift = (int)lroundf(scrollPhase * 0.55f) % gridStep;
            for (int row = -2; row < 5; row++) {
                int byTop = vehicleScreenY(mapH) - (row * gridStep - blockShift) - 52;
                int dy = byTop - yOff;
                if (dy + 42 >= 0 && dy <= bandH) {
                    spr.fillRoundRect(w / 2 - 142, dy, 68, 42, 4, COL_BLOCK_FILL);
                    spr.drawRoundRect(w / 2 - 142, dy, 68, 42, 4, COL_BLOCK_EDGE);
                    spr.fillRoundRect(w / 2 - 58, dy, 46, 42, 4, COL_BLOCK_FILL);
                    spr.drawRoundRect(w / 2 - 58, dy, 46, 42, 4, COL_BLOCK_EDGE);
                    spr.fillRoundRect(w / 2 + 12, dy, 52, 42, 4, COL_BLOCK_FILL);
                    spr.drawRoundRect(w / 2 + 12, dy, 52, 42, 4, COL_BLOCK_EDGE);
                    spr.fillRoundRect(w / 2 + 78, dy, 66, 42, 4, COL_BLOCK_FILL);
                    spr.drawRoundRect(w / 2 + 78, dy, 66, 42, 4, COL_BLOCK_EDGE);
                }
            }
            // Side vertical streets
            for (int lane = -2; lane <= 2; lane++) {
                if (lane == 0) continue;
                int x0, y0, x1, y1;
                project2D(lane * 115.0f, -130.0f, w, mapH, x0, y0);
                project2D(lane * 115.0f, 360.0f, w, mapH, x1, y1);
                drawSmoothSeg(spr, x0, y0, x1, y1, 3.2f, COL_ROAD_CASE, yOff);
                drawSmoothSeg(spr, x0, y0, x1, y1, 2.0f, (abs(lane) == 1) ? COL_ROAD_SEC : COL_ROAD_MINOR, yOff);
            }
            // Horizontal cross-streets scrolling smoothly
            for (int r = -2; r < 5; r++) {
                float aheadM = r * 118.0f - fmodf(scrollPhase, 118.0f);
                int x0, y0, x1, y1;
                project2D(-300.0f, aheadM, w, mapH, x0, y0);
                project2D(300.0f, aheadM, w, mapH, x1, y1);
                drawSmoothSeg(spr, x0, y0, x1, y1, 3.6f, COL_ROAD_CASE, yOff);
                drawSmoothSeg(spr, x0, y0, x1, y1, 2.2f, (r % 2 == 0) ? COL_ROAD_SEC : COL_ROAD_MINOR, yOff);
            }
            // Main GOFA emerald-mint central avenue
            int ax0, ay0, ax1, ay1;
            project2D(0.0f, -130.0f, w, mapH, ax0, ay0);
            project2D(0.0f, 360.0f, w, mapH, ax1, ay1);
            drawSmoothSeg(spr, ax0, ay0, ax1, ay1, 7.6f, COL_ROAD_MAIN_BD, yOff);
            drawSmoothSeg(spr, ax0, ay0, ax1, ay1, 5.4f, COL_ROAD_MAIN_C, yOff);
            drawSmoothSeg(spr, ax0, ay0, ax1, ay1, 1.5f, COL_WHITE, yOff);
        }

        // 2. Split Route Polyline: PASSED segment in GREY (Google Maps style) + ACTIVE ahead in vivid BLUE
        constexpr float MPATH_M_PER_UNIT = 4.545f; // exact inverse of buildEspMiniPath scale=0.22
        if (data.miniPathCount >= 2) {
            uint8_t split = min((uint8_t)(data.miniPathCount - 1), data.miniPathSplit);
            // Pass A: PASSED portion behind vehicle (0..split) in Google Maps GREY
            if (split > 0) {
                for (uint8_t i = 0; i < split; i++) {
                    int x0, y0, x1, y1;
                    project2D(data.miniPathX[i] * MPATH_M_PER_UNIT, -data.miniPathY[i] * MPATH_M_PER_UNIT, w, mapH, x0, y0);
                    project2D(data.miniPathX[i + 1] * MPATH_M_PER_UNIT, -data.miniPathY[i + 1] * MPATH_M_PER_UNIT, w, mapH, x1, y1);
                    drawSmoothSeg(spr, x0, y0, x1, y1, 5.2f, COL_ROUTE_PASS_B, yOff);
                }
                for (uint8_t i = 0; i < split; i++) {
                    int x0, y0, x1, y1;
                    project2D(data.miniPathX[i] * MPATH_M_PER_UNIT, -data.miniPathY[i] * MPATH_M_PER_UNIT, w, mapH, x0, y0);
                    project2D(data.miniPathX[i + 1] * MPATH_M_PER_UNIT, -data.miniPathY[i + 1] * MPATH_M_PER_UNIT, w, mapH, x1, y1);
                    drawSmoothSeg(spr, x0, y0, x1, y1, 3.6f, COL_ROUTE_PASS, yOff);
                }
            }
            // Pass B: ACTIVE upcoming portion ahead (split..end) in vivid Google Maps royal blue
            if (split + 1 < data.miniPathCount) {
                for (uint8_t i = split; i + 1 < data.miniPathCount; i++) {
                    int x0, y0, x1, y1;
                    project2D(data.miniPathX[i] * MPATH_M_PER_UNIT, -data.miniPathY[i] * MPATH_M_PER_UNIT, w, mapH, x0, y0);
                    project2D(data.miniPathX[i + 1] * MPATH_M_PER_UNIT, -data.miniPathY[i + 1] * MPATH_M_PER_UNIT, w, mapH, x1, y1);
                    drawSmoothSeg(spr, x0, y0, x1, y1, 5.8f, COL_ROUTE_BD, yOff);
                }
                for (uint8_t i = split; i + 1 < data.miniPathCount; i++) {
                    int x0, y0, x1, y1;
                    project2D(data.miniPathX[i] * MPATH_M_PER_UNIT, -data.miniPathY[i] * MPATH_M_PER_UNIT, w, mapH, x0, y0);
                    project2D(data.miniPathX[i + 1] * MPATH_M_PER_UNIT, -data.miniPathY[i + 1] * MPATH_M_PER_UNIT, w, mapH, x1, y1);
                    drawSmoothSeg(spr, x0, y0, x1, y1, 4.0f, COL_ROUTE_FILL, yOff);
                }
                for (uint8_t i = split; i + 1 < data.miniPathCount; i++) {
                    int x0, y0, x1, y1;
                    project2D(data.miniPathX[i] * MPATH_M_PER_UNIT, -data.miniPathY[i] * MPATH_M_PER_UNIT, w, mapH, x0, y0);
                    project2D(data.miniPathX[i + 1] * MPATH_M_PER_UNIT, -data.miniPathY[i + 1] * MPATH_M_PER_UNIT, w, mapH, x1, y1);
                    drawSmoothSeg(spr, x0, y0, x1, y1, 1.3f, COL_ROUTE_SHN, yOff);
                }
            }
        } else {
            // Preview fallback: grey passed tail behind vehicle + vivid blue ahead
            int px0, py0, px1, py1, ax0, ay0, ax1, ay1;
            project2D(0.0f, -120.0f, w, mapH, px0, py0);
            project2D(0.0f, 0.0f, w, mapH, px1, py1);
            drawSmoothSeg(spr, px0, py0, px1, py1, 5.2f, COL_ROUTE_PASS_B, yOff);
            drawSmoothSeg(spr, px0, py0, px1, py1, 3.6f, COL_ROUTE_PASS, yOff);

            project2D(0.0f, 0.0f, w, mapH, ax0, ay0);
            project2D(0.0f, 320.0f, w, mapH, ax1, ay1);
            drawSmoothSeg(spr, ax0, ay0, ax1, ay1, 5.8f, COL_ROUTE_BD, yOff);
            drawSmoothSeg(spr, ax0, ay0, ax1, ay1, 4.0f, COL_ROUTE_FILL, yOff);
            drawSmoothSeg(spr, ax0, ay0, ax1, ay1, 1.3f, COL_ROUTE_SHN, yOff);
        }

        // 3. Nearby Vietnamese street names with crisp white halo (anti-overlap!)
        struct PlacedBox { int x0, y0, x1, y1; };
        PlacedBox placed[12];
        int placedCnt = 0;
        // Reserve top-left enlarged speed-limit sign + speed pill
        placed[placedCnt++] = {0, 0, 86, (data.speedLimit > 0) ? 108 : 38};
        // Reserve top-right alert stack
        placed[placedCnt++] = {w - 58, 0, w, 128};
        // Reserve vehicle arrow zone
        int vy = vehicleScreenY(mapH);
        placed[placedCnt++] = {w / 2 - 28, vy - 26, w / 2 + 28, vy + 24};

        auto boxOverlaps = [&](int x0, int y0, int x1, int y1) {
            for (int k = 0; k < placedCnt; k++) {
                if (x0 < placed[k].x1 && x1 > placed[k].x0 && y0 < placed[k].y1 && y1 > placed[k].y0) return true;
            }
            return false;
        };

        if (data.mapLabelCount > 0) {
            float lsc = (data.mapLabelScale >= 1.0f) ? data.mapLabelScale : 4.0f;
            for (uint8_t i = 0; i < data.mapLabelCount; i++) {
                const auto& lb = data.mapLabels[i];
                if (lb.name[0] == '\0') continue;
                int lx, ly;
                project2D(lb.x * lsc, lb.y * lsc, w, mapH, lx, ly);
                if (ly < 14 || ly > mapH - 14) continue;
                int tw = vnMeasureText(String(lb.name));
                int x0 = constrain(lx - tw / 2, 4, max(4, w - 4 - tw)) - 3;
                int x1 = x0 + tw + 6;
                int y0 = ly - 9;
                int y1 = ly + 9;
                if (boxOverlaps(x0, y0, x1, y1)) continue;
                if (placedCnt < 12) placed[placedCnt++] = {x0, y0, x1, y1};
                vnDrawTextHaloSprite(spr, lx, ly, yOff, lb.name, COL_LABEL_TEXT, COL_LABEL_HALO);
            }
        } else {
            // Helpful street label on fallback view when vector roads aren't loaded yet
            String st = (data.streetVn.length() > 0) ? data.streetVn : data.street;
            if (st.length() > 0) {
                int lx, ly;
                project2D(0.0f, 175.0f, w, mapH, lx, ly);
                vnDrawTextHaloSprite(spr, lx, ly, yOff, st.c_str(), COL_LABEL_TEXT, COL_LABEL_HALO);
            }
        }

        // 4. Red/white camera pin dot directly on the road ahead
        if ((data.leftCamCount > 0 || data.camIcon >= 0) && data.cameraDist > 0 && data.cameraDist <= 600) {
            float aheadM = 36.0f + (min((int32_t)500, data.cameraDist) / 500.0f) * 230.0f;
            int px, py;
            project2D(0.0f, aheadM, w, mapH, px, py);
            int sy = py - yOff;
            if (sy >= -10 && sy <= bandH + 10) {
                spr.fillCircle(px, sy, 7, COL_WHITE);
                spr.fillCircle(px, sy, 5, COL_CAM_RED);
                spr.fillCircle(px, sy, 2, COL_WHITE);
            }
        }

        // 5. GOFA emerald-green chevron arrow + soft sage-green radar halo
        drawGofaGreenArrow(spr, w / 2, vehicleScreenY(mapH), yOff);

        // 6. Top-left: EXTRA-LARGE 70px 2x2 supersampled GOFA speed-limit sign IN-SPRITE (zero flicker!)
        if (data.speedLimit > 0) {
            int lcx = 42, lcy = 42 - yOff;
            if (lcy + 39 >= 0 && lcy - 39 <= bandH) {
                int iconId = speedLimitToGofaIcon(data.speedLimit);
                spr.fillCircle(lcx, lcy + 2, 35, 0xBDF7); // crisp light soft shadow
                if (iconId >= 0) {
                    gofaDrawIconSprite(spr, iconId, lcx, lcy, 70, COL_BG);
                } else {
                    spr.fillCircle(lcx, lcy, 35, COL_RED);
                    spr.fillCircle(lcx, lcy, 27, COL_WHITE);
                    spr.setTextDatum(MC_DATUM);
                    spr.setTextColor(COL_INK, COL_WHITE);
                    char lmBuf[8];
                    snprintf(lmBuf, sizeof(lmBuf), "%u", (unsigned)data.speedLimit);
                    uint8_t lmFont = (data.speedLimit >= 100) ? 2 : 4;
                    spr.drawString(lmBuf, lcx, lcy + 1, lmFont);
                }
            }
        }

        // Compact high-contrast speed pill tucked right beneath the enlarged speed-limit sign
        bool overSpd = (data.speedLimit > 0 && spdInt > (int32_t)data.speedLimit);
        int spY = ((data.speedLimit > 0) ? 81 : 12) - yOff;
        int spW = 62, spH = 22, spX = 11;
        if (spY + spH >= 0 && spY <= bandH) {
            uint16_t spBg = overSpd ? COL_RED : COL_PILL_BG;
            uint16_t spBd = overSpd ? COL_WHITE : COL_PILL_BD;
            uint16_t spFg = overSpd ? COL_WHITE : COL_PILL_TEXT;
            spr.fillRoundRect(spX, spY, spW, spH, 8, spBg);
            spr.drawRoundRect(spX, spY, spW, spH, 8, spBd);
            spr.setTextDatum(MC_DATUM);
            spr.setTextColor(spFg, spBg);
            char spBuf[16];
            snprintf(spBuf, sizeof(spBuf), "%ld km", (long)spdInt);
            spr.drawString(spBuf, spX + spW / 2, spY + spH / 2, 1);
        }

        // 7. Top-right floating crisp light GOFA camera/warning icon stack IN-SPRITE
        int8_t ids[3] = {-1, -1, -1};
        int32_t dists[3] = {0, 0, 0};
        int count = 0;
        for (int i = 0; i < data.leftCamCount && count < 3; i++) {
            if (data.leftCamIcons[i] >= 0) {
                ids[count] = data.leftCamIcons[i];
                dists[count] = data.leftCamDists[i] > 0 ? data.leftCamDists[i] : data.cameraDist;
                count++;
            }
        }
        if (count == 0 && data.camIcon >= 0) {
            ids[count] = data.camIcon;
            dists[count] = data.cameraDist;
            count++;
        }
        for (int i = 0; i < data.rightSignCount && count < 3; i++) {
            if (data.rightSignIcons[i] >= 0) {
                ids[count] = data.rightSignIcons[i];
                dists[count] = data.rightSignDists[i] > 0 ? data.rightSignDists[i] : data.signDist;
                count++;
            }
        }
        if (count < 3 && data.rightSignCount == 0 && data.signIcon >= 0) {
            ids[count] = data.signIcon;
            dists[count] = data.signDist;
            count++;
        }

        int cx = w - 28;
        int cy = 26;
        for (int i = 0; i < count; i++) {
            int ph = dists[i] > 0 ? 48 : 36;
            int pTop = cy - 18 - yOff;
            if (cy + 28 <= mapH && pTop + ph >= 0 && pTop <= bandH) {
                spr.fillRoundRect(cx - 21, pTop, 42, ph, 9, COL_PILL_BG);
                spr.drawRoundRect(cx - 21, pTop, 42, ph, 9, COL_PILL_BD);
                gofaDrawIconSprite(spr, ids[i], cx, cy - 1 - yOff, 28, COL_PILL_BG);
                if (dists[i] > 0) {
                    String dStr = formatCompactDist(dists[i]);
                    spr.setTextDatum(MC_DATUM);
                    spr.setTextColor(COL_PILL_TEXT, COL_PILL_BG);
                    spr.drawString(dStr, cx, cy + 21 - yOff, 1);
                }
            }
            cy += (dists[i] > 0) ? 54 : 42;
        }
    }

    void render(TFT_eSPI& tft, TFT_eSprite& spr, int w, int h, const HudData& data, float smoothSpd) {
        int barH = 34;
        int mapH = h - barH - 6;
        if (mapH < 100) mapH = 100;

        unsigned long now = millis();
        float dt = (lastAnimMs == 0) ? 0.033f : min(0.15f, (now - lastAnimMs) / 1000.0f);
        lastAnimMs = now;
        if (smoothSpd >= 2.0f) {
            scrollPhase = fmodf(scrollPhase + (smoothSpd * 0.45f) * dt, 1180.0f);
        }

        int32_t spdInt = (int32_t)lroundf(max(0.0f, smoothSpd));
        String streetNow = (data.streetVn.length() > 0) ? data.streetVn : data.street;

        if (spr.created()) {
            int stripH = spr.height();
            for (int yOff = 0; yOff < mapH; yOff += stripH) {
                int drawH = min(stripH, mapH - yOff);
                drawBand(spr, w, mapH, yOff, data, spdInt);
                spr.pushSprite(0, yOff, 0, 0, w, drawH);
            }
        }

        bool barDirty = needsFullRedraw ||
            data.maneuver != lastManeuver ||
            data.distValue != lastDist ||
            data.distUnit != lastDistUnit ||
            streetNow != lastStreetVn;

        if (barDirty) {
            drawBottomTurnPill(tft, w, h, barH, data);
            lastManeuver = data.maneuver;
            lastDist = data.distValue;
            lastDistUnit = data.distUnit;
            lastStreetVn = streetNow;
        }

        needsFullRedraw = false;
    }
};
