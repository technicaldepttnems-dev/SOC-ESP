// ============================================================================
// touch_settings_ui.h — BLE-Only Touch-Screen Settings UI for ESP32-2432S028
// Removed Wi-Fi setup & keyboard screens for clean stability and fast UI.
//   - Settings Menu (Bluetooth / Display / UI Mode / Back HUD)
//   - Bluetooth Pairing Screen (BLE ON/OFF, Advertising Status, PIN, Unpair)
//   - Display Settings (Brightness -/+/Auto LDR, Rotation 0/90/180/270, Theme)
//   - REPINAV Layers button returns cleanly to Classic HUD (rotation 0 deg!)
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
    SCR_DISPLAY = 3
};

class TouchSettingsUi {
public:
    UiScreen currentScreen = SCR_HUD;

    static bool inRect(int tx, int ty, int x, int y, int w, int h) {
        return tx >= x && tx <= (x + w) && ty >= y && ty <= (y + h);
    }

    void drawHeader(TFT_eSprite& spr, int w, const HudTheme& th, const char* title) {
        spr.fillRect(0, 0, w, 34, th.surface);
        spr.drawFastHLine(0, 34, w, th.border);
        spr.fillRoundRect(6, 5, 56, 24, 6, th.surfaceAlt);
        spr.drawRoundRect(6, 5, 56, 24, 6, th.border);
        spr.setTextDatum(MC_DATUM);
        spr.setTextColor(th.primary);
        spr.drawString("< Back", 34, 17, 1);

        spr.setTextDatum(MC_DATUM);
        spr.setTextColor(th.textMain);
        spr.drawString(title, w / 2 + 12, 17, 2);
    }

    void drawCardButton(TFT_eSprite& spr, int x, int y, int w, int h,
                        const HudTheme& th, uint16_t accent,
                        const char* title, const char* subtitle, bool active) {
        spr.fillRoundRect(x, y, w, h, 10, th.surface);
        spr.drawRoundRect(x, y, w, h, 10, active ? accent : th.border);
        spr.fillRoundRect(x + 8, y + (h / 2) - 10, 6, 20, 3, accent);
        spr.setTextDatum(TL_DATUM);
        spr.setTextColor(th.textMain);
        spr.drawString(title, x + 22, y + 12, 2);
        spr.setTextColor(active ? accent : th.textMuted);
        spr.drawString(subtitle, x + 22, y + 36, 1);
    }

