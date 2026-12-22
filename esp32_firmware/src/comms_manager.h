// ============================================================================
// comms_manager.h — Dual-Stack Bluetooth BLE GATT + Wi-Fi AP/STA & WebServer
// Matches Android app CYD MapHUD UUIDs & JSON protocol byte-for-byte.
// ============================================================================
#pragma once
#include <Arduino.h>
#include <WiFi.h>
#include <WebServer.h>
#include <Preferences.h>
#include <ArduinoJson.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <BLE2902.h>
#include "hud_ui.h"

#define BLE_DEVICE_NAME   "ESP32-CYD-HUD"
#define SERVICE_UUID      "6E400001-B5A3-F393-E0A9-E50E24DCCA9E"
#define CHAR_UUID_RX      "6E400002-B5A3-F393-E0A9-E50E24DCCA9E"
#define CHAR_UUID_TX      "6E400003-B5A3-F393-E0A9-E50E24DCCA9E"

enum WifiModeSetting { WIFI_OFF_MODE = 0, WIFI_AP_MODE = 1, WIFI_STA_MODE = 2 };

struct DeviceSettings {
    uint8_t theme = 0;        // 0..3
    uint8_t brightness = 85;  // 10..100
    uint8_t rotation = 1;     // 0..3 (1 = Landscape 320x240)
    bool    autoDim = false;
    bool    bleEnabled = true;
    uint8_t wifiMode = WIFI_AP_MODE;
    String  apSsid = "CYD-MapHUD";
    String  apPass = "12345678";
    String  staSsid = "";
    String  staPass = "";
    uint32_t pairPin = 243208;
};

class CommsManager {
public:
    bool bleConnected = false;
    bool wifiConnected = false;
    String currentIp = "0.0.0.0";
    String pendingBleJson = "";
    bool hasPendingBleJson = false;
    String scannedSsids[6];
    int scannedRssi[6];
    int scannedCount = 0;
    bool wifiScanning = false;
    String lastBlePeer = "None";

    DeviceSettings* settings = nullptr;
    HudData* hud = nullptr;
    void (*onSettingsChanged)() = nullptr;
    void (*onScreenRequest)(const String& page) = nullptr;

    WebServer server{80};
    BLECharacteristic* txChar = nullptr;
    BLEServer* bleServer = nullptr;

    void begin(DeviceSettings* cfg, HudData* hudRef,
               void (*cfgCb)(), void (*scrCb)(const String&)) {
        settings = cfg;
        hud = hudRef;
        onSettingsChanged = cfgCb;
        onScreenRequest = scrCb;

        if (settings->bleEnabled) startBle();
        applyWifiMode(settings->wifiMode);
        setupHttpRoutes();
        server.begin();
    }

    // ---- BLE GATT Server ----
    class ServerCallbacks : public BLEServerCallbacks {
        CommsManager* mgr;
    public:
        explicit ServerCallbacks(CommsManager* m) : mgr(m) {}
        void onConnect(BLEServer* pServer) override {
            mgr->bleConnected = true;
            mgr->lastBlePeer = "Smartphone";
        }
        void onDisconnect(BLEServer* pServer) override {
            mgr->bleConnected = false;
            mgr->lastBlePeer = "None";
            if (mgr->settings->bleEnabled) {
                delay(120);
                pServer->startAdvertising();
            }
        }
    };

    class RxCallbacks : public BLECharacteristicCallbacks {
        CommsManager* mgr;
    public:
        explicit RxCallbacks(CommsManager* m) : mgr(m) {}
        void onWrite(BLECharacteristic* pChar) override {
            String val = pChar->getValue().c_str();
            if (val.length() > 0) {
                mgr->pendingBleJson = val;
                mgr->hasPendingBleJson = true;
            }
        }
    };

    void startBle() {
        BLEDevice::init(BLE_DEVICE_NAME);
        BLEDevice::setMTU(247);
        bleServer = BLEDevice::createServer();
        bleServer->setCallbacks(new ServerCallbacks(this));

        BLEService* service = bleServer->createService(SERVICE_UUID);
        txChar = service->createCharacteristic(
            CHAR_UUID_TX, BLECharacteristic::PROPERTY_NOTIFY
        );
        txChar->addDescriptor(new BLE2902());

        BLECharacteristic* rxChar = service->createCharacteristic(
            CHAR_UUID_RX,
            BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR
        );
        rxChar->setCallbacks(new RxCallbacks(this));
        service->start();

        BLEAdvertising* adv = BLEDevice::getAdvertising();
        adv->addServiceUUID(SERVICE_UUID);
        adv->setScanResponse(true);
        adv->setMinPreferred(0x06);
        adv->start();
    }

