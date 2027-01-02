// ============================================================================
// main.cpp — ESP32-2432S028 (CYD 2.8" 240x320) Pure-BLE MapHUD Baseline
// Restored pre-SD / pre-Wi-Fi Live firmware:
//   - BLE-only (NO SD card VSPI conflict, NO Wi-Fi radio contention)
//   - Default REPINAV UI (Landscape 320x240) + Classic HUD switching
//   - Full Google Maps turn-by-turn, mini-route curve, GOFA speed/cameras,
//     Vehicle Mode (Xe may / O to), XPT2046 Touch UI & BLE/AP OTA intact
// ============================================================================
#include <Arduino.h>
#include <SPI.h>
#include <TFT_eSPI.h>
#include <XPT2046_Touchscreen.h>
#include <Preferences.h>
#include "hud_ui.h"
#include "classic_hud_ui.h"
#include "repinav_ui.h"
#include "map_hud_ui.h"
#include "comms_manager.h"
#include "touch_settings_ui.h"
#include "ap_ota.h"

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
ClassicHudUiRenderer classicHudRenderer;
RepinavUiRenderer repinavRenderer;
MapHudUiRenderer mapHudRenderer;
CommsManager comms;
TouchSettingsUi touchUi;
GofaPopup gofaPopup;
ApOtaServer apOta;
bool apOtaMode = false;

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
uint8_t appliedRotation = 255;
volatile bool pendingSettingsApply = false;
volatile bool pendingScreenChange = false;
volatile uint8_t pendingScreenIsSettings = 0;
bool pendingSaveSettings = false;
unsigned long pendingSaveAtMs = 0;
bool otaScreenShown = false;
int lastOtaPct = -1;
String lastOtaText = "";

void drawOtaProgressScreen(uint8_t pct, size_t rxBytes, size_t totalBytes, const String& statusText, bool doneOk) {
    const uint16_t BG     = 0x0042;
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
    // Restore last display mode selected from APK (default REPINAV = 1 on first boot)
    settings.uiStyle = constrain((int)prefs.getUChar("uiStyle", 1), 0, 2);
    settings.voiceMuted = prefs.getBool("voiceMute", false);
    settings.bleEnabled = prefs.getBool("bleEn", true);
    settings.touchEnabled = prefs.getBool("touchEn", true);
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

void ensureMapSprite16() {
    int targetW = screenW;
    int idealH = (screenW > screenH) ? 68 : 80; // ~43-46 KB in true 16-bit RGB565
    // Reuse existing 16-bit strip for this width (prevents malloc thrashing on fallback heights!)
    if (spr.created() && sprIs16Bit && curSprW == targetW && curSprH >= 20 && curSprH <= idealH) {
        return;
    }
    if (spr.created()) {
        spr.deleteSprite();
        curSprW = 0;
        curSprH = 0;
        sprIs16Bit = false;
    }
    // Progressive smaller 16-bit strips (NEVER fall back to a larger 76.8KB 8-bit buffer!)
    const int candidates[3] = { idealH, (idealH / 2), 20 };
    spr.setColorDepth(16);
    for (int i = 0; i < 3; i++) {
        int ch = candidates[i];
        void* ptr = spr.createSprite(targetW, ch);
        if (ptr != nullptr) {
            curSprW = targetW;
            curSprH = ch;
            sprIs16Bit = true;
            if (i > 0) {
                Serial.printf("[TFT] Map 16-bit strip fallback %dx%d, heap=%u\n", targetW, ch, ESP.getFreeHeap());
            }
            return;
        }
    }
    Serial.printf("[TFT] Map strip alloc failed, free heap=%u\n", ESP.getFreeHeap());
}

void applyRotation(uint8_t rot) {
    uint8_t nextRot = rot & 3;
    settings.rotation = nextRot;
    if (appliedRotation != nextRot) {
        tft.setRotation(nextRot);
        ts.setRotation(nextRot);
        appliedRotation = nextRot;
        screenW = tft.width();
        screenH = tft.height();
    }
    // Share the same 16-bit strip sprite for Classic (0) and Map (2); leave untouched on REPINAV (1)
    if (touchUi.currentScreen == SCR_HUD && (settings.uiStyle == 2 || settings.uiStyle == 0)) {
        ensureMapSprite16();
    } else if (touchUi.currentScreen != SCR_HUD) {
        ensureSpriteMatchesScreen(false);
    }
    repinavRenderer.invalidate();
    hudRenderer.invalidateClassic();
    classicHudRenderer.invalidate();
    mapHudRenderer.invalidate();
    lastUiStyle = 255;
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
        classicHudRenderer.invalidate();
        mapHudRenderer.invalidate();
        lastUiStyle = 255;
    }
    if (dirty) {
        pendingSaveSettings = true;
        pendingSaveAtMs = millis() + 350UL;
        applyBacklight();
        comms.needNotifyAck = true;
    }
}

