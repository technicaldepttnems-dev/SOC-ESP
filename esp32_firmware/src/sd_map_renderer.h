// ============================================================================
// sd_map_renderer.h — Flicker-Free Strip-Buffered 2D Satellite & Street Map
// Target: ESP32-2432S028 (CYD 2.8" ILI9341) MicroSD slot on VSPI:
//   SCK=18, MISO=19, MOSI=23, CS=5
// Fixes flickering & stutter ("giật giật"):
//   - 16-bit horizontal strip double-buffer (320x24 px ≈ 15 KB RAM, auto-fallback 16 px)
//   - Zero direct tft.fillScreen() wipes — every band pushes atomically from RAM!
//   - Floating HUD badges (transparent speed-limit sign, speed pill, GOFA cam,
//     Vietnamese turn bar + slender arrow) rendered INSIDE the strip (no white box, zero blink!)
//   - Exponential smooth camera glide (lat, lon, heading) between BLE GPS updates
//   - Dirty-band partial pushes when only speed/limit/camera/text change
//   - Crisp modern Google/Apple-style procedural 2D Satellite & Street sim map
// ============================================================================
#pragma once
#include <Arduino.h>
#include <SPI.h>
#include <SD.h>
#include <TFT_eSPI.h>
#include <math.h>
#include "hud_ui.h"
#include "gofa_draw.h"
#include "vn_font_13.h"

class SdMapRenderer {
public:
    static constexpr int SD_SCK   = 18;
    static constexpr int SD_MISO  = 19;
    static constexpr int SD_MOSI  = 23;
    static constexpr int SD_CS    = 5;
    static constexpr int TILE_PX  = 256;
    static constexpr int STRIP_H  = 24;

    bool     available   = false;
    bool     triedMount  = false;

    // Smooth camera state (interpolates gently between BLE updates)
    bool     camInit     = false;
    double   dispLat     = 10.7769;
    double   dispLon     = 106.7009;
    float    dispHeading = 0.0f;

    // Dirty tracking for zero redundant redraws
    uint32_t lastTileX   = 0xFFFFFFFFUL;
    uint32_t lastTileY   = 0xFFFFFFFFUL;
    int      lastOffX    = -999;
    int      lastOffY    = -999;
    uint8_t  lastMode    = 255;
    uint8_t  lastZoom    = 255;
    int      lastHeadInt = -999;
    uint32_t lastPathSeq = 0xFFFFFFFFUL;
    int32_t  lastSpd     = -1;
    uint16_t lastLim     = 0xFFFF;
    int8_t   lastCam0    = -2;
    uint8_t  lastMan     = 255;
    int32_t  lastDist    = -1;
    String   lastDistU   = "";
    String   lastStreet  = "";
    String   lastEta     = "";
    unsigned long lastDrawMs = 0;

    // Strip double-buffer (allocated lazily only in map mode, freed when leaving!)
    int stripW = 0;
    int stripH = 0;
    TFT_eSprite* stripPtr = nullptr;

    void invalidate() {
        lastTileX = 0xFFFFFFFFUL;
        lastMode = 255;
        lastZoom = 255;
        lastPathSeq = 0xFFFFFFFFUL;
        lastSpd = -1;
        lastLim = 0xFFFF;
        lastCam0 = -2;
        lastMan = 255;
        lastDist = -1;
        lastStreet = "";
        lastEta = "";
        lastHeadInt = -999;
    }

    void releaseStrip() {
        if (stripPtr) {
            stripPtr->deleteSprite();
            delete stripPtr;
            stripPtr = nullptr;
            stripW = 0;
            stripH = 0;
        }
        camInit = false;
    }

    bool ensureStrip(TFT_eSPI& tft, int w) {
        if (stripPtr && stripW == w && stripH > 0) return true;
        releaseStrip();
        stripPtr = new TFT_eSprite(&tft);
        if (!stripPtr) return false;
        stripPtr->setColorDepth(16);
        int tryH[2] = { STRIP_H, 16 };
        for (int i = 0; i < 2; i++) {
            if (stripPtr->createSprite(w, tryH[i]) != nullptr) {
                stripW = w;
                stripH = tryH[i];
                return true;
            }
        }
        delete stripPtr;
        stripPtr = nullptr;
        stripW = 0;
        stripH = 0;
        return false;
    }

    static bool isSatStyle(uint8_t mode) {
        return (mode == 1 || mode == 3);
    }

    bool usesSimulation(uint8_t mode) const {
        if (mode == 3 || mode == 4) return true;
        if ((mode == 1 || mode == 2) && !available) return true;
        return false;
    }

    bool begin(SPIClass& spi) {
        if (triedMount) return available;
        triedMount = true;
        spi.begin(SD_SCK, SD_MISO, SD_MOSI, SD_CS);
        available = SD.begin(SD_CS, spi, 16000000);
        if (available) {
            Serial.printf("[SD-MAP] Mounted OK! Size=%llu MB\n", SD.cardSize() / (1024ULL * 1024ULL));
        } else {
            Serial.println("[SD-MAP] No SD card detected (smooth 2D Sim active!)");
        }
        return available;
    }

    static void latLonToTileFrac(double lat, double lon, int zoom, double& outX, double& outY) {
        double n = (double)(1UL << zoom);
        if (lat > 85.0511) lat = 85.0511;
        if (lat < -85.0511) lat = -85.0511;
        double latRad = lat * 0.017453292519943295;
        outX = (lon + 180.0) / 360.0 * n;
        outY = (1.0 - log(tan(latRad) + 1.0 / cos(latRad)) / 3.141592653589793) * 0.5 * n;
    }

