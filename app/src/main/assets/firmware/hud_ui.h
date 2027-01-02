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
    String   distText = "";       // e.g. "1,7 km" or "450 m"
    float    distProgress = 0.0f; // 0..1

    String formattedDist() const {
        if (distText.length() > 0) return distText;
        if (distValue > 0) {
            return String((long)distValue) + " " + (distUnit.length() > 0 ? distUnit : "m");
        }
        return "--";
    }
    float    speed = 0.0f;
    String   speedUnit = "km/h";
    uint16_t speedLimit = 60;     // Effective max allowed speed (capped for motorcycle mode)
    uint16_t rawSpeedLimit = 60;  // Unmodified speed limit reported by GOFA (car)
    uint8_t  vehicleMode = 0;     // 0 = Motorcycle (VN TT 38/2024), 1 = Car (raw GOFA)

    static inline uint16_t applyVehicleSpeedLimit(uint16_t gofaLimit, uint8_t vehMode) {
        if (gofaLimit == 0 || vehMode == 1) return gofaLimit;
        if (gofaLimit >= 90) return 70; // Ngoai KDC duong doi / cao toc -> 70 km/h
        if (gofaLimit >= 80) return 60; // Ngoai KDC 2 chieu / 1 lan -> 60 km/h
        return gofaLimit;
    }
    uint8_t  roadSign = 0;        // Non-camera RoadSignCode (0, 3..15)
    int32_t  signDist = 0;        // Distance to road sign in meters (0 = hidden)
    uint8_t  cameraAlert = 0;     // 0=NONE, 1=SPEED_CAM, 2=RED_LIGHT_CAM
    int32_t  cameraDist = 0;      // Distance to camera/light in meters (0 = hidden)
    float    headingDeg = 0.0f;
    float    bearingDeg = -1.0f;
    String   street = "";
    String   streetVn = "";
    String   eta = "--:--";
    String   remain = "--";
    bool     gpsLive = false;
    bool     gofaConnected = false;
    String   clockText = "--:--";
    int8_t   camIcon = -1;        // anh bien Gofa (-1 = khong co)
    int8_t   signIcon = -1;
    static constexpr int MAX_RIGHT_SIGNS = 3;
    static constexpr int MAX_LEFT_CAMS   = 2;
    int8_t   rightSignIcons[MAX_RIGHT_SIGNS] = {-1, -1, -1};
    int32_t  rightSignDists[MAX_RIGHT_SIGNS] = {0, 0, 0};
    uint8_t  rightSignCount = 0;
    int8_t   leftCamIcons[MAX_LEFT_CAMS] = {-1, -1};
    int32_t  leftCamDists[MAX_LEFT_CAMS] = {0, 0};
    uint8_t  leftCamCount = 0;
    bool     simMode = false;
    static constexpr int MAX_MINI_PATH_PTS = 20;
    int8_t   miniPathX[MAX_MINI_PATH_PTS] = {0};
    int8_t   miniPathY[MAX_MINI_PATH_PTS] = {0};
    uint8_t  miniPathCount = 0;
    uint8_t  miniPathSplit = 0;   // index of vehicle (0,0): <split = passed (grey), >=split = ahead (active)
    uint32_t miniPathSeq = 0;
    // High-precision street-level route polyline for ESP32 Map 2D Z17 (meters / miniPathZScale, separate from REPINAV mpath)
    int8_t   miniPathZX[MAX_MINI_PATH_PTS] = {0};
    int8_t   miniPathZY[MAX_MINI_PATH_PTS] = {0};
    uint8_t  miniPathZCount = 0;
    uint8_t  miniPathZSplit = 0;
    float    miniPathZScale = 3.0f;
    uint32_t miniPathZSeq = 0;
    static constexpr int MAX_MAP_ROADS = 20;
    struct MapRoadSeg {
        int8_t  x0; // meters / mapRoadScale relative to vehicle (+right)
        int8_t  y0; // meters / mapRoadScale relative to vehicle (+ahead)
        int8_t  x1;
        int8_t  y1;
        uint8_t cls; // 0=motorway, 1=primary, 2=secondary, 3=local, 4=service
    };
    MapRoadSeg mapRoads[MAX_MAP_ROADS] = {};
    uint8_t    mapRoadCount = 0;
    float      mapRoadScale = 3.0f;
    uint32_t   mapRoadSeq = 0;
    static constexpr int MAX_MAP_LABELS = 8;
    struct MapRoadLabel {
        int8_t x;       // meters / mapLabelScale (+right)
        int8_t y;       // meters / mapLabelScale (+ahead)
        char   name[64];
    };
    MapRoadLabel mapLabels[MAX_MAP_LABELS] = {};
    uint8_t      mapLabelCount = 0;
    float        mapLabelScale = 3.0f;
    uint32_t     mapLabelSeq = 0;
    double   gpsLat = 0.0;
    double   gpsLon = 0.0;
    bool     hasGpsPos = false;
    unsigned long lastApkNavMs = 0; // timestamp of last active APK / Google Maps nav update
};

class HudUiRenderer {
public:
    float smoothSpeed = 0.0f;
    float smoothProgress = 0.0f;

