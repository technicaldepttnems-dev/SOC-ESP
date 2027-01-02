// Ve bien Gofa va popup phong to (3s khi 1 bien, 1.25s/bien khi nhieu bien lien tiep)
#pragma once
#include <Arduino.h>
#include <TFT_eSPI.h>
#include "gofa_icons.h"
#include "hud_ui.h"
#include "vn_font_13.h"

#define GOFA_COL_RED    0xF20B  // #F3425E
#define GOFA_COL_BLUE   0x343E  // #3584F7
#define GOFA_COL_SLATE  0x42AD  // #475569
#define GOFA_COL_DARK   0x10A2  // #111827
#define GOFA_COL_DANGER 0xE907  // #EF233C

// Ve bien `id` tam (cx,cy) duong kinh d, lay mau 2x2 cho muot
static inline void gofaDrawIcon(TFT_eSPI& tft, int id, int cx, int cy, int d, uint16_t bg = 0xFFFF) {
    if (id < 0 || id >= GOFA_ICON_COUNT) return;
    const uint8_t* pix = GOFA_PIX[id];
    for (int y = 0; y < d; y++) {
        for (int x = 0; x < d; x++) {
            int r = 0, g = 0, b = 0, solid = 0;
            for (int s = 0; s < 4; s++) {
                int sx = ((x * 4 + 1 + (s & 1) * 2) * GOFA_ICON_SRC) / (d * 4);
                int sy = ((y * 4 + 1 + (s >> 1) * 2) * GOFA_ICON_SRC) / (d * 4);
                int k = sy * GOFA_ICON_SRC + sx;
                uint8_t v = pgm_read_byte(&pix[k >> 1]);
                v = (k & 1) ? (v & 0x0F) : (v >> 4);
                uint16_t c = v ? pgm_read_word(&GOFA_PAL[id][v]) : bg;
                if (v) solid++;
                r += c >> 11; g += (c >> 5) & 0x3F; b += c & 0x1F;
            }
            if (solid) tft.drawPixel(cx - d / 2 + x, cy - d / 2 + y, ((r / 4) << 11) | ((g / 4) << 5) | (b / 4));
        }
    }
}

// Flicker-free fast sprite icon drawer: early strip reject, clamped bounds, zero-division LUTs.
// Uses 2x2 supersampling for small icons (d < 40) and crisp fast 1x LUT for large icons (d >= 40, src=96px).
static inline void gofaDrawIconSprite(TFT_eSprite& spr, int id, int cx, int cy, int d, uint16_t bg = 0xFFFF) {
    if (id < 0 || id >= GOFA_ICON_COUNT || d <= 0) return;
    int sprW = spr.width();
    int sprH = spr.height();
    int left = cx - d / 2;
    int top = cy - d / 2;
    int yStart = (top < 0) ? -top : 0;
    int yEnd = (top + d > sprH) ? (sprH - top) : d;
    if (yStart >= yEnd) return;
    int xStart = (left < 0) ? -left : 0;
    int xEnd = (left + d > sprW) ? (sprW - left) : d;
    if (xStart >= xEnd) return;

    const uint8_t* pix = GOFA_PIX[id];
    const uint16_t* pal = GOFA_PAL[id];

    if (d >= 40) {
        // Fast zero-division 1x lookup (96px source -> 40..159px destination stays razor sharp & 4x faster!)
        uint8_t sxLut[160];
        int maxD = (d < 160) ? d : 160;
        for (int x = xStart; x < xEnd && x < maxD; x++) {
            sxLut[x] = (uint8_t)((x * GOFA_ICON_SRC + GOFA_ICON_SRC / 2) / d);
            if (sxLut[x] >= GOFA_ICON_SRC) sxLut[x] = GOFA_ICON_SRC - 1;
        }
        for (int y = yStart; y < yEnd; y++) {
            int sy = (y * GOFA_ICON_SRC + GOFA_ICON_SRC / 2) / d;
            if (sy >= GOFA_ICON_SRC) sy = GOFA_ICON_SRC - 1;
            int rowBase = sy * GOFA_ICON_SRC;
            int dy = top + y;
            for (int x = xStart; x < xEnd && x < maxD; x++) {
                int k = rowBase + sxLut[x];
                uint8_t v = pgm_read_byte(&pix[k >> 1]);
                v = (k & 1) ? (v & 0x0F) : (v >> 4);
                if (v) spr.drawPixel(left + x, dy, pgm_read_word(&pal[v]));
            }
        }
        return;
    }

    // Small icon (< 40px): fast 2x2 supersampling using precomputed LUTs (zero divisions in inner loop)
    uint8_t sx0[40], sx1[40];
    int d4 = d * 4;
    for (int x = xStart; x < xEnd; x++) {
        sx0[x] = (uint8_t)(((x * 4 + 1) * GOFA_ICON_SRC) / d4);
        sx1[x] = (uint8_t)(((x * 4 + 3) * GOFA_ICON_SRC) / d4);
    }
    for (int y = yStart; y < yEnd; y++) {
        int row0 = (((y * 4 + 1) * GOFA_ICON_SRC) / d4) * GOFA_ICON_SRC;
        int row1 = (((y * 4 + 3) * GOFA_ICON_SRC) / d4) * GOFA_ICON_SRC;
        int dy = top + y;
        for (int x = xStart; x < xEnd; x++) {
            int ks[4] = { row0 + sx0[x], row0 + sx1[x], row1 + sx0[x], row1 + sx1[x] };
            int r = 0, g = 0, b = 0, solid = 0;
            for (int s = 0; s < 4; s++) {
                int k = ks[s];
                uint8_t v = pgm_read_byte(&pix[k >> 1]);
                v = (k & 1) ? (v & 0x0F) : (v >> 4);
                uint16_t c = v ? pgm_read_word(&pal[v]) : bg;
                if (v) solid++;
                r += c >> 11; g += (c >> 5) & 0x3F; b += c & 0x1F;
            }
            if (solid) spr.drawPixel(left + x, dy, ((r >> 2) << 11) | ((g >> 2) << 5) | (b >> 2));
        }
    }
}

