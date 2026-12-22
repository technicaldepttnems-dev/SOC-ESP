// ============================================================================
// hud_ui.h — Luxury Automotive Cockpit UI Engine for ESP32-2432S028 (CYD 2.8")
// Widgets:
//   1. Smooth Automotive Speedometer Arc Gauge (multi-stop RGB565 gradient)
//   2. Hero Next-Turn Vector Arrow & Distance Countdown + Progress Bar
//   3. Ultra-Smooth Rotating Digital Compass Rose (shortest-angle interpolation)
//   4. Glass-Style Status Bar (BLE, Wi-Fi, GPS, Clock, Touch Settings button)
// ============================================================================
#pragma once
#include <Arduino.h>
#include <TFT_eSPI.h>
#include <math.h>

// Palette definition (RGB565)
struct HudTheme {
    const char* name;
    uint16_t bg;
    uint16_t surface;
    uint16_t surfaceAlt;
    uint16_t border;
    uint16_t primary;      // Electric accent
    uint16_t secondary;    // Speed arc / go
    uint16_t warning;      // Amber alert
    uint16_t danger;       // North needle / alert
    uint16_t textMain;
    uint16_t textMuted;
};

static const HudTheme HUD_THEMES[4] = {
    // 0: Obsidian Cyan (Luxury OLED Cockpit)
    { "Cyan",    0x0042, 0x08A4, 0x10E6, 0x19B0, 0x269D, 0x0DE0, 0xFCE0, 0xF9C9, 0xFFFF, 0x84B4 },
    // 1: Emerald Moto (Performance Green)
    { "Emerald", 0x0041, 0x08C3, 0x1125, 0x1A68, 0x16B2, 0x269D, 0xFD20, 0xF9C9, 0xFFFF, 0x8DF4 },
    // 2: Amber Night (Anti-Glare Driving)
    { "Amber",   0x0800, 0x1061, 0x18A2, 0x4200, 0xFD40, 0xFEA0, 0xFB20, 0xF8C6, 0xFFF2, 0xA448 },
    // 3: Daylight Pro (High-Contrast Sunlit)
    { "Day",     0xEF7D, 0xFFFF, 0xE73C, 0xC618, 0x03B3, 0x04E8, 0xE460, 0xD8A4, 0x0862, 0x52AA }
};

struct HudData {
    uint8_t  maneuver = 0;       // 0..9
    int32_t  distValue = 0;      // e.g. 450
    String   distUnit = "m";
    float    distProgress = 0.0f; // 0..1
    float    speed = 0.0f;
    String   speedUnit = "km/h";
    float    headingDeg = 0.0f;  // Target heading from GPS
    float    bearingDeg = -1.0f; // Destination bearing (-1 hidden)
    String   street = "San sang dan duong";
    String   eta = "--:--";
    String   remain = "--";
    bool     gpsLive = false;
    String   clockText = "--:--";
};

class HudUiRenderer {
public:
    float smoothSpeed = 0.0f;
    float smoothHeading = 0.0f;
    float smoothProgress = 0.0f;

    static float shortestAngleDelta(float fromDeg, float toDeg) {
        float diff = fmodf(toDeg - fromDeg + 540.0f, 360.0f) - 180.0f;
        return diff;
    }

    void updateSmoothing(const HudData& data, float dtSec) {
        float kSpeed = constrain(dtSec * 6.5f, 0.0f, 1.0f);
        float kComp  = constrain(dtSec * 8.0f, 0.0f, 1.0f);
        smoothSpeed += (data.speed - smoothSpeed) * kSpeed;
        smoothHeading += shortestAngleDelta(smoothHeading, data.headingDeg) * kComp;
        if (smoothHeading < 0.0f) smoothHeading += 360.0f;
        if (smoothHeading >= 360.0f) smoothHeading -= 360.0f;
        smoothProgress += (constrain(data.distProgress, 0.0f, 1.0f) - smoothProgress) * kSpeed;
    }

    static const char* cardinalFor(float deg) {
        static const char* DIRS[8] = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        int idx = ((int)roundf(deg / 45.0f)) & 7;
        return DIRS[idx];
    }

    static uint16_t lerp565(uint16_t c1, uint16_t c2, float t) {
        t = constrain(t, 0.0f, 1.0f);
        int r1 = (c1 >> 11) & 0x1F, g1 = (c1 >> 5) & 0x3F, b1 = c1 & 0x1F;
        int r2 = (c2 >> 11) & 0x1F, g2 = (c2 >> 5) & 0x3F, b2 = c2 & 0x1F;
        int r = r1 + (int)((r2 - r1) * t);
        int g = g1 + (int)((g2 - g1) * t);
        int b = b1 + (int)((b2 - b1) * t);
        return (uint16_t)((r << 11) | (g << 5) | b);
    }

