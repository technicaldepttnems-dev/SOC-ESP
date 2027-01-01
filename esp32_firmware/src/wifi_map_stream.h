// ============================================================================
// wifi_map_stream.h — Cardless Live 320x240 JPEG Map Streaming over Wi-Fi STA
// Connects to phone Mobile Hotspot (e.g. Xiaomi 15T on 2.4 GHz) while phone
// keeps using 4G/5G and streams lightweight 320x240 JPEG frames rendered in
// background RAM (works even with the phone screen turned OFF in a pocket!).
//
// Protocol:
//   - BLE command: {"t":"wmap_cfg","en":1,"ssid":"...","pw":"..."}
//   - BLE notify:  {"t":"wmap","st":0|1|2,"ip":"...","rx":N,"ssid":"..."}
//       st: 0=off/idle, 1=connecting, 2=connected
//   - HTTP POST /api/map_frame (multipart/form-data, field "frame" = JPEG <=36KB)
//   - HTTP GET  /api/map_status
// ============================================================================
#pragma once
#include <Arduino.h>
#include <WiFi.h>
#include <WebServer.h>
#include <Preferences.h>
#include <TFT_eSPI.h>
#include <TJpg_Decoder.h>

class WifiMapStream {
public:
    static constexpr size_t MAX_JPEG_BYTES = 36864; // 36 KB cap (plenty for 320x240 JPEG)

    bool     enabled       = false;
    String   ssid          = "";
    String   password      = "";
    bool     wifiConnected = false;
    String   ipStr         = "";
    uint32_t frameCount    = 0;
    unsigned long lastFrameRxMs = 0;
    unsigned long lastConnectTryMs = 0;
    unsigned long lastStatusPollMs = 0;

    volatile bool hasNewFrame    = false;
    volatile bool bleNotifyDirty = false;
    uint8_t  lastNotifiedSt      = 255;
    String   lastNotifiedIp      = "";

    WebServer* server = nullptr;
    uint8_t*   jpgBuf = nullptr;
    size_t     jpgLen = 0;
    uint8_t*   rxTmpBuf = nullptr;
    size_t     rxTmpLen = 0;
    bool       rxOverflow = false;
    bool       serverRunning = false;
    bool       decoderReady = false;
    bool       waitingDrawn = false;
    String     lastWaitKey = "";
    unsigned long lastWaitDrawMs = 0;

    portMUX_TYPE frameMux = portMUX_INITIALIZER_UNLOCKED;

    static TFT_eSPI*& tftTargetRef() {
        static TFT_eSPI* p = nullptr;
        return p;
    }

    static bool tjpgOutputCallback(int16_t x, int16_t y, uint16_t w, uint16_t h, uint16_t* bitmap) {
        TFT_eSPI* tft = tftTargetRef();
        if (!tft) return false;
        if (y >= tft->height() || x >= tft->width()) return true;
        tft->pushImage(x, y, w, h, bitmap);
        return true;
    }

    static WifiMapStream*& instanceRef() {
        static WifiMapStream* p = nullptr;
        return p;
    }

    void loadConfig(Preferences& prefs) {
        prefs.begin("cyd_hud", true);
        enabled  = prefs.getBool("wmapEn", false);
        ssid     = prefs.getString("wmapSsid", "");
        password = prefs.getString("wmapPass", "");
        prefs.end();
    }

    void saveConfig(Preferences& prefs) {
        prefs.begin("cyd_hud", false);
        prefs.putBool("wmapEn", enabled);
        prefs.putString("wmapSsid", ssid);
        prefs.putString("wmapPass", password);
        prefs.end();
    }

    void ensureBuffers() {
        if (!jpgBuf && ESP.getFreeHeap() > 56000) {
            jpgBuf = (uint8_t*)malloc(MAX_JPEG_BYTES);
        }
        if (!decoderReady) {
            TJpgDec.setJpgScale(1);
            TJpgDec.setSwapBytes(true);
            TJpgDec.setCallback(tjpgOutputCallback);
            decoderReady = true;
        }
    }

    void freeBuffers() {
        if (jpgBuf) {
            free(jpgBuf);
            jpgBuf = nullptr;
        }
        jpgLen = 0;
        if (rxTmpBuf) {
            free(rxTmpBuf);
            rxTmpBuf = nullptr;
        }
        rxTmpLen = 0;
        hasNewFrame = false;
    }

    void stopServer() {
        if (server) {
            server->stop();
            delete server;
            server = nullptr;
        }
        serverRunning = false;
    }