// Smooth bilinear anti-aliased icon renderer for large circular signs (e.g. Classic HUD 132px speed limit).
// Eliminates stair-stepping on both the red border ring and interior digits while blending edges cleanly to bg.
static inline void gofaDrawIconSpriteAA(TFT_eSprite& spr, int id, int cx, int cy, int d, uint16_t bg = 0xFFFF) {
    if (id < 0 || id >= GOFA_ICON_COUNT || d <= 0) return;
    int sprW = spr.width();
    int sprH = spr.height();
    int left = cx - d / 2;
    int top = cy - d / 2;
    int yStart = (top < 0) ? -top : 0;
    int yEnd = (top + d > sprH) ? (sprH - top) : d;
    if (yStart >= yEnd) return;
    int xStart = (left < 0) ? -left : 0;
    int xEnd = (left + d > sprW) ? (sprW - left) : d;
    if (xStart >= xEnd) return;

    const uint8_t* pix = GOFA_PIX[id];
    const uint16_t* pal = GOFA_PAL[id];
    const int bgR = (bg >> 11) & 0x1F;
    const int bgG = (bg >> 5) & 0x3F;
    const int bgB = bg & 0x1F;
    const int maxD = (d < 160) ? d : 160;
    const int srcSpan = (GOFA_ICON_SRC - 1) << 8;

    uint8_t sx0Lut[160], sx1Lut[160];
    uint16_t wxLut[160];
    for (int x = xStart; x < xEnd && x < maxD; x++) {
        int fx = (d > 1) ? (((x * 2 + 1) * srcSpan) / (d * 2)) : 0;
        if (fx < 0) fx = 0;
        if (fx > srcSpan) fx = srcSpan;
        int sx0 = fx >> 8;
        int sx1 = (sx0 + 1 < GOFA_ICON_SRC) ? (sx0 + 1) : (GOFA_ICON_SRC - 1);
        sx0Lut[x] = (uint8_t)sx0;
        sx1Lut[x] = (uint8_t)sx1;
        wxLut[x] = (uint16_t)(fx & 0xFF);
    }

    auto readRGB = [&](int idx, int& rr, int& gg, int& bb, bool& opaque) {
        uint8_t v = pgm_read_byte(&pix[idx >> 1]);
        v = (idx & 1) ? (v & 0x0F) : (v >> 4);
        if (v) {
            uint16_t c = pgm_read_word(&pal[v]);
            rr = (c >> 11) & 0x1F;
            gg = (c >> 5) & 0x3F;
            bb = c & 0x1F;
            opaque = true;
        } else {
            rr = bgR;
            gg = bgG;
            bb = bgB;
            opaque = false;
        }
    };

    for (int y = yStart; y < yEnd; y++) {
        int fy = (d > 1) ? (((y * 2 + 1) * srcSpan) / (d * 2)) : 0;
        if (fy < 0) fy = 0;
        if (fy > srcSpan) fy = srcSpan;
        int sy0 = fy >> 8;
        int sy1 = (sy0 + 1 < GOFA_ICON_SRC) ? (sy0 + 1) : (GOFA_ICON_SRC - 1);
        int wy = fy & 0xFF;
        int wyInv = 256 - wy;
        int row0 = sy0 * GOFA_ICON_SRC;
        int row1 = sy1 * GOFA_ICON_SRC;
        int dy = top + y;

        for (int x = xStart; x < xEnd && x < maxD; x++) {
            int wx = wxLut[x];
            int wxInv = 256 - wx;
            int sx0 = sx0Lut[x];
            int sx1 = sx1Lut[x];
            int r00, g00, b00, r10, g10, b10, r01, g01, b01, r11, g11, b11;
            bool o00, o10, o01, o11;
            readRGB(row0 + sx0, r00, g00, b00, o00);
            readRGB(row0 + sx1, r10, g10, b10, o10);
            readRGB(row1 + sx0, r01, g01, b01, o01);
            readRGB(row1 + sx1, r11, g11, b11, o11);
            if (!o00 && !o10 && !o01 && !o11) continue;

            int rt = r00 * wxInv + r10 * wx;
            int rb = r01 * wxInv + r11 * wx;
            int gt = g00 * wxInv + g10 * wx;
            int gb = g01 * wxInv + g11 * wx;
            int bt = b00 * wxInv + b10 * wx;
            int bb = b01 * wxInv + b11 * wx;

            int r = (rt * wyInv + rb * wy + 32768) >> 16;
            int g = (gt * wyInv + gb * wy + 32768) >> 16;
            int b = (bt * wyInv + bb * wy + 32768) >> 16;
            if (r > 31) r = 31;
            if (g > 63) g = 63;
            if (b > 31) b = 31;
            spr.drawPixel(left + x, dy, (uint16_t)((r << 11) | (g << 5) | b));
        }
    }
}

