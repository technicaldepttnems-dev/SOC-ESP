// ============================================================================
// touch_settings_ui.h — Intuitive Touch-Screen Settings & Pairing UI
// Designed for finger-friendly resistive touch on ESP32-2432S028 (320x240):
//   - Settings Menu (Bluetooth / Wi-Fi / Display / Back to HUD)
//   - Bluetooth Pairing Screen (On/Off, Advertising Status, PIN, Unpair)
//   - Wi-Fi Setup Screen (AP/STA/OFF, Network Scan, On-Screen Mini Keyboard)
//   - Display Settings (Brightness -/+/Auto LDR, Rotation, 4 Luxury Themes)
// ============================================================================
#pragma once
#include <Arduino.h>
#include <TFT_eSPI.h>
#include "hud_ui.h"
#include "comms_manager.h"

enum UiScreen {
    SCR_HUD = 0,
    SCR_SETTINGS = 1,
    SCR_BLE_PAIR = 2,
    SCR_WIFI_SETUP = 3,
    SCR_DISPLAY = 4,
    SCR_KEYBOARD = 5
};

class TouchSettingsUi {
public:
    UiScreen currentScreen = SCR_HUD;
    String kbBuffer = "";
    String kbTargetSsid = "";
    bool kbShift = false;
    bool kbSymbols = false;

    static bool inRect(int tx, int ty, int x, int y, int w, int h) {
        return tx >= x && tx <= (x + w) && ty >= y && ty <= (y + h);
    }

    void drawHeader(TFT_eSprite& spr, int w, const HudTheme& th, const char* title) {
        spr.fillRect(0, 0, w, 34, th.surface);
        spr.drawFastHLine(0, 34, w, th.border);
        // Back button pill
        spr.fillRoundRect(6, 5, 56, 24, 6, th.surfaceAlt);
        spr.drawRoundRect(6, 5, 56, 24, 6, th.border);
        spr.setTextDatum(MC_DATUM);
        spr.setTextColor(th.primary, th.surfaceAlt);
        spr.drawString("< Back", 34, 17, 1);

        spr.setTextDatum(MC_DATUM);
        spr.setTextColor(th.textMain, th.surface);
        spr.drawString(title, w / 2 + 12, 17, 2);
    }

    void drawCardButton(TFT_eSprite& spr, int x, int y, int w, int h,
                        const HudTheme& th, uint16_t accent,
                        const char* title, const char* subtitle, bool active) {
        spr.fillRoundRect(x, y, w, h, 10, th.surface);
        spr.drawRoundRect(x, y, w, h, 10, active ? accent : th.border);
        spr.fillRoundRect(x + 8, y + (h / 2) - 10, 6, 20, 3, accent);
        spr.setTextDatum(TL_DATUM);
        spr.setTextColor(th.textMain, th.surface);
        spr.drawString(title, x + 22, y + 10, 2);
        spr.setTextColor(active ? accent : th.textMuted, th.surface);
        spr.drawString(subtitle, x + 22, y + 32, 1);
    }