    static bool openTile(uint8_t mode, int z, int x, int y, File& outFile) {
        const char* folder = isSatStyle(mode) ? "sat" : "osm";
        int maxIdx = (1 << z) - 1;
        if (y < 0 || y > maxIdx) return false;
        int wx = ((x % (maxIdx + 1)) + (maxIdx + 1)) % (maxIdx + 1);
        char path[48];
        snprintf(path, sizeof(path), "/tiles/%s/%d/%d/%d.raw", folder, z, wx, y);
        if (!SD.exists(path)) return false;
        outFile = SD.open(path, FILE_READ);
        if (!outFile || outFile.size() < (size_t)TILE_PX * TILE_PX * 2) {
            if (outFile) outFile.close();
            return false;
        }
        return true;
    }

    static uint32_t blockHash(int gx, int gy) {
        uint32_t h = (uint32_t)gx * 374761393U + (uint32_t)gy * 668265263U;
        h = (h ^ (h >> 13)) * 1274126177U;
        return h ^ (h >> 16);
    }

    static void smoothCamera(double targetLat, double targetLon, float targetHeading,
                             double& curLat, double& curLon, float& curHeading, bool& inited) {
        if (!inited) {
            curLat = targetLat;
            curLon = targetLon;
            curHeading = targetHeading;
            inited = true;
            return;
        }
        double dLat = targetLat - curLat;
        double dLon = targetLon - curLon;
        // Snap immediately if jumped > ~500m (e.g. searching a new district)
        if (fabs(dLat) > 0.0045 || fabs(dLon) > 0.0045) {
            curLat = targetLat;
            curLon = targetLon;
            curHeading = targetHeading;
            return;
        }
        // Gentle exponential glide (reaches 95% within ~6 frames)
        curLat += dLat * 0.28;
        curLon += dLon * 0.28;
        if (fabs(targetLat - curLat) < 0.000003) curLat = targetLat;
        if (fabs(targetLon - curLon) < 0.000003) curLon = targetLon;

        float hdDiff = targetHeading - curHeading;
        while (hdDiff > 180.0f) hdDiff -= 360.0f;
        while (hdDiff < -180.0f) hdDiff += 360.0f;
        curHeading += hdDiff * 0.26f;
        while (curHeading >= 360.0f) curHeading -= 360.0f;
        while (curHeading < 0.0f) curHeading += 360.0f;
        if (fabsf(hdDiff) < 0.8f) curHeading = targetHeading;
    }

    // Crisp modern cartography rendered solely inside the RAM strip [bandY .. bandY+bh)
    static void drawSimMapBand(TFT_eSprite& g, int w, int bandY, int bh,
                               int leftWorldPx, int topWorldPx, bool satStyle) {
        uint16_t bgCol      = satStyle ? 0x19C5 : 0xF77E; // Deep rich olive-slate / crisp modern light
        uint16_t lotCol     = satStyle ? 0x2246 : 0xEF3D; // Subtle urban block
        uint16_t roofA      = satStyle ? 0x3A27 : 0xE6BA; // Building footprint
        uint16_t roofB      = satStyle ? 0x4268 : 0xDEE9; // Slightly warmer roof tone
        uint16_t parkCol    = satStyle ? 0x1B64 : 0xCFF8; // Soft modern park green
        uint16_t treeCol    = satStyle ? 0x12A3 : 0xAEE3; // Subtle canopy
        uint16_t waterEdge  = satStyle ? 0x1290 : 0x9E7F; // River shoreline
        uint16_t waterCol   = satStyle ? 0x0A2E : 0xB73F; // Smooth water channel
        uint16_t minorEdge  = satStyle ? 0x2945 : 0xDEFB;
        uint16_t minorRoad  = satStyle ? 0x4A69 : 0xFFFF;
        uint16_t majorEdge  = satStyle ? 0x3186 : 0xE5AA;
        uint16_t majorRoad  = satStyle ? 0x7BCE : 0xFED6; // Clean amber-gold avenues

        g.fillSprite(bgCol);

        const int cell = 72;
        int worldTop = topWorldPx + bandY;
        int worldBot = worldTop + bh;
        int startGx = (int)floor((double)leftWorldPx / cell) - 1;
        int endGx   = (int)floor((double)(leftWorldPx + w) / cell) + 1;
        int startGy = (int)floor((double)worldTop / cell) - 1;
        int endGy   = (int)floor((double)worldBot / cell) + 1;

        for (int gy = startGy; gy <= endGy; gy++) {
            int sy = gy * cell - worldTop;
            for (int gx = startGx; gx <= endGx; gx++) {
                int sx = gx * cell - leftWorldPx;
                uint32_t hv = blockHash(gx, gy);
                uint32_t kind = hv & 15U;
                if (kind == 0U || kind == 6U || kind == 11U) {
                    g.fillRoundRect(sx + 6, sy + 6, cell - 12, cell - 12, 6, parkCol);
                    g.fillCircle(sx + 20, sy + 22, 7, treeCol);
                    g.fillCircle(sx + 48, sy + 30, 8, treeCol);
                    g.fillCircle(sx + 30, sy + 50, 6, treeCol);
                } else {
                    g.fillRoundRect(sx + 5, sy + 5, cell - 10, cell - 10, 4, lotCol);
                    if ((hv & 3U) != 0U) {
                        g.fillRect(sx + 10, sy + 10, 22, 16, roofA);
                        g.fillRect(sx + 38, sy + 12, 20, 20, roofB);
                        g.fillRect(sx + 12, sy + 36, 26, 20, roofB);
                        g.fillRect(sx + 44, sy + 40, 14, 16, roofA);
                    } else {
                        g.fillRect(sx + 11, sy + 11, 48, 18, roofA);
                        g.fillRect(sx + 11, sy + 36, 22, 22, roofB);
                        g.fillRect(sx + 39, sy + 36, 20, 22, roofA);
                    }
                }
            }
        }

        // Smooth continuous winding river (drawn per pixel row inside strip -> zero banding!)
        for (int ly = 0; ly < bh; ly++) {
            int wy = worldTop + ly;
            int wave = (int)(sinf((float)wy * 0.011f) * 32.0f + cosf((float)wy * 0.0045f) * 18.0f);
            int riverWorldX = ((wy * 3) / 5) + wave + 180;
            int rx = ((riverWorldX - leftWorldPx) % 780 + 780) % 780 - 180;
            if (rx + 36 >= 0 && rx <= w) {
                g.drawFastHLine(rx - 2, ly, 38, waterEdge);
                g.drawFastHLine(rx, ly, 34, waterCol);
            }
        }

        // Vertical streets (drawn cleanly across full strip height)
        for (int gx = startGx; gx <= endGx; gx++) {
            int sx = gx * cell - leftWorldPx;
            if (gx % 3 == 0) {
                g.fillRect(sx - 5, 0, 11, bh, majorEdge);
                g.fillRect(sx - 3, 0, 7, bh, majorRoad);
            } else {
                g.fillRect(sx - 2, 0, 5, bh, minorEdge);
                g.fillRect(sx - 1, 0, 3, bh, minorRoad);
            }
        }
        // Horizontal streets (drawn over vertical edges so intersections merge cleanly!)
        for (int gy = startGy; gy <= endGy; gy++) {
            int sy = gy * cell - worldTop;
            if (gy % 3 == 0) {
                g.fillRect(0, sy - 5, w, 11, majorEdge);
                g.fillRect(0, sy - 3, w, 7, majorRoad);
            } else {
                g.fillRect(0, sy - 2, w, 5, minorEdge);
                g.fillRect(0, sy - 1, w, 3, minorRoad);
            }
        }
    }