    void setBleEnabled(bool en) {
        settings->bleEnabled = en;
        if (!bleServer && en) {
            startBle();
            return;
        }
        if (bleServer) {
            if (en) {
                BLEDevice::startAdvertising();
            } else {
                BLEDevice::getAdvertising()->stop();
                bleConnected = false;
            }
        }
    }

    void resetBlePairing() {
        if (bleServer && bleConnected) {
            bleServer->disconnect(bleServer->getConnId());
        }
        bleConnected = false;
        if (settings->bleEnabled) {
            BLEDevice::startAdvertising();
        }
    }

    void notifyStatus() {
        if (!bleConnected || !txChar || !settings) return;
        JsonDocument doc;
        doc["t"] = "ack";
        doc["th"] = settings->theme;
        doc["br"] = settings->brightness;
        doc["rt"] = settings->rotation;
        doc["ad"] = settings->autoDim ? 1 : 0;
        doc["ip"] = currentIp;
        doc["wf"] = wifiConnected ? 1 : 0;
        String out;
        serializeJson(doc, out);
        txChar->setValue(out.c_str());
        txChar->notify();
    }

    // ---- Wi-Fi AP / STA Manager ----
    void applyWifiMode(uint8_t mode) {
        settings->wifiMode = mode;
        WiFi.disconnect(true);
        delay(80);
        if (mode == WIFI_OFF_MODE) {
            WiFi.mode(WIFI_OFF);
            wifiConnected = false;
            currentIp = "OFF";
        } else if (mode == WIFI_AP_MODE) {
            WiFi.mode(WIFI_AP);
            WiFi.softAP(settings->apSsid.c_str(), settings->apPass.c_str());
            currentIp = WiFi.softAPIP().toString();
            wifiConnected = true;
        } else {
            WiFi.mode(WIFI_STA);
            if (settings->staSsid.length() > 0) {
                WiFi.begin(settings->staSsid.c_str(), settings->staPass.c_str());
                currentIp = "Connecting...";
                wifiConnected = false;
            } else {
                // Fall back to AP so user is never locked out
                WiFi.mode(WIFI_AP);
                WiFi.softAP(settings->apSsid.c_str(), settings->apPass.c_str());
                currentIp = WiFi.softAPIP().toString();
                wifiConnected = true;
            }
        }
    }

    void startWifiScan() {
        wifiScanning = true;
        scannedCount = 0;
        WiFi.mode(settings->wifiMode == WIFI_AP_MODE ? WIFI_AP_STA : WIFI_STA);
        int n = WiFi.scanNetworks(false, false, false, 180);
        for (int i = 0; i < n && scannedCount < 6; i++) {
            scannedSsids[scannedCount] = WiFi.SSID(i);
            scannedRssi[scannedCount] = WiFi.RSSI(i);
            scannedCount++;
        }
        WiFi.scanDelete();
        wifiScanning = false;
    }

    void parseIncomingJson(const String& payload) {
        JsonDocument doc;
        if (deserializeJson(doc, payload) != DeserializationError::Ok) return;
        const char* type = doc["t"] | "hud";

        if (strcmp(type, "hud") == 0 && hud) {
            if (doc["m"].is<int>())  hud->maneuver = constrain((int)doc["m"], 0, 9);
            if (doc["d"].is<int>())  hud->distValue = doc["d"];
            if (doc["du"].is<const char*>()) hud->distUnit = doc["du"].as<String>();
            if (doc["dp"].is<float>() || doc["dp"].is<int>()) hud->distProgress = doc["dp"];
            if (doc["s"].is<float>() || doc["s"].is<int>())   hud->speed = doc["s"];
            if (doc["u"].is<const char*>())  hud->speedUnit = doc["u"].as<String>();
            if (doc["h"].is<float>() || doc["h"].is<int>())   hud->headingDeg = doc["h"];
            if (doc["b"].is<float>() || doc["b"].is<int>())   hud->bearingDeg = doc["b"];
            if (doc["st"].is<const char*>()) hud->street = doc["st"].as<String>();
            if (doc["eta"].is<const char*>()) hud->eta = doc["eta"].as<String>();
            if (doc["rm"].is<const char*>()) hud->remain = doc["rm"].as<String>();
            if (doc["gps"].is<int>()) hud->gpsLive = ((int)doc["gps"] == 1);
            if (doc["cl"].is<const char*>()) hud->clockText = doc["cl"].as<String>();

            bool cfgDirty = false;
            if (doc["th"].is<int>() && settings->theme != (uint8_t)doc["th"]) {
                settings->theme = constrain((int)doc["th"], 0, 3); cfgDirty = true;
            }
            if (doc["br"].is<int>() && settings->brightness != (uint8_t)doc["br"]) {
                settings->brightness = constrain((int)doc["br"], 10, 100); cfgDirty = true;
            }
            if (doc["rt"].is<int>() && settings->rotation != (uint8_t)doc["rt"]) {
                settings->rotation = constrain((int)doc["rt"], 0, 3); cfgDirty = true;
            }
            if (doc["ad"].is<int>()) {
                bool ad = ((int)doc["ad"] == 1);
                if (settings->autoDim != ad) { settings->autoDim = ad; cfgDirty = true; }
            }
            if (cfgDirty && onSettingsChanged) onSettingsChanged();
        } else if (strcmp(type, "cfg") == 0 && settings) {
            if (doc["th"].is<int>()) settings->theme = constrain((int)doc["th"], 0, 3);
            if (doc["br"].is<int>()) settings->brightness = constrain((int)doc["br"], 10, 100);
            if (doc["rt"].is<int>()) settings->rotation = constrain((int)doc["rt"], 0, 3);
            if (doc["ad"].is<int>()) settings->autoDim = ((int)doc["ad"] == 1);
            if (onSettingsChanged) onSettingsChanged();
            notifyStatus();
        } else if (strcmp(type, "scr") == 0 && onScreenRequest) {
            onScreenRequest(doc["p"] | "hud");
        }
    }

