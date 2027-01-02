// ============================================================================
// classic_hud_ui.h — Light Icy-Cyan Classic HUD for ESP32-2432S028 (uiStyle = 0)
// Matches the clean automotive layout:
//   - Top-left: ONLY the GOFA connection status dot (no vehicle/heading text, no speaker/settings)
//   - Left: Large live speed + KM/H + borderless GOFA camera icon(s) with distance
//   - Center: ENLARGED max speed-limit circle + "QUÁ TỐC ĐỘ" pill on overspeed
//   - Right: Borderless stacked GOFA non-camera traffic signs
//   - Bottom: Rounded icy-cyan turn card with green square curved arrow,
//             distance + Vietnamese maneuver label, scrolling Vietnamese street name,
//             ETA/clock time & remaining distance
//   - Keeps Yellow (-5..-3), Orange (-2..0), Red (> limit) flashing perimeter border
// Uses the shared 16-bit RGB565 horizontal strip sprite (zero extra heap vs Map 2D!)
// ============================================================================
#pragma once
#include <Arduino.h>
#include <TFT_eSPI.h>
#include <math.h>
#include "hud_ui.h"
#include "vn_font_13.h"
#include "gofa_draw.h"

class ClassicHudUiRenderer {
public:
    // Icy-cyan light automotive palette (RGB565)
    static constexpr uint16_t COL_BG         = 0xE7BE; // #E3F5F7 soft icy cyan
    static constexpr uint16_t COL_CARD_BG    = 0xCF7E; // #C8EDF2 bottom rounded card
    static constexpr uint16_t COL_CARD_BD    = 0x8E9B; // #8CD3DE card border
    static constexpr uint16_t COL_GREEN_BOX  = 0x0C49; // #0F8A4D maneuver square
    static constexpr uint16_t COL_INK        = 0x1146; // #102A33 dark teal ink
    static constexpr uint16_t COL_MUTED      = 0x3B0D; // #3D616C muted teal label
    static constexpr uint16_t COL_CRIMSON    = 0xE0E9; // #E11D48 overspeed red
    static constexpr uint16_t COL_ORANGE     = 0xEAC1; // #EA580C warning orange
    static constexpr uint16_t COL_YELLOW     = 0xFE60; // #FACC15 approach yellow
    static constexpr uint16_t COL_WHITE      = 0xFFFF;
    static constexpr uint16_t COL_DOT_OK     = 0x262B; // #22C55E GOFA connected
    static constexpr uint16_t COL_DOT_OK_H   = 0xBFBA; // #BBF7D0 soft green halo
    static constexpr uint16_t COL_DOT_OFF    = 0xEA28; // #EF4444 GOFA disconnected
    static constexpr uint16_t COL_DOT_OFF_H  = 0xFE59; // #FECACA soft red halo
    static constexpr uint16_t COL_SIGN_RING  = 0xE129; // #E52548 speed sign ring
    static constexpr uint16_t COL_SIGN_TEXT  = 0x0841; // near-black digits

    struct ClassicPalette {
        uint16_t bg;
        uint16_t cardBg;
        uint16_t cardBd;
        uint16_t ink;
        uint16_t muted;
        uint16_t dotHaloOk;
        uint16_t dotHaloOff;
    };

    static ClassicPalette paletteFor(uint8_t mode) {
        if (mode == 1) {
            // Cyan nhat (#DDF8FC) — synced with REPINAV
            return { 0xDFDF, 0xC79E, 0x8E9B, 0x09C9, 0x330E, 0xBFBA, 0xFE59 };
        }
        if (mode == 2) {
            // Cyan dam (#062C36) — synced with REPINAV night cockpit
            return { 0x0166, 0x0A2A, 0x134F, 0xF7FF, 0x8EDC, 0x0A6B, 0x48A4 };
        }
        // Trang (#FFFFFF) — default synced with REPINAV
        return { 0xFFFF, 0xF7BE, 0xCE79, 0x1947, 0x5B2E, 0xBFBA, 0xFE59 };
    }