    void updateSmoothing(const HudData& data, float dtSec) {
        smoothSpeed = data.speed; // Instant speed display (no smoothing lag behind GOFA)
        float kProg = constrain(dtSec * 6.5f, 0.0f, 1.0f);
        smoothProgress += (constrain(data.distProgress, 0.0f, 1.0f) - smoothProgress) * kProg;
    }

    // 0 = Safe, 1 = Yellow (-5..-3 km/h), 2 = Orange (-2..0 km/h), 3 = Red (> limit)
    static uint8_t speedAlertLevel(int32_t spd, uint16_t limit) {
        if (limit == 0) return 0;
        if (spd > (int32_t)limit) return 3;
        if (spd >= (int32_t)limit - 2) return 2;
        if (spd >= (int32_t)limit - 5) return 1;
        return 0;
    }

    static uint16_t alertColor565(uint8_t level) {
        if (level == 1) return 0xFE60; // Bright Yellow (#FACC15)
        if (level == 2) return 0xFBE0; // Vivid Orange (#FF7A00)
        if (level == 3) return 0xF800; // Vivid Red (#FF172E)
        return 0;
    }

    static unsigned long alertBlinkMs(uint8_t level) {
        if (level == 1) return 480UL;
        if (level == 2) return 340UL;
        if (level == 3) return 280UL;
        return 500UL;
    }

    uint16_t lastClassicBorderColor = 0;

    void invalidateClassic() {
        lastClassicBorderColor = 0;
    }

    // Crisp 1px anti-aliased rounded rectangle usable on BOTH TFT_eSprite and TFT_eSPI
    template <typename Gfx>
    static void fillBorderedRoundRect(Gfx& g, int x, int y, int w, int h, int r,
                                      uint16_t fillCol, uint16_t borderCol, uint16_t outerBg) {
        g.fillSmoothRoundRect(x, y, w, h, r, borderCol, outerBg);
        if (w > 2 && h > 2) {
            g.fillSmoothRoundRect(x + 1, y + 1, w - 2, h - 2, max(1, r - 1), fillCol, borderCol);
        }
    }

    template <typename Gfx>
    static void drawStatusBar(Gfx& spr, int w, const HudTheme& th,
                              bool bleConn, bool gpsLive, const String& clockTxt) {
        spr.fillRect(0, 0, w, 26, th.surface);
        spr.drawFastHLine(0, 26, w, th.border);

        int x = 8;
        spr.fillSmoothCircle(x + 4, 13, 3, bleConn ? th.primary : th.textMuted, th.surface);
        spr.setTextDatum(ML_DATUM);
        spr.setTextColor(bleConn ? th.primary : th.textMuted);
        spr.drawString("BLE", x + 11, 13, 1);

        x += 40;
        spr.fillSmoothCircle(x + 4, 13, 3, gpsLive ? th.secondary : th.warning, th.surface);
        spr.setTextColor(gpsLive ? th.secondary : th.warning);
        spr.drawString("GPS", x + 11, 13, 1);

        spr.setTextDatum(MC_DATUM);
        spr.setTextColor(th.textMain);
        spr.drawString(clockTxt, (w < 280) ? (w / 2 + 2) : (w / 2), 13, 2);

        // Layers switch badge (Classic HUD <-> REPINAV, hit area: w-82..w-38, y<40)
        int lx = w - 55;
        fillBorderedRoundRect(spr, w - 70, 4, 30, 18, 5, 0x0C49, 0x168A, th.surface);
        spr.fillTriangle(lx, 7, lx - 6, 11, lx + 6, 11, 0xFFFF);
        spr.fillTriangle(lx, 15, lx - 6, 11, lx + 6, 11, 0xFFFF);
        spr.drawLine(lx - 5, 16, lx, 19, 0xFFFF);
        spr.drawLine(lx, 19, lx + 5, 16, 0xFFFF);

        // Touch Settings Gear badge (top-right hit area: x >= w-38, y < 38)
        int gx = w - 21;
        fillBorderedRoundRect(spr, w - 36, 4, 30, 18, 5, th.surfaceAlt, th.border, th.surface);
        spr.drawSmoothCircle(gx, 13, 4, th.primary, th.surfaceAlt);
        spr.fillSmoothCircle(gx, 13, 1, th.textMain, th.surfaceAlt);
        for (int a = 0; a < 360; a += 60) {
            float rad = a * DEG_TO_RAD;
            spr.drawPixel(gx + (int)roundf(cosf(rad) * 6.0f), 13 + (int)roundf(sinf(rad) * 6.0f), th.primary);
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
                spr.fillSmoothCircle(cx, cy - s / 4, s / 2, color, bg);
                spr.fillSmoothCircle(cx, cy - s / 4, s / 4, bg, color);
                spr.fillTriangle(cx - s / 2 + 2, cy, cx + s / 2 - 2, cy, cx, cy + s, color);
                break;
        }
    }

