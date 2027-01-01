// ============================================================================
// map_hud_ui.h — True 16-bit RGB565 Crisp 2D Dark Vector Map Mode (uiStyle = 2)
// Pure-BLE rendering (ZERO SD card, ZERO Wi-Fi, ~45KB reusable 16-bit strip):
//   - Flat top-down heading-up 2D map (no 3D skew, zero clutter — matches video!)
//   - Deep midnight-navy background with high-contrast slate-blue roads & intersections
//   - Smooth quad-polygon roads (real BLE `mroad` or clean crisp 2D street grid)
//   - Glowing electric cyan-blue route ribbon (`mpath`) + crisp red/white nav arrow
//   - Top-left: LARGE 2x2 supersampled GOFA speed-limit sign IN-SPRITE (zero flicker)
//   - Top-right: floating GOFA camera/warning icon stack IN-SPRITE + distance below
//   - Bottom: sleek dark rounded turn pill (turn arrow + distance + VN street)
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
    // High-contrast RGB565 dark 2D navigation palette matching the user's video
    static constexpr uint16_t COL_BG          = 0x0063; // #060D1A deep midnight navy
    static constexpr uint16_t COL_BLOCK_FILL  = 0x08E6; // #0D1C31 subtle flat city block
    static constexpr uint16_t COL_BLOCK_EDGE  = 0x198B; // #1A315A crisp faint block edge
    static constexpr uint16_t COL_ROAD_CASE   = 0x1129; // #122449 subtle dark road casing
    static constexpr uint16_t COL_ROAD_MINOR  = 0x2A50; // #2A4B82 clear slate-blue side street
    static constexpr uint16_t COL_ROAD_FILL   = 0x3313; // #34629A bright secondary street
    static constexpr uint16_t COL_ROAD_MAIN   = 0x43B6; // #4377B5 crisp main avenue
    static constexpr uint16_t COL_ROAD_CENTER = 0x5CF8; // #599EC4 faint lane centerline
    static constexpr uint16_t COL_ROUTE_OUTER = 0x0256; // #004AB0 deep electric glow
    static constexpr uint16_t COL_ROUTE_MID   = 0x045F; // #008BFF electric blue
    static constexpr uint16_t COL_ROUTE_CORE  = 0x36BF; // #33D5FF bright cyan core
    static constexpr uint16_t COL_ROUTE_SHN   = 0xE7FF; // #E8FFFF inner bright highlight
    static constexpr uint16_t COL_ARROW_RED   = 0xF107; // #F22038 vivid red chevron
    static constexpr uint16_t COL_ARROW_SHADE = 0xC885; // #C81228 shaded right wing
    static constexpr uint16_t COL_PILL_BG     = 0x08A5; // #0B1526 dark translucent pill
    static constexpr uint16_t COL_PILL_BD     = 0x2B93; // #2A719A cyan-blue subtle border
    static constexpr uint16_t COL_WHITE       = 0xFFFF;
    static constexpr uint16_t COL_CYAN        = 0x5EFF;
    static constexpr uint16_t COL_INK         = 0x18E3;
    static constexpr uint16_t COL_RED         = 0xE905;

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

    // Pure flat 2D top-down heading-up projection (constant scale, ultra-clear!)
    static void project2D(float rightM, float aheadM, int w, int mapH, int& outX, int& outY) {
        int vehX = w / 2;
        int vehY = mapH - 34;
        float pxPerM = (w > mapH) ? 1.25f : 1.15f; // ~200m clear view ahead on 2.8" CYD
        outX = vehX + (int)lroundf(rightM * pxPerM);
        outY = vehY - (int)lroundf(aheadM * pxPerM);
    }

    static void drawRedNavArrow(TFT_eSprite& spr, int cx, int cy, int yOff) {
        int sy = cy - yOff;
        if (sy < -26 || sy > spr.height() + 26) return;
        spr.fillEllipse(cx, sy + 10, 14, 4, 0x0000);
        spr.fillTriangle(cx, sy - 16, cx - 14, sy + 12, cx, sy + 6, COL_WHITE);
        spr.fillTriangle(cx, sy - 16, cx + 14, sy + 12, cx, sy + 6, COL_WHITE);
        spr.fillTriangle(cx, sy - 12, cx - 10, sy + 8, cx, sy + 4, COL_ARROW_RED);
        spr.fillTriangle(cx, sy - 12, cx + 10, sy + 8, cx, sy + 4, COL_ARROW_SHADE);
    }

    void drawBottomTurnPill(TFT_eSPI& tft, int w, int h, int barH, const HudData& data) {
        int pillY = h - barH - 4;
        tft.fillRect(0, pillY - 2, w, h - pillY + 2, COL_BG);
        int bx = 8, by = pillY, bw = w - 16, bh = barH;
        tft.fillRoundRect(bx, by, bw, bh, 10, COL_PILL_BG);
        tft.drawRoundRect(bx, by, bw, bh, 10, COL_PILL_BD);

        drawTurnArrow(tft, data.maneuver, bx + 20, by + bh / 2, COL_CYAN);

        String distText = (data.distValue > 0)
            ? (String(data.distValue) + " " + (data.distUnit.length() > 0 ? data.distUnit : "m"))
            : "";
        String street = (data.streetVn.length() > 0) ? data.streetVn : data.street;
        if (street.length() == 0) street = (data.distValue > 0) ? "Đi theo lộ trình" : "Chưa có lộ trình";

        int textX = bx + 38;
        int cy = by + bh / 2;
        if (distText.length() > 0) {
            tft.setTextDatum(ML_DATUM);
            tft.setTextColor(COL_WHITE, COL_PILL_BG);
            tft.drawString(distText, textX, cy, 2);
            textX += (int)distText.length() * 9 + 10;
        }
        vnDrawText(tft, textX, cy + 5, textX, bx + bw - 8, street, 0xE77F, COL_PILL_BG);
    }

    // Draws one horizontal strip [yOff .. yOff + spr.height()) in crisp 16-bit RGB565 flat 2D
    void drawBand(TFT_eSprite& spr, int w, int mapH, int yOff, const HudData& data, int32_t spdInt) {
        int bandH = spr.height();
        spr.fillSprite(COL_BG);

        // 1. High-contrast flat 2D street network (real BLE OSM `mroad` OR clean crisp city grid)
        if (data.mapRoadCount > 0) {
            // Subtle dark casing pass for crisp intersections
            for (uint8_t i = 0; i < data.mapRoadCount; i++) {
                const auto& seg = data.mapRoads[i];
                int x0, y0, x1, y1;
                project2D(seg.x0 * 2.0f, seg.y0 * 2.0f, w, mapH, x0, y0);
                project2D(seg.x1 * 2.0f, seg.y1 * 2.0f, w, mapH, x1, y1);
                float hw = (seg.cls <= 1) ? 5.8f : ((seg.cls == 2) ? 4.2f : 2.8f);
                drawSmoothSeg(spr, x0, y0, x1, y1, hw + 1.4f, COL_ROAD_CASE, yOff);
            }
            // Bright crisp slate-blue fill pass
            for (uint8_t i = 0; i < data.mapRoadCount; i++) {
                const auto& seg = data.mapRoads[i];
                int x0, y0, x1, y1;
                project2D(seg.x0 * 2.0f, seg.y0 * 2.0f, w, mapH, x0, y0);
                project2D(seg.x1 * 2.0f, seg.y1 * 2.0f, w, mapH, x1, y1);
                float hw = (seg.cls <= 1) ? 4.5f : ((seg.cls == 2) ? 3.0f : 1.8f);
                uint16_t fill = (seg.cls == 0) ? COL_ROAD_MAIN : ((seg.cls == 1) ? COL_ROAD_FILL : COL_ROAD_MINOR);
                drawSmoothSeg(spr, x0, y0, x1, y1, hw, fill, yOff);
            }
        } else {
            // Clean flat 2D city blocks between procedural streets
            int blockOffset = (int)lroundf(scrollPhase) % 56;
            for (int side = -1; side <= 1; side += 2) {
                for (int r = -1; r < 5; r++) {
                    int byTop = mapH - 34 - (r * 56 - blockOffset) - 42;
                    int bxLeft = (side < 0) ? (w / 2 - 110) : (w / 2 + 18);
                    int bw = 88, bh = 38;
                    int dy = byTop - yOff;
                    if (dy + bh >= 0 && dy <= bandH) {
                        spr.fillRoundRect(bxLeft, dy, bw, bh, 4, COL_BLOCK_FILL);
                        spr.drawRoundRect(bxLeft, dy, bw, bh, 4, COL_BLOCK_EDGE);
                    }
                }
            }
            // Vertical side streets
            for (int lane = -2; lane <= 2; lane++) {
                if (lane == 0) continue;
                int x0, y0, x1, y1;
                project2D(lane * 56.0f, -35.0f, w, mapH, x0, y0);
                project2D(lane * 56.0f, 220.0f, w, mapH, x1, y1);
                drawSmoothSeg(spr, x0, y0, x1, y1, 4.0f, COL_ROAD_CASE, yOff);
                drawSmoothSeg(spr, x0, y0, x1, y1, 2.6f, COL_ROAD_MINOR, yOff);
            }
            // Horizontal cross-streets scrolling smoothly in flat 2D
            for (int r = -1; r < 5; r++) {
                float aheadM = r * 52.0f - fmodf(scrollPhase, 52.0f);
                int x0, y0, x1, y1;
                project2D(-160.0f, aheadM, w, mapH, x0, y0);
                project2D(160.0f, aheadM, w, mapH, x1, y1);
                drawSmoothSeg(spr, x0, y0, x1, y1, 4.4f, COL_ROAD_CASE, yOff);
                drawSmoothSeg(spr, x0, y0, x1, y1, 3.0f, COL_ROAD_FILL, yOff);
            }
            // Main central avenue
            int ax0, ay0, ax1, ay1;
            project2D(0.0f, -35.0f, w, mapH, ax0, ay0);
            project2D(0.0f, 220.0f, w, mapH, ax1, ay1);
            drawSmoothSeg(spr, ax0, ay0, ax1, ay1, 10.0f, COL_ROAD_CASE, yOff);
            drawSmoothSeg(spr, ax0, ay0, ax1, ay1, 7.8f, COL_ROAD_MAIN, yOff);
        }

        // 2. Crisp constant-width glowing cyan-blue 2D route polyline (`mpath`)
        auto drawRouteLayer = [&](float hw, uint16_t col) {
            if (data.miniPathCount >= 2) {
                for (uint8_t i = 0; i + 1 < data.miniPathCount; i++) {
                    int x0, y0, x1, y1;
                    project2D(data.miniPathX[i] * 3.8f, -data.miniPathY[i] * 3.8f, w, mapH, x0, y0);
                    project2D(data.miniPathX[i + 1] * 3.8f, -data.miniPathY[i + 1] * 3.8f, w, mapH, x1, y1);
                    drawSmoothSeg(spr, x0, y0, x1, y1, hw, col, yOff);
                }
            } else {
                int x0, y0, x1, y1;
                project2D(0.0f, 0.0f, w, mapH, x0, y0);
                project2D(0.0f, 180.0f, w, mapH, x1, y1);
                drawSmoothSeg(spr, x0, y0, x1, y1, hw, col, yOff);
            }
        };
        drawRouteLayer(7.5f, COL_ROUTE_OUTER);
        drawRouteLayer(4.8f, COL_ROUTE_MID);
        drawRouteLayer(2.6f, COL_ROUTE_CORE);
        drawRouteLayer(0.9f, COL_ROUTE_SHN);

        // 3. Red/white camera pin dot directly on the 2D road ahead
        if ((data.leftCamCount > 0 || data.camIcon >= 0) && data.cameraDist > 0 && data.cameraDist <= 600) {
            float aheadM = 24.0f + (min((int32_t)500, data.cameraDist) / 500.0f) * 115.0f;
            int px, py;
            project2D(0.0f, aheadM, w, mapH, px, py);
            int sy = py - yOff;
            if (sy >= -10 && sy <= bandH + 10) {
                spr.fillCircle(px, sy, 7, COL_WHITE);
                spr.fillCircle(px, sy, 5, COL_ARROW_RED);
                spr.fillCircle(px, sy, 2, COL_WHITE);
            }
        }

        // 4. Red & white 2D navigation chevron arrow at bottom-center
        drawRedNavArrow(spr, w / 2, mapH - 34, yOff);

        // 5. Top-left: LARGE 2x2 supersampled GOFA speed-limit sign IN-SPRITE (zero flicker!)
        if (data.speedLimit > 0) {
            int lcx = 36, lcy = 36 - yOff;
            if (lcy + 32 >= 0 && lcy - 32 <= bandH) {
                int iconId = speedLimitToGofaIcon(data.speedLimit);
                spr.fillCircle(lcx, lcy + 2, 28, 0x0000);
                if (iconId >= 0) {
                    gofaDrawIconSprite(spr, iconId, lcx, lcy, 56, COL_BG);
                } else {
                    spr.fillCircle(lcx, lcy, 28, COL_RED);
                    spr.fillCircle(lcx, lcy, 22, COL_WHITE);
                    spr.setTextDatum(MC_DATUM);
                    spr.setTextColor(COL_INK, COL_WHITE);
                    char lmBuf[8];
                    snprintf(lmBuf, sizeof(lmBuf), "%u", (unsigned)data.speedLimit);
                    uint8_t lmFont = (data.speedLimit >= 100) ? 2 : 4;
                    spr.drawString(lmBuf, lcx, lcy + 1, lmFont);
                }
            }
        }

        // Compact dark speed pill right below speed-limit sign (IN-SPRITE)
        bool overSpd = (data.speedLimit > 0 && spdInt > (int32_t)data.speedLimit);
        int spY = ((data.speedLimit > 0) ? 70 : 12) - yOff;
        int spW = 54, spH = 22, spX = 9;
        if (spY + spH >= 0 && spY <= bandH) {
            uint16_t spBg = overSpd ? COL_RED : COL_PILL_BG;
            spr.fillRoundRect(spX, spY, spW, spH, 7, spBg);
            spr.drawRoundRect(spX, spY, spW, spH, 7, overSpd ? COL_WHITE : COL_PILL_BD);
            spr.setTextDatum(MC_DATUM);
            spr.setTextColor(COL_WHITE, spBg);
            char spBuf[16];
            snprintf(spBuf, sizeof(spBuf), "%ld km", (long)spdInt);
            spr.drawString(spBuf, spX + spW / 2, spY + spH / 2, 1);
        }

        // 6. Top-right floating GOFA camera/warning icon stack IN-SPRITE (ZERO flicker!)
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
                    spr.setTextColor(COL_WHITE, COL_PILL_BG);
                    spr.drawString(dStr, cx, cy + 21 - yOff, 1);
                }
            }
            cy += (dists[i] > 0) ? 56 : 44;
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
            scrollPhase = fmodf(scrollPhase + (smoothSpd * 0.65f) * dt, 1040.0f);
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
