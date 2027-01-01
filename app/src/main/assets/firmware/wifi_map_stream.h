// ============================================================================
// wifi_map_stream.h — Cardless Live 320x240 JPEG Map Streaming over Wi-Fi STA
// Optimized for ESP32-2432S028 (NO PSRAM) + Phone 2.4GHz Hotspot + BLE Coex:
//   - Single reusable JPEG buffer (28KB, auto-fallback 22KB/18KB) -> saves ~44KB heap!
//   - WiFi.persistent(false), max TX power (+19.5dBm), hostname "ESP32-CYD-HUD"
//   - Smart 18s reconnect (never interrupts slow phone Hotspot DHCP handshakes)
//   - Accepts multipart/form-data (field "frame") with Connection: close
//     (zero OkHttp stale keep-alive hangs!)
//   - Reports RSSI, free heap, and exact error codes back over BLE ("wmap")
// ============================================================================
#pragma once
#include <Arduino.h>
#include <WiFi.h>
#include <WebServer.h>
#include <Preferences.h>
#include <TFT_eSPI.h>
#include <TJpg_Decoder.h>
#if __has_include(<esp_coex.h>)
#include <esp_coex.h>
#define WMAP_HAS_COEX_API 1
#endif

class WifiMapStream {
public:
    static constexpr size_t MAX_JPEG_CAP_HI  = 28672; // 28 KB primary single buffer
    static constexpr size_t MAX_JPEG_CAP_MID = 22528; // 22 KB fallback if heap is tight
    static constexpr size_t MAX_JPEG_CAP_LO  = 18432; // 18 KB minimal fallback

    bool     enabled       = false;
    String   ssid          = "";
    String   password      = "";
    bool     wifiConnected = false;
    String   ipStr         = "";
    String   lastErr       = "";
    int      lastRssi      = 0;
    uint32_t frameCount    = 0;
    unsigned long lastFrameRxMs    = 0;
    unsigned long lastConnectTryMs = 0;
    unsigned long lastStatusPollMs = 0;
    unsigned long lastWaitNotifyMs = 0;
    wl_status_t lastWlStatus       = WL_IDLE_STATUS;

    volatile bool hasNewFrame    = false;
    volatile bool bleNotifyDirty = false;
    volatile bool rxOverflow     = false;

    WebServer* server = nullptr;
    uint8_t*   frameBuf = nullptr;
    size_t     frameBufCap = 0;
    size_t     frameLen = 0;
    size_t     uploadLen = 0;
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

    // Allocates ONE single reusable JPEG buffer (no double-buffer waste!).
    bool ensureBuffer() {
        if (!decoderReady) {
            TJpgDec.setJpgScale(1);
            TJpgDec.setSwapBytes(true);
            TJpgDec.setCallback(tjpgOutputCallback);
            decoderReady = true;
        }
        if (frameBuf != nullptr) return true;

        size_t tryCaps[3] = { MAX_JPEG_CAP_HI, MAX_JPEG_CAP_MID, MAX_JPEG_CAP_LO };
        for (int i = 0; i < 3; i++) {
            size_t cap = tryCaps[i];
            if (ESP.getMaxAllocHeap() >= cap + 4096) {
                uint8_t* p = (uint8_t*)malloc(cap);
                if (p != nullptr) {
                    frameBuf = p;
                    frameBufCap = cap;
                    Serial.printf("[WIFI-MAP] Single buffer=%u B (free=%u, maxBlk=%u)\n",
                                  (unsigned)cap, (unsigned)ESP.getFreeHeap(), (unsigned)ESP.getMaxAllocHeap());
                    return true;
                }
            }
        }
        lastErr = "low_heap";
        Serial.printf("[WIFI-MAP] Buffer alloc failed! free=%u maxBlk=%u\n",
                      (unsigned)ESP.getFreeHeap(), (unsigned)ESP.getMaxAllocHeap());
        return false;
    }

    void freeBuffer() {
        portENTER_CRITICAL(&frameMux);
        hasNewFrame = false;
        frameLen = 0;
        uploadLen = 0;
        portEXIT_CRITICAL(&frameMux);
        if (frameBuf) {
            free(frameBuf);
            frameBuf = nullptr;
            frameBufCap = 0;
        }
    }

    void stopServer() {
        if (server) {
            server->stop();
            delete server;
            server = nullptr;
        }
        serverRunning = false;
    }

