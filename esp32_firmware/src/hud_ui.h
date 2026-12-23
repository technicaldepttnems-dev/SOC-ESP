// ============================================================================
// hud_ui.h — Clean Icon-Only Automotive Cockpit UI for ESP32-2432S028 (CYD 2.8")
// Fixes & Features:
//   - Big Maneuver Arrow + Big Distance (no street name clutter)
//   - Icon-Only Traffic Sign Card (16 signs incl. End Speed Limit & End All Bans)
//   - Fixed Round Red-Ring Max Speed Limit Sign (transparent text, ZERO box overflow)
//   - 100% English status labels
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
    SIGN_NONE                 = 0,
    SIGN_SPEED_CAM            = 1,
    SIGN_RED_LIGHT_CAM        = 2,
    SIGN_RESIDENTIAL_IN       = 3,
    SIGN_RESIDENTIAL_OUT      = 4,
    SIGN_NO_OVERTAKE          = 5,
    SIGN_END_NO_OVERTAKE      = 6,
    SIGN_SHARP_TURN           = 7,
    SIGN_SCHOOL_ZONE          = 8,
    SIGN_END_SPEED_LIMIT      = 9,
    SIGN_END_ALL_RESTRICTIONS = 10,
    SIGN_NO_ENTRY             = 11,
    SIGN_NO_LEFT_TURN         = 12,
    SIGN_NO_RIGHT_TURN        = 13,
    SIGN_NO_UTURN             = 14,
    SIGN_NO_PARKING           = 15
};

struct HudData {
    uint8_t  maneuver = 0;        // 0..9
    int32_t  distValue = 0;       // e.g. 450
    String   distUnit = "m";
    float    distProgress = 0.0f; // 0..1
    float    speed = 0.0f;
    String   speedUnit = "km/h";
    uint16_t speedLimit = 60;     // Max allowed speed (0 = unknown)
    uint8_t  roadSign = 0;        // RoadSignCode 0..15
    int32_t  signDist = 0;        // Distance to sign/camera in meters (0 = hidden)
    float    headingDeg = 0.0f;
    float    bearingDeg = -1.0f;
    String   street = "";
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