    void render(TFT_eSprite& spr, int w, int h, const DeviceSettings& cfg, const CommsManager& comms) {
        const HudTheme& th = HUD_THEMES[cfg.theme % 4];
        spr.fillSprite(th.bg);

        switch (currentScreen) {
            case SCR_SETTINGS: {
                drawHeader(spr, w, th, "SETTINGS");
                int cw = (w - 28) / 2;
                int ch = (h >= 300) ? 92 : 76;
                int row2Y = 44 + ch + 10;
                drawCardButton(spr, 10, 44, cw, ch, th, th.primary,
                               "Bluetooth", comms.bleConnected ? "Connected" : (cfg.bleEnabled ? "Ready..." : "Disabled"),
                               comms.bleConnected || cfg.bleEnabled);
                drawCardButton(spr, 18 + cw, 44, cw, ch, th, th.warning,
                               "Display", HUD_THEMES[cfg.theme % 4].name, true);
                const char* uiLabel = (cfg.uiStyle == 2) ? "Map 2.5D" : ((cfg.uiStyle == 1) ? "REPINAV" : "Classic HUD");
                drawCardButton(spr, 10, row2Y, cw, ch, th, th.secondary,
                               "UI Mode", uiLabel, true);
                drawCardButton(spr, 18 + cw, row2Y, cw, ch, th, th.primary,
                               "Back HUD", "Navigation", false);
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(th.textMuted);
                spr.drawString("ESP32-2432S028  |  BLE HUD v2.3", w / 2, h - 16, 1);
                break;
            }
            case SCR_BLE_PAIR: {
                drawHeader(spr, w, th, "BLUETOOTH BLE");
                spr.fillRoundRect(10, 44, w - 20, 82, 10, th.surface);
                spr.drawRoundRect(10, 44, w - 20, 82, 10, comms.bleConnected ? th.secondary : th.primary);
                spr.setTextDatum(TL_DATUM);
                spr.setTextColor(th.textMuted);
                spr.drawString("Device:", 20, 54, 1);
                spr.setTextColor(th.primary);
                spr.drawString(BLE_DEVICE_NAME, 20, 68, (w < 280) ? 2 : 4);
                spr.setTextColor(comms.bleConnected ? th.secondary : th.warning);
                spr.drawString(comms.bleConnected ? "STATUS: CONNECTED" :
                               (cfg.bleEnabled ? "READY TO PAIR" : "BLE DISABLED"), 20, 100, 1);

                char pinBuf[24];
                snprintf(pinBuf, sizeof(pinBuf), "PIN: %06lu", (unsigned long)cfg.pairPin);
                spr.setTextDatum(TR_DATUM);
                spr.setTextColor(th.textMain);
                spr.drawString(pinBuf, w - 20, 54, 1);

                spr.fillRoundRect(10, 138, (w - 28) / 2, 46, 10, cfg.bleEnabled ? th.primary : th.surfaceAlt);
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(cfg.bleEnabled ? th.bg : th.textMain);
                spr.drawString(cfg.bleEnabled ? "BLE OFF" : "BLE ON", 10 + (w - 28) / 4, 161, 2);

                spr.fillRoundRect(18 + (w - 28) / 2, 138, (w - 28) / 2, 46, 10, th.surfaceAlt);
                spr.drawRoundRect(18 + (w - 28) / 2, 138, (w - 28) / 2, 46, 10, th.danger);
                spr.setTextColor(th.danger);
                spr.drawString("UNPAIR", 18 + (w - 28) * 3 / 4, 161, 2);

                spr.setTextColor(th.textMuted);
                spr.drawString("Open CYD MapHUD -> Connect -> Scan BLE", w / 2, h - 18, 1);
                break;
            }
            case SCR_DISPLAY: {
                drawHeader(spr, w, th, "DISPLAY");
                spr.fillRoundRect(10, 44, w - 20, 48, 10, th.surface);
                spr.drawRoundRect(10, 44, w - 20, 48, 10, th.border);
                spr.setTextDatum(ML_DATUM);
                char bBuf[20];
                snprintf(bBuf, sizeof(bBuf), "Bri: %d%%", cfg.brightness);
                spr.setTextColor(th.textMain);
                spr.drawString(bBuf, 18, 68, (w < 280) ? 1 : 2);

                int ldrW = (w < 280) ? 58 : 74;
                int btnW = (w < 280) ? 34 : 46;
                int ldrX = w - 16 - ldrW;
                int plusX = ldrX - 6 - btnW;
                int minusX = plusX - 6 - btnW;

                spr.fillRoundRect(minusX, 52, btnW, 32, 6, th.surfaceAlt);
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(th.primary);
                spr.drawString("-", minusX + btnW / 2, 68, 4);

                spr.fillRoundRect(plusX, 52, btnW, 32, 6, th.surfaceAlt);
                spr.drawString("+", plusX + btnW / 2, 68, 4);

                spr.fillRoundRect(ldrX, 52, ldrW, 32, 6, cfg.autoDim ? th.secondary : th.surfaceAlt);
                spr.setTextColor(cfg.autoDim ? th.bg : th.textMain);
                spr.drawString(cfg.autoDim ? "LDR ON" : "LDR", ldrX + ldrW / 2, 68, 1);

                int sw = (w - 38) / 4;
                for (int i = 0; i < 4; i++) {
                    int sx = 10 + i * (sw + 6);
                    bool sel = (cfg.theme == i);
                    spr.fillRoundRect(sx, 102, sw, 48, 8, HUD_THEMES[i].surface);
                    spr.drawRoundRect(sx, 102, sw, 48, 8, sel ? HUD_THEMES[i].primary : th.border);
                    spr.fillCircle(sx + sw / 2, 118, 8, HUD_THEMES[i].primary);
                    spr.setTextDatum(MC_DATUM);
                    spr.setTextColor(HUD_THEMES[i].textMain);
                    spr.drawString(HUD_THEMES[i].name, sx + sw / 2, 138, 1);
                }

                spr.setTextDatum(ML_DATUM);
                spr.setTextColor(th.textMuted);
                spr.drawString("Rotate:", 12, 162, 1);
                const char* rots[4] = {"0", "90", "180", "270"};
                int rw = (w - 38) / 4;
                for (int i = 0; i < 4; i++) {
                    int rx = 10 + i * (rw + 6);
                    bool sel = (cfg.rotation == i);
                    spr.fillRoundRect(rx, 174, rw, 26, 7, sel ? th.primary : th.surfaceAlt);
                    spr.setTextDatum(MC_DATUM);
                    spr.setTextColor(sel ? th.bg : th.textMain);
                    spr.drawString(rots[i], rx + rw / 2, 187, 1);
                }

                int uw = (w - 32) / 3;
                spr.fillRoundRect(10, 206, uw, 28, 7, cfg.uiStyle == 0 ? th.secondary : th.surfaceAlt);
                spr.setTextDatum(MC_DATUM);
                spr.setTextColor(cfg.uiStyle == 0 ? th.bg : th.textMain);
                spr.drawString("CLASSIC", 10 + uw / 2, 220, 1);

                spr.fillRoundRect(16 + uw, 206, uw, 28, 7, cfg.uiStyle == 1 ? 0x0C49 : th.surfaceAlt);
                spr.setTextColor(cfg.uiStyle == 1 ? 0xFFFF : th.textMain);
                spr.drawString("REPINAV", 16 + uw + uw / 2, 220, 1);

                spr.fillRoundRect(22 + uw * 2, 206, uw, 28, 7, cfg.uiStyle == 2 ? 0x036A : th.surfaceAlt);
                spr.setTextColor(cfg.uiStyle == 2 ? 0xFFFF : th.textMain);
                spr.drawString("MAP 2.5D", 22 + uw * 2 + uw / 2, 220, 1);
                break;
            }
            default: break;
        }
    }

