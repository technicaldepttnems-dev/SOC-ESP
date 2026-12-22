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
                spr.fillRoundRect(10, 78, w - 20, 46, 8, th.surface);
                spr.drawRoundRect(10, 78, w - 20, 46, 8, th.border);
                spr.setTextDatum(TL_DATUM);
                spr.setTextColor(th.textMuted, th.surface);
                spr.drawString((cfg.wifiMode == WIFI_AP_MODE) ? "SSID: CYD-MapHUD  (pass: 12345678)" :
                               ("Router: " + cfg.staSsid).c_str(), 18, 86, 1);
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
                    spr.drawString("Nhan QUET WF hoac truy cap http://192.168.4.1", w / 2, 178, 1);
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

                spr.fillRoundRect(120, 52, 46, 32, 6, th.surfaceAlt);
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(th.primary, th.surfaceAlt);
                spr.drawString("-", 143, 68, 4);

                spr.fillRoundRect(172, 52, 46, 32, 6, th.surfaceAlt);
                spr.drawString("+", 195, 68, 4);

                spr.fillRoundRect(226, 52, 76, 32, 6, cfg.autoDim ? th.secondary : th.surfaceAlt);
                spr.setTextColor(cfg.autoDim ? th.bg : th.textMain, cfg.autoDim ? th.secondary : th.surfaceAlt);
                spr.drawString(cfg.autoDim ? "LDR ON" : "LDR OFF", 264, 68, 1);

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

                // Orientation buttons
                spr.setTextDatum(ML_DATUM);
                spr.setTextColor(th.textMuted, th.bg);
                spr.drawString("Xoay man hinh:", 12, 170, 1);
                const char* rots[4] = {"0", "90", "180", "270"};
                int rw = (w - 38) / 4;
                for (int i = 0; i < 4; i++) {
                    int rx = 10 + i * (rw + 6);
                    bool sel = (cfg.rotation == i);
                    spr.fillRoundRect(rx, 184, rw, 36, 8, sel ? th.primary : th.surfaceAlt);
                    spr.setTextDatum(MC_DATUM);
                    spr.setTextColor(sel ? th.bg : th.textMain, sel ? th.primary : th.surfaceAlt);
                    spr.drawString(rots[i], rx + rw / 2, 202, 2);
                }
                break;
            }
            case SCR_KEYBOARD: {
                drawHeader(spr, w, th, "NHAP MAT KHAU WF");
                spr.fillRoundRect(10, 40, w - 20, 30, 6, th.surface);
                spr.drawRoundRect(10, 40, w - 20, 30, 6, th.primary);
                spr.setTextDatum(ML_DATUM);
                spr.setTextColor(th.textMain, th.surface);
                spr.drawString(kbBuffer + "_", 16, 55, 2);

                const char* rows[3] = {"1234567890", "qwertyuiop", "asdfghjkl@"};
                for (int r = 0; r < 3; r++) {
                    int kw = (w - 20) / 10;
                    for (int c = 0; c < 10; c++) {
                        char ch = rows[r][c];
                        int kx = 10 + c * kw;
                        int ky = 78 + r * 36;
                        spr.fillRoundRect(kx + 1, ky, kw - 2, 32, 5, th.surfaceAlt);
                        spr.setTextDatum(MC_DATUM);
                        spr.setTextColor(th.textMain, th.surfaceAlt);
                        String s(kbShift ? (char)toupper(ch) : ch);
                        spr.drawString(s, kx + kw / 2, ky + 16, 2);
                    }
                }
                // Bottom bar: Shift, Del, OK
                spr.fillRoundRect(10, 190, 66, 36, 6, kbShift ? th.primary : th.surfaceAlt);
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(kbShift ? th.bg : th.textMain, kbShift ? th.primary : th.surfaceAlt);
                spr.drawString("SHIFT", 43, 208, 1);

                spr.fillRoundRect(84, 190, 96, 36, 6, th.surfaceAlt);
                spr.drawRoundRect(84, 190, 96, 36, 6, th.warning);
                spr.setTextColor(th.warning, th.surfaceAlt);
                spr.drawString("XOA", 132, 208, 2);

                spr.fillRoundRect(188, 190, 122, 36, 6, th.secondary);
                spr.setTextColor(th.bg, th.secondary);
                spr.drawString("KET NOI", 249, 208, 2);
                break;
            }
            default: break;
        }
    }

    // Returns true if settings changed and must be persisted
    bool handleTouch(int tx, int ty, int w, int h, DeviceSettings& cfg,
                     CommsManager& comms, void (*onRotate)(uint8_t)) {
        if (currentScreen == SCR_HUD) {
            // Top-right gear opens settings; anywhere else toggles orientation or jumps to settings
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
            const char* rows[3] = {"1234567890", "qwertyuiop", "asdfghjkl@"};
            for (int r = 0; r < 3; r++) {
                int kw = (w - 20) / 10;
                for (int c = 0; c < 10; c++) {
                    if (inRect(tx, ty, 10 + c * kw, 78 + r * 36, kw, 32)) {
                        char ch = rows[r][c];
                        kbBuffer += (kbShift ? (char)toupper(ch) : ch);
                        return false;
                    }
                }
            }
            if (inRect(tx, ty, 10, 190, 66, 36)) kbShift = !kbShift;
            else if (inRect(tx, ty, 84, 190, 96, 36) && kbBuffer.length() > 0) {
                kbBuffer.remove(kbBuffer.length() - 1);
            } else if (inRect(tx, ty, 188, 190, 122, 36)) {
                cfg.staSsid = kbTargetSsid;
                cfg.staPass = kbBuffer;
                comms.applyWifiMode(WIFI_STA_MODE);
                currentScreen = SCR_WIFI_SETUP;
                return true;
            }
        }

        if (currentScreen == SCR_DISPLAY) {
            if (inRect(tx, ty, 120, 48, 46, 40)) {
                cfg.brightness = max(10, (int)cfg.brightness - 10); cfg.autoDim = false; return true;
            }
            if (inRect(tx, ty, 172, 48, 46, 40)) {
                cfg.brightness = min(100, (int)cfg.brightness + 10); cfg.autoDim = false; return true;
            }
            if (inRect(tx, ty, 226, 48, 76, 40)) {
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
                if (inRect(tx, ty, 10 + i * (rw + 6), 184, rw, 36)) {
                    cfg.rotation = i;
                    if (onRotate) onRotate(i);
                    return true;
                }
            }
        }
        return false;
    }
};