    void drawStatusBar(TFT_eSprite& spr, int w, const HudTheme& th,
                       bool bleConn, bool gpsLive, const String& clockTxt) {
        spr.fillRect(0, 0, w, 26, th.surface);
        spr.drawFastHLine(0, 26, w, th.border);

        int x = 8;
        spr.fillCircle(x + 4, 13, 3, bleConn ? th.primary : th.textMuted);
        spr.setTextDatum(ML_DATUM);
        spr.setTextColor(bleConn ? th.primary : th.textMuted);
        spr.drawString("BLE", x + 11, 13, 1);

        x += 40;
        spr.fillCircle(x + 4, 13, 3, gpsLive ? th.secondary : th.warning);
        spr.setTextColor(gpsLive ? th.secondary : th.warning);
        spr.drawString("GPS", x + 11, 13, 1);

        spr.setTextDatum(MC_DATUM);
        spr.setTextColor(th.textMain);
        spr.drawString(clockTxt, w / 2 + 8, 13, 2);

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

    // Thick vector maneuver arrow inside box centered at (cx, cy), radius r
    static void drawManeuverArrow(TFT_eSprite& spr, int cx, int cy, int r, uint8_t m, uint16_t color, uint16_t bg) {
        int s = r;
        int w = max(5, r / 4);
        int headLen = max(12, r / 2 + 2);
        auto thickLine = [&](int x0, int y0, int x1, int y1, int lw) {
            spr.drawWideLine(x0, y0, x1, y1, lw, color, bg);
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
                thickLine(cx, cy + s, cx, cy - s + headLen / 2, w);
                arrowHead(cx, cy - s, -90, headLen);
                break;
            case 1: // SLIGHT LEFT
                thickLine(cx + s / 4, cy + s, cx + s / 4, cy, w);
                thickLine(cx + s / 4, cy, cx - s + 8, cy - s + 8, w);
                arrowHead(cx - s + 4, cy - s + 4, -135, headLen);
                break;
            case 2: // LEFT
                thickLine(cx + s / 3, cy + s, cx + s / 3, cy - s / 4, w);
                thickLine(cx + s / 3, cy - s / 4, cx - s + 10, cy - s / 4, w);
                arrowHead(cx - s + 2, cy - s / 4, 180, headLen);
                break;
            case 3: // SHARP LEFT
                thickLine(cx + s / 3, cy + s, cx + s / 3, cy - s / 2, w);
                thickLine(cx + s / 3, cy - s / 2, cx - s + 8, cy + s / 3, w);
                arrowHead(cx - s + 4, cy + s / 2, 135, headLen);
                break;
            case 4: // SLIGHT RIGHT
                thickLine(cx - s / 4, cy + s, cx - s / 4, cy, w);
                thickLine(cx - s / 4, cy, cx + s - 8, cy - s + 8, w);
                arrowHead(cx + s - 4, cy - s + 4, -45, headLen);
                break;
            case 5: // RIGHT
                thickLine(cx - s / 3, cy + s, cx - s / 3, cy - s / 4, w);
                thickLine(cx - s / 3, cy - s / 4, cx + s - 10, cy - s / 4, w);
                arrowHead(cx + s - 2, cy - s / 4, 0, headLen);
                break;
            case 6: // SHARP RIGHT
                thickLine(cx - s / 3, cy + s, cx - s / 3, cy - s / 2, w);
                thickLine(cx - s / 3, cy - s / 2, cx + s - 8, cy + s / 3, w);
                arrowHead(cx + s - 4, cy + s / 2, 45, headLen);
                break;
            case 7: // U-TURN
                thickLine(cx + s / 2, cy + s, cx + s / 2, cy - s / 4, w);
                spr.drawSmoothArc(cx, cy - s / 4, s / 2 + 2, max(2, s / 2 - w + 2), 90, 270, color, bg, true);
                thickLine(cx - s / 2, cy - s / 4, cx - s / 2, cy + s / 2, w);
                arrowHead(cx - s / 2, cy + s - 4, 90, headLen - 2);
                break;
            case 8: // ROUNDABOUT
                thickLine(cx, cy + s, cx, cy + s / 2, w);
                spr.drawSmoothArc(cx, cy - 2, s / 2, max(2, s / 2 - w + 1), 0, 360, color, bg, true);
                thickLine(cx + s / 3, cy - s / 3, cx + s - 4, cy - s + 4, w);
                arrowHead(cx + s - 2, cy - s + 2, -45, headLen - 2);
                break;
            case 9: // ARRIVE
                spr.fillCircle(cx, cy - s / 4, s / 2, color);
                spr.fillCircle(cx, cy - s / 4, s / 4, bg);
                spr.fillTriangle(cx - s / 2 + 2, cy, cx + s / 2 - 2, cy, cx, cy + s, color);
                break;
        }
    }

    // Helper for crisp diagonal black stripes inside white circular "END" signs
    void drawEndStripes(TFT_eSprite& spr, int cx, int cy, int r, int count) {
        const uint16_t BLACK = 0x0000;
        int span = (int)(r * 0.65f);
        int startOff = -(count - 1) * 3;
        for (int i = 0; i < count; i++) {
            int off = startOff + i * 6;
            spr.drawLine(cx - span + off / 2, cy + span + off / 2,
                         cx + span + off / 2, cy - span + off / 2, BLACK);
            spr.drawLine(cx - span + off / 2 + 1, cy + span + off / 2,
                         cx + span + off / 2 + 1, cy - span + off / 2, BLACK);
        }
    }

    // Shared exact Speed/AI Camera icon matching reference (orange-red ring + tilted black CCTV)
    template <typename Gfx>
    static void drawCctvCameraIcon(Gfx& g, int cx, int cy, int r) {
        const uint16_t RING_ORANGE = 0xEA63; // #EA4E1B thick outer ring
        const uint16_t WHITE       = 0xFFFF;
        const uint16_t BLACK       = 0x0000;

        int ringW = max(3, r / 5);
        g.fillCircle(cx, cy, r, RING_ORANGE);
        g.fillCircle(cx, cy, r - ringW, WHITE);

        float s = (float)r / 30.0f; // Normalized to r=30 design grid
        // Helper to transform camera-local coords (tilted +28 deg down-right)
        const float cosA = 0.8829f; // cos(28 deg)
        const float sinA = 0.4695f; // sin(28 deg)
        auto rotX = [&](float lx, float ly) -> int {
            return cx + (int)roundf((lx * cosA - ly * sinA) * s);
        };
        auto rotY = [&](float lx, float ly) -> int {
            return cy + (int)roundf((lx * sinA + ly * cosA) * s);
        };

        // Main CCTV camera body (tilted rounded block)
        int bx0 = rotX(-11, -7), by0 = rotY(-11, -7);
        int bx1 = rotX(  9, -7), by1 = rotY(  9, -7);
        int bx2 = rotX(  9,  5), by2 = rotY(  9,  5);
        int bx3 = rotX(-11,  5), by3 = rotY(-11,  5);
        g.fillTriangle(bx0, by0, bx1, by1, bx2, by2, BLACK);
        g.fillTriangle(bx0, by0, bx2, by2, bx3, by3, BLACK);
        // Slightly softened corner caps for body silhouette
        int capR = max(1, (int)roundf(1.8f * s));
        g.fillCircle(rotX(-10, -5), rotY(-10, -5), capR, BLACK);
        g.fillCircle(rotX(  8, -5), rotY(  8, -5), capR, BLACK);
        g.fillCircle(rotX(  8,  3), rotY(  8,  3), capR, BLACK);
        g.fillCircle(rotX(-10,  3), rotY(-10,  3), capR, BLACK);

        // Lens hood protruding down-right
        int lx0 = rotX(10, -3.5f), ly0 = rotY(10, -3.5f);
        int lx1 = rotX(15, -4.5f), ly1 = rotY(15, -4.5f);
        int lx2 = rotX(15,  3.5f), ly2 = rotY(15,  3.5f);
        int lx3 = rotX(10,  2.5f), ly3 = rotY(10,  2.5f);
        g.fillTriangle(lx0, ly0, lx1, ly1, lx2, ly2, BLACK);
        g.fillTriangle(lx0, ly0, lx2, ly2, lx3, ly3, BLACK);

        // Small white indicator dot near bottom-right of camera body
        g.fillCircle(rotX(5.0f, 1.0f), rotY(5.0f, 1.0f), max(1, (int)roundf(1.2f * s)), WHITE);

        // Curved wall-mount arm + vertical wall plate (bottom-left, upright)
        int mx = cx - (int)roundf(15.0f * s);
        int myTop = cy + (int)roundf(2.0f * s);
        int myBot = cy + (int)roundf(13.0f * s);
        int plateW = max(2, (int)roundf(2.6f * s));
        g.fillRoundRect(mx, myTop, plateW, myBot - myTop, 1, BLACK);

        // Curved elbow from mount plate to camera belly
        int ax0 = mx + plateW - 1, ay0 = cy + (int)roundf(7.5f * s);
        int ax1 = cx - (int)roundf(8.5f * s), ay1 = cy + (int)roundf(7.0f * s);
        int ax2 = cx - (int)roundf(5.5f * s), ay2 = cy + (int)roundf(2.5f * s);
        g.drawWideLine(ax0, ay0, ax1, ay1, max(2, (int)roundf(4.0f * s)), BLACK, WHITE);
        g.drawWideLine(ax1, ay1, ax2, ay2, max(2, (int)roundf(3.6f * s)), BLACK, WHITE);
        // Collar plate under camera belly
        g.drawWideLine(rotX(-6.0f, 5.5f), rotY(-6.0f, 5.5f),
                       rotX(-0.5f, 5.5f), rotY(-0.5f, 5.5f),
                       max(2, (int)roundf(2.6f * s)), BLACK, WHITE);
    }

    // Complete Speed/AI Camera badge with overlapping warm-orange distance pill
    template <typename Gfx>
    static void drawCameraAlertBadge(Gfx& g, int cx, int cy, int r, int32_t distMeters) {
        const uint16_t PILL_ORANGE = 0xF440; // #F58A07 warm amber-orange
        const uint16_t WHITE       = 0xFFFF;
        drawCctvCameraIcon(g, cx, cy, r);
        if (distMeters > 0) {
            char distBuf[16];
            if (distMeters >= 1000) {
                snprintf(distBuf, sizeof(distBuf), "%.1fkm", distMeters / 1000.0f);
            } else {
                snprintf(distBuf, sizeof(distBuf), "%ldm", (long)distMeters);
            }
            int pw = max(38, (int)roundf(r * 2.15f));
            int ph = max(14, (int)roundf(r * 0.72f));
            int px = cx - pw / 2;
            int py = cy + r - ph + max(3, r / 4);
            g.fillRoundRect(px, py, pw, ph, ph / 2, PILL_ORANGE);
            g.setTextDatum(MC_DATUM);
            g.setTextColor(WHITE); // transparent bg
            g.drawString(distBuf, cx, py + ph / 2 + 1, (r >= 26) ? 2 : 1);
        }
    }

    // Icon-only Road / Traffic Sign Card (NO text label clutter!)
    void drawRoadSignCard(TFT_eSprite& spr, int x, int y, int cw, int ch,
                          const HudData& data, const HudTheme& th) {
        bool hasAlert = (data.roadSign != SIGN_NONE);
        bool isCamSign = (data.roadSign == SIGN_SPEED_CAM || data.roadSign == SIGN_RED_LIGHT_CAM);
        const uint16_t RING_ORANGE = 0xEA63;
        const uint16_t PILL_ORANGE = 0xF440;
        uint16_t borderCol = th.border;
        if (data.roadSign == SIGN_SPEED_CAM) {
            borderCol = RING_ORANGE;
        } else if (data.roadSign == SIGN_RED_LIGHT_CAM ||
            data.roadSign == SIGN_NO_OVERTAKE || data.roadSign == SIGN_NO_ENTRY ||
            data.roadSign == SIGN_NO_LEFT_TURN || data.roadSign == SIGN_NO_RIGHT_TURN ||
            data.roadSign == SIGN_NO_UTURN || data.roadSign == SIGN_NO_PARKING) {
            borderCol = th.danger;
        } else if (data.roadSign == SIGN_SHARP_TURN || data.roadSign == SIGN_SCHOOL_ZONE) {
            borderCol = th.warning;
        } else if (hasAlert) {
            borderCol = th.primary;
        }

        spr.fillRoundRect(x, y, cw, ch, 12, th.surface);
        spr.drawRoundRect(x, y, cw, ch, 12, borderCol);

        bool showDist = hasAlert && (data.signDist > 0);
        int cx = x + cw / 2;
        int cy = showDist ? (y + ch / 2 - 7) : (y + ch / 2);
        int r = min(cw / 2 - 12, showDist ? (ch / 2 - 16) : (ch / 2 - 12));
        r = constrain(r, 26, 40);

        const uint16_t WHITE = 0xFFFF;
        const uint16_t BLACK = 0x0000;
        const uint16_t GRAY  = 0x7BEF;
        const uint16_t RED   = 0xE084; // Vivid road-sign red
        const uint16_t BLUE  = 0x039F;
        const uint16_t AMBER = 0xFFE0;

        switch (data.roadSign) {
            case SIGN_SPEED_CAM: {
                drawCameraAlertBadge(spr, cx, cy, r, showDist ? data.signDist : 0);
                return; // Badge already draws the overlapping orange distance pill!
            }
            case SIGN_RED_LIGHT_CAM: {
                spr.fillCircle(cx, cy, r, RING_ORANGE);
                spr.fillCircle(cx, cy, r - 6, WHITE);
                spr.fillRoundRect(cx - 10, cy - 20, 20, 40, 5, BLACK);
                spr.fillCircle(cx, cy - 11, 5, RED);
                spr.fillCircle(cx, cy, 5, AMBER);
                spr.fillCircle(cx, cy + 11, 5, 0x07E0);
                break;
            }
            case SIGN_RESIDENTIAL_IN:
            case SIGN_RESIDENTIAL_OUT: {
                int bw = r * 2;
                int bh = (int)(r * 1.5f);
                spr.fillRoundRect(cx - bw / 2, cy - bh / 2, bw, bh, 6, BLUE);
                spr.drawRoundRect(cx - bw / 2, cy - bh / 2, bw, bh, 6, WHITE);
                spr.fillRect(cx - 22, cy + 2, 12, 16, WHITE);
                spr.fillTriangle(cx - 24, cy + 2, cx - 16, cy - 9, cx - 8, cy + 2, WHITE);
                spr.fillRect(cx - 5, cy - 7, 13, 25, WHITE);
                spr.fillRect(cx + 11, cy - 15, 12, 33, WHITE);
                if (data.roadSign == SIGN_RESIDENTIAL_OUT) {
                    spr.drawWideLine(cx - bw / 2 + 5, cy + bh / 2 - 5,
                                     cx + bw / 2 - 5, cy - bh / 2 + 5, 6, RED, BLUE);
                }
                break;
            }
            case SIGN_NO_OVERTAKE: {
                spr.fillCircle(cx, cy, r, RED);
                spr.fillCircle(cx, cy, r - 6, WHITE);
                spr.fillRoundRect(cx - 16, cy - 5, 13, 14, 2, RED);
                spr.fillRoundRect(cx + 3, cy - 5, 13, 14, 2, BLACK);
                spr.fillRect(cx - 14, cy - 11, 9, 6, RED);
                spr.fillRect(cx + 5, cy - 11, 9, 6, BLACK);
                break;
            }
            case SIGN_END_NO_OVERTAKE: {
                spr.fillCircle(cx, cy, r, WHITE);
                spr.drawCircle(cx, cy, r, BLACK);
                spr.drawCircle(cx, cy, r - 1, BLACK);
                spr.fillRoundRect(cx - 16, cy - 5, 13, 13, 2, GRAY);
                spr.fillRoundRect(cx + 3, cy - 5, 13, 13, 2, GRAY);
                drawEndStripes(spr, cx, cy, r, 4);
                break;
            }
            case SIGN_SHARP_TURN: {
                spr.fillTriangle(cx, cy - r, cx - r - 2, cy + r - 4, cx + r + 2, cy + r - 4, RED);
                spr.fillTriangle(cx, cy - r + 10, cx - r + 8, cy + r - 10, cx + r - 8, cy + r - 10, AMBER);
                spr.drawWideLine(cx - 5, cy + 14, cx - 5, cy - 2, 5, BLACK, AMBER);
                spr.drawWideLine(cx - 5, cy - 2, cx + 10, cy - 2, 5, BLACK, AMBER);
                break;
            }
            case SIGN_SCHOOL_ZONE: {
                spr.fillTriangle(cx, cy - r, cx - r - 2, cy + r - 4, cx + r + 2, cy + r - 4, RED);
                spr.fillTriangle(cx, cy - r + 10, cx - r + 8, cy + r - 10, cx + r - 8, cy + r - 10, AMBER);
                spr.fillCircle(cx - 6, cy - 2, 4, BLACK);
                spr.fillRect(cx - 9, cy + 3, 7, 11, BLACK);
                spr.fillCircle(cx + 7, cy + 3, 3, BLACK);
                spr.fillRect(cx + 4, cy + 7, 6, 7, BLACK);
                break;
            }
            case SIGN_END_SPEED_LIMIT: {
                // White circle, dark border, faint gray speed limit crossed by 4 black diagonal lines
                spr.fillCircle(cx, cy, r, WHITE);
                spr.drawCircle(cx, cy, r, BLACK);
                spr.drawCircle(cx, cy, r - 1, BLACK);
                spr.drawCircle(cx, cy, r - 2, GRAY);
                char numBuf[8];
                if (data.speedLimit > 0) snprintf(numBuf, sizeof(numBuf), "%u", data.speedLimit);
                else snprintf(numBuf, sizeof(numBuf), "60");
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(GRAY); // transparent bg!
                spr.drawString(numBuf, cx, cy + 1, 4);
                drawEndStripes(spr, cx, cy, r, 4);
                break;
            }
            case SIGN_END_ALL_RESTRICTIONS: {
                // Iconic Vietnamese/European R.414 / C17: White circle + 5 bold black diagonal lines
                spr.fillCircle(cx, cy, r, WHITE);
                spr.drawCircle(cx, cy, r, BLACK);
                spr.drawCircle(cx, cy, r - 1, BLACK);
                spr.drawCircle(cx, cy, r - 2, GRAY);
                drawEndStripes(spr, cx, cy, r, 5);
                break;
            }
            case SIGN_NO_ENTRY: {
                // Solid red circle + bold horizontal white bar
                spr.fillCircle(cx, cy, r, RED);
                spr.drawCircle(cx, cy, r, WHITE);
                spr.fillRoundRect(cx - (int)(r * 0.65f), cy - 6, (int)(r * 1.3f), 12, 3, WHITE);
                break;
            }
            case SIGN_NO_LEFT_TURN: {
                spr.fillCircle(cx, cy, r, RED);
                spr.fillCircle(cx, cy, r - 6, WHITE);
                spr.drawWideLine(cx + 8, cy + 14, cx + 8, cy - 4, 5, BLACK, WHITE);
                spr.drawWideLine(cx + 8, cy - 4, cx - 10, cy - 4, 5, BLACK, WHITE);
                spr.fillTriangle(cx - 16, cy - 4, cx - 6, cy - 11, cx - 6, cy + 3, BLACK);
                spr.drawWideLine(cx - r + 10, cy - r + 10, cx + r - 10, cy + r - 10, 5, RED, WHITE);
                break;
            }
            case SIGN_NO_RIGHT_TURN: {
                spr.fillCircle(cx, cy, r, RED);
                spr.fillCircle(cx, cy, r - 6, WHITE);
                spr.drawWideLine(cx - 8, cy + 14, cx - 8, cy - 4, 5, BLACK, WHITE);
                spr.drawWideLine(cx - 8, cy - 4, cx + 10, cy - 4, 5, BLACK, WHITE);
                spr.fillTriangle(cx + 16, cy - 4, cx + 6, cy - 11, cx + 6, cy + 3, BLACK);
                spr.drawWideLine(cx - r + 10, cy - r + 10, cx + r - 10, cy + r - 10, 5, RED, WHITE);
                break;
            }
            case SIGN_NO_UTURN: {
                spr.fillCircle(cx, cy, r, RED);
                spr.fillCircle(cx, cy, r - 6, WHITE);
                spr.drawWideLine(cx + 9, cy + 13, cx + 9, cy - 3, 4, BLACK, WHITE);
                spr.drawSmoothArc(cx, cy - 3, 9, 5, 90, 270, BLACK, WHITE, true);
                spr.drawWideLine(cx - 9, cy - 3, cx - 9, cy + 9, 4, BLACK, WHITE);
                spr.fillTriangle(cx - 9, cy + 15, cx - 15, cy + 5, cx - 3, cy + 5, BLACK);
                spr.drawWideLine(cx - r + 10, cy - r + 10, cx + r - 10, cy + r - 10, 5, RED, WHITE);
                break;
            }
            case SIGN_NO_PARKING: {
                spr.fillCircle(cx, cy, r, RED);
                spr.fillCircle(cx, cy, r - 7, BLUE);
                spr.drawWideLine(cx - r + 10, cy - r + 10, cx + r - 10, cy + r - 10, 6, RED, BLUE);
                break;
            }
            default: {
                // Clean safe checkmark ring (NO text)
                spr.fillCircle(cx, cy, r - 4, th.surfaceAlt);
                spr.drawCircle(cx, cy, r - 4, th.secondary);
                spr.drawCircle(cx, cy, r - 5, th.secondary);
                spr.drawWideLine(cx - 12, cy + 1, cx - 3, cy + 10, 5, th.secondary, th.surfaceAlt);
                spr.drawWideLine(cx - 3, cy + 10, cx + 13, cy - 9, 5, th.secondary, th.surfaceAlt);
                break;
            }
        }

        // Only show distance pill if alert has a real distance
        if (showDist) {
            char distBuf[16];
            if (data.signDist >= 1000) {
                snprintf(distBuf, sizeof(distBuf), "%.1fkm", data.signDist / 1000.0f);
            } else {
                snprintf(distBuf, sizeof(distBuf), "%ldm", (long)data.signDist);
            }
            int pw = max(52, (int)roundf(r * 1.9f));
            int ph = 18;
            int px = cx - pw / 2;
            int py = isCamSign ? (cy + r - ph + 6) : (y + ch - 23);
            uint16_t pillBg = isCamSign ? PILL_ORANGE : th.surfaceAlt;
            uint16_t pillFg = isCamSign ? WHITE : th.textMain;
            spr.fillRoundRect(px, py, pw, ph, ph / 2, pillBg);
            if (!isCamSign) spr.drawRoundRect(px, py, pw, ph, ph / 2, borderCol);
            spr.setTextDatum(MC_DATUM);
            spr.setTextColor(pillFg); // transparent bg
            spr.drawString(distBuf, cx, py + ph / 2 + 1, isCamSign ? 2 : 1);
        }
    }

    // Icon-only Round Max Speed Limit Sign (ZERO white box overflow!)
    void drawSpeedLimitCard(TFT_eSprite& spr, int x, int y, int cw, int ch,
                            const HudData& data, const HudTheme& th) {
        bool hasLimit = (data.speedLimit > 0);
        bool overSpeed = hasLimit && (smoothSpeed > (float)data.speedLimit + 1.0f);
        bool blink = overSpeed && ((millis() / 350) % 2 == 0);

        spr.fillRoundRect(x, y, cw, ch, 12, blink ? 0x3800 : th.surface);
        spr.drawRoundRect(x, y, cw, ch, 12, overSpeed ? th.danger : th.border);

        int cx = x + cw / 2;
        int cy = y + ch / 2;
        int r = min(cw / 2 - 8, ch / 2 - 8);
        r = constrain(r, 34, 48);

        const uint16_t SIGN_RED   = 0xE084;
        const uint16_t SIGN_WHITE = 0xFFFF;
        const uint16_t SIGN_BLACK = 0x0841;

        spr.fillCircle(cx, cy, r, hasLimit ? SIGN_RED : th.border);
        spr.fillCircle(cx, cy, r - 8, hasLimit ? SIGN_WHITE : th.surfaceAlt);

        char limBuf[10];
        if (hasLimit) snprintf(limBuf, sizeof(limBuf), "%u", data.speedLimit);
        else snprintf(limBuf, sizeof(limBuf), "--");

        // CRITICAL FIX: 1-argument setTextColor = TRANSPARENT background (no white square!)
        spr.setTextDatum(MC_DATUM);
        spr.setTextColor(hasLimit ? SIGN_BLACK : th.textMuted);
        // Use font 4 for 3-digit numbers or compact circles; font 6 ONLY with plenty of room
        if (hasLimit && data.speedLimit < 100 && r >= 44) {
            spr.drawString(limBuf, cx, cy + 2, 6);
        } else {
            // Bold centered font 4 with clean scale fit
            spr.drawString(limBuf, cx, cy + 1, 4);
        }
    }

    void renderHud(TFT_eSprite& spr, int w, int h, const HudData& data,
                   uint8_t themeIdx, bool bleConn) {
        const HudTheme& th = HUD_THEMES[themeIdx % 4];
        spr.fillSprite(th.bg);
        drawStatusBar(spr, w, th, bleConn, data.gpsLive, data.clockText);

        bool landscape = (w > h);
        if (landscape) {
            // === LANDSCAPE 320x240 ===
            // Hero Turn Card: BIG Arrow + BIG Distance (NO street name!)
            spr.fillRoundRect(8, 32, w - 16, 76, 12, th.surface);
            spr.drawRoundRect(8, 32, w - 16, 76, 12, th.border);

            drawManeuverArrow(spr, 54, 70, 26, data.maneuver, th.primary, th.surface);

            char dBuf[20];
            snprintf(dBuf, sizeof(dBuf), "%ld %s", (long)data.distValue, data.distUnit.c_str());
            spr.setTextDatum(ML_DATUM);
            spr.setTextColor(th.textMain);
            spr.drawString(dBuf, 102, 64, 4);

            // Live speed pill on top-right of turn card
            char sBuf[16];
            snprintf(sBuf, sizeof(sBuf), "%d %s", (int)roundf(smoothSpeed), data.speedUnit.c_str());
            spr.fillRoundRect(w - 86, 46, 68, 28, 8, th.surfaceAlt);
            spr.drawRoundRect(w - 86, 46, 68, 28, 8, th.border);
            spr.setTextDatum(MC_DATUM);
            spr.setTextColor(th.primary);
            spr.drawString(sBuf, w - 52, 60, 2);

            int barX = 102, barY = 92, barW = w - 122;
            spr.fillRoundRect(barX, barY, barW, 6, 3, th.surfaceAlt);
            int fillW = (int)(barW * smoothProgress);
            if (fillW > 2) spr.fillRoundRect(barX, barY, fillW, 6, 3, th.primary);

            // Bottom-left: Icon-only Road Sign Card
            drawRoadSignCard(spr, 8, 114, 150, 118, data, th);
            // Bottom-right: Icon-only Max Speed Limit Card
            drawSpeedLimitCard(spr, 164, 114, w - 172, 118, data, th);
        } else {
            // === PORTRAIT 240x320 ===
            // Hero Turn Card: HUGE Arrow + HUGE Distance (NO street name!)
            spr.fillRoundRect(8, 32, w - 16, 112, 12, th.surface);
            spr.drawRoundRect(8, 32, w - 16, 112, 12, th.border);

            drawManeuverArrow(spr, 58, 82, 32, data.maneuver, th.primary, th.surface);

            char dBuf[20];
            snprintf(dBuf, sizeof(dBuf), "%ld %s", (long)data.distValue, data.distUnit.c_str());
            spr.setTextDatum(MC_DATUM);
            spr.setTextColor(th.textMain);
            spr.drawString(dBuf, 160, 72, 4);

            // Speed readout under distance
            char sBuf[16];
            snprintf(sBuf, sizeof(sBuf), "%d %s", (int)roundf(smoothSpeed), data.speedUnit.c_str());
            spr.setTextColor(th.primary);
            spr.drawString(sBuf, 160, 102, 2);

            spr.fillRoundRect(18, 127, w - 36, 7, 3, th.surfaceAlt);
            int fw = (int)((w - 36) * smoothProgress);
            if (fw > 2) spr.fillRoundRect(18, 127, fw, 7, 3, th.primary);

            // Middle: Icon-only Road Sign + Max Speed Limit
            drawRoadSignCard(spr, 8, 152, 110, 122, data, th);
            drawSpeedLimitCard(spr, 124, 152, w - 132, 122, data, th);

            // Bottom ETA bar
            spr.fillRoundRect(8, 282, w - 16, 30, 10, th.surface);
            spr.drawRoundRect(8, 282, w - 16, 30, 10, th.border);
            spr.setTextDatum(ML_DATUM);
            spr.setTextColor(th.secondary);
            spr.drawString("ETA " + data.eta, 18, 297, 2);
            spr.setTextDatum(MR_DATUM);
            spr.setTextColor(th.textMain);
            spr.drawString(data.remain, w - 18, 297, 2);
        }
    }
};
