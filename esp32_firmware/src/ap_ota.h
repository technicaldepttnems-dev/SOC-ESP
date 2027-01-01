// ============================================================================
// ap_ota.h — Dedicated Wi-Fi AP Web OTA Server (BLE stopped for max free heap)
// SSID: CYD-HUD-OTA | Pass: 12345678 | URL: http://192.168.4.1
// One-shot NVS flag "ota_ap" is cleared immediately at boot so a power cycle
// always returns cleanly to normal GOFA BLE HUD mode.
// ============================================================================
#pragma once
#include <Arduino.h>
#include <WiFi.h>
#include <WebServer.h>
#include <Update.h>
#include <TFT_eSPI.h>
#include <XPT2046_Touchscreen.h>

#define AP_OTA_SSID     "CYD-HUD-OTA"
#define AP_OTA_PASS     "12345678"
#define AP_OTA_IP_STR   "192.168.4.1"
#define AP_OTA_TIMEOUT_MS 900000UL // 15 minutes idle auto-reboot

static const char AP_OTA_HTML[] PROGMEM = R"HTML(<!DOCTYPE html>
<html lang="vi">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>CYD MapHUD AP OTA</title>
<style>
  *{box-sizing:border-box;font-family:system-ui,-apple-system,sans-serif}
  body{margin:0;padding:18px;background:#07111d;color:#eef6ff;display:flex;justify-content:center}
  .card{width:100%;max-width:440px;background:#0e1d2f;border:1px solid #203956;border-radius:18px;padding:20px}
  h1{margin:0 0 6px;font-size:20px;color:#38d9f5}
  .sub{margin:0 0 16px;font-size:13px;color:#9bb3cc;line-height:1.45}
  .badge{display:inline-block;padding:4px 10px;border-radius:99px;background:#102b43;color:#62e6ff;font-size:12px;margin-bottom:12px}
  input[type=file]{width:100%;padding:12px;border-radius:12px;border:1px dashed #35587c;background:#091523;color:#dbeafe;margin-bottom:12px}
  .btn{width:100%;padding:13px;border:0;border-radius:12px;font-size:15px;font-weight:700;cursor:pointer;margin-top:8px}
  .btn-primary{background:#10b981;color:#03150e}
  .btn-primary:disabled{background:#234454;color:#8fa5b8;cursor:not-allowed}
  .btn-exit{background:#1f3047;color:#dbeafe;border:1px solid #355070}
  .bar-bg{width:100%;height:14px;background:#17293f;border-radius:99px;overflow:hidden;margin-top:14px;display:none}
  .bar-fill{width:0%;height:100%;background:linear-gradient(90deg,#22d3ee,#10b981);transition:width .12s}
  .status{margin-top:12px;font-size:13px;min-height:20px;color:#b8d0ea;word-break:break-word}
  .ok{color:#34d399;font-weight:600}
  .err{color:#fb7185;font-weight:600}
  .warn{font-size:12px;color:#fbbf24;background:#261a08;border:1px solid #593b10;border-radius:10px;padding:10px;margin-top:12px}
</style>
</head>
<body>
<div class="card">
  <span class="badge">Wi-Fi AP OTA Mode</span>
  <h1>CYD MapHUD Cập nhật Firmware</h1>
  <p class="sub">Chọn file <b>CYD_MapMirror_ST7789_ota.bin</b> (không chọn file *_0x0.bin) để nạp trực tiếp vào ESP32.</p>
  <input id="file" type="file" accept=".bin,application/octet-stream">
  <button id="uploadBtn" class="btn btn-primary" onclick="startUpload()">Nạp Firmware</button>
  <div id="barBg" class="bar-bg"><div id="barFill" class="bar-fill"></div></div>
  <div id="status" class="status">Sẵn sàng nhận firmware qua Wi-Fi AP.</div>
  <button class="btn btn-exit" onclick="exitAp()">Thoát AP Mode (về BLE HUD)</button>
  <div class="warn">Lưu ý: Không rút nguồn ESP32 khi thanh tiến trình đang chạy. Sau khi nạp xong, màn hình sẽ tự khởi động lại.</div>
</div>
<script>
function startUpload(){
  var inp=document.getElementById('file');
  var st=document.getElementById('status');
  var btn=document.getElementById('uploadBtn');
  var barBg=document.getElementById('barBg');
  var barFill=document.getElementById('barFill');
  if(!inp.files||!inp.files.length){
    st.className='status err';
    st.textContent='Vui lòng chọn file .bin trước!';
    return;
  }
  var f=inp.files[0];
  if(f.name.toLowerCase().indexOf('_0x0')>=0){
    st.className='status err';
    st.textContent='Đây là file *_0x0.bin. Hãy chọn file *_ota.bin!';
    return;
  }
  btn.disabled=true;
  inp.disabled=true;
  barBg.style.display='block';
  barFill.style.width='0%';
  st.className='status';
  st.textContent='Đang tải lên '+Math.round(f.size/1024)+' KB...';
  var fd=new FormData();
  fd.append('update',f,f.name);
  var xhr=new XMLHttpRequest();
  xhr.open('POST','/update',true);
  xhr.upload.onprogress=function(e){
    if(e.lengthComputable){
      var pct=Math.min(100,Math.round(e.loaded*100/e.total));
      barFill.style.width=pct+'%';
      st.textContent='Đang nạp: '+pct+'% ('+Math.round(e.loaded/1024)+' / '+Math.round(e.total/1024)+' KB)';
    }
  };
  xhr.onload=function(){
    var ok=false;
    var msg='Lỗi không xác định';
    try{
      var j=JSON.parse(xhr.responseText);
      ok=!!j.ok;
      msg=j.error||j.message||msg;
    }catch(ex){
      ok=(xhr.status===200);
      msg=xhr.responseText||msg;
    }
    if(ok){
      barFill.style.width='100%';
      st.className='status ok';
      st.textContent='Cập nhật thành công! ESP32 đang khởi động lại về chế độ BLE HUD...';
    }else{
      st.className='status err';
      st.textContent='Nạp thất bại: '+msg;
      btn.disabled=false;
      inp.disabled=false;
    }
  };
  xhr.onerror=function(){
    st.className='status err';
    st.textContent='Mất kết nối tới 192.168.4.1. Kiểm tra điện thoại còn nối Wi-Fi CYD-HUD-OTA.';
    btn.disabled=false;
    inp.disabled=false;
  };
  xhr.send(fd);
}
function exitAp(){
  var st=document.getElementById('status');
  st.className='status';
  st.textContent='Đang thoát AP Mode và khởi động lại về BLE...';
  fetch('/exit',{method:'POST'}).catch(function(){});
}
</script>
</body>
</html>)HTML";

class ApOtaServer {
public:
    WebServer server;
    TFT_eSPI* tftPtr = nullptr;
    XPT2046_Touchscreen* tsPtr = nullptr;
    int scrW = 320;
    int scrH = 240;

    bool active = false;
    bool uploading = false;
    bool uploadFailed = false;
    bool uploadOk = false;
    bool firstChunkChecked = false;
    size_t uploadedBytes = 0;
    size_t expectedBytes = 0;
    String errorText = "";
    String statusLine = "Waiting for Wi-Fi client...";
    unsigned long startedAtMs = 0;
    unsigned long lastActivityMs = 0;
    unsigned long rebootAtMs = 0;
    unsigned long lastScreenRefreshMs = 0;
    unsigned long lastDrawBytes = 0;
    int lastDrawnClients = -1;
    String lastDrawnStatus = "";
    int lastDrawnPct = -1;
    bool uiInitialized = false;
    bool touchReady = false;
    volatile bool dirtyProgress = false;
    uint8_t exitTouchStreak = 0;

    ApOtaServer() : server(80) {}

    void drawFrame() {
        if (!tftPtr) return;
        TFT_eSPI& tft = *tftPtr;
        const uint16_t BG     = 0x0042;
        const uint16_t PANEL  = 0x08E5;
        const uint16_t BORDER = 0x1A6B;
        const uint16_t CYAN   = 0x269D;
        const uint16_t GREEN  = 0x0DE0;
        const uint16_t RED    = 0xF9A6;
        const uint16_t WHITE  = 0xFFFF;
        const uint16_t MUTED  = 0x84B4;
        const uint16_t AMBER  = 0xFD20;

        int pad = 12;
        int cardW = scrW - pad * 2;

        if (!uiInitialized) {
            tft.setSwapBytes(false);
            tft.fillScreen(BG);

            tft.setTextDatum(MC_DATUM);
            tft.setTextColor(CYAN);
            tft.drawString("WI-FI AP OTA MODE", scrW / 2, 22, 4);

            // Credentials card
            int cardY = 44;
            int cardH = (scrH >= 240 && scrW > scrH) ? 94 : 112;
            tft.fillRoundRect(pad, cardY, cardW, cardH, 10, PANEL);
            tft.drawRoundRect(pad, cardY, cardW, cardH, 10, BORDER);

            tft.setTextDatum(ML_DATUM);
            tft.setTextColor(MUTED);
            tft.drawString("Wi-Fi SSID:", pad + 12, cardY + 20, 2);
            tft.setTextColor(WHITE);
            tft.drawString(AP_OTA_SSID, pad + 104, cardY + 20, 2);

            tft.setTextColor(MUTED);
            tft.drawString("Password:", pad + 12, cardY + 46, 2);
            tft.setTextColor(AMBER);
            tft.drawString(AP_OTA_PASS, pad + 104, cardY + 46, 2);

            tft.setTextColor(MUTED);
            tft.drawString("Open URL:", pad + 12, cardY + 72, 2);
            tft.setTextColor(GREEN);
            tft.drawString("http://" AP_OTA_IP_STR, pad + 104, cardY + 72, 2);

            // Progress bar track
            int barY = cardY + cardH + 18;
            tft.fillRoundRect(pad, barY, cardW, 18, 9, PANEL);
            tft.drawRoundRect(pad, barY, cardW, 18, 9, BORDER);

            // Exit hint button at bottom
            int exitY = scrH - 36;
            tft.fillRoundRect(pad + 20, exitY, cardW - 40, 28, 8, 0x1949);
            tft.drawRoundRect(pad + 20, exitY, cardW - 40, 28, 8, BORDER);
            tft.setTextDatum(MC_DATUM);
            tft.setTextColor(WHITE);
            tft.drawString("Tap here to EXIT AP (BLE HUD)", scrW / 2, exitY + 14, 2);

            uiInitialized = true;
            lastDrawnClients = -1;
            lastDrawnStatus = "";
            lastDrawnPct = -1;
            lastDrawBytes = 0;
        }

        int cardY = 44;
        int cardH = (scrH >= 240 && scrW > scrH) ? 94 : 112;
        int barY = cardY + cardH + 18;
        int statusY = barY + 34;

        // Progress bar
        int pct = -1;
        if (uploadOk) {
            pct = 100;
        } else if (uploading && expectedBytes > 0) {
            pct = (int)((uploadedBytes * 100UL) / expectedBytes);
            if (pct > 99) pct = 99;
        } else if (uploading) {
            pct = (int)((uploadedBytes / 10240UL) % 100UL);
        } else {
            pct = 0;
        }

        if (pct != lastDrawnPct || (uploading && uploadedBytes - lastDrawBytes >= 8192)) {
            tft.fillRoundRect(pad + 2, barY + 2, cardW - 4, 14, 7, PANEL);
            int fillW = ((cardW - 4) * constrain(pct, 0, 100)) / 100;
            uint16_t barColor = uploadFailed ? RED : (uploadOk ? GREEN : CYAN);
            if (fillW > 4) {
                tft.fillRoundRect(pad + 2, barY + 2, fillW, 14, 7, barColor);
            }
            lastDrawnPct = pct;
            lastDrawBytes = uploadedBytes;
        }

        int clients = WiFi.softAPgetStationNum();
        String dispStatus = statusLine;
        if (uploading && !uploadFailed) {
            char buf[48];
            snprintf(buf, sizeof(buf), "Flashing: %u KB received...", (unsigned)(uploadedBytes / 1024));
            dispStatus = String(buf);
        }

        if (dispStatus != lastDrawnStatus || clients != lastDrawnClients) {
            tft.fillRect(pad, statusY - 11, cardW, 22, BG);
            tft.setTextDatum(MC_DATUM);
            uint16_t stColor = uploadFailed ? RED : (uploadOk ? GREEN : WHITE);
            tft.setTextColor(stColor);
            tft.drawString(dispStatus, scrW / 2, statusY, 2);

            char clBuf[36];
            snprintf(clBuf, sizeof(clBuf), "Clients: %d  |  Heap: %u KB", clients, (unsigned)(ESP.getFreeHeap() / 1024));
            tft.fillRect(pad, statusY + 12, cardW, 14, BG);
            tft.setTextColor(MUTED);
            tft.drawString(clBuf, scrW / 2, statusY + 19, 1);

            lastDrawnStatus = dispStatus;
            lastDrawnClients = clients;
        }
    }

    void setupRoutes() {
        server.on("/", HTTP_GET, [this]() {
            lastActivityMs = millis();
            server.sendHeader("Cache-Control", "no-store");
            server.send_P(200, "text/html; charset=utf-8", AP_OTA_HTML);
        });

        server.on("/status", HTTP_GET, [this]() {
            lastActivityMs = millis();
            char buf[160];
            snprintf(buf, sizeof(buf),
                     "{\"mode\":\"ap_ota\",\"ssid\":\"%s\",\"ip\":\"%s\",\"clients\":%d,\"freeHeap\":%u}",
                     AP_OTA_SSID, AP_OTA_IP_STR, WiFi.softAPgetStationNum(), (unsigned)ESP.getFreeHeap());
            server.send(200, "application/json", buf);
        });

        server.on("/exit", HTTP_POST, [this]() {
            lastActivityMs = millis();
            server.sendHeader("Access-Control-Allow-Origin", "*");
            server.send(200, "application/json", "{\"ok\":true,\"message\":\"Rebooting to BLE HUD\"}");
            if (!uploading) {
                statusLine = "Exiting AP -> BLE HUD...";
                dirtyProgress = true;
                rebootAtMs = millis() + 450UL;
            }
        });

        server.on("/update", HTTP_POST,
            [this]() {
                lastActivityMs = millis();
                server.sendHeader("Access-Control-Allow-Origin", "*");
                server.sendHeader("Connection", "close");
                if (uploadOk && !uploadFailed) {
                    server.send(200, "application/json", "{\"ok\":true,\"message\":\"Update complete\"}");
                    statusLine = "Update OK! Rebooting...";
                    dirtyProgress = true;
                    rebootAtMs = millis() + 1000UL;
                } else {
                    String err = errorText.length() > 0 ? errorText : "Upload failed";
                    err.replace("\"", "'");
                    String body = String("{\"ok\":false,\"error\":\"") + err + "\"}";
                    server.send(400, "application/json", body);
                    statusLine = "Err: " + err;
                    dirtyProgress = true;
                }
            },
            [this]() {
                HTTPUpload& upload = server.upload();
                lastActivityMs = millis();

                if (upload.status == UPLOAD_FILE_START) {
                    uploading = true;
                    uploadFailed = false;
                    uploadOk = false;
                    firstChunkChecked = false;
                    uploadedBytes = 0;
                    expectedBytes = server.hasHeader("Content-Length") ? (size_t)server.header("Content-Length").toInt() : 0;
                    errorText = "";
                    statusLine = "Preparing flash...";
                    Serial.printf("[AP-OTA] Start: %s (Content-Length=%u, freeHeap=%u)\n",
                                  upload.filename.c_str(), (unsigned)expectedBytes, (unsigned)ESP.getFreeHeap());
                    if (!Update.begin(UPDATE_SIZE_UNKNOWN, U_FLASH)) {
                        uploadFailed = true;
                        errorText = "Update.begin failed";
                        Update.printError(Serial);
                    }
                    dirtyProgress = true;
                } else if (upload.status == UPLOAD_FILE_WRITE) {
                    if (uploadFailed || upload.currentSize == 0) return;

                    if (!firstChunkChecked) {
                        firstChunkChecked = true;
                        if (upload.buf[0] != 0xE9) {
                            uploadFailed = true;
                            errorText = "Invalid bin (not *_ota.bin)";
                            Update.abort();
                            Serial.printf("[AP-OTA] Bad magic byte: 0x%02X\n", upload.buf[0]);
                            dirtyProgress = true;
                            return;
                        }
                    }

                    size_t written = Update.write(upload.buf, upload.currentSize);
                    yield();
                    if (written != upload.currentSize) {
                        uploadFailed = true;
                        errorText = "Flash write error";
                        Update.abort();
                        Update.printError(Serial);
                        dirtyProgress = true;
                        return;
                    }
                    uploadedBytes += written;
                    if (millis() - lastScreenRefreshMs >= 180UL) {
                        lastScreenRefreshMs = millis();
                        dirtyProgress = true;
                    }
                } else if (upload.status == UPLOAD_FILE_END) {
                    uploading = false;
                    yield();
                    if (uploadFailed) {
                        Update.abort();
                        dirtyProgress = true;
                        return;
                    }
                    if (uploadedBytes < 50000UL) {
                        uploadFailed = true;
                        errorText = "File too small";
                        Update.abort();
                        dirtyProgress = true;
                        return;
                    }
                    if (Update.end(true)) {
                        uploadOk = true;
                        statusLine = "Update OK! Rebooting...";
                        Serial.printf("[AP-OTA] Success: %u bytes written\n", (unsigned)uploadedBytes);
                    } else {
                        uploadFailed = true;
                        errorText = "Verify failed";
                        Update.printError(Serial);
                    }
                    dirtyProgress = true;
                } else if (upload.status == UPLOAD_FILE_ABORTED) {
                    uploading = false;
                    uploadFailed = true;
                    errorText = "Upload aborted";
                    Update.abort();
                    statusLine = "Upload aborted";
                    dirtyProgress = true;
                }
            }
        );

        server.onNotFound([this]() {
            server.sendHeader("Location", "http://" AP_OTA_IP_STR "/", true);
            server.send(302, "text/plain", "");
        });
    }

    void begin(TFT_eSPI& tft, XPT2046_Touchscreen& ts, bool isTouchReady, int w, int h) {
        tftPtr = &tft;
        tsPtr = &ts;
        touchReady = isTouchReady;
        scrW = w;
        scrH = h;
        active = true;
        uiInitialized = false;
        dirtyProgress = false;
        exitTouchStreak = 0;
        startedAtMs = millis();
        lastActivityMs = startedAtMs;

        // Safe AP bring-up sequence: moderate TX power eliminates USB/CYD brownout resets
        WiFi.persistent(false);
        WiFi.disconnect(true);
        delay(80);
        WiFi.mode(WIFI_AP);
        delay(100);
        WiFi.setSleep(false);

        IPAddress apIp(192, 168, 4, 1);
        IPAddress gateway(192, 168, 4, 1);
        IPAddress subnet(255, 255, 255, 0);
        bool apOk = WiFi.softAP(AP_OTA_SSID, AP_OTA_PASS, 1, 0, 2);
        delay(100);
        if (apOk) {
            WiFi.softAPConfig(apIp, gateway, subnet);
            WiFi.setTxPower(WIFI_POWER_11dBm);
        } else {
            delay(150);
            WiFi.setTxPower(WIFI_POWER_8_5dBm);
            apOk = WiFi.softAP(AP_OTA_SSID, AP_OTA_PASS, 1, 0, 2);
            if (apOk) WiFi.softAPConfig(apIp, gateway, subnet);
        }

        static const char* headerKeys[] = {"Content-Length"};
        server.collectHeaders(headerKeys, 1);
        setupRoutes();
        server.begin();

        statusLine = apOk ? "AP ready! Open 192.168.4.1" : "AP start FAILED";
        Serial.printf("[AP-OTA] %s | SSID=%s | IP=%s | TX=11dBm | Free heap=%u\n",
                      apOk ? "Started" : "Failed",
                      AP_OTA_SSID, WiFi.softAPIP().toString().c_str(),
                      (unsigned)ESP.getFreeHeap());
        drawFrame();
    }

    void loop() {
        if (!active) return;
        server.handleClient();

        unsigned long now = millis();
        if (dirtyProgress) {
            dirtyProgress = false;
            drawFrame();
        }

        if (rebootAtMs > 0 && now >= rebootAtMs) {
            Serial.println("[AP-OTA] Rebooting...");
            delay(120);
            ESP.restart();
        }

        // Idle timeout safety auto-exit back to BLE HUD (15 min)
        if (!uploading && rebootAtMs == 0 && (now - lastActivityMs > AP_OTA_TIMEOUT_MS)) {
            Serial.println("[AP-OTA] Idle timeout — returning to BLE HUD");
            statusLine = "Timeout! Rebooting to BLE...";
            drawFrame();
            rebootAtMs = now + 500UL;
        }

        // Strict debounced press INSIDE bottom EXIT AP button ONLY (ignores floating IRQ / RF spikes!)
        if (touchReady && !uploading && rebootAtMs == 0 && (now - startedAtMs > 3000UL) && tsPtr) {
            if (tsPtr->touched()) {
                TS_Point p = tsPtr->getPoint();
                int ty = map(p.y, 240, 3820, 0, scrH);
                int tx = map(p.x, 220, 3750, 0, scrW);
                bool validPressure = (p.z >= 700 && p.z <= 3600);
                bool inExitBtn = (tx >= 24 && tx <= scrW - 24 && ty >= scrH - 42 && ty <= scrH);
                if (validPressure && inExitBtn) {
                    if (++exitTouchStreak >= 3) {
                        statusLine = "Exiting AP -> BLE HUD...";
                        drawFrame();
                        rebootAtMs = now + 450UL;
                    }
                } else {
                    exitTouchStreak = 0;
                }
            } else {
                exitTouchStreak = 0;
            }
        }

        // Gentle 1s refresh for client count / free heap
        if (!uploading && (now - lastScreenRefreshMs >= 1000UL)) {
            lastScreenRefreshMs = now;
            drawFrame();
        }
        yield();
    }
};