    // Helper for crisp diagonal black stripes inside white circular "END" signs
    template <typename Gfx>
    static void drawEndStripes(Gfx& spr, int cx, int cy, int r, int count) {
        const uint16_t BLACK = 0x0000;
        int span = (int)(r * 0.65f);
        int gap = max(3, (int)roundf(r * 0.16f));
        int startOff = -(count - 1) * gap / 2;
        for (int i = 0; i < count; i++) {
            int off = startOff + i * gap;
            spr.drawLine(cx - span + off / 2, cy + span + off / 2,
                         cx + span + off / 2, cy - span + off / 2, BLACK);
            spr.drawLine(cx - span + off / 2 + 1, cy + span + off / 2,
                         cx + span + off / 2 + 1, cy - span + off / 2, BLACK);
        }
    }

    // Scaled non-camera traffic sign icon usable on BOTH TFT_eSprite and TFT_eSPI
    template <typename Gfx>
    static void drawScaledNonCamSign(Gfx& g, int cx, int cy, int r, uint8_t sign, uint16_t speedLimit) {
        const uint16_t WHITE = 0xFFFF;
        const uint16_t BLACK = 0x0000;
        const uint16_t GRAY  = 0x7BEF;
        const uint16_t RED   = 0xE084;
        const uint16_t BLUE  = 0x039F;
        const uint16_t AMBER = 0xFFE0;
        float s = (float)r / 32.0f;
        int ringW = max(3, r / 5);

        switch (sign) {
            case SIGN_RESIDENTIAL_IN:
            case SIGN_RESIDENTIAL_OUT: {
                int bw = r * 2;
                int bh = (int)roundf(r * 1.52f);
                fillBorderedRoundRect(g, cx - bw / 2, cy - bh / 2, bw, bh, max(3, (int)roundf(5 * s)), BLUE, WHITE, WHITE);
                g.fillRect(cx - (int)roundf(20 * s), cy + (int)roundf(2 * s), max(3, (int)roundf(11 * s)), max(4, (int)roundf(14 * s)), WHITE);
                g.fillTriangle(cx - (int)roundf(22 * s), cy + (int)roundf(2 * s),
                               cx - (int)roundf(14 * s), cy - (int)roundf(8 * s),
                               cx - (int)roundf(6 * s),  cy + (int)roundf(2 * s), WHITE);
                g.fillRect(cx - (int)roundf(4 * s), cy - (int)roundf(6 * s), max(3, (int)roundf(12 * s)), max(6, (int)roundf(22 * s)), WHITE);
                g.fillRect(cx + (int)roundf(10 * s), cy - (int)roundf(13 * s), max(3, (int)roundf(11 * s)), max(8, (int)roundf(29 * s)), WHITE);
                if (sign == SIGN_RESIDENTIAL_OUT) {
                    g.drawWideLine(cx - bw / 2 + 4, cy + bh / 2 - 4,
                                   cx + bw / 2 - 4, cy - bh / 2 + 4, max(3, (int)roundf(5 * s)), RED, BLUE);
                }
                break;
            }
            case SIGN_NO_OVERTAKE: {
                g.fillSmoothCircle(cx, cy, r, RED, WHITE);
                g.fillSmoothCircle(cx, cy, r - ringW, WHITE, RED);
                g.fillSmoothRoundRect(cx - (int)roundf(15 * s), cy - (int)roundf(4 * s), max(4, (int)roundf(12 * s)), max(4, (int)roundf(12 * s)), 2, RED, WHITE);
                g.fillSmoothRoundRect(cx + (int)roundf(3 * s),  cy - (int)roundf(4 * s), max(4, (int)roundf(12 * s)), max(4, (int)roundf(12 * s)), 2, BLACK, WHITE);
                g.fillRect(cx - (int)roundf(13 * s), cy - (int)roundf(10 * s), max(3, (int)roundf(8 * s)), max(2, (int)roundf(6 * s)), RED);
                g.fillRect(cx + (int)roundf(5 * s),  cy - (int)roundf(10 * s), max(3, (int)roundf(8 * s)), max(2, (int)roundf(6 * s)), BLACK);
                break;
            }
            case SIGN_END_NO_OVERTAKE: {
                g.fillSmoothCircle(cx, cy, r, BLACK, WHITE);
                g.fillSmoothCircle(cx, cy, max(2, r - 2), WHITE, BLACK);
                g.fillSmoothRoundRect(cx - (int)roundf(15 * s), cy - (int)roundf(4 * s), max(4, (int)roundf(12 * s)), max(4, (int)roundf(11 * s)), 2, GRAY, WHITE);
                g.fillSmoothRoundRect(cx + (int)roundf(3 * s),  cy - (int)roundf(4 * s), max(4, (int)roundf(12 * s)), max(4, (int)roundf(11 * s)), 2, GRAY, WHITE);
                drawEndStripes(g, cx, cy, r, 4);
                break;
            }
            case SIGN_SHARP_TURN: {
                int inPad = max(5, (int)roundf(8 * s));
                g.fillTriangle(cx, cy - r, cx - r, cy + (int)roundf(r * 0.82f), cx + r, cy + (int)roundf(r * 0.82f), RED);
                g.fillTriangle(cx, cy - r + inPad, cx - r + inPad, cy + (int)roundf(r * 0.65f), cx + r - inPad, cy + (int)roundf(r * 0.65f), AMBER);
                g.drawWideLine(cx - (int)roundf(4 * s), cy + (int)roundf(13 * s), cx - (int)roundf(4 * s), cy - (int)roundf(1 * s), max(2, (int)roundf(4.5f * s)), BLACK, AMBER);
                g.drawWideLine(cx - (int)roundf(4 * s), cy - (int)roundf(1 * s), cx + (int)roundf(9 * s),  cy - (int)roundf(1 * s), max(2, (int)roundf(4.5f * s)), BLACK, AMBER);
                break;
            }
            case SIGN_SCHOOL_ZONE: {
                int inPad = max(5, (int)roundf(8 * s));
                g.fillTriangle(cx, cy - r, cx - r, cy + (int)roundf(r * 0.82f), cx + r, cy + (int)roundf(r * 0.82f), RED);
                g.fillTriangle(cx, cy - r + inPad, cx - r + inPad, cy + (int)roundf(r * 0.65f), cx + r - inPad, cy + (int)roundf(r * 0.65f), AMBER);
                g.fillSmoothCircle(cx - (int)roundf(5 * s), cy - (int)roundf(2 * s), max(2, (int)roundf(3.5f * s)), BLACK, AMBER);
                g.fillRect(cx - (int)roundf(8 * s), cy + (int)roundf(3 * s), max(3, (int)roundf(6 * s)), max(4, (int)roundf(10 * s)), BLACK);
                g.fillSmoothCircle(cx + (int)roundf(6 * s), cy + (int)roundf(3 * s), max(1, (int)roundf(2.6f * s)), BLACK, AMBER);
                g.fillRect(cx + (int)roundf(3 * s), cy + (int)roundf(7 * s), max(2, (int)roundf(5 * s)), max(3, (int)roundf(6 * s)), BLACK);
                break;
            }
            case SIGN_END_SPEED_LIMIT: {
                g.fillSmoothCircle(cx, cy, r, BLACK, WHITE);
                g.fillSmoothCircle(cx, cy, max(2, r - 2), WHITE, BLACK);
                char numBuf[8];
                if (speedLimit > 0) snprintf(numBuf, sizeof(numBuf), "%u", speedLimit);
                else snprintf(numBuf, sizeof(numBuf), "60");
                g.setTextDatum(MC_DATUM);
                g.setTextColor(GRAY);
                g.drawString(numBuf, cx, cy + 1, (r >= 26) ? 4 : 2);
                drawEndStripes(g, cx, cy, r, 4);
                break;
            }
            case SIGN_END_ALL_RESTRICTIONS: {
                g.fillSmoothCircle(cx, cy, r, BLACK, WHITE);
                g.fillSmoothCircle(cx, cy, max(2, r - 2), WHITE, BLACK);
                drawEndStripes(g, cx, cy, r, 5);
                break;
            }
            case SIGN_NO_ENTRY: {
                g.fillSmoothCircle(cx, cy, r, RED, WHITE);
                int bh = max(5, (int)roundf(r * 0.36f));
                g.fillSmoothRoundRect(cx - (int)(r * 0.65f), cy - bh / 2, (int)(r * 1.3f), bh, 3, WHITE, RED);
                break;
            }
            case SIGN_NO_LEFT_TURN: {
                g.fillSmoothCircle(cx, cy, r, RED, WHITE);
                g.fillSmoothCircle(cx, cy, r - ringW, WHITE, RED);
                int lw = max(2, (int)roundf(4.5f * s));
                g.drawWideLine(cx + (int)roundf(7 * s), cy + (int)roundf(13 * s), cx + (int)roundf(7 * s), cy - (int)roundf(4 * s), lw, BLACK, WHITE);
                g.drawWideLine(cx + (int)roundf(7 * s), cy - (int)roundf(4 * s), cx - (int)roundf(9 * s), cy - (int)roundf(4 * s), lw, BLACK, WHITE);
                g.fillTriangle(cx - (int)roundf(15 * s), cy - (int)roundf(4 * s), cx - (int)roundf(6 * s), cy - (int)roundf(10 * s), cx - (int)roundf(6 * s), cy + (int)roundf(2 * s), BLACK);
                g.drawWideLine(cx - r + (int)roundf(9 * s), cy - r + (int)roundf(9 * s), cx + r - (int)roundf(9 * s), cy + r - (int)roundf(9 * s), lw, RED, WHITE);
                break;
            }
            case SIGN_NO_RIGHT_TURN: {
                g.fillSmoothCircle(cx, cy, r, RED, WHITE);
                g.fillSmoothCircle(cx, cy, r - ringW, WHITE, RED);
                int lw = max(2, (int)roundf(4.5f * s));
                g.drawWideLine(cx - (int)roundf(7 * s), cy + (int)roundf(13 * s), cx - (int)roundf(7 * s), cy - (int)roundf(4 * s), lw, BLACK, WHITE);
                g.drawWideLine(cx - (int)roundf(7 * s), cy - (int)roundf(4 * s), cx + (int)roundf(9 * s), cy - (int)roundf(4 * s), lw, BLACK, WHITE);
                g.fillTriangle(cx + (int)roundf(15 * s), cy - (int)roundf(4 * s), cx + (int)roundf(6 * s), cy - (int)roundf(10 * s), cx + (int)roundf(6 * s), cy + (int)roundf(2 * s), BLACK);
                g.drawWideLine(cx - r + (int)roundf(9 * s), cy - r + (int)roundf(9 * s), cx + r - (int)roundf(9 * s), cy + r - (int)roundf(9 * s), lw, RED, WHITE);
                break;
            }
            case SIGN_NO_UTURN: {
                g.fillSmoothCircle(cx, cy, r, RED, WHITE);
                g.fillSmoothCircle(cx, cy, r - ringW, WHITE, RED);
                int lw = max(2, (int)roundf(3.8f * s));
                int ur = max(5, (int)roundf(8.5f * s));
                g.drawWideLine(cx + ur, cy + (int)roundf(12 * s), cx + ur, cy - (int)roundf(3 * s), lw, BLACK, WHITE);
                g.drawSmoothArc(cx, cy - (int)roundf(3 * s), ur, max(2, ur - lw), 90, 270, BLACK, WHITE, true);
                g.drawWideLine(cx - ur, cy - (int)roundf(3 * s), cx - ur, cy + (int)roundf(8 * s), lw, BLACK, WHITE);
                g.fillTriangle(cx - ur, cy + (int)roundf(14 * s), cx - ur - (int)roundf(5 * s), cy + (int)roundf(5 * s), cx - ur + (int)roundf(5 * s), cy + (int)roundf(5 * s), BLACK);
                g.drawWideLine(cx - r + (int)roundf(9 * s), cy - r + (int)roundf(9 * s), cx + r - (int)roundf(9 * s), cy + r - (int)roundf(9 * s), max(2, (int)roundf(4.5f * s)), RED, WHITE);
                break;
            }
            case SIGN_NO_PARKING: {
                g.fillSmoothCircle(cx, cy, r, RED, WHITE);
                g.fillSmoothCircle(cx, cy, max(4, r - ringW - 1), BLUE, RED);
                g.drawWideLine(cx - r + (int)roundf(9 * s), cy - r + (int)roundf(9 * s), cx + r - (int)roundf(9 * s), cy + r - (int)roundf(9 * s), max(3, (int)roundf(5 * s)), RED, BLUE);
                break;
            }
            default:
                break;
        }
    }

