// ============================================================================
// main.cpp — ESP32-2432S028 (CYD 2.8" 240x320) BLE-Only MapHUD Firmware v2.3
// Fixes:
//   - BLE-only (no Wi-Fi): frees ~100KB heap, eliminates RF dropouts
//   - Default Classic HUD orientation = 0 deg (Portrait 240x320)
//   - Instant REPINAV <-> Classic HUD switching (safe sprite reuse, never hangs!)
//   - Full redraw forced whenever screen or uiStyle changes
// ============================================================================
#include <Arduino.h>
#include <SPI.h>
#include <TFT_eSPI.h>
#include <XPT2046_Touchscreen.h>
#include <Preferences.h>
#include "hud_ui.h"
#include "repinav_ui.h"
#include "comms_manager.h"
#include "touch_settings_ui.h"
#include "ap_ota.h"
#include "sd_map_renderer.h"
#include "wifi_map_stream.h"

// ESP32-2432S028 Hardware Pinout
#define XPT2046_IRQ   36
#define XPT2046_MOSI  32
#define XPT2046_MISO  39
#define XPT2046_CLK   25
#define XPT2046_CS    33

#define CYD_BL_PIN    21
#define CYD_LDR_PIN   34
#define LED_R_PIN      4
#define LED_G_PIN     16
#define LED_B_PIN     17

TFT_eSPI tft = TFT_eSPI();
TFT_eSprite spr = TFT_eSprite(&tft);
SPIClass touchSpi = SPIClass(VSPI);
XPT2046_Touchscreen ts(XPT2046_CS, XPT2046_IRQ);
Preferences prefs;

DeviceSettings settings;
HudData hudData;
HudUiRenderer hudRenderer;
RepinavUiRenderer repinavRenderer;
CommsManager comms;
TouchSettingsUi touchUi;
GofaPopup gofaPopup;
ApOtaServer apOta;
SdMapRenderer sdMap;
WifiMapStream wifiMap;
bool apOtaMode = false;
uint8_t lastSdMapModeRendered = 0;
bool lastBleConnForWifiNotify = false;
unsigned long bleConnectedAtMs = 0;
unsigned long bootBtnDownMs = 0;
bool bootBtnRescueDone = false;

unsigned long lastFrameMs = 0;
unsigned long lastTouchMs = 0;
int screenW = 240;
int screenH = 320;
int curSprW = 0;
int curSprH = 0;
bool sprIs16Bit = false;
uint8_t lastClassicTheme = 255;
int lastPwm = -1;
uint8_t lastUiStyle = 255;
UiScreen lastUiScreen = SCR_HUD;
bool otaScreenShown = false;
int lastOtaPct = -1;
String lastOtaText = "";

void drawOtaProgressScreen(uint8_t pct, size_t rxBytes, size_t totalBytes, const String& statusText, bool doneOk) {
    const uint16_t BG     = 0x0042;
    const uint16_t CARD   = 0x08A4;
    const uint16_t ACCENT = doneOk ? 0x0DE0 : 0x269D;
    const uint16_t TRACK  = 0x19B0;
    const uint16_t WHITE  = 0xFFFF;
    const uint16_t MUTED  = 0x84B4;

    if (!otaScreenShown) {
        tft.setSwapBytes(false);
        tft.fillScreen(BG);
        tft.setTextDatum(MC_DATUM);
        tft.setTextColor(ACCENT);
        tft.drawString("FIRMWARE UPDATE", screenW / 2, screenH / 2 - 64, 4);
        tft.fillRoundRect(20, screenH / 2 - 14, screenW - 40, 22, 11, TRACK);
        tft.setTextColor(MUTED);
        tft.drawString("Do not power off ESP32", screenW / 2, screenH / 2 + 58, 2);
        otaScreenShown = true;
        lastOtaPct = -1;
        lastOtaText = "";
    }

    if ((int)pct != lastOtaPct) {
        int barW = screenW - 44;
        int fillW = (barW * constrain((int)pct, 0, 100)) / 100;
        tft.fillRoundRect(22, screenH / 2 - 12, barW, 18, 9, TRACK);
        if (fillW > 4) {
            tft.fillRoundRect(22, screenH / 2 - 12, fillW, 18, 9, ACCENT);
        }
        char pBuf[24];
        snprintf(pBuf, sizeof(pBuf), "%u%%", pct);
        tft.fillRect(screenW / 2 - 50, screenH / 2 - 44, 100, 24, BG);
        tft.setTextDatum(MC_DATUM);
        tft.setTextColor(WHITE);
        tft.drawString(pBuf, screenW / 2, screenH / 2 - 32, 4);

        char kbBuf[32];
        snprintf(kbBuf, sizeof(kbBuf), "%u / %u KB", (unsigned)(rxBytes / 1024), (unsigned)(totalBytes / 1024));
        tft.fillRect(16, screenH / 2 + 16, screenW - 32, 18, BG);
        tft.setTextColor(MUTED);
        tft.drawString(kbBuf, screenW / 2, screenH / 2 + 25, 2);
        lastOtaPct = (int)pct;
    }

    if (statusText != lastOtaText) {
        tft.fillRect(10, screenH / 2 + 34, screenW - 20, 16, BG);
        tft.setTextDatum(MC_DATUM);
        tft.setTextColor(doneOk ? 0x0DE0 : WHITE);
        tft.drawString(statusText, screenW / 2, screenH / 2 + 42, 1);
        lastOtaText = statusText;
    }
}