    void render(TFT_eSprite& spr, int w, int h, const DeviceSettings& cfg, const CommsManager& comms) {
        const HudTheme& th = HUD_THEMES[cfg.theme % 4];
        spr.fillSprite(th.bg);

        switch (currentScreen) {
            case SCR_SETTINGS: {
                drawHeader(spr, w, th, "CAI DAT HE THONG");
                drawCardButton(spr, 10, 44, (w - 28) / 2, 76, th, th.primary,
                               "Bluetooth", comms.bleConnected ? "Da ket noi" : (cfg.bleEnabled ? "Dang phat..." : "Da tat"),
                               comms.bleConnected || cfg.bleEnabled);
                drawCardButton(spr, 18 + (w - 28) / 2, 44, (w - 28) / 2, 76, th, th.secondary,
                               "Wi-Fi", comms.currentIp.c_str(), comms.wifiConnected);
                drawCardButton(spr, 10, 128, (w - 28) / 2, 76, th, th.warning,
                               "Man hinh", HUD_THEMES[cfg.theme % 4].name, true);
                drawCardButton(spr, 18 + (w - 28) / 2, 128, (w - 28) / 2, 76, th, th.primary,
                               "Ve HUD", "Hien thi dan duong", false);
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(th.textMuted, th.bg);
                spr.drawString("ESP32-2432S028  |  MapHUD v2.0", w / 2, h - 14, 1);
                break;
            }
            case SCR_BLE_PAIR: {
                drawHeader(spr, w, th, "BLUETOOTH BLE");
                spr.fillRoundRect(10, 44, w - 20, 82, 10, th.surface);
                spr.drawRoundRect(10, 44, w - 20, 82, 10, comms.bleConnected ? th.secondary : th.primary);
                spr.setTextDatum(TL_DATUM);
                spr.setTextColor(th.textMuted, th.surface);
                spr.drawString("Ten thiet bi:", 20, 54, 1);
                spr.setTextColor(th.primary, th.surface);
                spr.drawString(BLE_DEVICE_NAME, 20, 68, 4);
                spr.setTextColor(comms.bleConnected ? th.secondary : th.warning, th.surface);
                spr.drawString(comms.bleConnected ? "TRANG THAI: DA GHEP NOI" :
                               (cfg.bleEnabled ? "SAN SANG GHEP NOI (APP)" : "DA TAT BLUETOOTH"), 20, 100, 1);

                // Pairing PIN badge
                char pinBuf[24];
                snprintf(pinBuf, sizeof(pinBuf), "PIN: %06lu", (unsigned long)cfg.pairPin);
                spr.setTextDatum(TR_DATUM);
                spr.setTextColor(th.textMain, th.surface);
                spr.drawString(pinBuf, w - 20, 54, 2);

                // Action buttons
                spr.fillRoundRect(10, 138, (w - 28) / 2, 46, 10, cfg.bleEnabled ? th.primary : th.surfaceAlt);
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(cfg.bleEnabled ? th.bg : th.textMain, cfg.bleEnabled ? th.primary : th.surfaceAlt);
                spr.drawString(cfg.bleEnabled ? "TAT BLE" : "BAT BLE", 10 + (w - 28) / 4, 161, 2);

                spr.fillRoundRect(18 + (w - 28) / 2, 138, (w - 28) / 2, 46, 10, th.surfaceAlt);
                spr.drawRoundRect(18 + (w - 28) / 2, 138, (w - 28) / 2, 46, 10, th.danger);
                spr.setTextColor(th.danger, th.surfaceAlt);
                spr.drawString("NGAT KET NOI", 18 + (w - 28) * 3 / 4, 161, 2);

                spr.setTextColor(th.textMuted, th.bg);
                spr.drawString("Mo app CYD MapHUD -> Tab Ket noi -> Quet BLE", w / 2, h - 18, 1);
                break;
            }
            case SCR_WIFI_SETUP: {
                drawHeader(spr, w, th, "WI-FI CAU HINH");
                // Mode pills
                const char* modes[3] = {"OFF", "AP Mode", "STA"};
                int pw = (w - 32) / 3;
                for (int i = 0; i < 3; i++) {
                    bool sel = (cfg.wifiMode == i);
                    int mx = 10 + i * (pw + 6);
                    spr.fillRoundRect(mx, 42, pw, 30, 8, sel ? th.secondary : th.surfaceAlt);
                    spr.setTextDatum(MC_DATUM);
                    spr.setTextColor(sel ? th.bg : th.textMain, sel ? th.secondary : th.surfaceAlt);
                    spr.drawString(modes[i], mx + pw / 2, 57, 2);
                }

                // Current IP Card
                spr.fillRoundRect(10, 78, w - 20, 48, 8, th.surface);
                spr.drawRoundRect(10, 78, w - 20, 48, 8, th.border);
                spr.setTextDatum(TL_DATUM);
                spr.setTextColor(th.textMuted, th.surface);
                spr.drawString((cfg.wifiMode == WIFI_AP_MODE) ? "AP: CYD-MapHUD (pass 12345678)" :
                               comms.wifiStatusText.c_str(), 18, 85, 1);
                spr.setTextColor(th.primary, th.surface);
                spr.drawString(("IP: " + comms.currentIp).c_str(), 18, 102, 2);

                // Scan button
                spr.fillRoundRect(w - 92, 86, 74, 30, 6, th.surfaceAlt);
                spr.drawRoundRect(w - 92, 86, 74, 30, 6, th.primary);
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(th.primary, th.surfaceAlt);
                spr.drawString("QUET WF", w - 55, 101, 1);

                // Scanned AP list
                for (int i = 0; i < comms.scannedCount && i < 3; i++) {
                    int ry = 132 + i * 32;
                    spr.fillRoundRect(10, ry, w - 20, 28, 6, th.surface);
                    spr.drawRoundRect(10, ry, w - 20, 28, 6, th.border);
                    spr.setTextDatum(ML_DATUM);
                    spr.setTextColor(th.textMain, th.surface);
                    spr.drawString(comms.scannedSsids[i], 18, ry + 14, 1);
                    spr.setTextDatum(MR_DATUM);
                    spr.setTextColor(th.secondary, th.surface);
                    char rBuf[12];
                    snprintf(rBuf, sizeof(rBuf), "%ddBm", comms.scannedRssi[i]);
                    spr.drawString(rBuf, w - 18, ry + 14, 1);
                }
                if (comms.scannedCount == 0) {
                    spr.setTextDatum(MC_DATUM);
                    spr.setTextColor(th.textMuted, th.bg);
                    spr.drawString("Chi ho tro 2.4GHz | Web: http://192.168.4.1", w / 2, 178, 1);
                }
                break;
            }
            case SCR_DISPLAY: {
                drawHeader(spr, w, th, "MAN HINH & MAU");
                // Brightness row
                spr.fillRoundRect(10, 44, w - 20, 48, 10, th.surface);
                spr.drawRoundRect(10, 44, w - 20, 48, 10, th.border);
                spr.setTextDatum(ML_DATUM);
                char bBuf[20];
                snprintf(bBuf, sizeof(bBuf), "Sang: %d%%", cfg.brightness);
                spr.setTextColor(th.textMain, th.surface);
                spr.drawString(bBuf, 18, 68, 2);

                int ldrW = (w < 280) ? 58 : 74;
                int btnW = (w < 280) ? 34 : 46;
                int ldrX = w - 16 - ldrW;
                int plusX = ldrX - 6 - btnW;
                int minusX = plusX - 6 - btnW;

                spr.fillRoundRect(minusX, 52, btnW, 32, 6, th.surfaceAlt);
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(th.primary, th.surfaceAlt);
                spr.drawString("-", minusX + btnW / 2, 68, 4);

                spr.fillRoundRect(plusX, 52, btnW, 32, 6, th.surfaceAlt);
                spr.drawString("+", plusX + btnW / 2, 68, 4);

                spr.fillRoundRect(ldrX, 52, ldrW, 32, 6, cfg.autoDim ? th.secondary : th.surfaceAlt);
                spr.setTextColor(cfg.autoDim ? th.bg : th.textMain, cfg.autoDim ? th.secondary : th.surfaceAlt);
                spr.drawString(cfg.autoDim ? "LDR ON" : "LDR", ldrX + ldrW / 2, 68, 1);

                // Theme Swatches
                int sw = (w - 38) / 4;
                for (int i = 0; i < 4; i++) {
                    int sx = 10 + i * (sw + 6);
                    bool sel = (cfg.theme == i);
                    spr.fillRoundRect(sx, 102, sw, 48, 8, HUD_THEMES[i].surface);
                    spr.drawRoundRect(sx, 102, sw, 48, 8, sel ? HUD_THEMES[i].primary : th.border);
                    spr.fillCircle(sx + sw / 2, 118, 8, HUD_THEMES[i].primary);
                    spr.setTextDatum(MC_DATUM);
                    spr.setTextColor(HUD_THEMES[i].textMain, HUD_THEMES[i].surface);
                    spr.drawString(HUD_THEMES[i].name, sx + sw / 2, 138, 1);
                }

                // Orientation & UI style buttons
                spr.setTextDatum(ML_DATUM);
                spr.setTextColor(th.textMuted, th.bg);
                spr.drawString("Xoay man hinh:", 12, 162, 1);
                const char* rots[4] = {"0", "90", "180", "270"};
                int rw = (w - 38) / 4;
                for (int i = 0; i < 4; i++) {
                    int rx = 10 + i * (rw + 6);
                    bool sel = (cfg.rotation == i);
                    spr.fillRoundRect(rx, 174, rw, 26, 7, sel ? th.primary : th.surfaceAlt);
                    spr.setTextDatum(MC_DATUM);
                    spr.setTextColor(sel ? th.bg : th.textMain, sel ? th.primary : th.surfaceAlt);
                    spr.drawString(rots[i], rx + rw / 2, 187, 1);
                }

                // UI Style Toggle: Classic vs REPINAV
                int uw = (w - 26) / 2;
                spr.fillRoundRect(10, 206, uw, 26, 7, cfg.uiStyle == 0 ? th.secondary : th.surfaceAlt);
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(cfg.uiStyle == 0 ? th.bg : th.textMain, cfg.uiStyle == 0 ? th.secondary : th.surfaceAlt);
                spr.drawString("CLASSIC HUD", 10 + uw / 2, 219, 1);

                spr.fillRoundRect(16 + uw, 206, uw, 26, 7, cfg.uiStyle == 1 ? 0x0C49 : th.surfaceAlt);
                spr.setTextColor(cfg.uiStyle == 1 ? 0xFFFF : th.textMain, cfg.uiStyle == 1 ? 0x0C49 : th.surfaceAlt);
                spr.drawString("REPINAV", 16 + uw + uw / 2, 219, 1);
                break;
            }
            case SCR_KEYBOARD: {
                drawHeader(spr, w, th, "NHAP MAT KHAU WF");
                spr.fillRoundRect(8, 38, w - 16, 26, 6, th.surface);
                spr.drawRoundRect(8, 38, w - 16, 26, 6, th.primary);
                spr.setTextDatum(ML_DATUM);
                spr.setTextColor(th.textMain, th.surface);
                spr.drawString(kbBuffer + "_", 14, 51, 2);

                const char* alphaRows[3] = {"qwertyuiop", "asdfghjkl-", "zxcvbnm._@"};
                const char* numRows[3]   = {"1234567890", "!@#$%^&*()", "_-+=/.,?:;"};
                const char** rows = kbSymbols ? numRows : alphaRows;
                for (int r = 0; r < 3; r++) {
                    int kw = (w - 16) / 10;
                    for (int c = 0; c < 10; c++) {
                        char ch = rows[r][c];
                        int kx = 8 + c * kw;
                        int ky = 70 + r * 36;
                        spr.fillRoundRect(kx + 1, ky, kw - 2, 32, 5, th.surfaceAlt);
                        spr.setTextDatum(MC_DATUM);
                        spr.setTextColor(th.textMain, th.surfaceAlt);
                        char displayCh = (!kbSymbols && kbShift) ? (char)toupper(ch) : ch;
                        spr.drawString(String(displayCh), kx + kw / 2, ky + 16, 2);
                    }
                }
                // Bottom bar: ABC/123, Shift, Del, OK
                spr.fillRoundRect(8, 184, 56, 38, 6, kbSymbols ? th.primary : th.surfaceAlt);
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(kbSymbols ? th.bg : th.textMain, kbSymbols ? th.primary : th.surfaceAlt);
                spr.drawString(kbSymbols ? "ABC" : "123#", 36, 203, 1);

                spr.fillRoundRect(70, 184, 58, 38, 6, kbShift ? th.primary : th.surfaceAlt);
                spr.setTextColor(kbShift ? th.bg : th.textMain, kbShift ? th.primary : th.surfaceAlt);
                spr.drawString("HOA", 99, 203, 1);

                spr.fillRoundRect(134, 184, 68, 38, 6, th.surfaceAlt);
                spr.drawRoundRect(134, 184, 68, 38, 6, th.warning);
                spr.setTextColor(th.warning, th.surfaceAlt);
                spr.drawString("XOA", 168, 203, 2);

                spr.fillRoundRect(208, 184, 104, 38, 6, th.secondary);
                spr.setTextColor(th.bg, th.secondary);
                spr.drawString("KET NOI", 260, 203, 2);
                break;
            }
            default: break;
        }
    }

