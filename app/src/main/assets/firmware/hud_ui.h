// ============================================================================
// hud_ui.h — Luxury Automotive Cockpit UI Engine for ESP32-2432S028 (CYD 2.8")
// Widgets:
//   1. Hero Next-Turn Vector Arrow & Distance Countdown + Progress Bar
//   2. Vietnamese Road / Traffic Sign & Camera Alert Widget (with live speed)
//   3. Round Red-Ring Max Speed Limit Sign + Overspeed Warning + ETA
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
    uint16_t secondary;    // Safe / go
    uint16_t warning;      // Amber alert
    uint16_t danger;       // Speed limit ring / overspeed
    uint16_t textMain;
    uint16_t textMuted;
};

static const HudTheme HUD_THEMES[4] = {
    // 0: Obsidian Cyan (Luxury OLED Cockpit)
    { "Cyan",    0x0042, 0x08A4, 0x10E6, 0x19B0, 0x269D, 0x0DE0, 0xFCE0, 0xF8A6, 0xFFFF, 0x84B4 },
    // 1: Emerald Moto (Performance Green)
    { "Emerald", 0x0041, 0x08C3, 0x1125, 0x1A68, 0x16B2, 0x269D, 0xFD20, 0xF8A6, 0xFFFF, 0x8DF4 },
    // 2: Amber Night (Anti-Glare Driving)
    { "Amber",   0x0800, 0x1061, 0x18A2, 0x4200, 0xFD40, 0xFEA0, 0xFB20, 0xF8C6, 0xFFF2, 0xA448 },
    // 3: Daylight Pro (High-Contrast Sunlit)
    { "Day",     0xEF7D, 0xFFFF, 0xE73C, 0xC618, 0x03B3, 0x04E8, 0xE460, 0xD8A4, 0x0862, 0x52AA }
};

// Traffic / Road Sign Codes (matching Android app byte-for-byte)
enum RoadSignCode : uint8_t {
    SIGN_NONE            = 0,
    SIGN_SPEED_CAM       = 1,
    SIGN_RED_LIGHT_CAM   = 2,
    SIGN_RESIDENTIAL_IN  = 3,
    SIGN_RESIDENTIAL_OUT = 4,
    SIGN_NO_OVERTAKE     = 5,
    SIGN_END_NO_OVERTAKE = 6,
    SIGN_SHARP_TURN      = 7,
    SIGN_SCHOOL_ZONE     = 8
};

struct HudData {
    uint8_t  maneuver = 0;        // 0..9
    int32_t  distValue = 0;       // e.g. 450
    String   distUnit = "m";
    float    distProgress = 0.0f; // 0..1
    float    speed = 0.0f;
    String   speedUnit = "km/h";
    uint16_t speedLimit = 60;     // Max allowed speed (0 = unknown)
    uint8_t  roadSign = 0;        // RoadSignCode 0..8
    int32_t  signDist = 0;        // Distance to sign/camera in meters (0 = hidden)
    float    headingDeg = 0.0f;
    float    bearingDeg = -1.0f;
    String   street = "San sang dan duong";
    String   eta = "--:--";
    String   remain = "--";
    bool     gpsLive = false;
    String   clockText = "--:--";
};

class HudUiRenderer {
public:
    float smoothSpeed = 0.0f;
    float smoothProgress = 0.0f;

    void updateSmoothing(const HudData& data, float dtSec) {
        float kSpeed = constrain(dtSec * 6.5f, 0.0f, 1.0f);
        smoothSpeed += (data.speed - smoothSpeed) * kSpeed;
        smoothProgress += (constrain(data.distProgress, 0.0f, 1.0f) - smoothProgress) * kSpeed;
    }

    static const char* signLabel(uint8_t sign) {
        switch (sign) {
            case SIGN_SPEED_CAM:       return "CAMERA TOC DO";
            case SIGN_RED_LIGHT_CAM:   return "CAM DEN DO";
            case SIGN_RESIDENTIAL_IN:  return "VAO KHU DAN CU";
            case SIGN_RESIDENTIAL_OUT: return "HET KHU DAN CU";
            case SIGN_NO_OVERTAKE:     return "CAM VUOT";
            case SIGN_END_NO_OVERTAKE: return "HET CAM VUOT";
            case SIGN_SHARP_TURN:      return "KHUC CUA GAP";
            case SIGN_SCHOOL_ZONE:     return "KHU TRUONG HOC";
            default:                   return "KHONG CANH BAO";
        }
    }