    void drawStatusBar(TFT_eSprite& spr, int w, const HudTheme& th,
                       bool bleConn, bool wifiConn, bool gpsLive, const String& clockTxt) {
        spr.fillRect(0, 0, w, 26, th.surface);
        spr.drawFastHLine(0, 26, w, th.border);

        // Connection status pills (left)
        int x = 8;
        spr.fillCircle(x + 4, 13, 3, bleConn ? th.primary : th.textMuted);
        spr.setTextDatum(ML_DATUM);
        spr.setTextColor(bleConn ? th.primary : th.textMuted, th.surface);
        spr.drawString("BLE", x + 11, 13, 1);

        x += 38;
        spr.fillCircle(x + 4, 13, 3, wifiConn ? th.secondary : th.textMuted);
        spr.setTextColor(wifiConn ? th.secondary : th.textMuted, th.surface);
        spr.drawString("WF", x + 11, 13, 1);

        x += 32;
        spr.fillCircle(x + 4, 13, 3, gpsLive ? th.secondary : th.warning);
        spr.setTextColor(gpsLive ? th.secondary : th.warning, th.surface);
        spr.drawString("GPS", x + 11, 13, 1);

        // Center clock
        spr.setTextDatum(MC_DATUM);
        spr.setTextColor(th.textMain, th.surface);
        spr.drawString(clockTxt, w / 2 + 12, 13, 2);

        // Touch Settings Gear badge (top-right hit area: x > w-42, y < 32)
        int gx = w - 21;
        spr.fillRoundRect(w - 36, 4, 30, 18, 5, th.surfaceAlt);
        spr.drawRoundRect(w - 36, 4, 30, 18, 5, th.border);
        spr.drawCircle(gx, 13, 4, th.primary);
        spr.fillCircle(gx, 13, 1, th.textMain);
        for (int a = 0; a < 360; a += 60) {
            float rad = a * DEG_TO_RAD;
            spr.drawPixel(gx + (int)(cosf(rad) * 6), 13 + (int)(sinf(rad) * 6), th.primary);
        }
    }

    // Thick vector maneuver arrow inside box centered at (cx, cy), size r
    void drawManeuverArrow(TFT_eSprite& spr, int cx, int cy, int r, uint8_t m, uint16_t color, uint16_t bg) {
        int s = r;
        auto thickLine = [&](int x0, int y0, int x1, int y1, int w) {
            spr.drawWideLine(x0, y0, x1, y1, w, color, bg);
        };
        auto arrowHead = [&](int tx, int ty, float angleDeg, int len) {
            float a1 = (angleDeg + 145.0f) * DEG_TO_RAD;
            float a2 = (angleDeg - 145.0f) * DEG_TO_RAD;
            int x1 = tx + (int)(cosf(a1) * len);
            int y1 = ty + (int)(sinf(a1) * len);
            int x2 = tx + (int)(cosf(a2) * len);
            int y2 = ty + (int)(sinf(a2) * len);
            spr.fillTriangle(tx, ty, x1, y1, x2, y2, color);
        };

        switch (m) {
            case 0: // STRAIGHT
                thickLine(cx, cy + s, cx, cy - s + 6, 7);
                arrowHead(cx, cy - s, -90, 15);
                break;
            case 1: // SLIGHT LEFT
                thickLine(cx + 6, cy + s, cx + 6, cy, 7);
                thickLine(cx + 6, cy, cx - s + 8, cy - s + 8, 7);
                arrowHead(cx - s + 4, cy - s + 4, -135, 14);
                break;
            case 2: // LEFT
                thickLine(cx + 8, cy + s, cx + 8, cy - 6, 7);
                thickLine(cx + 8, cy - 6, cx - s + 10, cy - 6, 7);
                arrowHead(cx - s + 2, cy - 6, 180, 15);
                break;
            case 3: // SHARP LEFT
                thickLine(cx + 10, cy + s, cx + 10, cy - 10, 7);
                thickLine(cx + 10, cy - 10, cx - s + 8, cy + 8, 7);
                arrowHead(cx - s + 4, cy + 12, 135, 14);
                break;
            case 4: // SLIGHT RIGHT
                thickLine(cx - 6, cy + s, cx - 6, cy, 7);
                thickLine(cx - 6, cy, cx + s - 8, cy - s + 8, 7);
                arrowHead(cx + s - 4, cy - s + 4, -45, 14);
                break;
            case 5: // RIGHT
                thickLine(cx - 8, cy + s, cx - 8, cy - 6, 7);
                thickLine(cx - 8, cy - 6, cx + s - 10, cy - 6, 7);
                arrowHead(cx + s - 2, cy - 6, 0, 15);
                break;
            case 6: // SHARP RIGHT
                thickLine(cx - 10, cy + s, cx - 10, cy - 10, 7);
                thickLine(cx - 10, cy - 10, cx + s - 8, cy + 8, 7);
                arrowHead(cx + s - 4, cy + 12, 45, 14);
                break;
            case 7: // U-TURN
                thickLine(cx + 10, cy + s, cx + 10, cy - 6, 6);
                spr.drawSmoothArc(cx, cy - 6, 11, 6, 90, 270, color, bg, true);
                thickLine(cx - 10, cy - 6, cx - 10, cy + 10, 6);
                arrowHead(cx - 10, cy + 16, 90, 13);
                break;
            case 8: // ROUNDABOUT
                thickLine(cx, cy + s, cx, cy + 10, 6);
                spr.drawSmoothArc(cx, cy - 2, 12, 7, 0, 360, color, bg, true);
                thickLine(cx + 9, cy - 9, cx + s - 4, cy - s + 4, 6);
                arrowHead(cx + s - 2, cy - s + 2, -45, 12);
                break;
            case 9: // ARRIVE
                spr.fillCircle(cx, cy - 6, 14, color);
                spr.fillCircle(cx, cy - 6, 6, bg);
                spr.fillTriangle(cx - 11, cy + 1, cx + 11, cy + 1, cx, cy + s, color);
                break;
        }
    }