    void startServer() {
        if (serverRunning) return;
        if (!server) {
            server = new WebServer(80);
        }
        instanceRef() = this;

        server->on("/api/map_status", HTTP_GET, []() {
            WifiMapStream* self = instanceRef();
            if (!self || !self->server) return;
            unsigned long age = (self->lastFrameRxMs > 0) ? (millis() - self->lastFrameRxMs) : 0;
            char body[196];
            snprintf(body, sizeof(body),
                     "{\"ok\":true,\"ip\":\"%s\",\"frames\":%lu,\"ageMs\":%lu,\"heap\":%u}",
                     self->ipStr.c_str(),
                     (unsigned long)self->frameCount,
                     age,
                     (unsigned)ESP.getFreeHeap());
            self->server->send(200, "application/json", body);
        });

        server->on(
            "/api/map_frame",
            HTTP_POST,
            []() {
                WifiMapStream* self = instanceRef();
                if (!self || !self->server) return;
                if (self->rxOverflow) {
                    self->server->send(413, "application/json", "{\"ok\":false,\"err\":\"too_large\"}");
                    self->rxOverflow = false;
                    return;
                }
                if (self->rxTmpBuf && self->rxTmpLen > 200) {
                    self->ensureBuffers();
                    if (self->jpgBuf) {
                        portENTER_CRITICAL(&self->frameMux);
                        memcpy(self->jpgBuf, self->rxTmpBuf, self->rxTmpLen);
                        self->jpgLen = self->rxTmpLen;
                        self->hasNewFrame = true;
                        portEXIT_CRITICAL(&self->frameMux);
                        self->frameCount++;
                        self->lastFrameRxMs = millis();
                    }
                    self->rxTmpLen = 0;
                    self->server->send(200, "application/json", "{\"ok\":true}");
                } else {
                    self->server->send(400, "application/json", "{\"ok\":false,\"err\":\"empty\"}");
                }
            },
            []() {
                WifiMapStream* self = instanceRef();
                if (!self || !self->server) return;
                HTTPUpload& up = self->server->upload();
                if (up.status == UPLOAD_FILE_START) {
                    self->rxOverflow = false;
                    self->rxTmpLen = 0;
                    if (!self->rxTmpBuf && ESP.getFreeHeap() > 50000) {
                        self->rxTmpBuf = (uint8_t*)malloc(MAX_JPEG_BYTES);
                    }
                } else if (up.status == UPLOAD_FILE_WRITE) {
                    if (!self->rxTmpBuf) {
                        self->rxOverflow = true;
                        return;
                    }
                    if (self->rxTmpLen + up.currentSize > MAX_JPEG_BYTES) {
                        self->rxOverflow = true;
                        return;
                    }
                    memcpy(self->rxTmpBuf + self->rxTmpLen, up.buf, up.currentSize);
                    self->rxTmpLen += up.currentSize;
                } else if (up.status == UPLOAD_FILE_ABORTED) {
                    self->rxTmpLen = 0;
                    self->rxOverflow = false;
                }
            }
        );

        server->onNotFound([]() {
            WifiMapStream* self = instanceRef();
            if (self && self->server) {
                self->server->send(404, "text/plain", "not found");
            }
        });

        server->begin();
        serverRunning = true;
        Serial.printf("[WIFI-MAP] HTTP server ready on http://%s/api/map_frame\n", ipStr.c_str());
    }

    uint8_t statusCode() const {
        if (!enabled || ssid.length() == 0) return 0;
        if (wifiConnected && ipStr.length() > 0) return 2;
        return 1;
    }

    void beginIfEnabled() {
        if (!enabled || ssid.length() == 0) {
            stop();
            return;
        }
        connectWifi();
    }

    void applyConfig(Preferences& prefs, bool newEn, const String& newSsid, const String& newPass) {
        bool credChanged = (newSsid != ssid) || (newPass != password);
        enabled = newEn;
        if (newSsid.length() > 0) ssid = newSsid;
        if (newPass.length() > 0 || credChanged) password = newPass;
        saveConfig(prefs);

        if (!enabled || ssid.length() == 0) {
            stop();
            bleNotifyDirty = true;
            return;
        }

        if (credChanged || !wifiConnected) {
            wifiConnected = false;
            ipStr = "";
            stopServer();
            connectWifi();
        }
        waitingDrawn = false;
        lastWaitKey = "";
        bleNotifyDirty = true;
    }

    void connectWifi() {
        if (!enabled || ssid.length() == 0) return;
        WiFi.mode(WIFI_STA);
        // Modem sleep is required by ESP-IDF when BLE + Wi-Fi coexist on the 2.4 GHz radio
        WiFi.setSleep(true);
        WiFi.setAutoReconnect(true);
        WiFi.begin(ssid.c_str(), password.c_str());
        lastConnectTryMs = millis();
        waitingDrawn = false;
        bleNotifyDirty = true;
        Serial.printf("[WIFI-MAP] Connecting to 2.4GHz SSID='%s'...\n", ssid.c_str());
    }

    void stop() {
        enabled = false;
        wifiConnected = false;
        ipStr = "";
        stopServer();
        freeBuffers();
        WiFi.disconnect(true);
        WiFi.mode(WIFI_OFF);
        waitingDrawn = false;
        lastWaitKey = "";
        bleNotifyDirty = true;
        Serial.println("[WIFI-MAP] Disabled (Wi-Fi OFF, heap freed)");
    }

    void resetStatusUi() {
        waitingDrawn = false;
        lastWaitKey = "";
    }