    // Stream raw big-endian RGB565 SD tile rows straight into the RAM strip buffer
    static void drawSdMapBand(TFT_eSprite& g, int w, int bandY, int bh,
                              uint8_t mode, int z, int leftWorldPx, int topWorldPx,
                              int txStart, int txEnd, int tyStart, int tyEnd,
                              bool satStyle, bool& anyTileDrawn) {
        static uint16_t rowBuf[TILE_PX];
        uint16_t missingBg = satStyle ? 0x10E6 : 0xE71C;
        g.fillSprite(missingBg);
        g.setSwapBytes(true);

        int bandWorldTop = topWorldPx + bandY;
        int bandWorldBot = bandWorldTop + bh;

        for (int ty = tyStart; ty <= tyEnd; ty++) {
            int tileTopWorld = ty * TILE_PX;
            int tileBotWorld = tileTopWorld + TILE_PX;
            if (tileBotWorld <= bandWorldTop || tileTopWorld >= bandWorldBot) continue;

            int dstY0 = max(0, tileTopWorld - bandWorldTop);
            int dstY1 = min(bh, tileBotWorld - bandWorldTop);
            int copyH = dstY1 - dstY0;
            if (copyH <= 0) continue;

            for (int tx = txStart; tx <= txEnd; tx++) {
                int tileLeftOnScr = tx * TILE_PX - leftWorldPx;
                int dstX = max(0, tileLeftOnScr);
                int dstR = min(w, tileLeftOnScr + TILE_PX);
                int copyW = dstR - dstX;
                if (copyW <= 0) continue;

                File f;
                if (openTile(mode, z, tx, ty, f)) {
                    int srcX = dstX - tileLeftOnScr;
                    int srcY0 = (bandWorldTop + dstY0) - tileTopWorld;
                    for (int r = 0; r < copyH; r++) {
                        uint32_t byteOff = ((uint32_t)(srcY0 + r) * TILE_PX + srcX) * 2UL;
                        if (!f.seek(byteOff)) continue;
                        int needBytes = copyW * 2;
                        if (f.read((uint8_t*)rowBuf, needBytes) == needBytes) {
                            g.pushImage(dstX, dstY0 + r, copyW, 1, rowBuf);
                        }
                    }
                    f.close();
                    anyTileDrawn = true;
                }
            }
        }
        g.setSwapBytes(false);
    }

    static void drawThickSegInBand(TFT_eSprite& g, int x0, int y0, int x1, int y1,
                                   int halfW, uint16_t col, int bh) {
        if ((y0 < -halfW - 2 && y1 < -halfW - 2) || (y0 > bh + halfW + 2 && y1 > bh + halfW + 2)) return;
        float dx = (float)(x1 - x0);
        float dy = (float)(y1 - y0);
        float len = sqrtf(dx * dx + dy * dy);
        if (len < 0.5f) {
            g.fillCircle(x0, y0, halfW, col);
            return;
        }
        float nx = -dy / len;
        float ny = dx / len;
        int steps = halfW * 2;
        for (int s = -steps; s <= steps; s++) {
            float off = (float)s * 0.5f;
            int ox = (int)roundf(nx * off);
            int oy = (int)roundf(ny * off);
            g.drawLine(x0 + ox, y0 + oy, x1 + ox, y1 + oy, col);
        }
        g.fillCircle(x0, y0, halfW, col);
        g.fillCircle(x1, y1, halfW, col);
    }