    // Smooth automotive Speedometer Arc Gauge (TFT_eSPI: 0° = 6h, clockwise)
    void drawSpeedGauge(TFT_eSprite& spr, int cx, int cy, int outerR,
                        const HudData& data, const HudTheme& th) {
        const float startA = 50.0f;
        const float sweepA = 260.0f;
        float maxSpd = (data.speedUnit == "mph") ? 90.0f : 140.0f;
        float frac = constrain(smoothSpeed / maxSpd, 0.0f, 1.0f);

        // Background track arc (50° bottom-left -> 180° top -> 310° bottom-right)
        spr.drawSmoothArc(cx, cy, outerR, outerR - 8, (uint32_t)startA, (uint32_t)(startA + sweepA), th.surfaceAlt, th.surface, true);

        // Tick marks (standard math angle: 0° = 3h -> offset +90° from TFT_eSPI 6h)
        for (int i = 0; i <= 10; i++) {
            float a = (startA + (sweepA * i / 10.0f) + 90.0f) * DEG_TO_RAD;
            int rIn = outerR - ((i % 2 == 0) ? 16 : 12);
            int rOut = outerR - 9;
            spr.drawLine(cx + (int)(cosf(a) * rIn), cy + (int)(sinf(a) * rIn),
                         cx + (int)(cosf(a) * rOut), cy + (int)(sinf(a) * rOut),
                         (i % 2 == 0) ? th.textMuted : th.border);
        }

        // Dynamic multi-stop progress arc
        int activeSteps = (int)(frac * 26.0f);
        for (int i = 0; i < activeSteps; i++) {
            float t = (float)i / 26.0f;
            uint32_t a0 = (uint32_t)(startA + t * sweepA);
            uint32_t a1 = (uint32_t)(startA + ((float)(i + 1) / 26.0f) * sweepA + 1.0f);
            uint16_t c = (t < 0.55f) ? lerp565(th.primary, th.secondary, t / 0.55f)
                                     : lerp565(th.secondary, th.warning, (t - 0.55f) / 0.45f);
            spr.drawSmoothArc(cx, cy, outerR, outerR - 8, a0, min(a1, 359U), c, th.surface, false);
        }

        // Big crisp numeric speed readout
        char spdBuf[12];
        snprintf(spdBuf, sizeof(spdBuf), "%d", (int)roundf(smoothSpeed));
        spr.setTextDatum(MC_DATUM);
        spr.setTextColor(th.textMain, th.surface);
        spr.drawString(spdBuf, cx, cy - 2, 6);
        spr.setTextColor(th.primary, th.surface);
        spr.drawString(data.speedUnit, cx, cy + 28, 1);
    }

