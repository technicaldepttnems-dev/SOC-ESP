// ============================================================================
// wifi_map_stream.h — Cardless Live 320x240 JPEG Map Streaming over Wi-Fi STA
// BLE-FIRST architecture for ESP32-2432S028 (NO PSRAM, single 2.4 GHz radio):
//   - NEVER initializes Wi-Fi or allocates JPEG RAM during setup()!
//     BLE starts alone with 100% heap & zero 2.4 GHz contention.
//   - Deferred Wi-Fi start (after BLE connects + 2.5s, or 12s after boot) and
//     deferred applyConfig (+600ms) so BLE discovery/ACKs never stall.
//   - Uses WIFI_POWER_15dBm + ESP_COEX_PREFER_BT so BLE stays rock-solid.
//   - Single JPEG buffer (24KB -> 20KB -> 16KB) allocated ONLY AFTER Wi-Fi
//     connects with >=16KB heap headroom; freed immediately on disconnect!
//   - Exponential reconnect backoff (20s -> 35s -> 60s) so an offline Hotspot
//     never continuously sweeps channels 1-13 and starves Bluetooth.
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
    static constexpr size_t MAX_JPEG_CAP_HI  = 24576; // 24 KB safe single buffer
    static constexpr size_t MAX_JPEG_CAP_MID = 20480; // 20 KB fallback
    static constexpr size_t MAX_JPEG_CAP_LO  = 16384; // 16 KB minimal fallback
    static constexpr size_t HEAP_HEADROOM    = 16384; // Always leave >=16KB contiguous for BLE!

    bool     enabled          = false;
    String   ssid             = "";
    String   password         = "";
    bool     wifiStarted      = false;
    bool     wifiConnected    = false;
    String   ipStr            = "";
    String   lastErr          = "";
    int      lastRssi         = 0;
    uint32_t frameCount       = 0;
    uint8_t  retryCount       = 0;

    bool          pendingConnect    = false;
    unsigned long pendingConnectAtMs = 0;
    unsigned long lastFrameRxMs     = 0;
    unsigned long lastConnectTryMs  = 0;
    unsigned long lastStatusPollMs  = 0;
    unsigned long bootMs            = 0;
    wl_status_t   lastWlStatus      = WL_IDLE_STATUS;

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
        bootMs = millis();
        prefs.begin("cyd_hud", true);
        ssid     = prefs.getString("wmapSsid", "");
        password = prefs.getString("wmapPass", "");
        prefs.end();
        // Sealed motorbike enclosure safety: ALWAYS boot into pure BLE + REPINAV!
        // Credentials stay saved so tapping "Wi-Fi Live" in the APK activates immediately.
        enabled = false;
        pendingConnect = false;
        wifiStarted = false;
        wifiConnected = false;
    }

    void saveConfig(Preferences& prefs) {
        prefs.begin("cyd_hud", false);
        prefs.putBool("wmapEn", false); // Never force Wi-Fi ON at power-cycle
        prefs.putString("wmapSsid", ssid);
        prefs.putString("wmapPass", password);
        prefs.end();
    }

    // Allocates ONE single JPEG buffer ONLY AFTER Wi-Fi is connected, keeping >=16KB headroom for BLE.
    bool ensureBuffer() {
        if (!decoderReady) {
            TJpgDec.setJpgScale(1);
            TJpgDec.setSwapBytes(true);
            TJpgDec.setCallback(tjpgOutputCallback);
            decoderReady = true;
        }
        if (frameBuf != nullptr) return true;

        size_t maxBlk = ESP.getMaxAllocHeap();
        size_t freeH = ESP.getFreeHeap();
        size_t tryCaps[3] = { MAX_JPEG_CAP_HI, MAX_JPEG_CAP_MID, MAX_JPEG_CAP_LO };
        for (int i = 0; i < 3; i++) {
            size_t cap = tryCaps[i];
            if (freeH >= cap + HEAP_HEADROOM && maxBlk >= cap + 4096) {
                uint8_t* p = (uint8_t*)malloc(cap);
                if (p != nullptr) {
                    frameBuf = p;
                    frameBufCap = cap;
                    Serial.printf("[WIFI-MAP] Buf=%uB free=%u maxBlk=%u\n",
                                  (unsigned)cap, (unsigned)ESP.getFreeHeap(), (unsigned)ESP.getMaxAllocHeap());
                    return true;
                }
            }
        }
        lastErr = "low_heap";
        Serial.printf("[WIFI-MAP] Skip buf (low heap): free=%u maxBlk=%u\n",
                      (unsigned)freeH, (unsigned)maxBlk);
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
        Serial.printf("[WIFI-MAP] HTTP ready http://%s/api/map_frame (buf=%uB)\n",
                      ipStr.c_str(), (unsigned)frameBufCap);
    }

    uint8_t statusCode() const {
        if (!enabled || ssid.length() == 0) return 0;
        if (wifiConnected && ipStr.length() > 0) return 2;
        return 1;
    }

    // Call when BLE finishes connecting so deferred Wi-Fi start waits 2.5s for MTU/CCCD discovery
    void deferForBleHandshake(unsigned long waitMs = 2500UL) {
        if (enabled && ssid.length() > 0 && !wifiStarted && pendingConnect) {
            unsigned long target = millis() + waitMs;
            if (target < pendingConnectAtMs || (pendingConnectAtMs - millis() > 10000UL)) {
                pendingConnectAtMs = target;
            }
        }
    }

    void applyConfig(Preferences& prefs, bool newEn, const String& newSsid, const String& newPass) {
        bool credChanged = (newSsid.length() > 0 && newSsid != ssid) ||
                           (newPass.length() > 0 && newPass != password);
        enabled = newEn;
        if (newSsid.length() > 0) ssid = newSsid;
        if (newPass.length() > 0) password = newPass;
        saveConfig(prefs);

        if (!enabled || ssid.length() == 0) {
            stop(prefs, true);
            return;
        }

        retryCount = 0;
        lastErr = "";
        if (credChanged || !wifiConnected) {
            stopServer();
            freeBuffer();
            wifiConnected = false;
            ipStr = "";
            // Defer actual Wi-Fi radio bring-up by 600ms so BLE finishes sending ACK cleanly
            pendingConnect = true;
            pendingConnectAtMs = millis() + 600UL;
        }
        waitingDrawn = false;
        lastWaitKey = "";
        bleNotifyDirty = true;
    }

    void connectWifiNow(bool forceReset) {
        if (!enabled || ssid.length() == 0) return;
        pendingConnect = false;
        // Safety guard: never start Wi-Fi if heap is already critically low
        if (!wifiStarted && ESP.getFreeHeap() < 48000) {
            lastErr = "low_heap";
            Serial.printf("[WIFI-MAP] Postponing Wi-Fi (low heap=%u)\n", (unsigned)ESP.getFreeHeap());
            pendingConnect = true;
            pendingConnectAtMs = millis() + 8000UL;
            bleNotifyDirty = true;
            return;
        }

        wifiStarted = true;
        WiFi.persistent(false);
        WiFi.mode(WIFI_STA);
        WiFi.setHostname("ESP32-CYD-HUD");
        // Modem sleep is mandatory when BLE + Wi-Fi coexist on the single 2.4 GHz radio
        WiFi.setSleep(true);
        // 15 dBm is ample for phone hotspot (<3m) and prevents rail droop / BLE RX jamming
        WiFi.setTxPower(WIFI_POWER_15dBm);
        WiFi.setAutoReconnect(false);
#if defined(WMAP_HAS_COEX_API) && defined(ESP_COEX_PREFER_BT)
        // Always prioritize Bluetooth so BLE advertising/connection/GOFA never drop!
        esp_coex_preference_set(ESP_COEX_PREFER_BT);
#endif
        if (forceReset) {
            WiFi.disconnect(false);
            delay(10);
        }
        WiFi.begin(ssid.c_str(), password.c_str());
        lastConnectTryMs = millis();
        lastWlStatus = WL_IDLE_STATUS;
        waitingDrawn = false;
        Serial.printf("[WIFI-MAP] STA connect SSID='%s' try=%u free=%u\n",
                      ssid.c_str(), (unsigned)(retryCount + 1), (unsigned)ESP.getFreeHeap());
    }

    void stop(Preferences& prefs, bool saveNvs) {
        enabled = false;
        pendingConnect = false;
        wifiConnected = false;
        wifiStarted = false;
        ipStr = "";
        lastErr = "";
        lastRssi = 0;
        retryCount = 0;
        if (saveNvs) {
            saveConfig(prefs);
        }
        stopServer();
        freeBuffer();
        WiFi.disconnect(true);
        WiFi.mode(WIFI_OFF);
        waitingDrawn = false;
        lastWaitKey = "";
        bleNotifyDirty = true;
        Serial.println("[WIFI-MAP] Disabled (Wi-Fi OFF, full heap returned to BLE)");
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
        if (pendingConnect && now >= pendingConnectAtMs) {
            connectWifiNow(wifiStarted);
            return;
        }
        if (!wifiStarted) return;

        if (now - lastStatusPollMs >= 500UL) {
            lastStatusPollMs = now;
            wl_status_t st = WiFi.status();
            if (st == WL_CONNECTED) {
                retryCount = 0;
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
                    Serial.printf("[WIFI-MAP] Connected IP=%s RSSI=%ddBm free=%u buf=%uB\n",
                                  ipStr.c_str(), lastRssi, (unsigned)ESP.getFreeHeap(), (unsigned)frameBufCap);
                }
            } else {
                if (wifiConnected) {
                    wifiConnected = false;
                    ipStr = "";
                    lastRssi = 0;
                    lastErr = "conn_lost";
                    stopServer();
                    freeBuffer();
                    bleNotifyDirty = true;
                    waitingDrawn = false;
                } else if (st != lastWlStatus) {
                    lastWlStatus = st;
                    lastErr = wlStatusErr(st);
                    bleNotifyDirty = true;
                    waitingDrawn = false;
                }
                // Sealed motorbike safety: after 3 failed attempts (~55s), power Wi-Fi OFF
                // so BLE stays 100% solid while riding without Hotspot active!
                unsigned long retryMs = (retryCount == 0) ? 18000UL : 22000UL;
                if (now - lastConnectTryMs >= retryMs) {
                    if (retryCount >= 2) {
                        enabled = false;
                        pendingConnect = false;
                        wifiConnected = false;
                        wifiStarted = false;
                        ipStr = "";
                        lastRssi = 0;
                        lastErr = "timeout";
                        retryCount = 0;
                        stopServer();
                        freeBuffer();
                        WiFi.disconnect(true);
                        WiFi.mode(WIFI_OFF);
                        bleNotifyDirty = true;
                        waitingDrawn = false;
                        Serial.println("[WIFI-MAP] Hotspot timeout -> Wi-Fi OFF to protect BLE");
                    } else {
                        retryCount++;
                        connectWifiNow(true);
                    }
                }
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
        String key = String((int)statusCode()) + "|" + String(wifiStarted ? 1 : 0) + "|" + ssid + "|" + ipStr + "|" + lastErr;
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
        tft.drawString("WIFI LIVE MAP", w / 2, 36, 4);

        if (ssid.length() == 0) {
            tft.setTextColor(0xFFFF);
            tft.drawString("Chua nhap Wi-Fi Hotspot", w / 2, 92, 2);
            tft.setTextColor(muted);
            tft.drawString("Mo APK -> Ban do -> Wi-Fi Live", w / 2, 118, 2);
        } else if (!wifiStarted) {
            tft.setTextColor(0x0DE0);
            tft.drawString("Uu tien Bluetooth truoc...", w / 2, 86, 2);
            tft.setTextColor(0xFFFF);
            tft.drawString(ssid, w / 2, 114, 2);
            tft.setTextColor(muted);
            tft.drawString("Se tu bat Wi-Fi sau vai giay", w / 2, 142, 1);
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
            tft.drawString("Giu BOOT 3s neu muon tat Wi-Fi", w / 2, 142, 1);
            char hb[48];
            snprintf(hb, sizeof(hb), "Heap:%uK  BLE uu tien", (unsigned)(ESP.getFreeHeap() / 1024));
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