void setLed(bool r, bool g, bool b) {
    // Active LOW on ESP32-2432S028
    digitalWrite(LED_R_PIN, r ? LOW : HIGH);
    digitalWrite(LED_G_PIN, g ? LOW : HIGH);
    digitalWrite(LED_B_PIN, b ? LOW : HIGH);
}

void saveSettings() {
    prefs.begin("cyd_hud", false);
    prefs.putUChar("theme", settings.theme);
    prefs.putUChar("bright", settings.brightness);
    prefs.putUChar("rot", settings.rotation);
    prefs.putBool("autoDim", settings.autoDim);
    prefs.putUChar("uiStyle", settings.uiStyle);
    prefs.putBool("voiceMute", settings.voiceMuted);
    prefs.putBool("bleEn", settings.bleEnabled);
    prefs.putBool("touchEn", settings.touchEnabled);
    prefs.putUChar("repinavBg", settings.repinavBg);
    prefs.putUChar("vehMode", settings.vehicleMode);
    prefs.end();
}

void loadSettings() {
    prefs.begin("cyd_hud", true);
    settings.theme = prefs.getUChar("theme", 0);
    settings.brightness = prefs.getUChar("bright", 88);
    // Default REPINAV orientation = 90 deg (Landscape 320x240)
    settings.rotation = prefs.getUChar("rot", 1);
    settings.autoDim = prefs.getBool("autoDim", false);
    settings.uiStyle = 1; // Always default to REPINAV on power-on
    settings.voiceMuted = prefs.getBool("voiceMute", false);
    settings.bleEnabled = prefs.getBool("bleEn", true);
    settings.touchEnabled = prefs.getBool("touchEn", false);
    settings.repinavBg = constrain((int)prefs.getUChar("repinavBg", 0), 0, 2);
    settings.vehicleMode = constrain((int)prefs.getUChar("vehMode", 0), 0, 1);
    hudData.vehicleMode = settings.vehicleMode;
    prefs.end();
}

void ensureSpriteMatchesScreen(bool wantCard16) {
    int targetW = wantCard16 ? ((screenW > screenH) ? (screenW - 16) : screenW) : screenW;
    int targetH = wantCard16 ? ((screenW > screenH) ? 118 : 122) : screenH;
    if (spr.created() && curSprW == targetW && curSprH == targetH && sprIs16Bit == wantCard16) {
        return; // Reuse existing sprite — zero heap fragmentation!
    }
    if (spr.created()) {
        spr.deleteSprite();
    }
    spr.setColorDepth(wantCard16 ? 16 : 8);
    void* ptr = spr.createSprite(targetW, targetH);
    if (ptr != nullptr) {
        curSprW = targetW;
        curSprH = targetH;
        sprIs16Bit = wantCard16;
    } else if (wantCard16) {
        // Safe fallback to 8-bit full screen if heap is heavily fragmented
        spr.setColorDepth(8);
        void* fb = spr.createSprite(screenW, screenH);
        curSprW = (fb != nullptr) ? screenW : 0;
        curSprH = (fb != nullptr) ? screenH : 0;
        sprIs16Bit = false;
        Serial.printf("[TFT] 16-bit card sprite fallback to 8-bit, free heap=%u\n", ESP.getFreeHeap());
    } else {
        curSprW = 0;
        curSprH = 0;
        sprIs16Bit = false;
        Serial.printf("[TFT] Sprite alloc failed (%dx%d), free heap=%u\n",
                      targetW, targetH, ESP.getFreeHeap());
    }
}