void setup() {
    Serial.begin(115200);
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

    // Pure-BLE baseline: VSPI dedicated cleanly to XPT2046 touch (no SD conflict!)
    if (settings.touchEnabled) {
        touchSpi.begin(XPT2046_CLK, XPT2046_MISO, XPT2046_MOSI, XPT2046_CS);
        ts.begin(touchSpi);
        ts.setRotation(settings.rotation);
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
        setLed(true, false, true); // Magenta = Wi-Fi AP OTA Mode
        Serial.printf("[BOOT] Entering AP OTA Mode (resetReason=%d, freeHeap=%u)\n",
                      (int)esp_reset_reason(), (unsigned)ESP.getFreeHeap());
        apOta.begin(tft, ts, settings.touchEnabled, screenW, screenH);
        return;
    }

    hudData.street = "";
    hudData.distValue = 0;
    hudData.distUnit = "m";
    hudData.clockText = "00:00";

    // BLE callbacks run on Core 0: ONLY set volatile flags! All TFT/sprite/NVS ops execute safely on Core 1.
    comms.begin(
        &settings,
        &hudData,
        []() {
            pendingSettingsApply = true;
        },
        [](const String& page) {
            pendingScreenIsSettings = (page == "settings") ? 1 : 0;
            pendingScreenChange = true;
        }
    );

    lastFrameMs = millis();
    Serial.printf("[CYD MapHUD Pure-BLE Baseline] Ready! Free heap=%u\n", ESP.getFreeHeap());
}

void loop() {
    if (apOtaMode) {
        apOta.loop();
        return;
    }

    comms.tick();

    if (comms.requestApOta && millis() >= comms.apOtaRebootAtMs) {
        prefs.begin("cyd_hud", false);
        prefs.putBool("ota_ap", true);
        prefs.end();
        yield();
        delay(120);
        ESP.restart();
    }

    if (comms.requestReboot && millis() >= comms.rebootAtMs) {
        delay(60);
        ESP.restart();
    }

    if (comms.otaInProgress || comms.otaFinishedOk) {
        drawOtaProgressScreen(comms.otaProgressPct, comms.otaFlashedSize,
                              comms.otaTotalSize, comms.otaStatusText, comms.otaFinishedOk);
        setLed(false, comms.otaFinishedOk, !comms.otaFinishedOk);
        return;
    } else if (otaScreenShown) {
        otaScreenShown = false;
        lastUiStyle = 255;
        repinavRenderer.invalidate();
    }

    if (pendingScreenChange) {
        pendingScreenChange = false;
        touchUi.currentScreen = pendingScreenIsSettings ? SCR_SETTINGS : SCR_HUD;
        repinavRenderer.invalidate();
        hudRenderer.invalidateClassic();
        classicHudRenderer.invalidate();
        mapHudRenderer.invalidate();
        lastUiStyle = 255;
    }

    if (pendingSettingsApply) {
        pendingSettingsApply = false;
        if (!settings.touchEnabled && touchUi.currentScreen != SCR_HUD) {
            touchUi.currentScreen = SCR_HUD;
        }
        hudData.vehicleMode = settings.vehicleMode;
        hudData.speedLimit = HudData::applyVehicleSpeedLimit(hudData.rawSpeedLimit, hudData.vehicleMode);
        if (appliedRotation != (settings.rotation & 3)) {
            applyRotation(settings.rotation);
        }
        applyBacklight();
        repinavRenderer.invalidate();
        hudRenderer.invalidateClassic();
        classicHudRenderer.invalidate();
        mapHudRenderer.invalidate();
        lastUiStyle = 255;
        pendingSaveSettings = true;
        pendingSaveAtMs = millis() + 350UL;
    }

    if (pendingSaveSettings && millis() >= pendingSaveAtMs) {
        pendingSaveSettings = false;
        saveSettings();
    }

    handleTouchInput();

    unsigned long now = millis();
    if (now - lastFrameMs >= 33) { // ~30 FPS loop; Map 2D self-paces cleanly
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
            classicHudRenderer.invalidate();
            mapHudRenderer.invalidate();
            modeChanged = true;
        }

        if (touchUi.currentScreen == SCR_HUD) {
            if (settings.uiStyle == 2) {
                tft.setSwapBytes(false);
                if (modeChanged || !spr.created() || !sprIs16Bit || curSprW != screenW) {
                    ensureMapSprite16();
                    mapHudRenderer.invalidate();
                }
                if (spr.created()) {
                    mapHudRenderer.render(tft, spr, screenW, screenH, hudData, hudRenderer.smoothSpeed, settings.repinavBg);
                } else {
                    if (modeChanged) tft.fillScreen(MapHudUiRenderer::paletteFor(settings.repinavBg).bg);
                    mapHudRenderer.drawBottomTurnPill(tft, screenW, screenH, 44, hudData, 0, settings.repinavBg);
                }
            } else if (settings.uiStyle == 1) {
                if (modeChanged) repinavRenderer.invalidate();
                repinavRenderer.render(tft, screenW, screenH, hudData,
                                       hudRenderer.smoothSpeed, settings.voiceMuted, settings.repinavBg);
            } else {
                tft.setSwapBytes(false);
                if (modeChanged || themeChanged || !spr.created() || !sprIs16Bit || curSprW != screenW) {
                    ensureMapSprite16();
                    classicHudRenderer.invalidate();
                }
                if (spr.created()) {
                    classicHudRenderer.render(tft, spr, screenW, screenH, hudData, hudRenderer.smoothSpeed, settings.repinavBg);
                } else if (modeChanged || themeChanged) {
                    tft.fillScreen(ClassicHudUiRenderer::paletteFor(settings.repinavBg).bg);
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