    ClassicPalette curPal            = paletteFor(0);
    uint8_t       lastBgMode         = 255;
    bool          needsFullRedraw    = true;
    int32_t       lastSpdInt         = -999;
    uint16_t      lastLimit          = 65535;
    uint8_t       lastAlertLevel     = 255;
    uint16_t      lastBorderColor    = 0;
    uint8_t       lastGofaConn       = 255;
    uint8_t       lastManeuver       = 255;
    int32_t       lastDist           = -1;
    String        lastDistUnit       = "";
    String        lastDistText       = "";
    String        lastStreetVn       = "";
    String        lastEtaClock       = "";
    String        lastClockTop       = "";
    String        lastRemain         = "";
    uint8_t       lastCamCnt         = 255;
    int8_t        lastCamIds[2]      = {-99, -99};
    int32_t       lastCamDists[2]    = {-1, -1};
    uint8_t       lastCamFallback    = 255;
    int32_t       lastCamFbDist      = -1;
    uint8_t       lastSgnCnt         = 255;
    int8_t        lastSgnIds[3]      = {-99, -99, -99};
    int32_t       lastSgnDists[3]    = {-1, -1, -1};
    uint8_t       lastSgnFallback    = 255;
    int32_t       lastSgnFbDist      = -1;
    int           streetScrollPx     = 0;
    unsigned long lastStreetScrollMs = 0;
    unsigned long lastPushMs         = 0;

    void invalidate() {
        needsFullRedraw = true;
        lastBgMode = 255;
        lastSpdInt = -999;
        lastLimit = 65535;
        lastAlertLevel = 255;
        lastBorderColor = 0;
        lastGofaConn = 255;
        lastManeuver = 255;
        lastDist = -1;
        lastDistUnit = "";
        lastDistText = "";
        lastStreetVn = "";
        lastEtaClock = "";
        lastClockTop = "";
        lastRemain = "";
        lastCamCnt = 255;
        lastCamFallback = 255;
        lastSgnCnt = 255;
        lastSgnFallback = 255;
        streetScrollPx = 0;
    }