    // Returns true if settings changed and must be persisted
    bool handleTouch(int tx, int ty, int w, int h, DeviceSettings& cfg,
                     CommsManager& comms, void (*onRotate)(uint8_t)) {
        if (currentScreen == SCR_HUD) {
            if (cfg.uiStyle == 1) {
                // REPINAV mode touch targets:
                // Top-right green Layers button -> switch back to Classic HUD
                int topY = (w > h) ? 30 : 34;
                if (inRect(tx, ty, w - 50, topY, 48, 42)) {
                    cfg.uiStyle = 0;
                    cfg.rotation = 1; // Classic default Landscape
                    if (onRotate) onRotate(1);
                    return true;
                }
                // Second right gray Speaker button -> toggle mute
                if (inRect(tx, ty, w - 50, topY + 42, 48, 42)) {
                    cfg.voiceMuted = !cfg.voiceMuted;
                    return true;
                }
                // Bottom-right gray Gear button -> open Touch Settings
                if (inRect(tx, ty, w - 52, h - 52, 52, 52)) {
                    currentScreen = SCR_SETTINGS;
                    return false;
                }
                // Bottom-left green Add-Pin button -> open BLE/Wi-Fi pairing menu
                if (inRect(tx, ty, 0, h - 52, 52, 52)) {
                    currentScreen = SCR_SETTINGS;
                    return false;
                }
                return false;
            }
            // Classic HUD: Top-right gear opens settings
            if (tx > w - 56 && ty < 48) {
                currentScreen = SCR_SETTINGS;
                return false;
            }
            return false;
        }

        // Common header Back button
        if (inRect(tx, ty, 0, 0, 74, 42)) {
            if (currentScreen == SCR_SETTINGS || currentScreen == SCR_KEYBOARD) {
                currentScreen = (currentScreen == SCR_KEYBOARD) ? SCR_WIFI_SETUP : SCR_HUD;
            } else {
                currentScreen = SCR_SETTINGS;
            }
            return false;
        }

        if (currentScreen == SCR_SETTINGS) {
            if (inRect(tx, ty, 10, 44, (w - 28) / 2, 76)) currentScreen = SCR_BLE_PAIR;
            else if (inRect(tx, ty, 18 + (w - 28) / 2, 44, (w - 28) / 2, 76)) currentScreen = SCR_WIFI_SETUP;
            else if (inRect(tx, ty, 10, 128, (w - 28) / 2, 76)) currentScreen = SCR_DISPLAY;
            else if (inRect(tx, ty, 18 + (w - 28) / 2, 128, (w - 28) / 2, 76)) currentScreen = SCR_HUD;
            return false;
        }

        if (currentScreen == SCR_BLE_PAIR) {
            if (inRect(tx, ty, 10, 138, (w - 28) / 2, 46)) {
                comms.setBleEnabled(!cfg.bleEnabled);
                return true;
            }
            if (inRect(tx, ty, 18 + (w - 28) / 2, 138, (w - 28) / 2, 46)) {
                comms.resetBlePairing();
                return false;
            }
        }

        if (currentScreen == SCR_WIFI_SETUP) {
            int pw = (w - 32) / 3;
            for (int i = 0; i < 3; i++) {
                if (inRect(tx, ty, 10 + i * (pw + 6), 42, pw, 30)) {
                    comms.applyWifiMode(i);
                    return true;
                }
            }
            if (inRect(tx, ty, w - 92, 82, 76, 38)) {
                comms.startWifiScan();
                return false;
            }
            for (int i = 0; i < comms.scannedCount && i < 3; i++) {
                if (inRect(tx, ty, 10, 132 + i * 32, w - 20, 28)) {
                    kbTargetSsid = comms.scannedSsids[i];
                    kbBuffer = "";
                    currentScreen = SCR_KEYBOARD;
                    return false;
                }
            }
        }

        if (currentScreen == SCR_KEYBOARD) {
            const char* alphaRows[3] = {"qwertyuiop", "asdfghjkl-", "zxcvbnm._@"};
            const char* numRows[3]   = {"1234567890", "!@#$%^&*()", "_-+=/.,?:;"};
            const char** rows = kbSymbols ? numRows : alphaRows;
            for (int r = 0; r < 3; r++) {
                int kw = (w - 16) / 10;
                for (int c = 0; c < 10; c++) {
                    if (inRect(tx, ty, 8 + c * kw, 70 + r * 36, kw, 32)) {
                        char ch = rows[r][c];
                        kbBuffer += (!kbSymbols && kbShift) ? (char)toupper(ch) : ch;
                        return false;
                    }
                }
            }
            if (inRect(tx, ty, 8, 184, 56, 38)) kbSymbols = !kbSymbols;
            else if (inRect(tx, ty, 70, 184, 58, 38)) kbShift = !kbShift;
            else if (inRect(tx, ty, 134, 184, 68, 38) && kbBuffer.length() > 0) {
                kbBuffer.remove(kbBuffer.length() - 1);
            } else if (inRect(tx, ty, 208, 184, 104, 38)) {
                cfg.staSsid = kbTargetSsid;
                cfg.staPass = kbBuffer;
                comms.applyWifiMode(WIFI_STA_MODE);
                currentScreen = SCR_WIFI_SETUP;
                return true;
            }
        }

        if (currentScreen == SCR_DISPLAY) {
            int ldrW = (w < 280) ? 58 : 74;
            int btnW = (w < 280) ? 34 : 46;
            int ldrX = w - 16 - ldrW;
            int plusX = ldrX - 6 - btnW;
            int minusX = plusX - 6 - btnW;

            if (inRect(tx, ty, minusX, 48, btnW, 40)) {
                cfg.brightness = max(10, (int)cfg.brightness - 10); cfg.autoDim = false; return true;
            }
            if (inRect(tx, ty, plusX, 48, btnW, 40)) {
                cfg.brightness = min(100, (int)cfg.brightness + 10); cfg.autoDim = false; return true;
            }
            if (inRect(tx, ty, ldrX, 48, ldrW, 40)) {
                cfg.autoDim = !cfg.autoDim; return true;
            }
            int sw = (w - 38) / 4;
            for (int i = 0; i < 4; i++) {
                if (inRect(tx, ty, 10 + i * (sw + 6), 102, sw, 48)) {
                    cfg.theme = i; return true;
                }
            }
            int rw = (w - 38) / 4;
            for (int i = 0; i < 4; i++) {
                if (inRect(tx, ty, 10 + i * (rw + 6), 174, rw, 28)) {
                    cfg.rotation = i;
                    if (onRotate) onRotate(i);
                    return true;
                }
            }
            int uw = (w - 26) / 2;
            if (inRect(tx, ty, 10, 206, uw, 28)) {
                cfg.uiStyle = 0;
                return true;
            }
            if (inRect(tx, ty, 16 + uw, 206, uw, 28)) {
                cfg.uiStyle = 1;
                return true;
            }
        }
        return false;
    }
};