    void setupHttpRoutes() {
        server.on("/", HTTP_GET, [this]() {
            String html = F(
                "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
                "<title>CYD MapHUD Setup</title>"
                "<style>body{background:#070B12;color:#E2E8F0;font-family:sans-serif;padding:20px;}"
                ".card{background:#0E1522;border:1px solid #1F2F4A;border-radius:14px;padding:16px;max-width:420px;margin:auto;}"
                "input,button{width:100%;padding:12px;margin-top:8px;border-radius:10px;border:1px solid #1F2F4A;box-sizing:border-box;}"
                "input{background:#152033;color:#fff;}button{background:#22D3EE;color:#070B12;font-weight:bold;border:none;}"
                "</style></head><body><div class='card'><h2>ESP32-2432S028 MapHUD</h2>"
                "<p>Cau hinh Wi-Fi STA cho man hinh HUD:</p>"
                "<form method='POST' action='/api/wifi'>"
                "<input name='ssid' placeholder='Ten Wi-Fi (SSID)' required>"
                "<input name='pass' type='password' placeholder='Mat khau Wi-Fi'>"
                "<button type='submit'>Luu & Ket noi</button></form></div></body></html>"
            );
            server.send(200, "text/html", html);
        });

        server.on("/api/status", HTTP_GET, [this]() {
            JsonDocument doc;
            doc["device"] = "ESP32-2432S028";
            doc["fw"] = "2.0.0";
            doc["ble"] = bleConnected;
            doc["wifi"] = (settings->wifiMode == WIFI_AP_MODE) ? "AP" : (wifiConnected ? "STA" : "OFF");
            doc["ip"] = currentIp;
            doc["rssi"] = (settings->wifiMode == WIFI_STA_MODE && wifiConnected) ? WiFi.RSSI() : 0;
            doc["theme"] = settings->theme;
            doc["rot"] = settings->rotation;
            doc["bright"] = settings->brightness;
            doc["autoDim"] = settings->autoDim;
            String out;
            serializeJson(doc, out);
            server.send(200, "application/json", out);
        });

        server.on("/api/hud", HTTP_POST, [this]() {
            if (server.hasArg("plain")) {
                parseIncomingJson(server.arg("plain"));
            }
            server.send(200, "application/json", "{\"ok\":true}");
        });

        server.on("/api/wifi", HTTP_POST, [this]() {
            if (server.hasArg("plain") && server.arg("plain").startsWith("{")) {
                JsonDocument doc;
                if (deserializeJson(doc, server.arg("plain")) == DeserializationError::Ok) {
                    settings->staSsid = doc["ssid"] | "";
                    settings->staPass = doc["pass"] | "";
                }
            } else {
                settings->staSsid = server.arg("ssid");
                settings->staPass = server.arg("pass");
            }
            if (onSettingsChanged) onSettingsChanged();
            applyWifiMode(WIFI_STA_MODE);
            server.send(200, "application/json", "{\"ok\":true,\"status\":\"connecting\"}");
        });
    }

    void tick() {
        if (hasPendingBleJson) {
            hasPendingBleJson = false;
            parseIncomingJson(pendingBleJson);
        }
        if (settings->wifiMode == WIFI_STA_MODE) {
            bool connected = (WiFi.status() == WL_CONNECTED);
            if (connected != wifiConnected) {
                wifiConnected = connected;
                currentIp = connected ? WiFi.localIP().toString() : "Retrying...";
                notifyStatus();
            }
        }
        server.handleClient();
    }
};