    static String formatCompactDist(int32_t meters) {
        if (meters <= 0) return "";
        if (meters >= 1000) {
            char b[16];
            snprintf(b, sizeof(b), "%.1fkm", meters / 1000.0f);
            String out(b);
            out.replace('.', ',');
            return out;
        }
        return String((long)meters) + "m";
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

    static int fallbackGofaSignId(uint8_t code) {
        switch (code) {
            case SIGN_SPEED_CAM:       return 24;
            case SIGN_RED_LIGHT_CAM:   return 25;
            case SIGN_RESIDENTIAL_IN:  return 11;
            case SIGN_RESIDENTIAL_OUT: return 12;
            case SIGN_NO_OVERTAKE:     return 9;
            case SIGN_END_NO_OVERTAKE: return 10;
            case SIGN_NO_LEFT_TURN:    return 17;
            case SIGN_NO_RIGHT_TURN:   return 18;
            case SIGN_NO_UTURN:        return 19;
            case SIGN_NO_PARKING:      return 13;
            default:                   return -1;
        }
    }

    // Strip-safe anti-aliased UTF-8 Vietnamese text renderer with optional faux bold
    static void vnDrawTextSprite(TFT_eSprite& spr, int startX, int baselineY,
                                 int clipX0, int clipX1,
                                 const String& text, uint16_t fgColor, uint16_t bgColor,
                                 int yOff, bool bold = false) {
        int sprW = spr.width();
        int sprH = spr.height();
        int by = baselineY - yOff;
        if (by + 6 < 0 || by - 16 >= sprH) return;
        int c0 = max(0, clipX0);
        int c1 = min(sprW, clipX1);
        if (c0 >= c1) return;

        const char* s = text.c_str();
        size_t len = text.length(), i = 0;
        int penX = startX;
        VnGlyph g;
        while (i < len) {
            uint32_t cp = vnNextUtf8(s, len, i);
            if (cp > 0xFFFF || !vnFindGlyph((uint16_t)cp, g)) {
                penX += 5;
                continue;
            }
            if (g.w > 0 && g.h > 0) {
                int gx = penX + g.xOff;
                int gy = by + g.yOff;
                if (gx + g.w + (bold ? 1 : 0) > c0 && gx < c1) {
                    int total = (int)g.w * (int)g.h;
                    for (int p = 0; p < total; p++) {
                        uint8_t packed = pgm_read_byte(&VN_FONT_13_BITMAPS[g.offset + (p >> 1)]);
                        uint8_t a4 = (p & 1) ? (packed & 0x0F) : (packed >> 4);
                        if (a4 == 0) continue;
                        int px = gx + (p % g.w);
                        int py = gy + (p / g.w);
                        if (py < 0 || py >= sprH) continue;
                        uint16_t col = (a4 >= 14) ? fgColor : vnBlend565(bgColor, fgColor, a4 * 17);
                        if (px >= c0 && px < c1) {
                            spr.drawPixel(px, py, col);
                        }
                        if (bold && a4 >= 7 && (px + 1) >= c0 && (px + 1) < c1) {
                            spr.drawPixel(px + 1, py, col);
                        }
                    }
                }
            }
            penX += g.xAdv;
            if (penX >= c1) break;
        }
    }

    static void drawCenteredVnSprite(TFT_eSprite& spr, int cx, int baselineY,
                                     const String& text, uint16_t fgColor, uint16_t bgColor,
                                     int yOff, bool bold = false) {
        int tw = vnMeasureText(text) + (bold ? 1 : 0);
        vnDrawTextSprite(spr, cx - tw / 2, baselineY, 0, spr.width(), text, fgColor, bgColor, yOff, bold);
    }

    // Smooth solid-white curved maneuver arrow (zero green bleed / seam at corners!)
    static void drawCurvedArrowSprite(TFT_eSprite& spr, int cx, int cy, int r, uint8_t m,
                                      uint16_t col, uint16_t bgCol, int yOff) {
        float scy = (float)(cy - yOff);
        if (scy + r + 8 < 0 || scy - r - 8 > (int)spr.height()) return;

        auto capsule = [&](float x0, float y0, float x1, float y1, float halfW) {
            float sy0 = y0 - yOff;
            float sy1 = y1 - yOff;
            float dx = x1 - x0;
            float dy = sy1 - sy0;
            float lenSq = dx * dx + dy * dy;
            int rc = max(1, (int)lroundf(halfW));
            if (lenSq < 0.04f) {
                spr.fillCircle((int)lroundf(x0), (int)lroundf(sy0), rc, col);
                return;
            }
            float inv = 1.0f / sqrtf(lenSq);
            float nx = (-dy * inv) * halfW;
            float ny = (dx * inv) * halfW;
            int ax  = (int)lroundf(x0 + nx), ay  = (int)lroundf(sy0 + ny);
            int bx  = (int)lroundf(x0 - nx), by  = (int)lroundf(sy0 - ny);
            int cxp = (int)lroundf(x1 - nx), cyp = (int)lroundf(sy1 - ny);
            int dxp = (int)lroundf(x1 + nx), dyp = (int)lroundf(sy1 + ny);
            spr.fillTriangle(ax, ay, bx, by, cxp, cyp, col);
            spr.fillTriangle(ax, ay, cxp, cyp, dxp, dyp, col);
            spr.fillCircle((int)lroundf(x0), (int)lroundf(sy0), rc, col);
            spr.fillCircle((int)lroundf(x1), (int)lroundf(sy1), rc, col);
        };
        auto tl = [&](float x0, float y0, float x1, float y1) {
            capsule(x0, y0, x1, y1, 1.15f);
        };
        auto quadCurve = [&](float x0, float y0, float ctrlX, float ctrlY, float x2, float y2) {
            constexpr int STEPS = 10;
            float px = x0, py = y0;
            for (int i = 1; i <= STEPS; i++) {
                float t = (float)i / (float)STEPS;
                float u = 1.0f - t;
                float qx = u * u * x0 + 2.0f * u * t * ctrlX + t * t * x2;
                float qy = u * u * y0 + 2.0f * u * t * ctrlY + t * t * y2;
                capsule(px, py, qx, qy, 1.15f);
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
                capsule(px, py, qx, qy, 1.1f);
                px = qx;
                py = qy;
            }
        };
        auto head = [&](float tx, float ty, float angDeg, float size = 6.2f) {
            float rad = angDeg * DEG_TO_RAD;
            float a1 = (angDeg + 142.0f) * DEG_TO_RAD;
            float a2 = (angDeg - 142.0f) * DEG_TO_RAD;
            int tipX = (int)lroundf(tx + cosf(rad) * 1.4f);
            int tipY = (int)lroundf(ty + sinf(rad) * 1.4f) - yOff;
            int b1x  = (int)lroundf(tx + cosf(a1) * size);
            int b1y  = (int)lroundf(ty + sinf(a1) * size) - yOff;
            int b2x  = (int)lroundf(tx + cosf(a2) * size);
            int b2y  = (int)lroundf(ty + sinf(a2) * size) - yOff;
            spr.fillTriangle(tipX, tipY, b1x, b1y, b2x, b2y, col);
        };

        float rf = (float)r;
        float fy = (float)cy;
        switch (m) {
            case 0: // STRAIGHT
                tl(cx, fy + rf - 1.0f, cx, fy - rf + 4.5f);
                head(cx, fy - rf + 1.5f, -90.0f, 6.4f);
                break;
            case 1: // SLIGHT_LEFT
                tl(cx + 3.5f, fy + rf - 1.0f, cx + 3.5f, fy + 2.0f);
                quadCurve(cx + 3.5f, fy + 2.0f, cx + 3.5f, fy - 2.5f, cx - 2.5f, fy - 6.5f);
                head(cx - 5.0f, fy - 8.2f, -135.0f);
                break;
            case 2: // LEFT (rounded corner)
                tl(cx + 5.0f, fy + rf - 1.0f, cx + 5.0f, fy + 1.0f);
                quadCurve(cx + 5.0f, fy + 1.0f, cx + 5.0f, fy - 4.5f, cx - 0.5f, fy - 4.5f);
                tl(cx - 0.5f, fy - 4.5f, cx - rf + 5.0f, fy - 4.5f);
                head(cx - rf + 2.0f, fy - 4.5f, 180.0f);
                break;
            case 3: // SHARP_LEFT
                tl(cx + 5.0f, fy + rf - 1.0f, cx + 5.0f, fy - 2.0f);
                quadCurve(cx + 5.0f, fy - 2.0f, cx + 5.0f, fy - 9.0f, cx - 1.5f, fy - 3.5f);
                tl(cx - 1.5f, fy - 3.5f, cx - rf + 5.0f, fy + 4.0f);
                head(cx - rf + 2.5f, fy + 6.0f, 135.0f);
                break;
            case 4: // SLIGHT_RIGHT
                tl(cx - 3.5f, fy + rf - 1.0f, cx - 3.5f, fy + 2.0f);
                quadCurve(cx - 3.5f, fy + 2.0f, cx - 3.5f, fy - 2.5f, cx + 2.5f, fy - 6.5f);
                head(cx + 5.0f, fy - 8.2f, -45.0f);
                break;
            case 5: // RIGHT (rounded corner)
                tl(cx - 5.0f, fy + rf - 1.0f, cx - 5.0f, fy + 1.0f);
                quadCurve(cx - 5.0f, fy + 1.0f, cx - 5.0f, fy - 4.5f, cx + 0.5f, fy - 4.5f);
                tl(cx + 0.5f, fy - 4.5f, cx + rf - 5.0f, fy - 4.5f);
                head(cx + rf - 2.0f, fy - 4.5f, 0.0f);
                break;
            case 6: // SHARP_RIGHT
                tl(cx - 5.0f, fy + rf - 1.0f, cx - 5.0f, fy - 2.0f);
                quadCurve(cx - 5.0f, fy - 2.0f, cx - 5.0f, fy - 9.0f, cx + 1.5f, fy - 3.5f);
                tl(cx + 1.5f, fy - 3.5f, cx + rf - 5.0f, fy + 4.0f);
                head(cx + rf - 2.5f, fy + 6.0f, 45.0f);
                break;
            case 7: // UTURN
                tl(cx + 5.0f, fy + rf - 1.0f, cx + 5.0f, fy - 2.5f);
                arcCurve(cx, fy - 2.5f, 5.0f, 0.0f, -180.0f, 12);
                tl(cx - 5.0f, fy - 2.5f, cx - 5.0f, fy + 5.5f);
                head(cx - 5.0f, fy + rf - 2.0f, 90.0f);
                break;
            case 8: // ROUNDABOUT
                arcCurve(cx, fy, max(4.0f, rf - 3.5f), -130.0f, 195.0f, 18);
                head(cx - 2.5f, fy - r + 3.5f, 15.0f, 5.5f);
                break;
            default: // ARRIVE pin
                spr.fillCircle(cx, (int)scy - 3, 6, col);
                spr.fillCircle(cx, (int)scy - 3, 2, bgCol);
                spr.fillTriangle(cx - 5, (int)scy + 1, cx + 5, (int)scy + 1, cx, (int)scy + r - 1, col);
                break;
        }
    }

    void drawSpeedLimitCircleSprite(TFT_eSprite& spr, int cx, int cy, int diam,
                                    uint16_t speedLimit, int yOff) {
        int scy = cy - yOff;
        int r = diam / 2;
        if (scy + r + 2 < 0 || scy - r - 2 > (int)spr.height()) return;

        int iconId = (speedLimit > 0) ? gofaSpeedIcon(speedLimit) : -1;
        if (iconId >= 0) {
            // Smooth bilinear anti-aliased rendering with clean edge blend into curPal.bg
            gofaDrawIconSpriteAA(spr, iconId, cx, scy, diam, curPal.bg);
            return;
        }

        // Crisp smooth vector fallback for non-standard or missing speed limits
        spr.fillSmoothCircle(cx, scy, r, (speedLimit > 0) ? COL_SIGN_RING : curPal.cardBd, curPal.bg);
        spr.fillSmoothCircle(cx, scy, max(6, r - 11), COL_WHITE, (speedLimit > 0) ? COL_SIGN_RING : curPal.cardBd);
        char buf[10];
        if (speedLimit > 0) snprintf(buf, sizeof(buf), "%u", speedLimit);
        else snprintf(buf, sizeof(buf), "--");
        spr.setTextDatum(MC_DATUM);
        spr.setTextColor((speedLimit > 0) ? COL_SIGN_TEXT : curPal.muted);
        spr.drawString(buf, cx, scy + 2, (speedLimit > 0 && speedLimit < 100 && r >= 52) ? 6 : 4);
    }

    void drawBottomTurnCard(TFT_eSprite& spr, int x, int y, int cw, int ch,
                            const HudData& data, int scrollPx, int yOff) {
        int sy = y - yOff;
        if (sy + ch < 0 || sy > (int)spr.height()) return;

        // Rounded card synced to REPINAV palette
        spr.fillSmoothRoundRect(x, sy, cw, ch, 13, curPal.cardBd, curPal.bg);
        spr.fillSmoothRoundRect(x + 1, sy + 1, cw - 2, ch - 2, 12, curPal.cardBg, curPal.cardBd);

        // Rounded green maneuver square on left
        int boxSz = min(42, ch - 14);
        int bx = x + 9;
        int by = y + (ch - boxSz) / 2;
        spr.fillSmoothRoundRect(bx, by - yOff, boxSz, boxSz, 10, COL_GREEN_BOX, curPal.cardBg);
        drawCurvedArrowSprite(spr, bx + boxSz / 2, by + boxSz / 2, boxSz / 2 - 7,
                              data.maneuver, COL_WHITE, COL_GREEN_BOX, yOff);

        // Right column: ETA/clock on top, remaining distance below
        int rightX = x + cw - 11;
        bool hasEta = (data.eta.length() > 0 && data.eta != "--:--" && data.eta != "00:00");
        String timeStr = hasEta ? data.eta : data.clockText;
        String remStr = (data.remain.length() > 0 && data.remain != "--") ? data.remain : "";
        remStr.replace('.', ',');

        spr.setTextDatum(MR_DATUM);
        spr.setTextColor(curPal.ink);
        spr.drawString(timeStr, rightX, y + ch / 2 - 11 - yOff, 2);
        if (remStr.length() > 0) {
            spr.setTextColor(curPal.muted);
            spr.drawString(remStr, rightX, y + ch / 2 + 12 - yOff, 2);
        }

        // Middle column: Distance + maneuver label (same font & size as street name!) & Vietnamese street name
        int midX = bx + boxSz + 10;
        int rightColW = (timeStr.length() > 0 || remStr.length() > 0) ? 58 : 8;
        int midMaxX = x + cw - rightColW - 8;

        String dStr = data.formattedDist();
        int dw = vnMeasureText(dStr);
        vnDrawTextSprite(spr, midX, y + ch / 2 - 7, midX, midMaxX, dStr, curPal.ink, curPal.cardBg, yOff, false);
        if (midX + dw + 7 < midMaxX) {
            String mLabel = String(maneuverLabelVi(data.maneuver));
            vnDrawTextSprite(spr, midX + dw + 7, y + ch / 2 - 7, midX + dw + 6, midMaxX, mLabel, curPal.muted, curPal.cardBg, yOff, false);
        }

        String street = (data.streetVn.length() > 0) ? data.streetVn : data.street;
        if (street.length() == 0) street = "Sẵn sàng dẫn đường";
        vnDrawTextSprite(spr, midX - scrollPx, y + ch / 2 + 16, midX, midMaxX, street, curPal.ink, curPal.cardBg, yOff, false);
    }

    void render(TFT_eSPI& tft, TFT_eSprite& spr, int w, int h,
                const HudData& data, float smoothSpeed, uint8_t bgMode = 0) {
        unsigned long now = millis();
        bool bgChanged = (bgMode != lastBgMode);
        if (bgChanged) {
            curPal = paletteFor(bgMode);
            needsFullRedraw = true;
        }
        if (!needsFullRedraw && (now - lastPushMs < 36)) return; // ~27 FPS smooth cap

        bool landscape = (w > h);
        int32_t spdInt = (int32_t)roundf(smoothSpeed);
        uint8_t alertLvl = HudUiRenderer::speedAlertLevel(spdInt, data.speedLimit);
        uint16_t borderColor = (alertLvl > 0 && ((now / HudUiRenderer::alertBlinkMs(alertLvl)) % 2 == 0))
                                   ? HudUiRenderer::alertColor565(alertLvl) : 0;

        bool hasEta = (data.eta.length() > 0 && data.eta != "--:--" && data.eta != "00:00");
        String timeStr = hasEta ? data.eta : data.clockText;
        String remStr = (data.remain.length() > 0 && data.remain != "--") ? data.remain : "";
        String street = (data.streetVn.length() > 0) ? data.streetVn : data.street;
        if (street.length() == 0) street = "Sẵn sàng dẫn đường";

        // Update marquee scroll offset for long Vietnamese street names
        int cardX = landscape ? 10 : 8;
        int cardW = w - (landscape ? 20 : 16);
        int cardH = landscape ? 56 : 60;
        int boxSz = min(42, cardH - 14);
        int midX = cardX + 9 + boxSz + 10;
        int rightColW = (timeStr.length() > 0 || remStr.length() > 0) ? 58 : 8;
        int midAvailW = max(40, (cardX + cardW - rightColW - 8) - midX);
        int streetW = vnMeasureText(street) + 1;
        bool scrollDirty = false;
        if (street != lastStreetVn) {
            streetScrollPx = 0;
            lastStreetScrollMs = now;
        }
        if (streetW > midAvailW + 2) {
            if (now - lastStreetScrollMs >= 90) {
                lastStreetScrollMs = now;
                int maxScroll = streetW - midAvailW + 24;
                streetScrollPx += 2;
                if (streetScrollPx > maxScroll) streetScrollPx = 0;
                scrollDirty = true;
            }
        } else if (streetScrollPx != 0) {
            streetScrollPx = 0;
            scrollDirty = true;
        }

        // Dirty-gate: skip expensive full-screen strip redraw when nothing changed!
        bool dataChanged = needsFullRedraw || scrollDirty ||
            spdInt != lastSpdInt ||
            data.speedLimit != lastLimit ||
            alertLvl != lastAlertLevel ||
            (uint8_t)(data.gofaConnected ? 1 : 0) != lastGofaConn ||
            data.clockText != lastClockTop ||
            data.maneuver != lastManeuver ||
            data.distValue != lastDist ||
            data.distUnit != lastDistUnit ||
            data.distText != lastDistText ||
            street != lastStreetVn ||
            timeStr != lastEtaClock ||
            remStr != lastRemain ||
            data.leftCamCount != lastCamCnt ||
            data.cameraAlert != lastCamFallback ||
            data.cameraDist != lastCamFbDist ||
            data.rightSignCount != lastSgnCnt ||
            data.roadSign != lastSgnFallback ||
            data.signDist != lastSgnFbDist;

        if (!dataChanged) {
            for (int i = 0; i < min<int>(data.leftCamCount, HudData::MAX_LEFT_CAMS); i++) {
                if (data.leftCamIcons[i] != lastCamIds[i] || data.leftCamDists[i] != lastCamDists[i]) {
                    dataChanged = true; break;
                }
            }
        }
        if (!dataChanged) {
            for (int i = 0; i < min<int>(data.rightSignCount, HudData::MAX_RIGHT_SIGNS); i++) {
                if (data.rightSignIcons[i] != lastSgnIds[i] || data.rightSignDists[i] != lastSgnDists[i]) {
                    dataChanged = true; break;
                }
            }
        }

        bool borderChanged = (borderColor != lastBorderColor);
        if (!dataChanged && !borderChanged) return;

        // Fast border-only blink update (zero strip redraw!)
        if (!dataChanged && borderChanged) {
            if (borderColor != 0) {
                HudUiRenderer::drawOverspeedBorder(tft, w, h, 5, borderColor);
            } else {
                HudUiRenderer::drawOverspeedBorder(tft, w, h, 5, curPal.bg);
            }
            lastBorderColor = borderColor;
            lastPushMs = now;
            return;
        }

        // Gather active camera icons (left)
        int camIds[2] = {-1, -1};
        int32_t camDists[2] = {0, 0};
        int camCount = 0;
        if (data.leftCamCount > 0) {
            camCount = min<int>(data.leftCamCount, 2);
            for (int i = 0; i < camCount; i++) {
                camIds[i] = data.leftCamIcons[i];
                camDists[i] = data.leftCamDists[i];
            }
        } else if (data.cameraAlert == SIGN_SPEED_CAM || data.cameraAlert == SIGN_RED_LIGHT_CAM) {
            camIds[0] = (data.cameraAlert == SIGN_RED_LIGHT_CAM) ? 25 : 24;
            camDists[0] = data.cameraDist;
            camCount = 1;
        }

        // Gather active non-camera sign icons (right)
        int sgnIds[3] = {-1, -1, -1};
        int32_t sgnDists[3] = {0, 0, 0};
        int sgnCount = 0;
        if (data.rightSignCount > 0) {
            sgnCount = min<int>(data.rightSignCount, 3);
            for (int i = 0; i < sgnCount; i++) {
                sgnIds[i] = data.rightSignIcons[i];
                sgnDists[i] = data.rightSignDists[i];
            }
        } else {
            int fb = fallbackGofaSignId(data.roadSign);
            if (fb >= 0 && fb < 23) {
                sgnIds[0] = fb;
                sgnDists[0] = data.signDist;
                sgnCount = 1;
            }
        }

        int stripH = max(20, (int)spr.height());
        tft.setSwapBytes(false);

        uint16_t speedCol = (alertLvl == 3) ? COL_CRIMSON : (alertLvl == 2) ? COL_ORANGE : curPal.ink;
        char sBuf[12];
        snprintf(sBuf, sizeof(sBuf), "%ld", (long)spdInt);

        for (int yOff = 0; yOff < h; yOff += stripH) {
            int curH = min(stripH, h - yOff);
            spr.fillRect(0, 0, w, curH, curPal.bg);

            // Top-left: GOFA connection status dot + current clock time
            int dotCx = 16, dotCy = 16;
            if (dotCy + 12 >= yOff && dotCy - 12 < yOff + curH) {
                uint16_t haloCol = data.gofaConnected ? curPal.dotHaloOk : curPal.dotHaloOff;
                uint16_t dotCol  = data.gofaConnected ? COL_DOT_OK   : COL_DOT_OFF;
                spr.fillSmoothCircle(dotCx, dotCy - yOff, 7, haloCol, curPal.bg);
                spr.fillSmoothCircle(dotCx, dotCy - yOff, 4, dotCol, haloCol);
                if (data.clockText.length() > 0) {
                    vnDrawTextSprite(spr, 29, dotCy + 4, 28, 92, data.clockText, curPal.ink, curPal.bg, yOff, false);
                }
            }

            if (landscape) {
                // === LANDSCAPE 320x240 ===
                // Left column: live speed + KM/H + enlarged camera icon(s)
                int lcx = 47;
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(speedCol);
                spr.drawString(sBuf, lcx, 50 - yOff, (spdInt >= 100) ? 4 : 6);
                spr.setTextColor(curPal.muted);
                spr.drawString("KM/H", lcx, 81 - yOff, 2);

                if (camCount == 1) {
                    int diam = 60;
                    int cy = 123;
                    gofaDrawIconSprite(spr, camIds[0], lcx, cy - yOff, diam, curPal.bg);
                    if (camDists[0] > 0) {
                        String cd = formatCompactDist(camDists[0]);
                        drawCenteredVnSprite(spr, lcx, 166, cd, COL_CRIMSON, curPal.bg, yOff, false);
                    }
                } else if (camCount >= 2) {
                    const int cxs[2] = {27, 71};
                    for (int i = 0; i < 2; i++) {
                        gofaDrawIconSprite(spr, camIds[i], cxs[i], 124 - yOff, 43, curPal.bg);
                        if (camDists[i] > 0) {
                            String cd = formatCompactDist(camDists[i]);
                            drawCenteredVnSprite(spr, cxs[i], 161, cd, COL_CRIMSON, curPal.bg, yOff, false);
                        }
                    }
                }

                // Center column: ENLARGED max speed-limit circle (132px, bilinear AA!) + status pill
                int ccx = 160;
                drawSpeedLimitCircleSprite(spr, ccx, 74, 132, data.speedLimit, yOff);
                if (alertLvl > 0) {
                    const char* pillText = (alertLvl == 3) ? "QUÁ TỐC ĐỘ" : (alertLvl == 2) ? "SÁT TỐC ĐỘ" : "GẦN TỐC ĐỘ";
                    uint16_t pillBg = (alertLvl == 3) ? COL_CRIMSON : (alertLvl == 2) ? COL_ORANGE : COL_YELLOW;
                    uint16_t pillFg = (alertLvl == 1) ? 0x1146 : COL_WHITE;
                    int pw = 108, ph = 22;
                    int px = ccx - pw / 2;
                    int py = 144;
                    if (py + ph >= yOff && py < yOff + curH) {
                        spr.fillSmoothRoundRect(px, py - yOff, pw, ph, 7, pillBg, curPal.bg);
                        drawCenteredVnSprite(spr, ccx, py + 15, String(pillText), pillFg, pillBg, yOff, false);
                    }
                }

                // Right column: enlarged borderless stacked non-camera traffic signs
                int rcx = 271;
                if (sgnCount == 1) {
                    gofaDrawIconSprite(spr, sgnIds[0], rcx, 84 - yOff, 78, curPal.bg);
                    if (sgnDists[0] > 0) {
                        drawCenteredVnSprite(spr, rcx, 140, formatCompactDist(sgnDists[0]), curPal.muted, curPal.bg, yOff, false);
                    }
                } else if (sgnCount == 2) {
                    const int cys[2] = {42, 126};
                    for (int i = 0; i < 2; i++) {
                        gofaDrawIconSprite(spr, sgnIds[i], rcx, cys[i] - yOff, 62, curPal.bg);
                        if (sgnDists[i] > 0) {
                            drawCenteredVnSprite(spr, rcx, cys[i] + 43, formatCompactDist(sgnDists[i]), curPal.muted, curPal.bg, yOff, false);
                        }
                    }
                } else if (sgnCount >= 3) {
                    const int cys[3] = {34, 89, 144};
                    for (int i = 0; i < 3; i++) {
                        gofaDrawIconSprite(spr, sgnIds[i], rcx, cys[i] - yOff, 51, curPal.bg);
                    }
                }

                // Bottom rounded turn-by-turn card
                drawBottomTurnCard(spr, cardX, 174, cardW, cardH, data, streetScrollPx, yOff);
            } else {
                // === PORTRAIT 240x320 ===
                int ccx = w / 2;
                drawSpeedLimitCircleSprite(spr, ccx, 86, 132, data.speedLimit, yOff);
                if (alertLvl > 0) {
                    const char* pillText = (alertLvl == 3) ? "QUÁ TỐC ĐỘ" : (alertLvl == 2) ? "SÁT TỐC ĐỘ" : "GẦN TỐC ĐỘ";
                    uint16_t pillBg = (alertLvl == 3) ? COL_CRIMSON : (alertLvl == 2) ? COL_ORANGE : COL_YELLOW;
                    uint16_t pillFg = (alertLvl == 1) ? 0x1146 : COL_WHITE;
                    int pw = 108, ph = 22;
                    spr.fillSmoothRoundRect(ccx - pw / 2, 158 - yOff, pw, ph, 7, pillBg, curPal.bg);
                    drawCenteredVnSprite(spr, ccx, 173, String(pillText), pillFg, pillBg, yOff, false);
                }

                // Middle row: speed on left, enlarged camera & sign on right
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(speedCol);
                spr.drawString(sBuf, 44, 206 - yOff, (spdInt >= 100) ? 4 : 6);
                spr.setTextColor(curPal.muted);
                spr.drawString("KM/H", 44, 237 - yOff, 2);

                if (camCount >= 1) {
                    gofaDrawIconSprite(spr, camIds[0], 118, 208 - yOff, 56, curPal.bg);
                    if (camDists[0] > 0) {
                        drawCenteredVnSprite(spr, 118, 245, formatCompactDist(camDists[0]), COL_CRIMSON, curPal.bg, yOff, false);
                    }
                }
                if (sgnCount >= 1) {
                    gofaDrawIconSprite(spr, sgnIds[0], 190, 208 - yOff, 60, curPal.bg);
                    if (sgnDists[0] > 0) {
                        drawCenteredVnSprite(spr, 190, 245, formatCompactDist(sgnDists[0]), curPal.muted, curPal.bg, yOff, false);
                    }
                }

                // Bottom rounded turn-by-turn card
                drawBottomTurnCard(spr, cardX, h - cardH - 10, cardW, cardH, data, streetScrollPx, yOff);
            }

            // Include perimeter alert border inside strip so zero flicker during redraw!
            if (borderColor != 0) {
                if (yOff < 5) {
                    spr.fillRect(0, 0, w, min(5 - yOff, curH), borderColor);
                }
                if (yOff + curH > h - 5) {
                    int bStart = max(0, (h - 5) - yOff);
                    spr.fillRect(0, bStart, w, curH - bStart, borderColor);
                }
                spr.fillRect(0, 0, 5, curH, borderColor);
                spr.fillRect(w - 5, 0, 5, curH, borderColor);
            }

            spr.pushSprite(0, yOff, 0, 0, w, curH);
        }

        // Save last rendered snapshot
        needsFullRedraw = false;
        lastBgMode = bgMode;
        lastPushMs = now;
        lastSpdInt = spdInt;
        lastLimit = data.speedLimit;
        lastAlertLevel = alertLvl;
        lastBorderColor = borderColor;
        lastGofaConn = data.gofaConnected ? 1 : 0;
        lastClockTop = data.clockText;
        lastManeuver = data.maneuver;
        lastDist = data.distValue;
        lastDistUnit = data.distUnit;
        lastDistText = data.distText;
        lastStreetVn = street;
        lastEtaClock = timeStr;
        lastRemain = remStr;
        lastCamCnt = data.leftCamCount;
        lastCamFallback = data.cameraAlert;
        lastCamFbDist = data.cameraDist;
        for (int i = 0; i < 2; i++) {
            lastCamIds[i] = data.leftCamIcons[i];
            lastCamDists[i] = data.leftCamDists[i];
        }
        lastSgnCnt = data.rightSignCount;
        lastSgnFallback = data.roadSign;
        lastSgnFbDist = data.signDist;
        for (int i = 0; i < 3; i++) {
            lastSgnIds[i] = data.rightSignIcons[i];
            lastSgnDists[i] = data.rightSignDists[i];
        }
    }
};
