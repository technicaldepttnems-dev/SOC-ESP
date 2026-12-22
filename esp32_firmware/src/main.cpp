// ============================================================================
// main.cpp — ESP32-2432S028 (CYD 2.8" 240x320) Luxury MapHUD Firmware v2.0
// Features:
//   - Anti-flicker TFT_eSprite luxury HUD (Speed, Next Turn, Smooth Compass)
//   - Dual-stack Bluetooth BLE GATT + Wi-Fi AP/STA + Web Setup Portal
//   - Touch-screen Settings & Pairing UI (XPT2046 HSPI pins)
//   - Persistent NVS Preferences + LDR Auto-Dimming + RGB Status LED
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

unsigned long lastFrameMs = 0;
unsigned long lastTouchMs = 0;
int screenW = 320;
int screenH = 240;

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
    prefs.putUChar("wifiMode", settings.wifiMode);
    prefs.putString("staSsid", settings.staSsid);
    prefs.putString("staPass", settings.staPass);
    prefs.end();
}

void loadSettings() {
    prefs.begin("cyd_hud", true);
    settings.theme = prefs.getUChar("theme", 0);
    settings.brightness = prefs.getUChar("bright", 88);
    settings.rotation = prefs.getUChar("rot", 1);
    settings.autoDim = prefs.getBool("autoDim", false);
    settings.uiStyle = prefs.getUChar("uiStyle", 0);
    settings.voiceMuted = prefs.getBool("voiceMute", false);
    settings.bleEnabled = prefs.getBool("bleEn", true);
    settings.wifiMode = prefs.getUChar("wifiMode", WIFI_AP_MODE);
    settings.staSsid = prefs.getString("staSsid", "");
    settings.staPass = prefs.getString("staPass", "");
    prefs.end();
}

void applyRotation(uint8_t rot) {
    settings.rotation = rot & 3;
    tft.setRotation(settings.rotation);
    ts.setRotation(settings.rotation);
    screenW = tft.width();
    screenH = tft.height();
    spr.deleteSprite();
    // 8-bit sprite uses ~76 KB RAM (safe alongside simultaneous BLE + Wi-Fi stacks)
    spr.setColorDepth(8);
    spr.createSprite(screenW, screenH);
    repinavRenderer.invalidate();
}

void applyBacklight() {
    uint8_t pct = settings.brightness;
    if (settings.autoDim) {
        int ldr = analogRead(CYD_LDR_PIN); // 0 = bright, 4095 = dark on CYD
        pct = map(constrain(ldr, 100, 3800), 100, 3800, 100, 22);
    }
    int pwm = map(constrain(pct, 10, 100), 0, 100, 0, 255);
    ledcWrite(0, pwm);
}

void handleTouchInput() {
    if (!ts.touched()) return;
    if (millis() - lastTouchMs < 210) return;
    lastTouchMs = millis();

    TS_Point p = ts.getPoint();
    // Standard CYD resistive calibration mapped to active rotation
    int tx = map(p.x, 220, 3750, 0, screenW);
    int ty = map(p.y, 240, 3820, 0, screenH);
    tx = constrain(tx, 0, screenW - 1);
    ty = constrain(ty, 0, screenH - 1);

    UiScreen prevScreen = touchUi.currentScreen;
    uint8_t prevUi = settings.uiStyle;
    bool dirty = touchUi.handleTouch(tx, ty, screenW, screenH, settings, comms, applyRotation);
    if (touchUi.currentScreen != prevScreen || settings.uiStyle != prevUi) {
        repinavRenderer.invalidate();
    }
    if (dirty) {
        saveSettings();
        applyBacklight();
        comms.notifyStatus();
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

    // Touch init on dedicated pins
    touchSpi.begin(XPT2046_CLK, XPT2046_MISO, XPT2046_MOSI, XPT2046_CS);
    ts.begin(touchSpi);
    ts.setRotation(settings.rotation);

    // Initial ready state
    hudData.street = "Cho Google Maps / App";
    hudData.distValue = 0;
    hudData.distUnit = "m";
    hudData.clockText = "00:00";

    comms.begin(
        &settings,
        &hudData,
        []() {
            applyRotation(settings.rotation);
            applyBacklight();
            repinavRenderer.invalidate();
            saveSettings();
        },
        [](const String& page) {
            touchUi.currentScreen = (page == "settings") ? SCR_SETTINGS : SCR_HUD;
            repinavRenderer.invalidate();
        }
    );

    lastFrameMs = millis();
    Serial.println("[CYD MapHUD v2.0] Ready! Flash offset 0x0 via esptool-js.");
}

void loop() {
    comms.tick();
    handleTouchInput();

    unsigned long now = millis();
    if (now - lastFrameMs >= 33) { // ~30 FPS smooth gauges & compass
        float dt = (now - lastFrameMs) / 1000.0f;
        lastFrameMs = now;

        applyBacklight();
        hudRenderer.updateSmoothing(hudData, dt);

        if (touchUi.currentScreen == SCR_HUD) {
            if (settings.uiStyle == 1) {
                repinavRenderer.render(tft, screenW, screenH, hudData,
                                       hudRenderer.smoothSpeed, settings.voiceMuted);
            } else {
                hudRenderer.renderHud(spr, screenW, screenH, hudData,
                                      settings.theme, comms.bleConnected, comms.wifiConnected);
                spr.pushSprite(0, 0);
            }
        } else {
            touchUi.render(spr, screenW, screenH, settings, comms);
            spr.pushSprite(0, 0);
        }

        // Subtle RGB status indicator
        if (comms.bleConnected) setLed(false, true, false);
        else if (comms.wifiConnected) setLed(false, false, true);
        else setLed(true, false, false);
    }
}
