// ============================================================================
// sd_map_renderer.h — Zero-PSRAM 2D Satellite & Street Renderer (SD + Sim)
// Target: ESP32-2432S028 (CYD 2.8" ILI9341) MicroSD slot on VSPI:
//   SCK=18, MISO=19, MOSI=23, CS=5
// Tile format: raw big-endian RGB565 256x256 (exact 131,072 bytes per tile)
// Path:        /tiles/{sat|osm}/{z}/{x}/{y}.raw
// Modes:       1=Sat SD, 2=Street SD (auto-fallback to procedural Sim if no SD)
//              3=Sim Satellite 2D, 4=Sim Street 2D (no SD card required!)
// RAM usage:   ~1 KB line buffer (zero full-screen framebuffer!)
// ============================================================================
#pragma once
#include <Arduino.h>
#include <SPI.h>
#include <SD.h>
#include <TFT_eSPI.h>
#include <math.h>
#include "hud_ui.h"

class SdMapRenderer {
public:
    static constexpr int SD_SCK  = 18;
    static constexpr int SD_MISO = 19;
    static constexpr int SD_MOSI = 23;
    static constexpr int SD_CS   = 5;
    static constexpr int TILE_PX = 256;

    bool     available   = false;
    bool     triedMount  = false;
    uint32_t lastTileX   = 0xFFFFFFFFUL;
    uint32_t lastTileY   = 0xFFFFFFFFUL;
    int      lastOffX    = -999;
    int      lastOffY    = -999;
    uint8_t  lastMode    = 255;
    uint8_t  lastZoom    = 255;
    float    lastHeading = -999.0f;
    uint32_t lastPathSeq = 0xFFFFFFFFUL;
    bool     lastHadTile = false;