void applyRotation(uint8_t rot) {
    settings.rotation = rot & 3;
    tft.setRotation(settings.rotation);
    ts.setRotation(settings.rotation);
    screenW = tft.width();
    screenH = tft.height();
    ensureSpriteMatchesScreen(settings.uiStyle == 0 && touchUi.currentScreen == SCR_HUD);
    repinavRenderer.invalidate();
    hudRenderer.invalidateClassic();
    lastUiStyle = 255; // Force immediate full redraw on next frame
}

void applyBacklight() {
    uint8_t pct = settings.brightness;
    if (settings.autoDim) {
        int ldr = analogRead(CYD_LDR_PIN); // 0 = bright, 4095 = dark on CYD
        pct = map(constrain(ldr, 100, 3800), 100, 3800, 100, 22);
    }
    int pwm = map(constrain(pct, 10, 100), 0, 100, 0, 255);
    if (pwm != lastPwm) {
        lastPwm = pwm;
        ledcWrite(0, pwm);
    }
}

void handleTouchInput() {
    if (!settings.touchEnabled) return;
    if (!ts.touched()) return;
    if (millis() - lastTouchMs < 210) return;
    lastTouchMs = millis();

    TS_Point p = ts.getPoint();
    int tx = map(p.x, 220, 3750, 0, screenW);
    int ty = map(p.y, 240, 3820, 0, screenH);
    tx = constrain(tx, 0, screenW - 1);
    ty = constrain(ty, 0, screenH - 1);

    UiScreen prevScreen = touchUi.currentScreen;
    uint8_t prevUi = settings.uiStyle;
    bool dirty = touchUi.handleTouch(tx, ty, screenW, screenH, settings, comms, applyRotation);
    if (touchUi.currentScreen != prevScreen || settings.uiStyle != prevUi) {
        repinavRenderer.invalidate();
        lastUiStyle = 255;
    }
    if (dirty) {
        saveSettings();
        applyBacklight();
        comms.needNotifyAck = true;
    }
}

void setup() {
    Serial.begin(115200);
    pinMode(0, INPUT_PULLUP); // CYD BOOT button (hold 2.5s to force Wi-Fi OFF / BLE rescue)
    pinMode(LED_R_PIN, OUTPUT);
    pinMode(LED_G_PIN, OUTPUT);
    pinMode(LED_B_PIN, OUTPUT);
    setLed(false, false, true); // Boot blue

    loadSettings();

    // PWM backlight on GPIO21
    ledcSetup(0, 5000, 8);
    ledcAttachPin(CYD_BL_PIN, 0);
    applyBacklight();

    // Display init
    tft.init();
    applyRotation(settings.rotation);

    // Touch controller shares VSPI peripheral with MicroSD on CYD 2.8" — mount SD when touch is OFF (default)
    if (settings.touchEnabled) {
        touchSpi.begin(XPT2046_CLK, XPT2046_MISO, XPT2046_MOSI, XPT2046_CS);
        ts.begin(touchSpi);
        ts.setRotation(settings.rotation);
    } else {
        sdMap.begin(touchSpi);
    }

    // Check one-shot AP OTA flag (cleared immediately so power cycle restores BLE HUD)
    prefs.begin("cyd_hud", false);
    bool wantApOta = prefs.getBool("ota_ap", false);
    if (wantApOta) {
        prefs.putBool("ota_ap", false);
    }
    prefs.end();

    if (wantApOta) {
        apOtaMode = true;
        setLed(true, false, true); // Magenta/Purple = Wi-Fi AP OTA Mode
        apOta.begin(tft, ts, screenW, screenH);
        return;
    }

    // Initial ready state (100% English)
    hudData.street = "";
    hudData.distValue = 0;
    hudData.distUnit = "m";
    hudData.clockText = "00:00";

    comms.begin(
        &settings,
        &hudData,
        []() {
            if (!settings.touchEnabled && touchUi.currentScreen != SCR_HUD) {
                touchUi.currentScreen = SCR_HUD;
            }
            applyRotation(settings.rotation);
            applyBacklight();
            hudData.vehicleMode = settings.vehicleMode;
            hudData.speedLimit = HudData::applyVehicleSpeedLimit(hudData.rawSpeedLimit, hudData.vehicleMode);
            repinavRenderer.invalidate();
            lastUiStyle = 255;
            saveSettings();
        },
        [](const String& page) {
            touchUi.currentScreen = (page == "settings") ? SCR_SETTINGS : SCR_HUD;
            repinavRenderer.invalidate();
            lastUiStyle = 255;
        }
    );

    comms.onWifiMapConfig = [](bool en, const String& s, const String& p) {
        if (en && spr.created()) {
            spr.deleteSprite();
            curSprW = 0;
            curSprH = 0;
            sprIs16Bit = false;
        }
        if (en) {
            sdMap.releaseStrip();
            sdMap.invalidate();
            hudData.sdMapMode = 5;
        } else if (hudData.sdMapMode == 5) {
            hudData.sdMapMode = 0;
        }
        wifiMap.applyConfig(prefs, en, s, p);
        lastUiStyle = 255;
    };

    comms.onWifiMapStatusRequest = []() {
        wifiMap.bleNotifyDirty = true;
    };

    wifiMap.loadConfig(prefs);
    // Always default to REPINAV with Wi-Fi OFF on boot for sealed motorbike reliability
    hudData.sdMapMode = 0;

    lastFrameMs = millis();
    Serial.printf("[CYD MapHUD v2.7 REPINAV-Default+WiFiSat] Ready! Free heap=%u\n", ESP.getFreeHeap());
}