    // Returns true if settings changed and must be persisted
    bool handleTouch(int tx, int ty, int w, int h, DeviceSettings& cfg,
                     CommsManager& comms, void (*onRotate)(uint8_t)) {
        if (currentScreen == SCR_HUD) {
            if (cfg.uiStyle == 2) {
                // Map 2.5D: bottom-left X returns to REPINAV; top-left banner opens Settings
                if (inRect(tx, ty, 0, h - 42, 64, 42)) {
                    cfg.uiStyle = 1;
                    cfg.rotation = 1;
                    if (onRotate) onRotate(1);
                    return true;
                }
                if (inRect(tx, ty, 0, 0, 72, 62)) {
                    currentScreen = SCR_SETTINGS;
                    return false;
                }
                return false;
            }
            if (cfg.uiStyle == 1) {
                // Top-right and bottom-right buttons were removed for GOFA sign columns.
                // Keep only bottom-left turn circle as optional Settings entry when touch is enabled.
                if (inRect(tx, ty, 0, h - 52, 52, 52)) {
                    currentScreen = SCR_SETTINGS;
                    return false;
                }
                return false;
            }
            // Classic HUD: green Layers button switches back to REPINAV (90 deg)
            if (inRect(tx, ty, w - 82, 0, 44, 40)) {
                cfg.uiStyle = 1;
                cfg.rotation = 1;
                if (onRotate) onRotate(1);
                return true;
            }
            // Classic HUD: Top-right gear opens settings
            if (tx >= w - 38 && ty < 42) {
                currentScreen = SCR_SETTINGS;
                return false;
            }
            return false;
        }

        // Common header Back button
        if (inRect(tx, ty, 0, 0, 74, 42)) {
            currentScreen = (currentScreen == SCR_SETTINGS) ? SCR_HUD : SCR_SETTINGS;
            return false;
        }

        if (currentScreen == SCR_SETTINGS) {
            int cw = (w - 28) / 2;
            int ch = (h >= 300) ? 92 : 76;
            int row2Y = 44 + ch + 10;
            if (inRect(tx, ty, 10, 44, cw, ch)) {
                currentScreen = SCR_BLE_PAIR;
                return false;
            }
            if (inRect(tx, ty, 18 + cw, 44, cw, ch)) {
                currentScreen = SCR_DISPLAY;
                return false;
            }
            if (inRect(tx, ty, 10, row2Y, cw, ch)) {
                cfg.uiStyle = (uint8_t)((cfg.uiStyle + 1) % 3); // Classic -> REPINAV -> Map 2.5D
                cfg.rotation = 1;
                currentScreen = SCR_HUD;
                if (onRotate) onRotate(cfg.rotation);
                return true;
            }
            if (inRect(tx, ty, 18 + cw, row2Y, cw, ch)) {
                currentScreen = SCR_HUD;
                return false;
            }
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
            int uw = (w - 32) / 3;
            if (inRect(tx, ty, 10, 206, uw, 28)) {
                cfg.uiStyle = 0;
                cfg.rotation = 1;
                if (onRotate) onRotate(1);
                return true;
            }
            if (inRect(tx, ty, 16 + uw, 206, uw, 28)) {
                cfg.uiStyle = 1;
                cfg.rotation = 1;
                if (onRotate) onRotate(1);
                return true;
            }
            if (inRect(tx, ty, 22 + uw * 2, 206, uw, 28)) {
                cfg.uiStyle = 2;
                cfg.rotation = 1;
                if (onRotate) onRotate(1);
                return true;
            }
        }
        return false;
    }
};