    // Shared exact Speed/AI Camera icon matching reference (orange-red ring + tilted black CCTV)
    template <typename Gfx>
    static void drawCctvCameraIcon(Gfx& g, int cx, int cy, int r) {
        const uint16_t RING_ORANGE = 0xEA63; // #EA4E1B thick outer ring
        const uint16_t WHITE       = 0xFFFF;
        const uint16_t BLACK       = 0x0000;

        int ringW = max(3, r / 5);
        g.fillSmoothCircle(cx, cy, r, RING_ORANGE, WHITE);
        g.fillSmoothCircle(cx, cy, r - ringW, WHITE, RING_ORANGE);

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
        g.fillSmoothCircle(rotX(-10, -5), rotY(-10, -5), capR, BLACK, WHITE);
        g.fillSmoothCircle(rotX(  8, -5), rotY(  8, -5), capR, BLACK, WHITE);
        g.fillSmoothCircle(rotX(  8,  3), rotY(  8,  3), capR, BLACK, WHITE);
        g.fillSmoothCircle(rotX(-10,  3), rotY(-10,  3), capR, BLACK, WHITE);

        // Lens hood protruding down-right
        int lx0 = rotX(10, -3.5f), ly0 = rotY(10, -3.5f);
        int lx1 = rotX(15, -4.5f), ly1 = rotY(15, -4.5f);
        int lx2 = rotX(15,  3.5f), ly2 = rotY(15,  3.5f);
        int lx3 = rotX(10,  2.5f), ly3 = rotY(10,  2.5f);
        g.fillTriangle(lx0, ly0, lx1, ly1, lx2, ly2, BLACK);
        g.fillTriangle(lx0, ly0, lx2, ly2, lx3, ly3, BLACK);

        // Small white indicator dot near bottom-right of camera body
        g.fillSmoothCircle(rotX(5.0f, 1.0f), rotY(5.0f, 1.0f), max(1, (int)roundf(1.2f * s)), WHITE, BLACK);

        // Curved wall-mount arm + vertical wall plate (bottom-left, upright)
        int mx = cx - (int)roundf(15.0f * s);
        int myTop = cy + (int)roundf(2.0f * s);
        int myBot = cy + (int)roundf(13.0f * s);
        int plateW = max(2, (int)roundf(2.6f * s));
        g.fillSmoothRoundRect(mx, myTop, plateW, myBot - myTop, 1, BLACK, WHITE);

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
            g.fillSmoothRoundRect(px, py, pw, ph, ph / 2, PILL_ORANGE, WHITE);
            g.setTextDatum(MC_DATUM);
            g.setTextColor(WHITE); // transparent bg
            g.drawString(distBuf, cx, py + ph / 2 + 1, (r >= 26) ? 2 : 1);
        }
    }

    // Compact mini traffic-light icon for simultaneous corner badge
    template <typename Gfx>
    static void drawMiniTrafficLightIcon(Gfx& g, int cx, int cy, int r) {
        const uint16_t RING_ORANGE = 0xEA63;
        const uint16_t WHITE       = 0xFFFF;
        const uint16_t BLACK       = 0x0000;
        const uint16_t RED         = 0xE084;
        const uint16_t AMBER       = 0xFFE0;
        int ringW = max(3, r / 5);
        g.fillSmoothCircle(cx, cy, r, RING_ORANGE, WHITE);
        g.fillSmoothCircle(cx, cy, r - ringW, WHITE, RING_ORANGE);
        int th = (int)roundf(r * 1.15f);
        int tw = max(8, (int)roundf(r * 0.56f));
        g.fillSmoothRoundRect(cx - tw / 2, cy - th / 2, tw, th, 3, BLACK, WHITE);
        int lr = max(2, r / 7);
        g.fillSmoothCircle(cx, cy - th / 3, lr, RED, BLACK);
        g.fillSmoothCircle(cx, cy, lr, AMBER, BLACK);
        g.fillSmoothCircle(cx, cy + th / 3, lr, 0x07E0, BLACK);
    }

    // Icon-only Road / Traffic Sign Card (supports simultaneous sign + camera badge!)
    void drawRoadSignCard(TFT_eSprite& spr, int x, int y, int cw, int ch,
                          const HudData& data, const HudTheme& th) {
        uint8_t activeCam = (data.cameraAlert == SIGN_SPEED_CAM || data.cameraAlert == SIGN_RED_LIGHT_CAM)
                                ? data.cameraAlert : SIGN_NONE;
        int32_t activeCamDist = (activeCam != SIGN_NONE) ? data.cameraDist : 0;
        uint8_t activeSign = data.roadSign;
        int32_t activeSignDist = data.signDist;
        // Backward compatibility if a legacy packet sent camera inside roadSign
        if (activeSign == SIGN_SPEED_CAM || activeSign == SIGN_RED_LIGHT_CAM) {
            if (activeCam == SIGN_NONE) {
                activeCam = activeSign;
                activeCamDist = activeSignDist;
            }
            activeSign = SIGN_NONE;
            activeSignDist = 0;
        }
        bool hasCam = (activeCam != SIGN_NONE);
        bool hasSign = (activeSign != SIGN_NONE);
        bool camOnly = (hasCam && !hasSign);
        const uint16_t RING_ORANGE = 0xEA63;
        const uint16_t PILL_ORANGE = 0xF440;

        uint16_t borderCol = th.border;
        if (camOnly) {
            borderCol = (activeCam == SIGN_SPEED_CAM) ? RING_ORANGE : th.danger;
        } else if (hasSign) {
            if (activeSign == SIGN_NO_OVERTAKE || activeSign == SIGN_NO_ENTRY ||
                activeSign == SIGN_NO_LEFT_TURN || activeSign == SIGN_NO_RIGHT_TURN ||
                activeSign == SIGN_NO_UTURN || activeSign == SIGN_NO_PARKING) {
                borderCol = th.danger;
            } else if (activeSign == SIGN_SHARP_TURN || activeSign == SIGN_SCHOOL_ZONE) {
                borderCol = th.warning;
            } else {
                borderCol = th.primary;
            }
        }

        fillBorderedRoundRect(spr, x, y, cw, ch, 12, th.surface, borderCol, th.bg);

        bool showDist = camOnly ? (activeCamDist > 0) : (hasSign && activeSignDist > 0);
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

        if (camOnly) {
            if (activeCam == SIGN_SPEED_CAM) {
                drawCameraAlertBadge(spr, cx, cy, r, showDist ? activeCamDist : 0);
                return; // Badge already draws the overlapping orange distance pill!
            }
            // Full-size orange-ring red-light camera badge (anti-aliased)
            spr.fillSmoothCircle(cx, cy, r, RING_ORANGE, th.surface);
            spr.fillSmoothCircle(cx, cy, r - 6, WHITE, RING_ORANGE);
            spr.fillSmoothRoundRect(cx - 10, cy - 20, 20, 40, 5, BLACK, WHITE);
            spr.fillSmoothCircle(cx, cy - 11, 5, RED, BLACK);
            spr.fillSmoothCircle(cx, cy, 5, AMBER, BLACK);
            spr.fillSmoothCircle(cx, cy + 11, 5, 0x07E0, BLACK);
            if (showDist) {
                char distBuf[16];
                if (activeCamDist >= 1000) snprintf(distBuf, sizeof(distBuf), "%.1fkm", activeCamDist / 1000.0f);
                else snprintf(distBuf, sizeof(distBuf), "%ldm", (long)activeCamDist);
                int pw = max(52, (int)roundf(r * 1.9f));
                int ph = 18;
                int px = cx - pw / 2;
                int py = cy + r - ph + 6;
                spr.fillSmoothRoundRect(px, py, pw, ph, ph / 2, PILL_ORANGE, th.surface);
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(WHITE);
                spr.drawString(distBuf, cx, py + ph / 2 + 1, 2);
            }
            return;
        }

        switch (activeSign) {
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

        // Only show distance pill if sign has a real distance
        if (showDist) {
            char distBuf[16];
            if (activeSignDist >= 1000) {
                snprintf(distBuf, sizeof(distBuf), "%.1fkm", activeSignDist / 1000.0f);
            } else {
                snprintf(distBuf, sizeof(distBuf), "%ldm", (long)activeSignDist);
            }
            int pw = max(52, (int)roundf(r * 1.9f));
            int ph = 18;
            int px = cx - pw / 2;
            int py = y + ch - 23;
            spr.fillRoundRect(px, py, pw, ph, ph / 2, th.surfaceAlt);
            spr.drawRoundRect(px, py, pw, ph, ph / 2, borderCol);
            spr.setTextDatum(MC_DATUM);
            spr.setTextColor(th.textMain); // transparent bg
            spr.drawString(distBuf, cx, py + ph / 2 + 1, 1);
        }

        // Simultaneous camera/traffic-light mini badge in top-left corner when BOTH are active
        if (hasCam && hasSign) {
            int mr = 14;
            int mcx = x + 20;
            int mcy = y + 20;
            if (activeCam == SIGN_SPEED_CAM) {
                drawCctvCameraIcon(spr, mcx, mcy, mr);
            } else {
                drawMiniTrafficLightIcon(spr, mcx, mcy, mr);
            }
        }
    }

    // Bright vivid red perimeter warning border usable on both TFT_eSprite and TFT_eSPI
    template <typename Gfx>
    static void drawOverspeedBorder(Gfx& g, int w, int h, int thickness, uint16_t color) {
        for (int i = 0; i < thickness; i++) {
            g.drawRect(i, i, w - 2 * i, h - 2 * i, color);
        }
    }

    // Icon-only Round Max Speed Limit Sign (ZERO white box overflow!)
    void drawSpeedLimitCard(TFT_eSprite& spr, int x, int y, int cw, int ch,
                            const HudData& data, const HudTheme& th) {
        bool hasLimit = (data.speedLimit > 0);
        bool overSpeed = hasLimit && ((int)roundf(smoothSpeed) > (int)data.speedLimit);
        bool blink = overSpeed && ((millis() / 280) % 2 == 0);

        fillBorderedRoundRect(spr, x, y, cw, ch, 12, blink ? 0x4000 : th.surface, overSpeed ? 0xF800 : th.border, th.bg);

        int cx = x + cw / 2;
        int cy = y + ch / 2;
        int r = min(cw / 2 - 8, ch / 2 - 8);
        r = constrain(r, 34, 48);

        const uint16_t SIGN_RED   = 0xE084;
        const uint16_t SIGN_WHITE = 0xFFFF;
        const uint16_t SIGN_BLACK = 0x0841;

        uint16_t cardBg = blink ? 0x4000 : th.surface;
        spr.fillSmoothCircle(cx, cy, r, hasLimit ? SIGN_RED : th.border, cardBg);
        spr.fillSmoothCircle(cx, cy, r - 8, hasLimit ? SIGN_WHITE : th.surfaceAlt, hasLimit ? SIGN_RED : th.border);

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

        // Flash color-coded border around entire screen: Yellow (-5), Orange (-2), Red (> limit)
        uint8_t alertLvl = speedAlertLevel((int32_t)roundf(smoothSpeed), data.speedLimit);
        if (alertLvl > 0 && ((millis() / alertBlinkMs(alertLvl)) % 2 == 0)) {
            drawOverspeedBorder(spr, w, h, 5, alertColor565(alertLvl));
        }
    }

    // Native 16-bit RGB565 (65,536 colors, zero banding!) anti-aliased card renderer.
    // Pushes each card independently from one reusable card sprite -> ultra crisp & less heap!
    void renderHud16(TFT_eSPI& tft, TFT_eSprite& cardSpr, int w, int h,
                     const HudData& data, uint8_t themeIdx, bool bleConn, bool fullClear) {
        const HudTheme& th = HUD_THEMES[themeIdx % 4];
        bool landscape = (w > h);
        if (fullClear) {
            tft.setSwapBytes(false);
            tft.fillScreen(th.bg);
            lastClassicBorderColor = 0;
        }

        auto pushCard = [&](int tx, int ty, int cw, int ch) {
            cardSpr.pushSprite(tx, ty, 0, 0, cw, ch);
        };

        // 1) Status bar (draw straight to tft in 16-bit if wider than cardSpr)
        if (cardSpr.width() >= w && cardSpr.height() >= 27) {
            cardSpr.fillRect(0, 0, w, 27, th.surface);
            drawStatusBar(cardSpr, w, th, bleConn, data.gpsLive, data.clockText);
            pushCard(0, 0, w, 27);
        } else {
            drawStatusBar(tft, w, th, bleConn, data.gpsLive, data.clockText);
        }

        if (landscape) {
            // 2) Hero turn card (304x76)
            int hw = w - 16, hh = 76;
            cardSpr.fillRect(0, 0, hw, hh, th.bg);
            fillBorderedRoundRect(cardSpr, 0, 0, hw, hh, 12, th.surface, th.border, th.bg);
            drawManeuverArrow(cardSpr, 46, 38, 26, data.maneuver, th.primary, th.surface);

            char dBuf[20];
            snprintf(dBuf, sizeof(dBuf), "%ld %s", (long)data.distValue, data.distUnit.c_str());
            cardSpr.setTextDatum(ML_DATUM);
            cardSpr.setTextColor(th.textMain);
            cardSpr.drawString(dBuf, 94, 32, 4);

            char sBuf[16];
            snprintf(sBuf, sizeof(sBuf), "%d %s", (int)roundf(smoothSpeed), data.speedUnit.c_str());
            fillBorderedRoundRect(cardSpr, hw - 78, 14, 68, 28, 8, th.surfaceAlt, th.border, th.surface);
            cardSpr.setTextDatum(MC_DATUM);
            cardSpr.setTextColor(th.primary);
            cardSpr.drawString(sBuf, hw - 44, 28, 2);

            int barX = 94, barY = 60, barW = hw - 106;
            cardSpr.fillSmoothRoundRect(barX, barY, barW, 6, 3, th.surfaceAlt, th.surface);
            int fillW = (int)(barW * smoothProgress);
            if (fillW > 2) cardSpr.fillSmoothRoundRect(barX, barY, fillW, 6, 3, th.primary, th.surfaceAlt);
            pushCard(8, 32, hw, hh);

            // 3) Road sign card (150x118)
            cardSpr.fillRect(0, 0, 150, 118, th.bg);
            drawRoadSignCard(cardSpr, 0, 0, 150, 118, data, th);
            pushCard(8, 114, 150, 118);

            // 4) Speed limit card (w-172 x 118)
            int lw = w - 172;
            cardSpr.fillRect(0, 0, lw, 118, th.bg);
            drawSpeedLimitCard(cardSpr, 0, 0, lw, 118, data, th);
            pushCard(164, 114, lw, 118);
        } else {
            // 2) Hero turn card (224x112)
            int hw = w - 16, hh = 112;
            cardSpr.fillRect(0, 0, hw, hh, th.bg);
            fillBorderedRoundRect(cardSpr, 0, 0, hw, hh, 12, th.surface, th.border, th.bg);
            drawManeuverArrow(cardSpr, 50, 50, 32, data.maneuver, th.primary, th.surface);

            char dBuf[20];
            snprintf(dBuf, sizeof(dBuf), "%ld %s", (long)data.distValue, data.distUnit.c_str());
            cardSpr.setTextDatum(MC_DATUM);
            cardSpr.setTextColor(th.textMain);
            cardSpr.drawString(dBuf, 152, 40, 4);

            char sBuf[16];
            snprintf(sBuf, sizeof(sBuf), "%d %s", (int)roundf(smoothSpeed), data.speedUnit.c_str());
            cardSpr.setTextColor(th.primary);
            cardSpr.drawString(sBuf, 152, 70, 2);

            cardSpr.fillSmoothRoundRect(10, 95, hw - 20, 7, 3, th.surfaceAlt, th.surface);
            int fw = (int)((hw - 20) * smoothProgress);
            if (fw > 2) cardSpr.fillSmoothRoundRect(10, 95, fw, 7, 3, th.primary, th.surfaceAlt);
            pushCard(8, 32, hw, hh);

            // 3) Road sign card (110x122)
            cardSpr.fillRect(0, 0, 110, 122, th.bg);
            drawRoadSignCard(cardSpr, 0, 0, 110, 122, data, th);
            pushCard(8, 152, 110, 122);

            // 4) Speed limit card (w-132 x 122)
            int lw = w - 132;
            cardSpr.fillRect(0, 0, lw, 122, th.bg);
            drawSpeedLimitCard(cardSpr, 0, 0, lw, 122, data, th);
            pushCard(124, 152, lw, 122);

            // 5) Bottom ETA bar (224x30)
            cardSpr.fillRect(0, 0, hw, 30, th.bg);
            fillBorderedRoundRect(cardSpr, 0, 0, hw, 30, 10, th.surface, th.border, th.bg);
            cardSpr.setTextDatum(ML_DATUM);
            cardSpr.setTextColor(th.secondary);
            cardSpr.drawString("ETA " + data.eta, 10, 15, 2);
            cardSpr.setTextDatum(MR_DATUM);
            cardSpr.setTextColor(th.textMain);
            cardSpr.drawString(data.remain, hw - 10, 15, 2);
            pushCard(8, 282, hw, 30);
        }

        // Flash crisp 5px color-coded border around entire screen: Yellow (-5), Orange (-2), Red (> limit)
        uint8_t alertLvl = speedAlertLevel((int32_t)roundf(smoothSpeed), data.speedLimit);
        uint16_t borderColor = (alertLvl > 0 && ((millis() / alertBlinkMs(alertLvl)) % 2 == 0))
                                   ? alertColor565(alertLvl) : 0;
        if (borderColor != 0) {
            drawOverspeedBorder(tft, w, h, 5, borderColor);
        } else if (lastClassicBorderColor != 0) {
            drawOverspeedBorder(tft, w, h, 5, th.bg);
            tft.fillRect(0, 0, w, 5, th.surface);
            tft.fillRect(0, 5, 5, 22, th.surface);
            tft.fillRect(w - 5, 5, 5, 22, th.surface);
        }
        lastClassicBorderColor = borderColor;
    }
};