    // Google Maps-style split route ribbon: silver-grey behind vehicle, electric indigo-blue ahead (no chevrons!)
    static void drawRouteInBand(TFT_eSprite& g, int bandY, int bh,
                                const int* pxPts, const int* pyPts, int count,
                                int midX, int midY) {
        if (count < 2) return;

        // Locate point closest to the vehicle center (0,0 anchor projected to midX, midY)
        int splitIdx = 0;
        int bestDistSq = 0x7FFFFFFF;
        for (int i = 0; i < count; i++) {
            int dx = pxPts[i] - midX;
            int dy = pyPts[i] - midY;
            int dSq = dx * dx + dy * dy;
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                splitIdx = i;
            }
        }
        // Only split traveled/upcoming when the anchor is actually close to the puck
        if (bestDistSq > 16 * 16) {
            splitIdx = 0;
        }

        // 1. Traveled segment (behind vehicle): dark grey casing + silver-grey core
        if (splitIdx > 0) {
            for (int i = 0; i < splitIdx; i++) {
                drawThickSegInBand(g, pxPts[i], pyPts[i] - bandY, pxPts[i + 1], pyPts[i + 1] - bandY, 5, 0x320A, bh);
            }
            for (int i = 0; i < splitIdx; i++) {
                drawThickSegInBand(g, pxPts[i], pyPts[i] - bandY, pxPts[i + 1], pyPts[i + 1] - bandY, 3, 0xCE7A, bh);
            }
        }

        // 2. Upcoming segment (ahead of vehicle): dark navy casing + bold electric royal-blue core
        if (splitIdx < count - 1) {
            for (int i = splitIdx; i < count - 1; i++) {
                drawThickSegInBand(g, pxPts[i], pyPts[i] - bandY, pxPts[i + 1], pyPts[i + 1] - bandY, 5, 0x0887, bh);
            }
            for (int i = splitIdx; i < count - 1; i++) {
                drawThickSegInBand(g, pxPts[i], pyPts[i] - bandY, pxPts[i + 1], pyPts[i + 1] - bandY, 3, 0x38FE, bh);
            }
        }

