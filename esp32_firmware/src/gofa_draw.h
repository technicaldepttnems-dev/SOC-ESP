// Ve bien Gofa va popup phong to 3 giay
#pragma once
#include <Arduino.h>
#include <TFT_eSPI.h>
#include "gofa_icons.h"
#include "hud_ui.h"
#include "vn_font_13.h"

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

// Chu cung font voi ten duong, can giua
static inline void gofaText(TFT_eSPI& tft, const String& s, int cx, int cy, uint16_t fg, uint16_t bg) {
    int w = vnMeasureText(s);
    vnDrawText(tft, cx - w / 2, cy + 4, cx - w / 2 - 2, cx + w / 2 + 3, s, fg, bg);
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

        if (current >= 0 && millis() - startMs >= 3000UL) {
            current = -1;
            if (count == 0) { finished = true; return false; }
        }
        bool fresh = false;
        if (current < 0) {
            if (count == 0) return false;
            current = queue[0];
            for (int i = 1; i < count; i++) queue[i - 1] = queue[i];
            count--;
            startMs = millis();
            fresh = true;
        }
        int cx = w / 2, cy = h / 2;
        int32_t dist = (current == d.camIcon) ? d.cameraDist : (current == d.signIcon) ? d.signDist : 0;
        int spd = (int)roundf(d.speed);
        if (fresh) {
            tft.fillRoundRect(cx - 85, cy - 100, 170, 200, 16, 0xFFFF);
            tft.drawRoundRect(cx - 85, cy - 100, 170, 200, 16, 0xC618);
            gofaDrawIcon(tft, current, cx, cy - 24, 130);
            lastDist = -1;
            lastSpd = -1;
        }
        if (dist != lastDist) {
            tft.fillRect(cx - 70, cy + 48, 140, 18, 0xFFFF);
            if (dist > 0) gofaText(tft, gofaDistance(dist), cx, cy + 57, 0x1947, 0xFFFF);
            lastDist = dist;
        }
        if (spd != lastSpd) {   // van thay toc do hien tai trong luc popup
            tft.fillRect(cx - 70, cy + 72, 140, 18, 0xFFFF);
            gofaText(tft, String(spd) + " " + d.speedUnit, cx, cy + 81,
                     (d.speedLimit && spd > d.speedLimit) ? 0xD145 : 0x1947, 0xFFFF);
            lastSpd = spd;
        }
        return true;
    }
    void dismiss() { current = -1; count = 0; }

private:
    void push(int id) { if (id >= 0 && count < 4) queue[count++] = id; }
    int queue[4] = {0, 0, 0, 0};
    int count = 0;
    int current = -1;
    uint16_t lastLimit = 60;
    int lastCam = -1, lastSign = -1;
    int32_t lastDist = -1;
    int lastSpd = -1;
    unsigned long startMs = 0;
};