    // Ultra-smooth rotating Digital Compass Rose
    void drawCompassWidget(TFT_eSprite& spr, int cx, int cy, int r,
                           const HudData& data, const HudTheme& th) {
        // Outer bezel ring
        spr.fillCircle(cx, cy, r + 2, th.surfaceAlt);
        spr.drawCircle(cx, cy, r + 2, th.border);
        spr.fillCircle(cx, cy, r - 1, th.bg);

        // Rotating 36 tick dial
        for (int deg = 0; deg < 360; deg += 15) {
            float screenA = (deg - smoothHeading - 90.0f) * DEG_TO_RAD;
            bool major = (deg % 90 == 0);
            bool mid   = (deg % 45 == 0);
            int rOut = r - 3;
            int rIn = major ? (r - 10) : (mid ? (r - 7) : (r - 5));
            uint16_t col = (deg == 0) ? th.danger : (major ? th.textMain : th.border);
            spr.drawLine(cx + (int)(cosf(screenA) * rIn), cy + (int)(sinf(screenA) * rIn),
                         cx + (int)(cosf(screenA) * rOut), cy + (int)(sinf(screenA) * rOut), col);
        }

        // Rotating N/E/S/W labels
        const char* labels[4] = {"N", "E", "S", "W"};
        for (int i = 0; i < 4; i++) {
            float screenA = (i * 90.0f - smoothHeading - 90.0f) * DEG_TO_RAD;
            int lx = cx + (int)(cosf(screenA) * (r - 17));
            int ly = cy + (int)(sinf(screenA) * (r - 17));
            spr.setTextDatum(MC_DATUM);
            spr.setTextColor((i == 0) ? th.danger : th.textMuted, th.bg);
            spr.drawString(labels[i], lx, ly, 1);
        }

        // Optional destination bearing pip (diamond on bezel)
        if (data.bearingDeg >= 0.0f) {
            float ba = (data.bearingDeg - smoothHeading - 90.0f) * DEG_TO_RAD;
            int bx = cx + (int)(cosf(ba) * (r - 1));
            int by = cy + (int)(sinf(ba) * (r - 1));
            spr.fillCircle(bx, by, 4, th.primary);
            spr.drawCircle(bx, by, 4, th.textMain);
        }

        // Fixed forward lubber marker at top
        spr.fillTriangle(cx, cy - r - 4, cx - 4, cy - r + 3, cx + 4, cy - r + 3, th.primary);

        // Smooth inner needle pointing North relative to heading
        float na = (-smoothHeading - 90.0f) * DEG_TO_RAD;
        int nx = cx + (int)(cosf(na) * (r - 22));
        int ny = cy + (int)(sinf(na) * (r - 22));
        int sx = cx - (int)(cosf(na) * (r - 26));
        int sy = cy - (int)(sinf(na) * (r - 26));
        int px = (int)(-sinf(na) * 4);
        int py = (int)(cosf(na) * 4);
        spr.fillTriangle(nx, ny, cx + px, cy + py, cx - px, cy - py, th.danger);
        spr.fillTriangle(sx, sy, cx + px, cy + py, cx - px, cy - py, th.textMuted);
        spr.fillCircle(cx, cy, 4, th.surface);
        spr.drawCircle(cx, cy, 4, th.textMain);

        // Crisp degree + cardinal pill below center
        char hBuf[16];
        snprintf(hBuf, sizeof(hBuf), "%s %03d", cardinalFor(smoothHeading), (int)roundf(smoothHeading) % 360);
        spr.fillRoundRect(cx - 28, cy + r - 12, 56, 15, 6, th.surfaceAlt);
        spr.drawRoundRect(cx - 28, cy + r - 12, 56, 15, 6, th.border);
        spr.setTextDatum(MC_DATUM);
        spr.setTextColor(th.primary, th.surfaceAlt);
        spr.drawString(hBuf, cx, cy + r - 4, 1);
    }