    void loop() {
        if (!enabled || ssid.length() == 0) return;

        unsigned long now = millis();
        if (now - lastStatusPollMs >= 450UL) {
            lastStatusPollMs = now;
            wl_status_t st = WiFi.status();
            if (st == WL_CONNECTED) {
                String curIp = WiFi.localIP().toString();
                if (!wifiConnected || curIp != ipStr) {
                    wifiConnected = true;
                    ipStr = curIp;
                    startServer();
                    ensureBuffers();
                    bleNotifyDirty = true;
                    waitingDrawn = false;
                    Serial.printf("[WIFI-MAP] Connected! IP=%s Heap=%u\n", ipStr.c_str(), (unsigned)ESP.getFreeHeap());
                }
            } else {
                if (wifiConnected) {
                    wifiConnected = false;
                    ipStr = "";
                    stopServer();
                    bleNotifyDirty = true;
                    waitingDrawn = false;
                }
                if (now - lastConnectTryMs >= 10000UL) {
                    connectWifi();
                }
            }
        }

        if (serverRunning && server) {
            server->handleClient();
        }
    }

    // Draws latest received JPEG frame directly to TFT, or a clean status card while waiting
    bool renderPending(TFT_eSPI& tft, int w, int h, bool forceRedraw) {
        if (forceRedraw) {
            waitingDrawn = false;
            lastWaitKey = "";
        }

        if (hasNewFrame && jpgBuf && jpgLen > 200) {
            size_t lenCopy = 0;
            portENTER_CRITICAL(&frameMux);
            lenCopy = jpgLen;
            hasNewFrame = false;
            portEXIT_CRITICAL(&frameMux);

            ensureBuffers();
            tftTargetRef() = &tft;
            bool prevSwap = tft.getSwapBytes();
            tft.setSwapBytes(true);
            JRESULT res = TJpgDec.drawJpg(0, 0, jpgBuf, lenCopy);
            tft.setSwapBytes(prevSwap);
            waitingDrawn = false;
            return (res == JDR_OK);
        }

        // Show clean waiting/status card only before the first frame arrives (or after 12s silence)
        bool stale = (lastFrameRxMs == 0) || (millis() - lastFrameRxMs > 12000UL);
        if (!stale && !forceRedraw) return false;

        unsigned long now = millis();
        String key = String((int)statusCode()) + "|" + ssid + "|" + ipStr;
        if (waitingDrawn && key == lastWaitKey && (now - lastWaitDrawMs < 2500UL)) {
            return false;
        }
        waitingDrawn = true;
        lastWaitKey = key;
        lastWaitDrawMs = now;

        const uint16_t bgCol   = 0x08A4;
        const uint16_t tealBar = 0x034D;
        const uint16_t accent  = 0x269D;
        const uint16_t muted   = 0x9CD3;

        bool prevSwap = tft.getSwapBytes();
        tft.setSwapBytes(false);
        tft.fillScreen(bgCol);
        tft.fillRect(0, h - 42, w, 42, tealBar);
        tft.setTextDatum(MC_DATUM);

        tft.setTextColor(accent);
        tft.drawString("WIFI LIVE MAP", w / 2, 42, 4);

        if (ssid.length() == 0) {
            tft.setTextColor(0xFFFF);
            tft.drawString("Chua nhap Wi-Fi Hotspot", w / 2, 92, 2);
            tft.setTextColor(muted);
            tft.drawString("Mo APK -> Ban do -> Wi-Fi Live", w / 2, 118, 2);
        } else if (!wifiConnected) {
            tft.setTextColor(0xFCE0);
            tft.drawString("Dang ket noi 2.4 GHz...", w / 2, 90, 2);
            tft.setTextColor(0xFFFF);
            tft.drawString(ssid, w / 2, 116, 2);
            tft.setTextColor(muted);
            tft.drawString("Bat Hotspot 2.4GHz tren dien thoai", w / 2, 146, 1);
        } else {
            tft.setTextColor(0x0DE0);
            tft.drawString("Da ket noi Wi-Fi!", w / 2, 86, 2);
            tft.setTextColor(0xFFFF);
            tft.drawString(ipStr, w / 2, 114, 4);
            tft.setTextColor(muted);
            char fb[40];
            snprintf(fb, sizeof(fb), "Cho anh 320x240... (rx:%lu)", (unsigned long)frameCount);
            tft.drawString(fb, w / 2, 148, 2);
        }

        tft.setTextColor(0xFFFF);
        tft.drawString("Khong can the nho MicroSD", w / 2, h - 21, 2);
        tft.setSwapBytes(prevSwap);
        return true;
    }

    String buildBleNotifyJson() const {
        char buf[160];
        snprintf(buf, sizeof(buf),
                 "{\"t\":\"wmap\",\"st\":%u,\"ip\":\"%s\",\"rx\":%lu,\"ssid\":\"%s\"}",
                 (unsigned)statusCode(),
                 ipStr.c_str(),
                 (unsigned long)frameCount,
                 ssid.c_str());
        return String(buf);
    }
};