static inline uint16_t gofaAccentColor(int id) {
    if (id == 11) return GOFA_COL_BLUE;   // urban_start
    if (id == 10 || id == 12) return GOFA_COL_SLATE; // end_no_overtaking, urban_end
    return GOFA_COL_RED;
}

static inline String gofaTitle(int id) {
    static const char* const TITLES[GOFA_ICON_COUNT] = {
        "Tốc độ tối đa 30", "Tốc độ tối đa 40", "Tốc độ tối đa 50",
        "Tốc độ tối đa 60", "Tốc độ tối đa 70", "Tốc độ tối đa 80",
        "Tốc độ tối đa 90", "Tốc độ tối đa 100", "Tốc độ tối đa 120",
        "Cấm vượt", "Hết cấm vượt",
        "Vào khu dân cư", "Hết khu dân cư",
        "Cấm đỗ xe", "Cấm dừng & đỗ",
        "Cấm đỗ ngày lẻ", "Cấm đỗ ngày chẵn",
        "Cấm rẽ trái", "Cấm rẽ phải",
        "Cấm quay đầu trái", "Cấm quay đầu phải",
        "Cấm rẽ trái & QĐ", "Cấm rẽ phải & QĐ",
        "Camera phạt nguội", "Camera tốc độ",
        "Camera đèn đỏ", "Camera AI"
    };
    if (id < 0 || id >= GOFA_ICON_COUNT) return "Cảnh báo";
    return String(TITLES[id]);
}

// Chu cung font voi ten duong, can giua
static inline void gofaText(TFT_eSPI& tft, const String& s, int cx, int cy, uint16_t fg, uint16_t bg) {
    int w = vnMeasureText(s);
    vnDrawText(tft, cx - w / 2, cy + 4, cx - w / 2 - 4, cx + w / 2 + 5, s, fg, bg);
}

static inline String gofaDistance(int32_t m) {
    if (m >= 1000) return String(m / 1000.0f, 1) + "km";
    return String((long)m) + "m";
}