        // Small emerald destination dot
        int ex = pxPts[count - 1];
        int ey = pyPts[count - 1] - bandY;
        if (ey >= -6 && ey <= bh + 6) {
            g.fillCircle(ex, ey, 4, 0xFFFF);
            g.fillCircle(ex, ey, 2, 0x15E8);
        }
    }

    // Google Maps-style vehicle puck: solid white circle disc + crisp solid royal-blue dart arrow
    static void drawThinVehicleArrowInBand(TFT_eSprite& g, int midX, int midY, int bandY, float headingDeg) {
        int localY = midY - bandY;
        if (localY < -20 || localY > g.height() + 20) return;

        // Subtle drop shadow + solid white circular puck + delicate hairline border
        g.fillCircle(midX, localY + 1, 15, 0x2125);
        g.fillCircle(midX, localY, 14, 0xFFFF);
        g.drawCircle(midX, localY, 14, 0xD6FC);

        // Solid royal-blue navigation dart centered inside the puck
        float hr = headingDeg * 0.0174532925f;
        float fx = sinf(hr), fy = -cosf(hr);
        float rx = cosf(hr), ry = sinf(hr);
        int tipX   = midX + (int)roundf(fx * 9.5f);
        int tipY   = localY + (int)roundf(fy * 9.5f);
        int lX     = midX + (int)roundf(-fx * 6.5f - rx * 6.5f);
        int lY     = localY + (int)roundf(-fy * 6.5f - ry * 6.5f);
        int rX     = midX + (int)roundf(-fx * 6.5f + rx * 6.5f);
        int rY     = localY + (int)roundf(-fy * 6.5f + ry * 6.5f);
        int notchX = midX + (int)roundf(-fx * 3.5f);
        int notchY = localY + (int)roundf(-fy * 3.5f);

        g.fillTriangle(tipX, tipY, lX, lY, notchX, notchY, 0x12FF);
        g.fillTriangle(tipX, tipY, rX, rY, notchX, notchY, 0x12FF);
    }

    // Transparent circular GOFA icon blitted directly inside strip (ZERO white box, strictly hugs circular rim!)
    static void drawGofaIconInBand(TFT_eSprite& g, int id, int cx, int cy, int bandY, int d, bool strictCircle = false) {
        if (id < 0 || id >= GOFA_ICON_COUNT) return;
        int top = cy - d / 2;
        int bot = top + d;
        if (bot <= bandY || top >= bandY + g.height()) return;
        const uint8_t* pix = GOFA_PIX[id];
        int yStart = max(0, bandY - top);
        int yEnd   = min(d, (bandY + g.height()) - top);
        float half = d * 0.5f;
        float maxR2 = (half - 0.5f) * (half - 0.5f);
        for (int y = yStart; y < yEnd; y++) {
            int ly = top + y - bandY;
            float dy = (y + 0.5f) - half;
            for (int x = 0; x < d; x++) {
                if (strictCircle) {
                    float dx = (x + 0.5f) - half;
                    if (dx * dx + dy * dy > maxR2) continue;
                }
                int r = 0, gr = 0, b = 0, solid = 0;
                for (int s = 0; s < 4; s++) {
                    int sx = ((x * 4 + 1 + (s & 1) * 2) * GOFA_ICON_SRC) / (d * 4);
                    int sy = ((y * 4 + 1 + (s >> 1) * 2) * GOFA_ICON_SRC) / (d * 4);
                    int k = sy * GOFA_ICON_SRC + sx;
                    uint8_t v = pgm_read_byte(&pix[k >> 1]);
                    v = (k & 1) ? (v & 0x0F) : (v >> 4);
                    if (v) {
                        uint16_t c = pgm_read_word(&GOFA_PAL[id][v]);
                        r += c >> 11; gr += (c >> 5) & 0x3F; b += c & 0x1F;
                        solid++;
                    }
                }
                if (solid >= 2) {
                    g.drawPixel(cx - d / 2 + x, ly, ((r / solid) << 11) | ((gr / solid) << 5) | (b / solid));
                }
            }
        }
    }

    // Clip-safe Vietnamese UTF-8 text inside the RAM strip
    static void drawVnTextInBand(TFT_eSprite& g, int startX, int baselineY, int bandY,
                                 int clipX0, int clipX1, const String& text,
                                 uint16_t fgColor, uint16_t bgColor) {
        int localBaseY = baselineY - bandY;
        if (localBaseY < -16 || localBaseY > g.height() + 16) return;
        const char* s = text.c_str();
        size_t len = text.length(), i = 0;
        int penX = startX;
        VnGlyph gl;
        while (i < len) {
            uint32_t cp = vnNextUtf8(s, len, i);
            if (cp > 0xFFFF || !vnFindGlyph((uint16_t)cp, gl)) {
                penX += 5;
                continue;
            }
            if (gl.w > 0 && gl.h > 0) {
                int gx = penX + gl.xOff;
                int gy = localBaseY + gl.yOff;
                if (gx + gl.w > clipX0 && gx < clipX1 && gy + gl.h > 0 && gy < g.height()) {
                    int total = (int)gl.w * (int)gl.h;
                    for (int p = 0; p < total; p++) {
                        uint8_t packed = pgm_read_byte(&VN_FONT_13_BITMAPS[gl.offset + (p >> 1)]);
                        uint8_t a4 = (p & 1) ? (packed & 0x0F) : (packed >> 4);
                        if (a4 == 0) continue;
                        int px = gx + (p % gl.w);
                        if (px < clipX0 || px >= clipX1) continue;
                        int py = gy + (p / gl.w);
                        if (py < 0 || py >= g.height()) continue;
                        uint16_t col = (a4 == 15) ? fgColor : vnBlend565(bgColor, fgColor, a4 * 17);
                        g.drawPixel(px, py, col);
                    }
                }
            }
            penX += gl.xAdv;
            if (penX >= clipX1) break;
        }
    }

    // Detects Vietnamese highway/provincial route codes (DT601, ĐT601, QL1A, CT01, TL768, AH1)
    static bool parseRoadShield(const String& raw, char* out, size_t outCap) {
        if (raw.length() < 3 || outCap < 6) return false;
        const char* s = raw.c_str();
        size_t len = raw.length();
        // Normalize UTF-8 Đ (0xC4 0x90) / đ (0xC4 0x91) to 'D' into small ASCII buffer
        char norm[48];
        size_t ni = 0;
        for (size_t i = 0; i < len && ni < sizeof(norm) - 1; ) {
            uint8_t c = (uint8_t)s[i];
            if (c == 0xC4 && i + 1 < len && ((uint8_t)s[i + 1] == 0x90 || (uint8_t)s[i + 1] == 0x91)) {
                norm[ni++] = 'D';
                i += 2;
            } else if (c < 128) {
                norm[ni++] = (char)toupper(c);
                i++;
            } else {
                norm[ni++] = ' ';
                i++;
            }
        }
        norm[ni] = '\0';

        const char* prefixes[] = { "DT", "QL", "CT", "TL", "AH" };
        for (size_t i = 0; i + 2 < ni; i++) {
            if (i > 0 && isalnum((unsigned char)norm[i - 1])) continue;
            bool matchPfx = false;
            for (int p = 0; p < 5; p++) {
                if (norm[i] == prefixes[p][0] && norm[i + 1] == prefixes[p][1]) {
                    matchPfx = true;
                    break;
                }
            }
            if (!matchPfx) continue;
            size_t j = i + 2;
            while (j < ni && (norm[j] == ' ' || norm[j] == '-')) j++;
            if (j >= ni || !isdigit((unsigned char)norm[j])) continue;
            size_t oi = 0;
            out[oi++] = norm[i];
            out[oi++] = norm[i + 1];
            int digits = 0;
            while (j < ni && isdigit((unsigned char)norm[j]) && digits < 3 && oi < outCap - 2) {
                out[oi++] = norm[j++];
                digits++;
            }
            if (j < ni && isalpha((unsigned char)norm[j]) && oi < outCap - 1) {
                out[oi++] = norm[j++];
            }
            if (j < ni && isalnum((unsigned char)norm[j])) continue;
            out[oi] = '\0';
            return true;
        }
        return false;
    }

    static void formatGoogleDist(int32_t distValue, const String& distUnit, char* out, size_t outCap) {
        if (distValue <= 0) {
            snprintf(out, outCap, "--");
            return;
        }
        if (distUnit == "km" || distUnit == "KM") {
            snprintf(out, outCap, "%ld km", (long)distValue);
        } else if (distValue >= 1000) {
            int32_t whole = distValue / 1000;
            int32_t frac = (distValue % 1000) / 100;
            if (whole >= 10) snprintf(out, outCap, "%ld km", (long)whole);
            else snprintf(out, outCap, "%ld,%ld km", (long)whole, (long)frac);
        } else {
            snprintf(out, outCap, "%ld m", (long)distValue);
        }
    }

    // Crisp bold Google Maps white turn arrow with filled triangular arrowhead
    static void drawThinTurnArrowInBand(TFT_eSprite& g, int cx, int cy, int r, uint8_t m, uint16_t col) {
        auto seg = [&](int x0, int y0, int x1, int y1) {
            drawThickSegInBand(g, x0, y0, x1, y1, 1, col, g.height());
        };
        auto triHead = [&](int tx, int ty, float angDeg, float hLen, float halfW) {
            float rad = angDeg * DEG_TO_RAD;
            float fx = cosf(rad), fy = sinf(rad);
            float bx = tx - fx * hLen, by = ty - fy * hLen;
            float rx = -fy * halfW, ry = fx * halfW;
            g.fillTriangle(tx, ty,
                           (int)roundf(bx + rx), (int)roundf(by + ry),
                           (int)roundf(bx - rx), (int)roundf(by - ry), col);
        };
        switch (m) {
            case 0: // STRAIGHT
                seg(cx, cy + r, cx, cy - r + 4);
                triHead(cx, cy - r - 1, -90, 6.0f, 4.8f);
                break;
            case 1: // SLIGHT_LEFT
                seg(cx + 2, cy + r, cx + 2, cy + 1);
                seg(cx + 2, cy + 1, cx - r + 4, cy - r + 4);
                triHead(cx - r, cy - r, -135, 6.0f, 4.8f);
                break;
            case 2: // LEFT
                seg(cx + 4, cy + r, cx + 4, cy - 3);
                seg(cx + 4, cy - 3, cx - r + 5, cy - 3);
                triHead(cx - r - 1, cy - 3, 180, 6.0f, 4.8f);
                break;
            case 3: // SHARP_LEFT
                seg(cx + 4, cy + r, cx + 4, cy - 4);
                seg(cx + 4, cy - 4, cx - r + 3, cy + 3);
                triHead(cx - r, cy + 6, 135, 6.0f, 4.8f);
                break;
            case 4: // SLIGHT_RIGHT
                seg(cx - 2, cy + r, cx - 2, cy + 1);
                seg(cx - 2, cy + 1, cx + r - 4, cy - r + 4);
                triHead(cx + r, cy - r, -45, 6.0f, 4.8f);
                break;
            case 5: // RIGHT (exact Google Maps bold curved-corner arrow)
                seg(cx - 4, cy + r, cx - 4, cy - 2);
                seg(cx - 4, cy - 2, cx - 2, cy - 4);
                seg(cx - 2, cy - 4, cx + r - 4, cy - 4);
                triHead(cx + r + 1, cy - 4, 0, 6.0f, 4.8f);
                break;
            case 6: // SHARP_RIGHT
                seg(cx - 4, cy + r, cx - 4, cy - 4);
                seg(cx - 4, cy - 4, cx + r - 3, cy + 3);
                triHead(cx + r, cy + 6, 45, 6.0f, 4.8f);
                break;
            case 7: // UTURN
                seg(cx + 4, cy + r, cx + 4, cy - 3);
                seg(cx + 4, cy - 3, cx - 4, cy - 3);
                seg(cx - 4, cy - 3, cx - 4, cy + 4);
                triHead(cx - 4, cy + r, 90, 5.5f, 4.5f);
                break;
            default:
                seg(cx, cy + r, cx, cy - r + 4);
                triHead(cx, cy - r - 1, -90, 6.0f, 4.8f);
                break;
        }
    }

    // Complete tear-free frame renderer (map + route + slender arrows + transparent HUD overlays!)
    bool renderFrame(TFT_eSPI& tft, int w, int h, const HudData& data,
                     float smoothSpeed, bool forceRedraw) {
        if (data.sdMapMode == 0) return false;
        bool simMode = usesSimulation(data.sdMapMode);
        if (!simMode && (!available || !data.hasGpsPos)) return false;

        unsigned long now = millis();
        unsigned long minInterval = simMode ? 50UL : 95UL;
        if (!forceRedraw && (now - lastDrawMs < minInterval)) return false;

        double targetLat = data.hasGpsPos ? data.gpsLat : 10.7769;
        double targetLon = data.hasGpsPos ? data.gpsLon : 106.7009;
        smoothCamera(targetLat, targetLon, data.headingDeg, dispLat, dispLon, dispHeading, camInit);

        int z = constrain((int)data.sdMapZoom, 5, 18);
        double fx = 0.0, fy = 0.0;
        latLonToTileFrac(dispLat, dispLon, z, fx, fy);

        int cxTile = (int)floor(fx);
        int cyTile = (int)floor(fy);
        int vehPxInTileX = (int)floor((fx - cxTile) * TILE_PX);
        int vehPxInTileY = (int)floor((fy - cyTile) * TILE_PX);
        int headInt = (int)roundf(dispHeading);

        int32_t spdInt = (int32_t)roundf(max(0.0f, smoothSpeed));
        int8_t cam0 = (data.leftCamCount > 0) ? data.leftCamIcons[0] : -1;

        bool mapDirty = (
            forceRedraw ||
            data.sdMapMode != lastMode ||
            (uint8_t)z != lastZoom ||
            (uint32_t)cxTile != lastTileX ||
            (uint32_t)cyTile != lastTileY ||
            abs(vehPxInTileX - lastOffX) >= 2 ||
            abs(vehPxInTileY - lastOffY) >= 2 ||
            abs(headInt - lastHeadInt) >= 2 ||
            data.miniPathSeq != lastPathSeq
        );
        bool topDirty = (spdInt != lastSpd || data.speedLimit != lastLim);
        bool camDirty = (cam0 != lastCam0);
        bool botDirty = (data.maneuver != lastMan || data.distValue != lastDist ||
                         data.distUnit != lastDistU || data.streetVn != lastStreet ||
                         data.eta != lastEta);

        if (!mapDirty && !topDirty && !camDirty && !botDirty) return false;
        if (!ensureStrip(tft, w)) return false;

        TFT_eSprite& g = *stripPtr;
        int midX = w / 2;
        int midY = (h * 52) / 100;
        int leftWorldPx = cxTile * TILE_PX + vehPxInTileX - midX;
        int topWorldPx  = cyTile * TILE_PX + vehPxInTileY - midY;
        int rightWorldPx = leftWorldPx + w - 1;
        int botWorldPx   = topWorldPx + h - 1;
        int txStart = (int)floor((double)leftWorldPx / TILE_PX);
        int txEnd   = (int)floor((double)rightWorldPx / TILE_PX);
        int tyStart = (int)floor((double)topWorldPx / TILE_PX);
        int tyEnd   = (int)floor((double)botWorldPx / TILE_PX);
        bool satStyle = isSatStyle(data.sdMapMode);

        // Precompute route polyline in screen coords once
        int pxPts[HudData::MAX_MINI_PATH_PTS];
        int pyPts[HudData::MAX_MINI_PATH_PTS];
        int pathCount = min((int)data.miniPathCount, HudData::MAX_MINI_PATH_PTS);
        if (pathCount >= 2) {
            float rad = dispHeading * 0.0174532925f;
            float cosH = cosf(rad), sinH = sinf(rad);
            for (int i = 0; i < pathCount; i++) {
                float rx = (float)data.miniPathX[i] * 1.45f;
                float ry = (float)data.miniPathY[i] * 1.45f;
                pxPts[i] = midX + (int)roundf(rx * cosH - ry * sinH);
                pyPts[i] = midY + (int)roundf(rx * sinH + ry * cosH);
            }
        }

        // Pre-format HUD strings once
        uint8_t aLvl = HudUiRenderer::speedAlertLevel(spdInt, data.speedLimit);
        uint16_t pillBg = (aLvl == 3) ? 0xB8E3 : 0x0947;
        char spdBuf[12];
        snprintf(spdBuf, sizeof(spdBuf), "%ld", (long)spdInt);
        int limIconId = gofaSpeedIcon(data.speedLimit);

        bool hasBar = (data.distValue > 0 || data.streetVn.length() > 0 || data.eta.length() > 0);
        char distBuf[20];
        formatGoogleDist(data.distValue, data.distUnit, distBuf, sizeof(distBuf));
        char shieldBuf[12];
        bool isShield = parseRoadShield(data.streetVn, shieldBuf, sizeof(shieldBuf));
        const char* etaTxt = (data.eta.length() > 0) ? data.eta.c_str() : "--:--";
        const int barH = 46;
        const int barTopY = h - barH;
        const uint16_t tealBg = 0x034D;
        const uint16_t tealLine = 0x0C10;
        const uint16_t shieldBlue = 0x2B7A;
        const uint16_t etaCol = 0xBEFB;

        bool prevSwap = tft.getSwapBytes();
        tft.setSwapBytes(false);
        bool anyTileDrawn = false;

        for (int bandY = 0; bandY < h; bandY += stripH) {
            int bh = min(stripH, h - bandY);
            // If map didn't move, ONLY repaint strips containing the changed widget!
            if (!mapDirty) {
                bool bandTouchesTop = (bandY < 82) && topDirty;
                bool bandTouchesCam = (bandY + bh > h - 98 && bandY < barTopY - 2) && camDirty;
                bool bandTouchesBot = (bandY + bh > barTopY - 2) && botDirty;
                if (!bandTouchesTop && !bandTouchesCam && !bandTouchesBot) continue;
            }

            // 1. Draw crisp map pixels completely off-screen in RAM
            if (simMode) {
                drawSimMapBand(g, w, bandY, bh, leftWorldPx, topWorldPx, satStyle);
                anyTileDrawn = true;
            } else {
                drawSdMapBand(g, w, bandY, bh, data.sdMapMode, z,
                              leftWorldPx, topWorldPx, txStart, txEnd, tyStart, tyEnd,
                              satStyle, anyTileDrawn);
            }

            // 2. Draw Google Maps-style split route ribbon + white puck with royal-blue arrow dart
            if (pathCount >= 2) {
                drawRouteInBand(g, bandY, bh, pxPts, pyPts, pathCount, midX, midY);
            }
            drawThinVehicleArrowInBand(g, midX, midY, bandY, dispHeading);

            // 3. Draw floating HUD widgets right INSIDE the RAM strip (ZERO blink, ZERO white box!)
            if (simMode && bandY < 24) {
                g.fillRoundRect(midX - 31, 6 - bandY, 62, 15, 7, 0x0947);
                g.setTextDatum(MC_DATUM);
                g.setTextColor(0x867F);
                g.drawString(satStyle ? "SIM SAT" : "SIM 2D", midX, 13 - bandY, 1);
            }

            // Top-left large circular speed limit sign (70px, strictly hugging red rim — ZERO white background outside!)
            if (bandY < 82) {
                if (limIconId >= 0) {
                    drawGofaIconInBand(g, limIconId, 42, 42, bandY, 70, true);
                } else {
                    g.fillCircle(42, 42 - bandY, 34, 0xE126); // Vivid red outer rim directly on map
                    g.fillCircle(42, 42 - bandY, 27, 0xFFFF); // Crisp white inner disk
                    g.setTextDatum(MC_DATUM);
                    g.setTextColor(0x0841);
                    if (data.speedLimit > 0) {
                        char lb[8];
                        snprintf(lb, sizeof(lb), "%u", data.speedLimit);
                        g.drawString(lb, 42, 42 - bandY, 4);
                    } else {
                        g.drawString("--", 42, 42 - bandY, 4);
                    }
                }
            }

            // Top-right speed pill (turns vivid red when exceeding GOFA speed limit)
            if (bandY < 52) {
                int py = 8 - bandY;
                g.fillRoundRect(w - 74, py, 66, 40, 10, pillBg);
                g.drawRoundRect(w - 74, py, 66, 40, 10, aLvl == 3 ? 0xFCD6 : 0x4E1F);
                g.setTextDatum(MC_DATUM);
                g.setTextColor(0xFFFF);
                g.drawString(spdBuf, w - 41, py + 15, 4);
                g.setTextColor(aLvl == 3 ? 0xFCD6 : 0x867F);
                g.drawString("km/h", w - 41, py + 32, 1);
            }

            // Bottom-left transparent GOFA camera alert positioned above Google Maps bar
            if (cam0 >= 0 && bandY + bh > h - 98 && bandY < barTopY - 2) {
                drawGofaIconInBand(g, cam0, 28, barTopY - 26, bandY, 38);
            }

            // Bottom full-width Google Maps deep-teal navigation bar
            if (hasBar && bandY + bh > barTopY) {
                int by = barTopY - bandY;
                int localFillTop = max(0, by);
                g.fillRect(0, localFillTop, w, bh - localFillTop, tealBg);
                if (by >= 0 && by < bh) {
                    g.drawFastHLine(0, by, w, tealLine);
                }

                // Left column: bold white turn arrow + Vietnamese distance underneath
                drawThinTurnArrowInBand(g, 28, by + 16, 8, data.maneuver, 0xFFFF);
                g.setTextDatum(MC_DATUM);
                g.setTextColor(0xFFFF);
                g.drawString(distBuf, 28, by + 35, 2);

                // Right column: blue rounded highway shield OR bold white street name + ETA clock below
                if (isShield) {
                    int sw = max(48, (int)strlen(shieldBuf) * 10 + 18);
                    g.fillRoundRect(62, by + 5, sw, 20, 4, shieldBlue);
                    g.drawRoundRect(62, by + 5, sw, 20, 4, 0xFFFF);
                    g.setTextDatum(MC_DATUM);
                    g.setTextColor(0xFFFF);
                    g.drawString(shieldBuf, 62 + sw / 2, by + 15, 2);
                } else if (data.streetVn.length() > 0) {
                    drawVnTextInBand(g, 62, barTopY + 19, bandY, 62, w - 8, data.streetVn, 0xFFFF, tealBg);
                }

                g.setTextDatum(ML_DATUM);
                g.setTextColor(etaCol);
                g.drawString(etaTxt, 62, by + 35, 2);
            }

            // 4. Atomic tear-free strip push to ILI9341!
            g.pushSprite(0, bandY, 0, 0, w, bh);
        }

        if (mapDirty && !simMode && !anyTileDrawn) {
            tft.setTextDatum(MC_DATUM);
            tft.setTextColor(0xFFFF, satStyle ? 0x10E6 : 0xE71C);
            char msg[40];
            snprintf(msg, sizeof(msg), "No SD tile: /%s/%d/%d/%d",
                     satStyle ? "sat" : "osm", z, cxTile, cyTile);
            tft.drawString(msg, midX, midY + 26, 1);
        }

        tft.setSwapBytes(prevSwap);

        lastTileX = (uint32_t)cxTile;
        lastTileY = (uint32_t)cyTile;
        lastOffX = vehPxInTileX;
        lastOffY = vehPxInTileY;
        lastMode = data.sdMapMode;
        lastZoom = (uint8_t)z;
        lastHeadInt = headInt;
        lastPathSeq = data.miniPathSeq;
        lastSpd = spdInt;
        lastLim = data.speedLimit;
        lastCam0 = cam0;
        lastMan = data.maneuver;
        lastDist = data.distValue;
        lastDistU = data.distUnit;
        lastStreet = data.streetVn;
        lastEta = data.eta;
        lastDrawMs = now;
        return true;
    }
};