    void drawStatusBar(TFT_eSprite& spr, int w, const HudTheme& th,
                       bool bleConn, bool wifiConn, bool gpsLive, const String& clockTxt) {
        spr.fillRect(0, 0, w, 26, th.surface);
        spr.drawFastHLine(0, 26, w, th.border);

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

        spr.setTextDatum(MC_DATUM);
        spr.setTextColor(th.textMain, th.surface);
        spr.drawString(clockTxt, w / 2 + 12, 13, 2);

        // Touch Settings Gear badge (top-right hit area: x > w-48, y < 38)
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

    // Vietnamese Road / Traffic Sign renderer (bottom-left card)
    void drawRoadSignCard(TFT_eSprite& spr, int x, int y, int cw, int ch,
                          const HudData& data, const HudTheme& th) {
        bool hasAlert = (data.roadSign != SIGN_NONE);
        uint16_t borderCol = th.border;
        if (data.roadSign == SIGN_SPEED_CAM || data.roadSign == SIGN_RED_LIGHT_CAM || data.roadSign == SIGN_NO_OVERTAKE) {
            borderCol = th.danger;
        } else if (data.roadSign == SIGN_SHARP_TURN || data.roadSign == SIGN_SCHOOL_ZONE) {
            borderCol = th.warning;
        } else if (hasAlert) {
            borderCol = th.primary;
        }

        spr.fillRoundRect(x, y, cw, ch, 12, th.surface);
        spr.drawRoundRect(x, y, cw, ch, 12, borderCol);

        int cx = x + cw / 2;
        int cy = y + 40;
        const uint16_t WHITE = 0xFFFF;
        const uint16_t BLACK = 0x0000;
        const uint16_t RED   = 0xF800;
        const uint16_t BLUE  = 0x039F;
        const uint16_t AMBER = 0xFFE0;

        switch (data.roadSign) {
            case SIGN_SPEED_CAM: {
                // Blue badge with crisp camera icon
                spr.fillCircle(cx, cy, 27, RED);
                spr.fillCircle(cx, cy, 22, WHITE);
                spr.fillRoundRect(cx - 13, cy - 8, 22, 16, 3, BLACK);
                spr.fillTriangle(cx + 8, cy - 5, cx + 16, cy - 9, cx + 16, cy + 9, BLACK);
                spr.fillTriangle(cx + 8, cy + 5, cx + 16, cy + 9, cx + 8, cy - 5, BLACK);
                spr.fillCircle(cx - 3, cy, 5, th.primary);
                spr.fillCircle(cx - 3, cy, 2, BLACK);
                break;
            }
            case SIGN_RED_LIGHT_CAM: {
                // Traffic light in red circle
                spr.fillCircle(cx, cy, 27, RED);
                spr.fillCircle(cx, cy, 22, WHITE);
                spr.fillRoundRect(cx - 9, cy - 16, 18, 32, 4, BLACK);
                spr.fillCircle(cx, cy - 9, 4, RED);
                spr.fillCircle(cx, cy, 4, AMBER);
                spr.fillCircle(cx, cy + 9, 4, 0x07E0);
                break;
            }
            case SIGN_RESIDENTIAL_IN:
            case SIGN_RESIDENTIAL_OUT: {
                // Blue city skyline sign (with red diagonal slash if END)
                spr.fillRoundRect(cx - 28, cy - 22, 56, 44, 6, BLUE);
                spr.drawRoundRect(cx - 28, cy - 22, 56, 44, 6, WHITE);
                spr.fillRect(cx - 20, cy + 2, 11, 14, WHITE);
                spr.fillTriangle(cx - 22, cy + 2, cx - 14, cy - 8, cx - 7, cy + 2, WHITE);
                spr.fillRect(cx - 4, cy - 6, 12, 22, WHITE);
                spr.fillRect(cx + 10, cy - 13, 11, 29, WHITE);
                if (data.roadSign == SIGN_RESIDENTIAL_OUT) {
                    spr.drawWideLine(cx - 24, cy + 18, cx + 24, cy - 18, 5, RED, BLUE);
                }
                break;
            }
            case SIGN_NO_OVERTAKE: {
                spr.fillCircle(cx, cy, 27, RED);
                spr.fillCircle(cx, cy, 21, WHITE);
                spr.fillRoundRect(cx - 14, cy - 5, 11, 12, 2, RED);
                spr.fillRoundRect(cx + 3, cy - 5, 11, 12, 2, BLACK);
                spr.fillRect(cx - 12, cy - 10, 7, 5, RED);
                spr.fillRect(cx + 5, cy - 10, 7, 5, BLACK);
                break;
            }
            case SIGN_END_NO_OVERTAKE: {
                spr.fillCircle(cx, cy, 27, WHITE);
                spr.drawCircle(cx, cy, 27, BLACK);
                spr.fillRoundRect(cx - 14, cy - 4, 11, 11, 2, 0x7BEF);
                spr.fillRoundRect(cx + 3, cy - 4, 11, 11, 2, 0x7BEF);
                for (int o = -3; o <= 3; o += 3) {
                    spr.drawLine(cx - 17 + o, cy + 17, cx + 17 + o, cy - 17, BLACK);
                }
                break;
            }
            case SIGN_SHARP_TURN: {
                // Yellow warning triangle
                spr.fillTriangle(cx, cy - 26, cx - 28, cy + 22, cx + 28, cy + 22, RED);
                spr.fillTriangle(cx, cy - 17, cx - 21, cy + 18, cx + 21, cy + 18, AMBER);
                spr.drawWideLine(cx - 4, cy + 12, cx - 4, cy - 1, 4, BLACK, AMBER);
                spr.drawWideLine(cx - 4, cy - 1, cx + 8, cy - 1, 4, BLACK, AMBER);
                break;
            }
            case SIGN_SCHOOL_ZONE: {
                spr.fillTriangle(cx, cy - 26, cx - 28, cy + 22, cx + 28, cy + 22, RED);
                spr.fillTriangle(cx, cy - 17, cx - 21, cy + 18, cx + 21, cy + 18, AMBER);
                spr.fillCircle(cx - 5, cy - 2, 4, BLACK);
                spr.fillRect(cx - 8, cy + 3, 6, 9, BLACK);
                spr.fillCircle(cx + 6, cy + 2, 3, BLACK);
                spr.fillRect(cx + 4, cy + 6, 5, 6, BLACK);
                break;
            }
            default: {
                // Safe / No alert shield
                spr.fillCircle(cx, cy, 24, th.surfaceAlt);
                spr.drawCircle(cx, cy, 24, th.secondary);
                spr.drawWideLine(cx - 9, cy + 1, cx - 2, cy + 8, 4, th.secondary, th.surfaceAlt);
                spr.drawWideLine(cx - 2, cy + 8, cx + 10, cy - 7, 4, th.secondary, th.surfaceAlt);
                break;
            }
        }

        // Sign label
        spr.setTextDatum(MC_DATUM);
        spr.setTextColor(hasAlert ? th.textMain : th.secondary, th.surface);
        spr.drawString(signLabel(data.roadSign), cx, y + 78, 1);

        // Distance to sign or live current speed pill at bottom
        char footBuf[28];
        if (hasAlert && data.signDist > 0) {
            snprintf(footBuf, sizeof(footBuf), "CON %ldm  |  %d %s",
                     (long)data.signDist, (int)roundf(smoothSpeed), data.speedUnit.c_str());
        } else {
            snprintf(footBuf, sizeof(footBuf), "%d %s",
                     (int)roundf(smoothSpeed), data.speedUnit.c_str());
        }
        spr.fillRoundRect(x + 10, y + ch - 28, cw - 20, 20, 6, th.surfaceAlt);
        spr.drawRoundRect(x + 10, y + ch - 28, cw - 20, 20, 6, th.border);
        spr.setTextColor(th.primary, th.surfaceAlt);
        spr.drawString(footBuf, cx, y + ch - 18, 1);
    }

    // Round Vietnamese Max Speed Limit Sign (bottom-right card, replaces Compass)
    void drawSpeedLimitCard(TFT_eSprite& spr, int x, int y, int cw, int ch,
                            const HudData& data, const HudTheme& th) {
        bool hasLimit = (data.speedLimit > 0);
        bool overSpeed = hasLimit && (smoothSpeed > (float)data.speedLimit + 1.0f);
        bool blink = overSpeed && ((millis() / 350) % 2 == 0);

        spr.fillRoundRect(x, y, cw, ch, 12, blink ? 0x3800 : th.surface);
        spr.drawRoundRect(x, y, cw, ch, 12, overSpeed ? th.danger : th.border);

        int cx = x + cw / 2;
        int cy = y + 46;
        int r = min(cw / 2 - 22, 38);

        // Authentic round speed limit sign (bold red outer ring, white center)
        const uint16_t SIGN_RED   = 0xF800;
        const uint16_t SIGN_WHITE = 0xFFFF;
        const uint16_t SIGN_BLACK = 0x0841;

        spr.fillCircle(cx, cy, r, hasLimit ? SIGN_RED : th.border);
        spr.fillCircle(cx, cy, r - 7, hasLimit ? SIGN_WHITE : th.surfaceAlt);

        char limBuf[10];
        if (hasLimit) snprintf(limBuf, sizeof(limBuf), "%u", data.speedLimit);
        else snprintf(limBuf, sizeof(limBuf), "--");

        spr.setTextDatum(MC_DATUM);
        spr.setTextColor(hasLimit ? SIGN_BLACK : th.textMuted, hasLimit ? SIGN_WHITE : th.surfaceAlt);
        spr.drawString(limBuf, cx, cy + 1, (data.speedLimit >= 100) ? 4 : 6);

        // Status subtitle below sign
        spr.setTextColor(overSpeed ? th.danger : th.textMuted, blink ? 0x3800 : th.surface);
        spr.drawString(overSpeed ? "VUOT TOC DO!" : "TOI DA CHO PHEP", cx, cy + r + 10, 1);

        // ETA & remaining distance footer
        spr.setTextDatum(ML_DATUM);
        spr.setTextColor(th.secondary, blink ? 0x3800 : th.surface);
        spr.drawString("ETA " + data.eta, x + 10, y + ch - 13, 1);
        spr.setTextDatum(MR_DATUM);
        spr.setTextColor(th.textMain, blink ? 0x3800 : th.surface);
        spr.drawString(data.remain, x + cw - 10, y + ch - 13, 1);
    }

    void renderHud(TFT_eSprite& spr, int w, int h, const HudData& data,
                   uint8_t themeIdx, bool bleConn, bool wifiConn) {
        const HudTheme& th = HUD_THEMES[themeIdx % 4];
        spr.fillSprite(th.bg);
        drawStatusBar(spr, w, th, bleConn, wifiConn, data.gpsLive, data.clockText);

        bool landscape = (w > h);
        if (landscape) {
            // === LANDSCAPE 320x240 ===
            spr.fillRoundRect(8, 32, w - 16, 76, 12, th.surface);
            spr.drawRoundRect(8, 32, w - 16, 76, 12, th.border);

            spr.fillRoundRect(16, 40, 60, 60, 10, th.surfaceAlt);
            spr.drawRoundRect(16, 40, 60, 60, 10, th.primary);
            drawManeuverArrow(spr, 46, 70, 22, data.maneuver, th.primary, th.surfaceAlt);

            char dBuf[20];
            snprintf(dBuf, sizeof(dBuf), "%ld %s", (long)data.distValue, data.distUnit.c_str());
            spr.setTextDatum(TL_DATUM);
            spr.setTextColor(th.textMain, th.surface);
            spr.drawString(dBuf, 88, 38, 4);

            String st = data.street.length() > 24 ? data.street.substring(0, 23) + "~" : data.street;
            spr.setTextColor(th.textMuted, th.surface);
            spr.drawString(st, 88, 69, 2);

            int barX = 88, barY = 92, barW = w - 108;
            spr.fillRoundRect(barX, barY, barW, 6, 3, th.surfaceAlt);
            int fillW = (int)(barW * smoothProgress);
            if (fillW > 2) spr.fillRoundRect(barX, barY, fillW, 6, 3, th.primary);

            // Bottom-left: Road Sign & Alert (152x118)
            drawRoadSignCard(spr, 8, 114, 152, 118, data, th);
            // Bottom-right: Max Speed Limit Sign (146x118)
            drawSpeedLimitCard(spr, 166, 114, w - 174, 118, data, th);
        } else {
            // === PORTRAIT 240x320 ===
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

            drawRoadSignCard(spr, 8, 148, 110, 126, data, th);
            drawSpeedLimitCard(spr, 124, 148, w - 132, 126, data, th);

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