    void invalidate() {
        lastTileX = 0xFFFFFFFFUL;
        lastMode = 255;
        lastZoom = 255;
        lastPathSeq = 0xFFFFFFFFUL;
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
            Serial.println("[SD-MAP] No SD card detected (procedural 2D Sim available!)");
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

    // Stream a clipped sub-rectangle of a raw RGB565 256x256 tile using only 512 bytes RAM
    static bool blitTileRect(TFT_eSPI& tft, File& f,
                             int srcX, int srcY, int copyW, int copyH,
                             int dstX, int dstY) {
        static uint16_t rowBuf[TILE_PX];
        if (copyW <= 0 || copyH <= 0) return false;
        bool prevSwap = tft.getSwapBytes();
        tft.setSwapBytes(true); // .raw tiles stored big-endian RGB565
        for (int r = 0; r < copyH; r++) {
            uint32_t byteOff = ((uint32_t)(srcY + r) * TILE_PX + srcX) * 2UL;
            if (!f.seek(byteOff)) continue;
            int needBytes = copyW * 2;
            int got = f.read((uint8_t*)rowBuf, needBytes);
            if (got == needBytes) {
                tft.pushImage(dstX, dstY + r, copyW, 1, rowBuf);
            }
        }
        tft.setSwapBytes(prevSwap);
        return true;
    }

    // Simple deterministic grid hash for consistent scrolling procedural sim map blocks
    static uint32_t blockHash(int gx, int gy) {
        uint32_t h = (uint32_t)gx * 374761393U + (uint32_t)gy * 668265263U;
        h = (h ^ (h >> 13)) * 1274126177U;
        return h ^ (h >> 16);
    }

    // Procedural SD-free 2D Satellite / Street preview map (zero extra RAM!)
    static void renderSimulatedMap(TFT_eSPI& tft, int w, int h,
                                   int leftWorldPx, int topWorldPx, bool satStyle) {
        // Palette matches real satellite / OSM street map vibe
        uint16_t bgCol      = satStyle ? 0x19E5 : 0xEF3C; // Deep foliage slate / clean parchment
        uint16_t blockAlt   = satStyle ? 0x2266 : 0xE6BA; // Subtle city lot
        uint16_t blockRoof  = satStyle ? 0x39E7 : 0xDF1B; // Building footprint
        uint16_t parkCol    = satStyle ? 0x1B84 : 0xC6F6; // Urban park green
        uint16_t riverCol   = satStyle ? 0x0A30 : 0xA65E; // Saigon-like river strip
        uint16_t minorRoad  = satStyle ? 0x4A69 : 0xFFFF; // Secondary streets
        uint16_t majorRoad  = satStyle ? 0x6B6D : 0xFE96; // Main avenues
        uint16_t majorEdge  = satStyle ? 0x2965 : 0xD50A;
        uint16_t tileGrid   = satStyle ? 0x22C8 : 0xD69A;

        tft.fillScreen(bgCol);

        // City block grid (every 64 world px) so map scrolls smoothly with GPS movement
        const int cell = 64;
        int startGx = (int)floor((double)leftWorldPx / cell) - 1;
        int endGx   = (int)floor((double)(leftWorldPx + w) / cell) + 1;
        int startGy = (int)floor((double)topWorldPx / cell) - 1;
        int endGy   = (int)floor((double)(topWorldPx + h) / cell) + 1;

        for (int gy = startGy; gy <= endGy; gy++) {
            int sy = gy * cell - topWorldPx;
            for (int gx = startGx; gx <= endGx; gx++) {
                int sx = gx * cell - leftWorldPx;
                uint32_t hv = blockHash(gx, gy);
                if ((hv & 15U) == 0U || (hv & 15U) == 7U) {
                    // Park / green zone
                    tft.fillRect(sx + 5, sy + 5, cell - 10, cell - 10, parkCol);
                    if (satStyle) {
                        // Tree canopy dots
                        tft.fillCircle(sx + 18, sy + 20, 6, 0x12A3);
                        tft.fillCircle(sx + 40, sy + 36, 7, 0x12A3);
                    }
                } else if ((hv & 3U) == 0U) {
                    tft.fillRect(sx + 4, sy + 4, cell - 8, cell - 8, blockAlt);
                    // Roofs inside urban block
                    tft.fillRect(sx + 10, sy + 10, 18, 16, blockRoof);
                    tft.fillRect(sx + 34, sy + 28, 20, 22, blockRoof);
                } else {
                    // Subtle satellite texture roofs
                    tft.fillRect(sx + 8, sy + 12, 16, 12, blockRoof);
                    tft.fillRect(sx + 30, sy + 10, 22, 18, blockAlt);
                    tft.fillRect(sx + 14, sy + 34, 28, 16, blockRoof);
                }
            }
        }

        // Gentle diagonal river band across every 8th block region
        int riverRef = (leftWorldPx + topWorldPx) / 2;
        for (int y = 0; y < h; y += 2) {
            int worldY = topWorldPx + y;
            int wave = (int)(sinf((float)worldY * 0.015f) * 26.0f);
            int riverWorldX = ((worldY * 3) / 5) + wave + 140;
            // Repeat river every 720 world px
            int rx = ((riverWorldX - leftWorldPx) % 720 + 720) % 720 - 160;
            if (rx + 28 >= 0 && rx <= w) {
                tft.fillRect(rx, y, 28, 2, riverCol);
            }
        }
        (void)riverRef;

        // Secondary streets & main avenues
        for (int gx = startGx; gx <= endGx; gx++) {
            int sx = gx * cell - leftWorldPx;
            bool isMajor = (gx % 3 == 0);
            if (isMajor) {
                tft.fillRect(sx - 4, 0, 9, h, majorEdge);
                tft.fillRect(sx - 3, 0, 7, h, majorRoad);
            } else {
                tft.fillRect(sx - 1, 0, 3, h, minorRoad);
            }
        }
        for (int gy = startGy; gy <= endGy; gy++) {
            int sy = gy * cell - topWorldPx;
            bool isMajor = (gy % 3 == 0);
            if (isMajor) {
                tft.fillRect(0, sy - 4, w, 9, majorEdge);
                tft.fillRect(0, sy - 3, w, 7, majorRoad);
            } else {
                tft.fillRect(0, sy - 1, w, 3, minorRoad);
            }
        }

        // Subtle dashed 256x256 tile boundaries so user visualizes real SD tile grid
        int tx0 = (int)floor((double)leftWorldPx / TILE_PX) * TILE_PX;
        for (int wx = tx0; wx <= leftWorldPx + w; wx += TILE_PX) {
            int sx = wx - leftWorldPx;
            if (sx >= 0 && sx < w) {
                for (int y = 0; y < h; y += 8) {
                    tft.drawFastVLine(sx, y, 4, tileGrid);
                }
            }
        }
        int ty0 = (int)floor((double)topWorldPx / TILE_PX) * TILE_PX;
        for (int wy = ty0; wy <= topWorldPx + h; wy += TILE_PX) {
            int sy = wy - topWorldPx;
            if (sy >= 0 && sy < h) {
                for (int x = 0; x < w; x += 8) {
                    tft.drawFastHLine(x, sy, 4, tileGrid);
                }
            }
        }
    }

    // Crisp slender V-shaped directional chevron pointing along unit vector (dx, dy)
    static void drawThinChevron(TFT_eSPI& tft, int cx, int cy,
                                float dx, float dy, float wingLen,
                                uint16_t shadowCol, uint16_t fgCol) {
        float backX = -dx;
        float backY = -dy;
        float sideX = -dy;
        float sideY = dx;
        int tx = cx + (int)roundf(dx * (wingLen * 0.65f));
        int ty = cy + (int)roundf(dy * (wingLen * 0.65f));
        int lx = cx + (int)roundf((backX * 0.55f + sideX * 0.72f) * wingLen);
        int ly = cy + (int)roundf((backY * 0.55f + sideY * 0.72f) * wingLen);
        int rx = cx + (int)roundf((backX * 0.55f - sideX * 0.72f) * wingLen);
        int ry = cy + (int)roundf((backY * 0.55f - sideY * 0.72f) * wingLen);
        // Subtle 1px dark shadow for legibility on bright streets & satellite
        tft.drawLine(lx, ly + 1, tx, ty + 1, shadowCol);
        tft.drawLine(rx, ry + 1, tx, ty + 1, shadowCol);
        // Razor-sharp slender chevron stroke
        tft.drawLine(lx, ly, tx, ty, fgCol);
        tft.drawLine(rx, ry, tx, ty, fgCol);
    }

    // Draw slender route curve + directional V-chevrons along path
    static void drawRouteOverlay(TFT_eSPI& tft, int midX, int midY, const HudData& data) {
        if (data.miniPathCount < 2) return;
        float rad = data.headingDeg * 0.0174532925f;
        float cosH = cosf(rad);
        float sinH = sinf(rad);

        int pxPts[HudData::MAX_MINI_PATH_PTS];
        int pyPts[HudData::MAX_MINI_PATH_PTS];
        int count = min((int)data.miniPathCount, HudData::MAX_MINI_PATH_PTS);
        for (int i = 0; i < count; i++) {
            float rx = (float)data.miniPathX[i] * 1.45f;
            float ry = (float)data.miniPathY[i] * 1.45f;
            pxPts[i] = midX + (int)roundf(rx * cosH - ry * sinH);
            pyPts[i] = midY + (int)roundf(rx * sinH + ry * cosH);
        }

        // Slender casing (3px total) + vivid sky-blue core (1-2px) so underlying roads stay visible
        for (int pass = 0; pass < 2; pass++) {
            uint16_t col = (pass == 0) ? 0xFFFF : 0x04DF;
            int hw = (pass == 0) ? 1 : 0;
            for (int i = 0; i < count - 1; i++) {
                int x0 = pxPts[i], y0 = pyPts[i];
                int x1 = pxPts[i + 1], y1 = pyPts[i + 1];
                tft.drawLine(x0, y0, x1, y1, col);
                if (hw > 0) {
                    tft.drawLine(x0 - 1, y0, x1 - 1, y1, col);
                    tft.drawLine(x0 + 1, y0, x1 + 1, y1, col);
                    tft.drawLine(x0, y0 - 1, x1, y1 - 1, col);
                    tft.drawLine(x0, y0 + 1, x1, y1 + 1, col);
                }
            }
        }

        // Slender directional chevrons spaced along the route pointing forward
        float acc = 12.0f;
        for (int i = 0; i < count - 1; i++) {
            float sx = (float)(pxPts[i + 1] - pxPts[i]);
            float sy = (float)(pyPts[i + 1] - pyPts[i]);
            float segLen = sqrtf(sx * sx + sy * sy);
            if (segLen < 4.0f) continue;
            float dx = sx / segLen;
            float dy = sy / segLen;
            acc += segLen;
            if (acc >= 26.0f) {
                int mx = (pxPts[i] + pxPts[i + 1]) / 2;
                int my = (pyPts[i] + pyPts[i + 1]) / 2;
                drawThinChevron(tft, mx, my, dx, dy, 5.5f, 0x01C7, 0xFFFF);
                acc = 0.0f;
            }
        }

        // Small crisp destination dot
        int ex = pxPts[count - 1];
        int ey = pyPts[count - 1];
        tft.fillCircle(ex, ey, 4, 0xFFFF);
        tft.fillCircle(ex, ey, 2, 0x15E8);
    }

    // Slender, crisp navigation arrow dart pointing along headingDeg (never blocks the road)
    static void drawThinVehicleArrow(TFT_eSPI& tft, int midX, int midY, float headingDeg) {
        float hr = headingDeg * 0.0174532925f;
        float fx = sinf(hr);
        float fy = -cosf(hr);
        float rx = cosf(hr);
        float ry = sinf(hr);

        int tipX  = midX + (int)roundf(fx * 13.0f);
        int tipY  = midY + (int)roundf(fy * 13.0f);
        int lX    = midX + (int)roundf(-fx * 7.5f - rx * 6.0f);
        int lY    = midY + (int)roundf(-fy * 7.5f - ry * 6.0f);
        int rX    = midX + (int)roundf(-fx * 7.5f + rx * 6.0f);
        int rY    = midY + (int)roundf(-fy * 7.5f + ry * 6.0f);
        int notchX = midX + (int)roundf(-fx * 3.0f);
        int notchY = midY + (int)roundf(-fy * 3.0f);

        // Soft outer ring halo
        tft.drawCircle(midX, midY, 15, 0x04DF);
        // Slim blue body split around rear notch (sleek hollow-tail chevron dart)
        tft.fillTriangle(tipX, tipY, lX, lY, notchX, notchY, 0x04BF);
        tft.fillTriangle(tipX, tipY, rX, rY, notchX, notchY, 0x0379);
        // Crisp 1px white perimeter for high contrast on Satellite & Street
        tft.drawLine(tipX, tipY, lX, lY, 0xFFFF);
        tft.drawLine(tipX, tipY, rX, rY, 0xFFFF);
        tft.drawLine(lX, lY, notchX, notchY, 0xFFFF);
        tft.drawLine(rX, rY, notchX, notchY, 0xFFFF);
    }

    // Returns true if map background was redrawn (caller should repaint floating HUD overlay)
    bool renderBackground(TFT_eSPI& tft, int w, int h, const HudData& data, bool forceRedraw) {
        if (data.sdMapMode == 0) return false;
        bool simMode = usesSimulation(data.sdMapMode);
        if (!simMode && (!available || !data.hasGpsPos)) return false;

        // Default demo center (Nhà hát TP.HCM) if user previews simulation before GPS arrives
        double lat = data.hasGpsPos ? data.gpsLat : 10.7769;
        double lon = data.hasGpsPos ? data.gpsLon : 106.7009;
        int z = constrain((int)data.sdMapZoom, 5, 18);
        double fx = 0.0, fy = 0.0;
        latLonToTileFrac(lat, lon, z, fx, fy);

        int cxTile = (int)floor(fx);
        int cyTile = (int)floor(fy);
        int vehPxInTileX = (int)floor((fx - cxTile) * TILE_PX);
        int vehPxInTileY = (int)floor((fy - cyTile) * TILE_PX);

        bool movedEnough = (
            forceRedraw ||
            data.sdMapMode != lastMode ||
            (uint8_t)z != lastZoom ||
            (uint32_t)cxTile != lastTileX ||
            (uint32_t)cyTile != lastTileY ||
            abs(vehPxInTileX - lastOffX) >= 6 ||
            abs(vehPxInTileY - lastOffY) >= 6 ||
            fabsf(data.headingDeg - lastHeading) >= 10.0f ||
            data.miniPathSeq != lastPathSeq
        );
        if (!movedEnough) return false;

        int midX = w / 2;
        int midY = (h * 56) / 100; // Place vehicle slightly below center so road ahead is wider
        int leftWorldPx  = cxTile * TILE_PX + vehPxInTileX - midX;
        int topWorldPx   = cyTile * TILE_PX + vehPxInTileY - midY;
        bool satStyle = isSatStyle(data.sdMapMode);
        uint16_t missingBg = satStyle ? 0x0924 : 0xDEFB;
        bool anyTileDrawn = false;

        if (simMode) {
            renderSimulatedMap(tft, w, h, leftWorldPx, topWorldPx, satStyle);
            anyTileDrawn = true;
        } else {
            int rightWorldPx = leftWorldPx + w - 1;
            int botWorldPx   = topWorldPx + h - 1;
            int txStart = (int)floor((double)leftWorldPx / TILE_PX);
            int txEnd   = (int)floor((double)rightWorldPx / TILE_PX);
            int tyStart = (int)floor((double)topWorldPx / TILE_PX);
            int tyEnd   = (int)floor((double)botWorldPx / TILE_PX);

            for (int ty = tyStart; ty <= tyEnd; ty++) {
                for (int tx = txStart; tx <= txEnd; tx++) {
                    int tileLeftOnScr = tx * TILE_PX - leftWorldPx;
                    int tileTopOnScr  = ty * TILE_PX - topWorldPx;
                    int dstX = max(0, tileLeftOnScr);
                    int dstY = max(0, tileTopOnScr);
                    int dstR = min(w, tileLeftOnScr + TILE_PX);
                    int dstB = min(h, tileTopOnScr + TILE_PX);
                    int copyW = dstR - dstX;
                    int copyH = dstB - dstY;
                    if (copyW <= 0 || copyH <= 0) continue;

                    File f;
                    if (openTile(data.sdMapMode, z, tx, ty, f)) {
                        int srcX = dstX - tileLeftOnScr;
                        int srcY = dstY - tileTopOnScr;
                        blitTileRect(tft, f, srcX, srcY, copyW, copyH, dstX, dstY);
                        f.close();
                        anyTileDrawn = true;
                    } else {
                        tft.fillRect(dstX, dstY, copyW, copyH, missingBg);
                    }
                }
            }
        }

        // Draw slender route curve + directional chevrons
        drawRouteOverlay(tft, midX, midY, data);

        // Draw slender hollow-tail navigation dart pointing along headingDeg
        drawThinVehicleArrow(tft, midX, midY, data.headingDeg);

        if (simMode) {
            // Subtle top-center mode badge so user clearly sees SD-free simulation
            const char* lbl = satStyle ? "SIM SAT 2D" : "SIM 2D";
            tft.fillRoundRect(midX - 36, 6, 72, 16, 8, 0x0947);
            tft.setTextDatum(MC_DATUM);
            tft.setTextColor(0x867F, 0x0947);
            tft.drawString(lbl, midX, 14, 1);
        } else if (!anyTileDrawn) {
            tft.setTextDatum(MC_DATUM);
            tft.setTextColor(0xFFFF, missingBg);
            char msg[40];
            snprintf(msg, sizeof(msg), "No SD tile: /%s/%d/%d/%d",
                     satStyle ? "sat" : "osm", z, cxTile, cyTile);
            tft.drawString(msg, midX, midY + 26, 1);
        }

        lastTileX = (uint32_t)cxTile;
        lastTileY = (uint32_t)cyTile;
        lastOffX = vehPxInTileX;
        lastOffY = vehPxInTileY;
        lastMode = data.sdMapMode;
        lastZoom = (uint8_t)z;
        lastHeading = data.headingDeg;
        lastPathSeq = data.miniPathSeq;
        lastHadTile = anyTileDrawn;
        return true;
    }
};
