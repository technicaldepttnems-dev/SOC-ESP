// ============================================================================
// map_hud_ui.h — Android Auto / Google Maps 2.5D Navigation Mode (uiStyle = 2)
// Pure-BLE rendering (ZERO SD card, ZERO Wi-Fi, ~45KB reusable 8-bit sprite):
//   - Top deep-teal rounded banner: crisp arrow, big distance, shield pill & VN street
//   - Middle 2.5D perspective map canvas: real BLE vector roads (mroad) or clean
//     procedural fallback, bold royal-blue route ribbon (mpath), floating speed pill,
//     shield callout, vehicle avatar, and compact GOFA speed-limit/camera badges
//   - Bottom frosted light summary bar: X button + remaining distance / ETA clock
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
    // Android Auto / Google Maps pastel palette (RGB565)
    static constexpr uint16_t COL_LAND       = 0xDF3B; // warm muted sage-grey (#DCE6DB)
    static constexpr uint16_t COL_LAND_FAR   = 0xE75C; // lighter horizon land
    static constexpr uint16_t COL_HORIZON    = 0xEF7D; // soft haze band
    static constexpr uint16_t COL_ROAD_CASE  = 0xBDF7; // subtle road border (#B8C2BC)
    static constexpr uint16_t COL_ROAD_FILL  = 0xF7BE; // soft off-white road (#F1F5F2)
    static constexpr uint16_t COL_ROAD_MAIN  = 0xFFBC; // faint warm trunk road
    static constexpr uint16_t COL_ROUTE_EDGE = 0x09CE; // dark navy route border
    static constexpr uint16_t COL_ROUTE_BLUE = 0x22DF; // royal-blue route ribbon (#2563EB)
    static constexpr uint16_t COL_BANNER_BG  = 0x036A; // deep teal-green (#0B6B52)
    static constexpr uint16_t COL_BANNER_BD  = 0x1C6E; // subtle bright teal rim
    static constexpr uint16_t COL_SHIELD_BG  = 0x235B; // blue highway shield pill
    static constexpr uint16_t COL_WHITE      = 0xFFFF;
    static constexpr uint16_t COL_INK        = 0x18E3; // dark charcoal text
    static constexpr uint16_t COL_MUTED      = 0x4A69; // slate muted text
    static constexpr uint16_t COL_BAR_BG     = 0xEF5D; // frosted light bottom bar
    static constexpr uint16_t COL_BAR_BD     = 0xCE79;
    static constexpr uint16_t COL_RED        = 0xD145;
    static constexpr uint16_t COL_CAR_BODY   = 0xF79E;
    static constexpr uint16_t COL_CAR_GLASS  = 0x3A2E;

    bool     needsFullRedraw = true;
    uint8_t  lastManeuver    = 255;
    int32_t  lastDist        = -1;
    String   lastDistUnit    = "";
    String   lastStreetVn    = "";
    String   lastEta         = "";
    String   lastRemain      = "";
    int32_t  lastSpeed       = -1;
    uint16_t lastLimit       = 0xFFFF;
    uint8_t  lastVehMode     = 255;
    int8_t   lastCamIcon     = -1;
    int32_t  lastCamDist     = -1;
    uint32_t lastPathSeq     = 0xFFFFFFFFUL;
    uint32_t lastRoadSeq     = 0xFFFFFFFFUL;
    float    scrollPhase     = 0.0f;
    unsigned long lastAnimMs = 0;

    void invalidate() {
        needsFullRedraw = true;
        lastManeuver = 255;
        lastDist = -1;
        lastStreetVn = "";
        lastEta = "";
        lastRemain = "";
        lastSpeed = -1;
        lastLimit = 0xFFFF;
        lastVehMode = 255;
        lastCamIcon = -1;
        lastPathSeq = 0xFFFFFFFFUL;
        lastRoadSeq = 0xFFFFFFFFUL;
    }

    // Extracts highway/provincial shield token (e.g. "QL52", "DT601", "CT01") if present.
    static String extractShield(const String& raw) {
        String s = raw;
        s.toUpperCase();
        const char* prefixes[] = {"QL", "CT", "TL", "AH", "DT"};
        for (int p = 0; p < 5; p++) {
            int idx = s.indexOf(prefixes[p]);
            if (idx >= 0) {
                int j = idx + 2;
                while (j < (int)s.length() && (s[j] == ' ' || s[j] == '-')) j++;
                String num = "";
                while (j < (int)s.length() && isDigit((unsigned char)s[j]) && num.length() < 3) {
                    num += s[j++];
                }
                if (num.length() > 0) {
                    if (j < (int)s.length() && isAlpha((unsigned char)s[j])) {
                        num += s[j];
                    }
                    return String(prefixes[p]) + num;
                }
            }
        }
        return "";
    }

    static void drawTurnArrow(TFT_eSPI& tft, uint8_t m, int cx, int cy, uint16_t col) {
        // Thick crisp vector arrow scaled cleanly to ~32x34 px
        auto thickLine = [&](int x0, int y0, int x1, int y1, int r) {
            int dx = abs(x1 - x0), dy = abs(y1 - y0);
            int steps = max(dx, dy);
            if (steps == 0) { tft.fillCircle(x0, y0, r, col); return; }
            for (int i = 0; i <= steps; i++) {
                int px = x0 + ((x1 - x0) * i) / steps;
                int py = y0 + ((y1 - y0) * i) / steps;
                tft.fillCircle(px, py, r, col);
            }
        };
        if (m == 1 || m == 2 || m == 3) {
            // Left turns (slight/left/sharp)
            thickLine(cx + 4, cy + 14, cx + 4, cy + 1, 2);
            thickLine(cx + 4, cy + 1, cx - 2, cy - 5, 2);
            thickLine(cx - 2, cy - 5, cx - 10, cy - 5, 2);
            tft.fillTriangle(cx - 15, cy - 5, cx - 6, cy - 12, cx - 6, cy + 2, col);
        } else if (m == 4 || m == 5 || m == 6) {
            // Right turns (slight/right/sharp)
            thickLine(cx - 4, cy + 14, cx - 4, cy + 1, 2);
            thickLine(cx - 4, cy + 1, cx + 2, cy - 5, 2);
            thickLine(cx + 2, cy - 5, cx + 10, cy - 5, 2);
            tft.fillTriangle(cx + 15, cy - 5, cx + 6, cy - 12, cx + 6, cy + 2, col);
        } else if (m == 7) {
            // U-turn
            thickLine(cx + 6, cy + 14, cx + 6, cy - 5, 2);
            thickLine(cx + 6, cy - 5, cx - 6, cy - 5, 2);
            thickLine(cx - 6, cy - 5, cx - 6, cy + 6, 2);
            tft.fillTriangle(cx - 6, cy + 14, cx - 12, cy + 4, cx, cy + 4, col);
        } else if (m == 8) {
            // Roundabout
            tft.drawCircle(cx, cy + 2, 7, col);
            tft.drawCircle(cx, cy + 2, 6, col);
            thickLine(cx, cy + 14, cx, cy + 9, 2);
            thickLine(cx + 5, cy - 3, cx + 11, cy - 9, 2);
            tft.fillTriangle(cx + 14, cy - 12, cx + 5, cy - 11, cx + 12, cy - 4, col);
        } else if (m == 9) {
            // Arrive flag/pin
            tft.fillCircle(cx, cy - 2, 8, col);
            tft.fillTriangle(cx - 6, cy + 2, cx + 6, cy + 2, cx, cy + 14, col);
            tft.fillCircle(cx, cy - 2, 3, COL_BANNER_BG);
        } else {
            // Straight ahead
            thickLine(cx, cy + 14, cx, cy - 5, 2);
            tft.fillTriangle(cx, cy - 15, cx - 8, cy - 3, cx + 8, cy - 3, col);
        }
    }

    // Projects local heading-up ground coords (rightM, aheadM) into 2.5D map sprite coords
    static bool project25D(float rightM, float aheadM, int sprW, int sprH, int& outX, int& outY) {
        // Camera sits behind vehicle at (0, -28m), looking forward up to ~190m
        float dz = aheadM + 36.0f;
        if (dz < 12.0f) return false;
        float focal = sprH * 0.92f;
        float scale = focal / dz;
        float sx = sprW * 0.5f + rightM * scale * 1.45f;
        float horizonY = sprH * 0.14f;
        float groundSpan = sprH * 0.78f;
        float sy = horizonY + groundSpan * (36.0f / dz);
        outX = (int)sx;
        outY = (int)sy;
        return (outX >= -60 && outX <= sprW + 60 && outY >= -20 && outY <= sprH + 40);
    }

    static void drawThickSeg(TFT_eSprite& spr, int x0, int y0, int x1, int y1, int halfW, uint16_t col) {
        int dx = abs(x1 - x0), dy = abs(y1 - y0);
        int steps = max(dx, dy);
        if (steps <= 0) {
            spr.fillCircle(x0, y0, halfW, col);
            return;
        }
        int stepInc = max(1, steps / 40);
        for (int i = 0; i <= steps; i += stepInc) {
            int px = x0 + ((x1 - x0) * i) / steps;
            int py = y0 + ((y1 - y0) * i) / steps;
            spr.fillCircle(px, py, halfW, col);
        }
        spr.fillCircle(x1, y1, halfW, col);
    }

    static void drawVehicleAvatar(TFT_eSprite& spr, int cx, int cy, uint8_t vehMode) {
        // Soft drop shadow
        spr.fillEllipse(cx, cy + 7, 10, 4, 0x9CB2);
        if (vehMode == 1) {
            // Top-down car matching photo style
            spr.fillRoundRect(cx - 8, cy - 11, 16, 22, 5, 0x6B4D);
            spr.fillRoundRect(cx - 7, cy - 10, 14, 20, 4, COL_CAR_BODY);
            spr.fillRoundRect(cx - 5, cy - 5, 10, 6, 2, COL_CAR_GLASS);
            spr.fillRoundRect(cx - 5, cy + 3, 10, 4, 1, COL_CAR_GLASS);
            spr.fillRect(cx - 5, cy - 10, 3, 2, 0xFFE0);
            spr.fillRect(cx + 2, cy - 10, 3, 2, 0xFFE0);
        } else {
            // Crisp scooter/moto puck with royal-blue directional dart
            spr.fillCircle(cx, cy, 11, 0x9CB2);
            spr.fillCircle(cx, cy, 10, COL_WHITE);
            spr.fillTriangle(cx, cy - 7, cx + 6, cy + 5, cx, cy + 2, COL_ROUTE_BLUE);
            spr.fillTriangle(cx, cy - 7, cx - 6, cy + 5, cx, cy + 2, COL_ROUTE_BLUE);
        }
    }

    void drawBanner(TFT_eSPI& tft, int w, int banH, const HudData& data) {
        tft.fillRect(0, 0, w, banH + 6, COL_HORIZON);
        int bx = 8, by = 5, bw = w - 16, bh = banH - 4;
        tft.fillRoundRect(bx, by, bw, bh, 10, COL_BANNER_BG);
        tft.drawRoundRect(bx, by, bw, bh, 10, COL_BANNER_BD);

        // Left: big white turn arrow
        drawTurnArrow(tft, data.maneuver, bx + 28, by + bh / 2, COL_WHITE);

        // Right top: bold distance (e.g. "140 m")
        String distText = (data.distValue > 0)
            ? (String(data.distValue) + " " + (data.distUnit.length() > 0 ? data.distUnit : "m"))
            : "Đi thẳng";
        tft.setTextDatum(TL_DATUM);
        tft.setTextColor(COL_WHITE, COL_BANNER_BG);
        if (data.distValue > 0) {
            tft.drawString(distText, bx + 56, by + 6, 4);
        } else {
            vnDrawText(tft, bx + 56, by + 20, bx + 54, bx + bw - 8, distText, COL_WHITE, COL_BANNER_BG);
        }

        // Right bottom: optional outlined highway shield pill + VN street name
        String street = (data.streetVn.length() > 0) ? data.streetVn : data.street;
        if (street.length() == 0) street = "Đang chờ lộ trình...";
        String shield = extractShield(street);
        int textX = bx + 56;
        if (shield.length() > 0) {
            int sw = max(36, (int)shield.length() * 8 + 10);
            int sy = by + bh - 22;
            tft.fillRoundRect(textX, sy, sw, 16, 4, COL_BANNER_BG);
            tft.drawRoundRect(textX, sy, sw, 16, 4, 0x9F1C);
            tft.setTextDatum(MC_DATUM);
            tft.setTextColor(COL_WHITE, COL_BANNER_BG);
            tft.drawString(shield, textX + sw / 2, sy + 8, 1);
            textX += sw + 6;
        }
        vnDrawText(tft, textX, by + bh - 10, textX, bx + bw - 8, street, 0xE7FF, COL_BANNER_BG);
    }

    void drawBottomBar(TFT_eSPI& tft, int w, int h, int barY, const HudData& data) {
        tft.fillRect(0, barY, w, h - barY, COL_LAND);
        int bx = 8, by = barY + 2, bw = w - 16, bh = h - barY - 6;
        tft.fillRoundRect(bx, by, bw, bh, 9, COL_BAR_BG);
        tft.drawRoundRect(bx, by, bw, bh, 9, COL_BAR_BD);

        // Left X icon (tap to return to REPINAV / Settings)
        int xc = bx + 18, yc = by + bh / 2;
        tft.drawLine(xc - 5, yc - 5, xc + 5, yc + 5, COL_INK);
        tft.drawLine(xc - 4, yc - 5, xc + 6, yc + 5, COL_INK);
        tft.drawLine(xc + 5, yc - 5, xc - 5, yc + 5, COL_INK);
        tft.drawLine(xc + 4, yc - 5, xc - 6, yc + 5, COL_INK);

        // ETA summary line: "4.2 km  ·  15:22"
        String rm = (data.remain.length() > 0 && data.remain != "--") ? data.remain : "-- km";
        String et = (data.eta.length() > 0 && data.eta != "--:--") ? data.eta : (data.clockText.length() > 0 ? data.clockText : "--:--");
        String summary = rm + "   •   " + et;
        tft.setTextDatum(MC_DATUM);
        tft.setTextColor(COL_INK, COL_BAR_BG);
        tft.drawString(summary, bx + bw / 2 + 10, by + bh / 2, 2);
    }

    void drawMapViewport(TFT_eSprite& spr, int w, int mapH, const HudData& data, float smoothSpd, int32_t spdInt) {
        // 1. Soft pastel horizon + warm Google Maps sage land
        int hzY = mapH / 7;
        spr.fillRect(0, 0, w, hzY, COL_HORIZON);
        spr.fillRect(0, hzY, w, hzY, COL_LAND_FAR);
        spr.fillRect(0, hzY * 2, w, mapH - hzY * 2, COL_LAND);

        // 2. Real BLE OSM vector roads (`mroad`) OR subtle procedural cross-roads fallback
        if (data.mapRoadCount > 0) {
            // Pass A: casings
            for (uint8_t i = 0; i < data.mapRoadCount; i++) {
                const auto& seg = data.mapRoads[i];
                int x0, y0, x1, y1;
                if (!project25D(seg.x0 * 2.0f, seg.y0 * 2.0f, w, mapH, x0, y0)) continue;
                if (!project25D(seg.x1 * 2.0f, seg.y1 * 2.0f, w, mapH, x1, y1)) continue;
                int hw = (seg.cls <= 1) ? 4 : ((seg.cls == 2) ? 3 : 2);
                drawThickSeg(spr, x0, y0, x1, y1, hw + 1, COL_ROAD_CASE);
            }
            // Pass B: clean fills
            for (uint8_t i = 0; i < data.mapRoadCount; i++) {
                const auto& seg = data.mapRoads[i];
                int x0, y0, x1, y1;
                if (!project25D(seg.x0 * 2.0f, seg.y0 * 2.0f, w, mapH, x0, y0)) continue;
                if (!project25D(seg.x1 * 2.0f, seg.y1 * 2.0f, w, mapH, x1, y1)) continue;
                int hw = (seg.cls <= 1) ? 3 : ((seg.cls == 2) ? 2 : 1);
                uint16_t fill = (seg.cls == 0) ? COL_ROAD_MAIN : COL_ROAD_FILL;
                drawThickSeg(spr, x0, y0, x1, y1, hw, fill);
            }
        } else {
            // Subtle clean procedural 2.5D city grid so standalone Google Maps sync still looks rich
            for (int lane = -2; lane <= 2; lane++) {
                if (lane == 0) continue;
                int x0, y0, x1, y1;
                if (project25D(lane * 36.0f, -10.0f, w, mapH, x0, y0) &&
                    project25D(lane * 36.0f, 180.0f, w, mapH, x1, y1)) {
                    drawThickSeg(spr, x0, y0, x1, y1, 2, COL_ROAD_CASE);
                    drawThickSeg(spr, x0, y0, x1, y1, 1, COL_ROAD_FILL);
                }
            }
            for (int row = 0; row < 4; row++) {
                float ahead = fmodf(row * 45.0f + (180.0f - scrollPhase), 180.0f) - 10.0f;
                int x0, y0, x1, y1;
                if (project25D(-110.0f, ahead, w, mapH, x0, y0) &&
                    project25D(110.0f, ahead, w, mapH, x1, y1)) {
                    drawThickSeg(spr, x0, y0, x1, y1, 2, COL_ROAD_CASE);
                    drawThickSeg(spr, x0, y0, x1, y1, 1, COL_ROAD_FILL);
                }
            }
            // Main central avenue
            int ax0, ay0, ax1, ay1;
            if (project25D(0.0f, -15.0f, w, mapH, ax0, ay0) &&
                project25D(0.0f, 190.0f, w, mapH, ax1, ay1)) {
                drawThickSeg(spr, ax0, ay0, ax1, ay1, 8, COL_ROAD_CASE);
                drawThickSeg(spr, ax0, ay0, ax1, ay1, 6, COL_ROAD_FILL);
            }
        }

        // 3. Bold royal-blue route ribbon (`mpath` projected in 2.5D perspective!)
        if (data.miniPathCount >= 2) {
            for (uint8_t i = 0; i + 1 < data.miniPathCount; i++) {
                float rx0 = data.miniPathX[i] * 4.5f;
                float ry0 = -data.miniPathY[i] * 4.5f;
                float rx1 = data.miniPathX[i + 1] * 4.5f;
                float ry1 = -data.miniPathY[i + 1] * 4.5f;
                int x0, y0, x1, y1;
                if (!project25D(rx0, ry0, w, mapH, x0, y0)) continue;
                if (!project25D(rx1, ry1, w, mapH, x1, y1)) continue;
                drawThickSeg(spr, x0, y0, x1, y1, 5, COL_ROUTE_EDGE);
            }
            for (uint8_t i = 0; i + 1 < data.miniPathCount; i++) {
                float rx0 = data.miniPathX[i] * 4.5f;
                float ry0 = -data.miniPathY[i] * 4.5f;
                float rx1 = data.miniPathX[i + 1] * 4.5f;
                float ry1 = -data.miniPathY[i + 1] * 4.5f;
                int x0, y0, x1, y1;
                if (!project25D(rx0, ry0, w, mapH, x0, y0)) continue;
                if (!project25D(rx1, ry1, w, mapH, x1, y1)) continue;
                drawThickSeg(spr, x0, y0, x1, y1, 3, COL_ROUTE_BLUE);
            }
        } else {
            // Clean forward route ribbon down the center road
            int x0, y0, x1, y1;
            if (project25D(0.0f, 0.0f, w, mapH, x0, y0) &&
                project25D(0.0f, 175.0f, w, mapH, x1, y1)) {
                drawThickSeg(spr, x0, y0, x1, y1, 5, COL_ROUTE_EDGE);
                drawThickSeg(spr, x0, y0, x1, y1, 3, COL_ROUTE_BLUE);
            }
        }

        // 4. Optional floating blue highway shield callout beside road (matches photo!)
        String shield = extractShield(data.streetVn.length() > 0 ? data.streetVn : data.street);
        if (shield.length() > 0) {
            int sx = w / 2 + 26;
            int sy = mapH / 2 - 8;
            int sw = max(38, (int)shield.length() * 7 + 10);
            spr.fillRoundRect(sx, sy, sw, 18, 5, COL_SHIELD_BG);
            spr.drawRoundRect(sx, sy, sw, 18, 5, COL_WHITE);
            spr.setTextDatum(MC_DATUM);
            spr.setTextColor(COL_WHITE, COL_SHIELD_BG);
            spr.drawString(shield, sx + sw / 2, sy + 9, 1);
        }

        // 5. Vehicle avatar (bottom center)
        int vx = w / 2, vy = mapH - 22;
        drawVehicleAvatar(spr, vx, vy, data.vehicleMode);

        // 6. Floating white circular speed pill (bottom-left, matches photo!)
        bool overSpd = (data.speedLimit > 0 && spdInt > (int32_t)data.speedLimit);
        int scx = 30, scy = mapH - 28;
        spr.fillCircle(scx, scy + 2, 20, 0x9CB2);
        spr.fillCircle(scx, scy, 20, overSpd ? COL_RED : COL_WHITE);
        spr.drawCircle(scx, scy, 20, overSpd ? COL_WHITE : 0xB596);
        spr.setTextDatum(MC_DATUM);
        spr.setTextColor(overSpd ? COL_WHITE : COL_INK);
        char spBuf[8];
        snprintf(spBuf, sizeof(spBuf), "%ld", (long)spdInt);
        spr.drawString(spBuf, scx, scy - 3, 2);
        spr.setTextColor(overSpd ? COL_WHITE : COL_MUTED);
        spr.drawString("km/h", scx, scy + 10, 1);

        // 7. Prominent GOFA speed-limit ring pill on bottom-right (easy glance while riding!)
        if (data.speedLimit > 0) {
            int lcx = w - 32, lcy = mapH - 32;
            spr.fillCircle(lcx, lcy + 2, 26, 0x9CB2);
            spr.fillCircle(lcx, lcy, 26, COL_RED);
            spr.fillCircle(lcx, lcy, 20, COL_WHITE);
            spr.setTextDatum(MC_DATUM);
            spr.setTextColor(COL_INK, COL_WHITE);
            char lmBuf[8];
            snprintf(lmBuf, sizeof(lmBuf), "%u", (unsigned)data.speedLimit);
            uint8_t lmFont = (data.speedLimit >= 100) ? 2 : 4;
            spr.drawString(lmBuf, lcx, lcy + 1, lmFont);
        }
    }

    void render(TFT_eSPI& tft, TFT_eSprite& spr, int w, int h, const HudData& data, float smoothSpd) {
        int banH = (w > h) ? 62 : 70;
        int barH = 34;
        int mapH = h - banH - barH;
        if (mapH < 80) mapH = 80;

        unsigned long now = millis();
        float dt = (lastAnimMs == 0) ? 0.033f : min(0.15f, (now - lastAnimMs) / 1000.0f);
        lastAnimMs = now;
        if (smoothSpd >= 2.0f) {
            scrollPhase = fmodf(scrollPhase + (smoothSpd * 0.65f) * dt, 180.0f);
        }

        int32_t spdInt = (int32_t)lroundf(max(0.0f, smoothSpd));
        String streetNow = (data.streetVn.length() > 0) ? data.streetVn : data.street;

        bool bannerDirty = needsFullRedraw ||
            data.maneuver != lastManeuver ||
            data.distValue != lastDist ||
            data.distUnit != lastDistUnit ||
            streetNow != lastStreetVn;

        bool barDirty = needsFullRedraw ||
            data.eta != lastEta ||
            data.remain != lastRemain;

        if (bannerDirty) {
            drawBanner(tft, w, banH, data);
            lastManeuver = data.maneuver;
            lastDist = data.distValue;
            lastDistUnit = data.distUnit;
            lastStreetVn = streetNow;
        }

        if (barDirty) {
            drawBottomBar(tft, w, h, banH + mapH, data);
            lastEta = data.eta;
            lastRemain = data.remain;
        }

        if (spr.created()) {
            drawMapViewport(spr, w, mapH, data, smoothSpd, spdInt);
            spr.pushSprite(0, banH, 0, 0, w, mapH);
        }

        // Crisp GOFA camera badge overlay (direct 16-bit icon on right edge of map)
        int8_t camId = (data.leftCamCount > 0) ? data.leftCamIcons[0] : data.camIcon;
        if (camId >= 0) {
            gofaDrawIcon(tft, camId, w - 26, banH + 26, 30, COL_LAND);
        }

        needsFullRedraw = false;
        lastSpeed = spdInt;
        lastLimit = data.speedLimit;
        lastVehMode = data.vehicleMode;
        lastCamIcon = camId;
        lastPathSeq = data.miniPathSeq;
        lastRoadSeq = data.mapRoadSeq;
    }
};