static inline int gofaSpeedIcon(uint16_t limit) {
    static const uint16_t L[9] = {30, 40, 50, 60, 70, 80, 90, 100, 120};
    for (int i = 0; i < 9; i++) if (L[i] == limit) return i;
    return -1;
}

class GofaPopup {
public:
    // Tra ve true khi popup dang chiem man hinh; finished = vua dong, can ve lai
    bool step(TFT_eSPI& tft, int w, int h, const HudData& d, bool& finished) {
        finished = false;
        if (d.speedLimit != lastLimit) { push(gofaSpeedIcon(d.speedLimit)); lastLimit = d.speedLimit; }
        if (d.camIcon != lastCam) { push(d.camIcon); lastCam = d.camIcon; }
        if (d.signIcon != lastSign) { push(d.signIcon); lastSign = d.signIcon; }

        if (current >= 0) {
            unsigned long showMs = burstMulti ? 1250UL : 3000UL;
            if (millis() - startMs >= showMs) {
                current = -1;
                if (count == 0) { burstMulti = false; finished = true; return false; }
            }
        }
        bool fresh = false;
        if (current < 0) {
            if (count == 0) { burstMulti = false; return false; }
            if (count > 1) burstMulti = true;
            current = queue[0];
            for (int i = 1; i < count; i++) queue[i - 1] = queue[i];
            count--;
            startMs = millis();
            fresh = true;
        }
        int cx = w / 2, cy = h / 2;
        bool landscape = (w > h);
        int boxW = landscape ? 228 : 204;
        int boxH = landscape ? 210 : 260;
        int x0 = cx - boxW / 2;
        int y0 = cy - boxH / 2;
        int iconD = landscape ? 110 : 144;
        int iconCy = y0 + (landscape ? 90 : 108);
        int pillY = y0 + boxH - (landscape ? 58 : 70);
        int spdY = y0 + boxH - (landscape ? 22 : 26);

        uint16_t accent = gofaAccentColor(current);
        int32_t dist = (current == d.camIcon) ? d.cameraDist : (current == d.signIcon) ? d.signDist : 0;
        int spd = (int)roundf(d.speed);

        if (fresh) {
            // Card trang sac net + vien mau Gofa day 3px
            tft.fillRoundRect(x0, y0, boxW, boxH, 18, 0xFFFF);
            for (int i = 0; i < 3; i++) {
                tft.drawRoundRect(x0 + i, y0 + i, boxW - i * 2, boxH - i * 2, 18 - i, accent);
            }
            // Tieu de tieng Viet tren cung
            gofaText(tft, gofaTitle(current), cx, y0 + (landscape ? 18 : 21), GOFA_COL_DARK, 0xFFFF);
            // Bieu tuong Gofa lon & sac net
            gofaDrawIcon(tft, current, cx, iconCy, iconD, 0xFFFF);
            lastDist = -1;
            lastSpd = -1;
        }
        if (dist != lastDist) {
            tft.fillRect(x0 + 18, pillY - 4, boxW - 36, 28, 0xFFFF);
            if (dist > 0) {
                String ds = String("Còn ") + gofaDistance(dist);
                int pillW = vnMeasureText(ds) + 28;
                if (pillW > boxW - 32) pillW = boxW - 32;
                tft.fillRoundRect(cx - pillW / 2, pillY - 2, pillW, 24, 12, accent);
                gofaText(tft, ds, cx, pillY + 9, 0xFFFF, accent);
            }
            lastDist = dist;
        }
        if (spd != lastSpd) {
            tft.fillRect(x0 + 24, spdY - 10, boxW - 48, 22, 0xFFFF);
            uint16_t sc = (d.speedLimit && spd > d.speedLimit) ? GOFA_COL_DANGER : GOFA_COL_DARK;
            gofaText(tft, String(spd) + " " + d.speedUnit, cx, spdY, sc, 0xFFFF);
            lastSpd = spd;
        }
        return true;
    }
    void dismiss() { current = -1; count = 0; burstMulti = false; }

private:
    void push(int id) {
        if (id < 0 || count >= 4) return;
        queue[count++] = id;
        if (current >= 0 || count > 1) burstMulti = true;
    }
    int queue[4] = {0, 0, 0, 0};
    int count = 0;
    int current = -1;
    bool burstMulti = false;
    uint16_t lastLimit = 60;
    int lastCam = -1, lastSign = -1;
    int32_t lastDist = -1;
    int lastSpd = -1;
    unsigned long startMs = 0;
};