    void renderHud(TFT_eSprite& spr, int w, int h, const HudData& data,
                   uint8_t themeIdx, bool bleConn, bool wifiConn) {
        const HudTheme& th = HUD_THEMES[themeIdx % 4];
        spr.fillSprite(th.bg);
        drawStatusBar(spr, w, th, bleConn, wifiConn, data.gpsLive, data.clockText);

        bool landscape = (w > h);
        if (landscape) {
            // === LANDSCAPE 320x240 LUXURY COCKPIT ===
            // Top Hero Next-Turn Card
            spr.fillRoundRect(8, 32, w - 16, 76, 12, th.surface);
            spr.drawRoundRect(8, 32, w - 16, 76, 12, th.border);

            // Glowing maneuver icon well
            spr.fillRoundRect(16, 40, 60, 60, 10, th.surfaceAlt);
            spr.drawRoundRect(16, 40, 60, 60, 10, th.primary);
            drawManeuverArrow(spr, 46, 70, 22, data.maneuver, th.primary, th.surfaceAlt);

            // Distance hero readout
            char dBuf[20];
            snprintf(dBuf, sizeof(dBuf), "%ld %s", (long)data.distValue, data.distUnit.c_str());
            spr.setTextDatum(TL_DATUM);
            spr.setTextColor(th.textMain, th.surface);
            spr.drawString(dBuf, 88, 38, 4);

            // Street name truncated cleanly
            String st = data.street.length() > 24 ? data.street.substring(0, 23) + "~" : data.street;
            spr.setTextColor(th.textMuted, th.surface);
            spr.drawString(st, 88, 69, 2);

            // Turn countdown progress bar
            int barX = 88, barY = 92, barW = w - 108;
            spr.fillRoundRect(barX, barY, barW, 6, 3, th.surfaceAlt);
            int fillW = (int)(barW * smoothProgress);
            if (fillW > 2) spr.fillRoundRect(barX, barY, fillW, 6, 3, th.primary);

            // Bottom-left Speedometer card (160x120)
            spr.fillRoundRect(8, 114, 152, 118, 12, th.surface);
            spr.drawRoundRect(8, 114, 152, 118, 12, th.border);
            drawSpeedGauge(spr, 84, 174, 52, data, th);

            // Bottom-right Compass & ETA card
            spr.fillRoundRect(166, 114, w - 174, 118, 12, th.surface);
            spr.drawRoundRect(166, 114, w - 174, 118, 12, th.border);
            drawCompassWidget(spr, 239, 162, 40, data, th);

            // ETA footer strip inside right card
            spr.setTextDatum(ML_DATUM);
            spr.setTextColor(th.textMuted, th.surface);
            spr.drawString("ETA", 174, 218, 1);
            spr.setTextColor(th.secondary, th.surface);
            spr.drawString(data.eta, 196, 218, 1);
            spr.setTextDatum(MR_DATUM);
            spr.setTextColor(th.textMain, th.surface);
            spr.drawString(data.remain, w - 14, 218, 1);
        } else {
            // === PORTRAIT 240x320 VERTICAL MOTO HUD ===
            // Top Next-Turn card
            spr.fillRoundRect(8, 32, w - 16, 108, 12, th.surface);
            spr.drawRoundRect(8, 32, w - 16, 108, 12, th.border);
            drawManeuverArrow(spr, 54, 78, 28, data.maneuver, th.primary, th.surface);

            char dBuf[20];
            snprintf(dBuf, sizeof(dBuf), "%ld %s", (long)data.distValue, data.distUnit.c_str());
            spr.setTextDatum(TL_DATUM);
            spr.setTextColor(th.textMain, th.surface);
            spr.drawString(dBuf, 96, 48, 4);
            String st = data.street.length() > 16 ? data.street.substring(0, 15) + "~" : data.street;
            spr.setTextColor(th.textMuted, th.surface);
            spr.drawString(st, 96, 86, 2);

            spr.fillRoundRect(18, 122, w - 36, 7, 3, th.surfaceAlt);
            int fw = (int)((w - 36) * smoothProgress);
            if (fw > 2) spr.fillRoundRect(18, 122, fw, 7, 3, th.primary);

            // Middle dual cards: Speed + Compass
            spr.fillRoundRect(8, 148, 110, 126, 12, th.surface);
            spr.drawRoundRect(8, 148, 110, 126, 12, th.border);
            drawSpeedGauge(spr, 63, 212, 46, data, th);

            spr.fillRoundRect(124, 148, w - 132, 126, 12, th.surface);
            spr.drawRoundRect(124, 148, w - 132, 126, 12, th.border);
            drawCompassWidget(spr, 178, 206, 40, data, th);

            // Bottom ETA bar
            spr.fillRoundRect(8, 282, w - 16, 30, 10, th.surface);
            spr.drawRoundRect(8, 282, w - 16, 30, 10, th.border);
            spr.setTextDatum(ML_DATUM);
            spr.setTextColor(th.secondary, th.surface);
            spr.drawString("ETA " + data.eta, 18, 297, 2);
            spr.setTextDatum(MR_DATUM);
            spr.setTextColor(th.textMain, th.surface);
            spr.drawString(data.remain, w - 18, 297, 2);
        }
    }
};