void loop() {
    if (apOtaMode) {
        apOta.loop();
        return;
    }

    // Emergency rescue: hold BOOT (GPIO 0) for 2.5s to disable Wi-Fi & restore pure BLE HUD
    if (digitalRead(0) == LOW) {
        if (bootBtnDownMs == 0) {
            bootBtnDownMs = millis();
            bootBtnRescueDone = false;
        } else if (!bootBtnRescueDone && millis() - bootBtnDownMs >= 2500UL) {
            bootBtnRescueDone = true;
            if (wifiMap.enabled || hudData.sdMapMode == 5) {
                wifiMap.stop(prefs, true);
                hudData.sdMapMode = 0;
                lastSdMapModeRendered = 0;
                repinavRenderer.invalidate();
                lastUiStyle = 255;
                Serial.println("[RESCUE] BOOT held 2.5s -> Wi-Fi disabled, pure BLE restored");
            }
        }
    } else {
        bootBtnDownMs = 0;
        bootBtnRescueDone = false;
    }

    comms.tick();
    wifiMap.loop();
    // If Wi-Fi timed out and powered itself OFF to protect BLE, cleanly return to REPINAV
    if (!wifiMap.enabled && hudData.sdMapMode == 5 && wifiMap.lastErr == "timeout") {
        hudData.sdMapMode = 0;
        lastSdMapModeRendered = 0;
        repinavRenderer.invalidate();
        lastUiStyle = 255;
    }
    // Draw received JPEG frames immediately (don't wait for the 33ms HUD timer!)
    if (wifiMap.hasNewFrame && hudData.sdMapMode == 5 && touchUi.currentScreen == SCR_HUD &&
        !comms.otaInProgress && !comms.otaFinishedOk) {
        if (spr.created()) {
            spr.deleteSprite();
            curSprW = 0;
            curSprH = 0;
            sprIs16Bit = false;
        }
        wifiMap.renderPending(tft, screenW, screenH, false);
        lastSdMapModeRendered = 5;
    }
    if (comms.bleConnected && !lastBleConnForWifiNotify) {
        lastBleConnForWifiNotify = true;
        bleConnectedAtMs = millis();
        // Let phone complete MTU exchange, service discovery & CCCD subscribe before notifying!
        wifiMap.deferForBleHandshake(2500UL);
        wifiMap.bleNotifyDirty = true;
    } else if (!comms.bleConnected) {
        lastBleConnForWifiNotify = false;
        bleConnectedAtMs = 0;
    }
    if (wifiMap.bleNotifyDirty && comms.bleConnected &&
        bleConnectedAtMs > 0 && (millis() - bleConnectedAtMs >= 3000UL)) {
        wifiMap.bleNotifyDirty = false;
        comms.notifyWifiMap(wifiMap.buildBleNotifyJson());
    }

    if (comms.requestApOta && millis() >= comms.apOtaRebootAtMs) {
        prefs.begin("cyd_hud", false);
        prefs.putBool("ota_ap", true);
        prefs.end();
        delay(80);
        ESP.restart();
    }

    if (comms.requestReboot && millis() >= comms.rebootAtMs) {
        delay(60);
        ESP.restart();
    }

    if (comms.otaInProgress || comms.otaFinishedOk) {
        drawOtaProgressScreen(comms.otaProgressPct, comms.otaFlashedSize,
                              comms.otaTotalSize, comms.otaStatusText, comms.otaFinishedOk);
        setLed(false, comms.otaFinishedOk, !comms.otaFinishedOk); // Blue while flashing, Green when done
        return;
    } else if (otaScreenShown) {
        otaScreenShown = false;
        lastUiStyle = 255;
        repinavRenderer.invalidate();
    }

    handleTouchInput();

    unsigned long now = millis();
    if (now - lastFrameMs >= 33) { // ~30 FPS smooth HUD
        float dt = (now - lastFrameMs) / 1000.0f;
        lastFrameMs = now;

        applyBacklight();
        hudRenderer.updateSmoothing(hudData, dt);

        bool modeChanged = (settings.uiStyle != lastUiStyle || touchUi.currentScreen != lastUiScreen);
        bool themeChanged = (settings.theme != lastClassicTheme);

        bool popupDone = false;
        if (touchUi.currentScreen == SCR_HUD &&
            gofaPopup.step(tft, screenW, screenH, hudData, popupDone)) {
            return;
        }
        if (popupDone) {
            repinavRenderer.invalidate();
            hudRenderer.invalidateClassic();
            modeChanged = true;
        }

        if (touchUi.currentScreen == SCR_HUD) {
            bool wantWifiMap = (hudData.sdMapMode == 5);
            bool wantSdMap = (!wantWifiMap && hudData.sdMapMode > 0 && (hudData.hasGpsPos || hudData.sdMapMode >= 3 || sdMap.usesSimulation(hudData.sdMapMode)));
            if (wantWifiMap) {
                if (spr.created()) {
                    spr.deleteSprite();
                    curSprW = 0;
                    curSprH = 0;
                    sprIs16Bit = false;
                }
                if (lastSdMapModeRendered != 5) {
                    sdMap.releaseStrip();
                    sdMap.invalidate();
                    wifiMap.resetStatusUi();
                }
                bool forceW = (lastSdMapModeRendered != 5) || modeChanged;
                wifiMap.renderPending(tft, screenW, screenH, forceW);
                lastSdMapModeRendered = 5;
            } else if (wantSdMap) {
                if (spr.created()) {
                    spr.deleteSprite();
                    curSprW = 0;
                    curSprH = 0;
                    sprIs16Bit = false;
                }
                bool modeSwitched = (lastSdMapModeRendered != hudData.sdMapMode) || modeChanged;
                if (modeSwitched) {
                    sdMap.invalidate();
                }
                sdMap.renderFrame(tft, screenW, screenH, hudData, hudRenderer.smoothSpeed, modeSwitched);
                lastSdMapModeRendered = hudData.sdMapMode;
            } else if (settings.uiStyle == 1) {
                if (lastSdMapModeRendered != 0) {
                    lastSdMapModeRendered = 0;
                    sdMap.releaseStrip();
                    sdMap.invalidate();
                    wifiMap.resetStatusUi();
                    repinavRenderer.invalidate();
                }
                if (modeChanged) repinavRenderer.invalidate();
                repinavRenderer.render(tft, screenW, screenH, hudData,
                                       hudRenderer.smoothSpeed, settings.voiceMuted, settings.repinavBg);
            } else {
                if (lastSdMapModeRendered != 0) {
                    lastSdMapModeRendered = 0;
                    sdMap.releaseStrip();
                    sdMap.invalidate();
                    wifiMap.resetStatusUi();
                }
                ensureSpriteMatchesScreen(true);
                if (spr.created() && sprIs16Bit) {
                    hudRenderer.renderHud16(tft, spr, screenW, screenH, hudData,
                                            settings.theme, comms.bleConnected, modeChanged || themeChanged);
                } else if (spr.created()) {
                    if (modeChanged || themeChanged) {
                        tft.setSwapBytes(false);
                        tft.fillScreen(HUD_THEMES[settings.theme % 4].bg);
                    }
                    hudRenderer.renderHud(spr, screenW, screenH, hudData,
                                          settings.theme, comms.bleConnected);
                    spr.pushSprite(0, 0);
                }
                lastClassicTheme = settings.theme;
            }
        } else {
            ensureSpriteMatchesScreen(false);
            if (modeChanged) {
                tft.setSwapBytes(false);
                tft.fillScreen(HUD_THEMES[settings.theme % 4].bg);
            }
            if (spr.created()) {
                touchUi.render(spr, screenW, screenH, settings, comms);
                spr.pushSprite(0, 0);
            }
        }

        lastUiStyle = settings.uiStyle;
        lastUiScreen = touchUi.currentScreen;

        // Subtle RGB status indicator: Green = BLE Connected, Red = Waiting
        if (comms.bleConnected) setLed(false, true, false);
        else setLed(true, false, false);
    }
}