    void sendJsonClose(int code, const char* body) {
        if (!server) return;
        server->sendHeader("Connection", "close");
        server->sendHeader("Cache-Control", "no-store");
        server->send(code, "application/json", body);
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
            int rssi = self->wifiConnected ? WiFi.RSSI() : 0;
            self->lastRssi = rssi;
            char body[240];
            snprintf(body, sizeof(body),
                     "{\"ok\":true,\"ip\":\"%s\",\"frames\":%lu,\"ageMs\":%lu,\"heap\":%u,\"bufCap\":%u,\"rssi\":%d,\"err\":\"%s\"}",
                     self->ipStr.c_str(),
                     (unsigned long)self->frameCount,
                     age,
                     (unsigned)ESP.getFreeHeap(),
                     (unsigned)self->frameBufCap,
                     rssi,
                     self->lastErr.c_str());
            self->sendJsonClose(200, body);
        });

        server->on(
            "/api/map_frame",
            HTTP_POST,
            []() {
                WifiMapStream* self = instanceRef();
                if (!self || !self->server) return;
                if (self->rxOverflow) {
                    self->rxOverflow = false;
                    self->uploadLen = 0;
                    if (self->frameBuf == nullptr) {
                        self->lastErr = "low_heap";
                        self->sendJsonClose(507, "{\"ok\":false,\"err\":\"low_heap\"}");
                    } else {
                        self->lastErr = "too_large";
                        self->sendJsonClose(413, "{\"ok\":false,\"err\":\"too_large\"}");
                    }
                    self->bleNotifyDirty = true;
                    return;
                }
                if (self->frameBuf && self->uploadLen > 200) {
                    portENTER_CRITICAL(&self->frameMux);
                    self->frameLen = self->uploadLen;
                    self->hasNewFrame = true;
                    portEXIT_CRITICAL(&self->frameMux);
                    self->uploadLen = 0;
                    self->frameCount++;
                    self->lastFrameRxMs = millis();
                    self->lastErr = "";
                    self->sendJsonClose(200, "{\"ok\":true}");
                } else {
                    self->uploadLen = 0;
                    self->sendJsonClose(400, "{\"ok\":false,\"err\":\"empty\"}");
                }
            },
            []() {
                WifiMapStream* self = instanceRef();
                if (!self || !self->server) return;
                HTTPUpload& up = self->server->upload();
                if (up.status == UPLOAD_FILE_START) {
                    self->rxOverflow = false;
                    self->uploadLen = 0;
                    if (!self->ensureBuffer()) {
                        self->rxOverflow = true;
                    }
                } else if (up.status == UPLOAD_FILE_WRITE) {
                    if (!self->frameBuf || self->rxOverflow) {
                        self->rxOverflow = true;
                        return;
                    }
                    if (self->uploadLen + up.currentSize > self->frameBufCap) {
                        self->rxOverflow = true;
                        return;
                    }
                    memcpy(self->frameBuf + self->uploadLen, up.buf, up.currentSize);
                    self->uploadLen += up.currentSize;
                } else if (up.status == UPLOAD_FILE_ABORTED) {
                    self->uploadLen = 0;
                    self->rxOverflow = false;
                }
            }
        );

        server->onNotFound([]() {
            WifiMapStream* self = instanceRef();
            if (self && self->server) {
                self->server->sendHeader("Connection", "close");
                self->server->send(404, "text/plain", "not found");
            }
        });

        server->begin();
        serverRunning = true;
        Serial.printf("[WIFI-MAP] HTTP ready on http://%s/api/map_frame (buf=%u B)\n",
                      ipStr.c_str(), (unsigned)frameBufCap);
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
        ensureBuffer();
        connectWifi(true);
    }

    void applyConfig(Preferences& prefs, bool newEn, const String& newSsid, const String& newPass) {
        bool credChanged = (newSsid.length() > 0 && newSsid != ssid) ||
                           (newPass.length() > 0 && newPass != password);
        enabled = newEn;
        if (newSsid.length() > 0) ssid = newSsid;
        if (newPass.length() > 0) password = newPass;
        saveConfig(prefs);

        if (!enabled || ssid.length() == 0) {
            stop();
            bleNotifyDirty = true;
            return;
        }

        ensureBuffer();
        if (credChanged || !wifiConnected) {
            wifiConnected = false;
            ipStr = "";
            lastErr = "";
            stopServer();
            connectWifi(true);
        }
        waitingDrawn = false;
        lastWaitKey = "";
        bleNotifyDirty = true;
    }

    void connectWifi(bool forceReset) {
        if (!enabled || ssid.length() == 0) return;
        WiFi.persistent(false);
        WiFi.mode(WIFI_STA);
        WiFi.setHostname("ESP32-CYD-HUD");
        // Modem sleep is mandatory when BLE + Wi-Fi coexist on the single 2.4 GHz radio
        WiFi.setSleep(WIFI_PS_MIN_MODEM);
        WiFi.setTxPower(WIFI_POWER_19_5dBm);
        WiFi.setAutoReconnect(true);
#ifdef WMAP_HAS_COEX_API
        esp_coex_preference_set(ESP_COEX_PREFER_BALANCE);
#endif
        if (forceReset) {
            WiFi.disconnect(false);
            delay(15);
        }
        WiFi.begin(ssid.c_str(), password.c_str());
        lastConnectTryMs = millis();
        lastWlStatus = WL_IDLE_STATUS;
        waitingDrawn = false;
        bleNotifyDirty = true;
        Serial.printf("[WIFI-MAP] Connecting 2.4GHz SSID='%s' (free=%u)...\n",
                      ssid.c_str(), (unsigned)ESP.getFreeHeap());
    }

    void stop() {
        enabled = false;
        wifiConnected = false;
        ipStr = "";
        lastErr = "";
        lastRssi = 0;
        stopServer();
        freeBuffer();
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

    static const char* wlStatusErr(wl_status_t st) {
        switch (st) {
            case WL_NO_SSID_AVAIL:   return "no_ssid";
            case WL_CONNECT_FAILED:  return "auth_fail";
            case WL_CONNECTION_LOST: return "conn_lost";
            default:                 return "connecting";
        }
    }

    void loop() {
        if (!enabled || ssid.length() == 0) return;

        unsigned long now = millis();
        if (now - lastStatusPollMs >= 450UL) {
            lastStatusPollMs = now;
            wl_status_t st = WiFi.status();
            if (st == WL_CONNECTED) {
                String curIp = WiFi.localIP().toString();
                lastRssi = WiFi.RSSI();
                if (!wifiConnected || curIp != ipStr) {
                    wifiConnected = true;
                    ipStr = curIp;
                    lastErr = "";
                    ensureBuffer();
                    startServer();
                    bleNotifyDirty = true;
                    waitingDrawn = false;
                    Serial.printf("[WIFI-MAP] Connected! IP=%s RSSI=%d dBm Heap=%u\n",
                                  ipStr.c_str(), lastRssi, (unsigned)ESP.getFreeHeap());
                }
            } else {
                if (wifiConnected) {
                    wifiConnected = false;
                    ipStr = "";
                    lastRssi = 0;
                    lastErr = "conn_lost";
                    stopServer();
                    bleNotifyDirty = true;
                    waitingDrawn = false;
                } else if (st != lastWlStatus) {
                    lastWlStatus = st;
                    lastErr = wlStatusErr(st);
                    bleNotifyDirty = true;
                    waitingDrawn = false;
                }
                // Wait 18s (not 10s!) so slow phone Hotspot WPA2+DHCP handshakes aren't aborted
                unsigned long retryMs = (st == WL_NO_SSID_AVAIL || st == WL_CONNECT_FAILED) ? 10000UL : 18000UL;
                if (now - lastConnectTryMs >= retryMs) {
                    connectWifi(true);
                }
            }

            // Gentle status heartbeat every 5s while waiting so APK always shows live state
            if (!wifiConnected && now - lastWaitNotifyMs >= 5000UL) {
                lastWaitNotifyMs = now;
                bleNotifyDirty = true;
            }
        }

        if (serverRunning && server) {
            server->handleClient();
        }
    }

    // Draws latest received JPEG frame straight to TFT, or a clear diagnostic status card
    bool renderPending(TFT_eSPI& tft, int w, int h, bool forceRedraw) {
        if (forceRedraw) {
            waitingDrawn = false;
            lastWaitKey = "";
        }

        if (hasNewFrame && frameBuf && frameLen > 200) {
            size_t lenCopy = 0;
            portENTER_CRITICAL(&frameMux);
            lenCopy = frameLen;
            hasNewFrame = false;
            portEXIT_CRITICAL(&frameMux);

            if (!decoderReady) {
                TJpgDec.setJpgScale(1);
                TJpgDec.setSwapBytes(true);
                TJpgDec.setCallback(tjpgOutputCallback);
                decoderReady = true;
            }
            tftTargetRef() = &tft;
            bool prevSwap = tft.getSwapBytes();
            tft.setSwapBytes(true);
            JRESULT res = TJpgDec.drawJpg(0, 0, frameBuf, lenCopy);
            tft.setSwapBytes(prevSwap);
            waitingDrawn = false;
            if (res != JDR_OK) {
                lastErr = "decode_err";
                Serial.printf("[WIFI-MAP] TJpgDec err=%d len=%u\n", (int)res, (unsigned)lenCopy);
            }
            return (res == JDR_OK);
        }

        // Show status card before first frame arrives or after 15s silence
        bool stale = (lastFrameRxMs == 0) || (millis() - lastFrameRxMs > 15000UL);
        if (!stale && !forceRedraw) return false;

        unsigned long now = millis();
        String key = String((int)statusCode()) + "|" + ssid + "|" + ipStr + "|" + lastErr + "|" + String(lastRssi / 5);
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
        tft.drawString("WIFI LIVE MAP", w / 2, 38, 4);

        if (ssid.length() == 0) {
            tft.setTextColor(0xFFFF);
            tft.drawString("Chua nhap Wi-Fi Hotspot", w / 2, 92, 2);
            tft.setTextColor(muted);
            tft.drawString("Mo APK -> Ban do -> Wi-Fi Live", w / 2, 118, 2);
        } else if (!wifiConnected) {
            tft.setTextColor(0xFCE0);
            if (lastErr == "no_ssid") {
                tft.drawString("Khong thay Wi-Fi 2.4GHz!", w / 2, 86, 2);
            } else if (lastErr == "auth_fail") {
                tft.drawString("Sai mat khau Wi-Fi!", w / 2, 86, 2);
            } else {
                tft.drawString("Dang ket noi 2.4 GHz...", w / 2, 86, 2);
            }
            tft.setTextColor(0xFFFF);
            tft.drawString(ssid, w / 2, 114, 2);
            tft.setTextColor(muted);
            tft.drawString("Bat Hotspot 2.4GHz tren dien thoai", w / 2, 142, 1);
            char hb[48];
            snprintf(hb, sizeof(hb), "Heap:%uK Buf:%uK", (unsigned)(ESP.getFreeHeap() / 1024), (unsigned)(frameBufCap / 1024));
            tft.drawString(hb, w / 2, 162, 1);
        } else {
            tft.setTextColor(0x0DE0);
            tft.drawString("Da ket noi Wi-Fi!", w / 2, 82, 2);
            tft.setTextColor(0xFFFF);
            tft.drawString(ipStr, w / 2, 110, 4);
            tft.setTextColor(muted);
            char fb[64];
            snprintf(fb, sizeof(fb), "RSSI:%ddBm  rx:%lu  Buf:%uK",
                     lastRssi, (unsigned long)frameCount, (unsigned)(frameBufCap / 1024));
            tft.drawString(fb, w / 2, 144, 2);
            if (lastErr.length() > 0) {
                tft.setTextColor(0xF800);
                tft.drawString(String("Loi: ") + lastErr, w / 2, 168, 1);
            }
        }

        tft.setTextColor(0xFFFF);
        tft.drawString("Khong can the nho MicroSD", w / 2, h - 21, 2);
        tft.setSwapBytes(prevSwap);
        return true;
    }

    String buildBleNotifyJson() const {
        char buf[220];
        snprintf(buf, sizeof(buf),
                 "{\"t\":\"wmap\",\"st\":%u,\"ip\":\"%s\",\"rx\":%lu,\"ssid\":\"%s\",\"rssi\":%d,\"heap\":%u,\"err\":\"%s\"}",
                 (unsigned)statusCode(),
                 ipStr.c_str(),
                 (unsigned long)frameCount,
                 ssid.c_str(),
                 lastRssi,
                 (unsigned)ESP.getFreeHeap(),
                 lastErr.c_str());
        return String(buf);
    }
};
