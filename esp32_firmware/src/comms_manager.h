// ============================================================================
// comms_manager.h — Dedicated Stable Bluetooth BLE GATT Manager (No Wi-Fi)
// Fixes:
//   - Wi-Fi completely removed (frees ~100KB heap, zero 2.4GHz RF contention!)
//   - Thread-safe 6-slot command queue with portMUX so cfg+hud never overwrite
//   - Newline-framed & brace-balanced RX reassembly (immune to MTU chunking)
//   - Safe deferred advertising restart in tick() (never calls delay() in CB)
//   - High BLE TX power (+9dBm) + 6-second supervision timeout (anti-disconnect)
// ============================================================================
#pragma once
#include <Arduino.h>
#include <Preferences.h>
#include <ArduinoJson.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <BLE2902.h>
#include <Update.h>
#include <esp_gap_ble_api.h>
#include <esp_gatts_api.h>
#include "hud_ui.h"
#include "gofa_hud_ble.h"

#define BLE_DEVICE_NAME     "ESP32-CYD-HUD"
#define SERVICE_UUID        "6E400001-B5A3-F393-E0A9-E50E24DCCA9E"
#define CHAR_UUID_RX        "6E400002-B5A3-F393-E0A9-E50E24DCCA9E"
#define CHAR_UUID_TX        "6E400003-B5A3-F393-E0A9-E50E24DCCA9E"
#define CHAR_UUID_OTA_DATA  "6E400004-B5A3-F393-E0A9-E50E24DCCA9E"

struct DeviceSettings {
    uint8_t  theme = 0;        // 0..3
    uint8_t  brightness = 88;  // 10..100
    uint8_t  rotation = 1;     // 1 = Default Landscape 320x240 (90 deg)
    bool     autoDim = false;
    uint8_t  uiStyle = 1;      // 0 = Classic HUD, 1 = REPINAV
    bool     voiceMuted = false;
    bool     bleEnabled = true;
    bool     touchEnabled = false;
    uint8_t  repinavBg = 0;    // 0 = White, 1 = Light Cyan, 2 = Dark Cyan
    uint8_t  vehicleMode = 0;  // 0 = Motorcycle (default, VN TT38/2024), 1 = Car (raw GOFA)
    uint32_t pairPin = 243208;
};

class CommsManager {
public:
    static constexpr int RX_QUEUE_SIZE = 6;
    static constexpr size_t OTA_RING_SIZE = 8192;

    bool   bleConnected = false;
    volatile uint8_t activeClients = 0;
    String lastBlePeer = "None";
    volatile bool needRestartAdv = false;
    unsigned long advRestartAtMs = 0;
    volatile bool needNotifyAck = false;
    unsigned long lastHeartbeatMs = 0;
    GofaHudBle gofaBle;
    static CommsManager*& instanceRef() { static CommsManager* p = nullptr; return p; }
    String serialBuf = "";
    volatile bool logConnectPending = false;
    volatile bool logDisconnectPending = false;
    char lastConnAddr[20] = "";
    int32_t gofaConnId = -1;
    uint16_t otaCharHandle = 0;
    volatile bool requestApOta = false;
    unsigned long apOtaRebootAtMs = 0;
    volatile bool requestReboot = false;
    unsigned long rebootAtMs = 0;

    static constexpr int DIAG_Q_SIZE = 16;
    struct BleDiagEvent {
        uint8_t  evType;   // 1=CONN 2=DISC 3=MTU 4=READ 5=WRITE 6=CONN_P 7=SEC_REQ 8=AUTH
        uint8_t  evFlags;  // need_rsp | (is_prep<<1) | (status/success<<2)
        uint16_t connId;
        uint16_t hdl;
        uint16_t evVal;    // reason / mtu / len / conn_int
        uint16_t aux1;     // latency
        uint16_t aux2;     // timeout
        uint8_t  b0;
        uint8_t  b1;
        uint32_t tsMs;
        uint8_t  bda[6];
    };
    portMUX_TYPE diagMux = portMUX_INITIALIZER_UNLOCKED;
    BleDiagEvent diagQueue[DIAG_Q_SIZE];
    volatile int diagHead = 0;
    volatile int diagTail = 0;

    void pushDiag(const BleDiagEvent& ev) {
        portENTER_CRITICAL(&diagMux);
        int next = (diagHead + 1) % DIAG_Q_SIZE;
        if (next == diagTail) {
            diagTail = (diagTail + 1) % DIAG_Q_SIZE;
        }
        diagQueue[diagHead] = ev;
        diagHead = next;
        portEXIT_CRITICAL(&diagMux);
    }

    static const char* discReasonText(uint16_t r) {
        switch (r) {
            case 0x08: return "TIMEOUT";
            case 0x13: return "REMOTE_USER_TERM";
            case 0x14: return "REMOTE_LOW_RES";
            case 0x15: return "REMOTE_POWER_OFF";
            case 0x16: return "LOCAL_HOST_TERM";
            case 0x22: return "LMP_TIMEOUT";
            case 0x3D: return "MIC_FAIL";
            case 0x3E: return "CONN_FAIL_EST";
            default:   return "OTHER";
        }
    }

    static void onCustomGattsEvent(esp_gatts_cb_event_t event, esp_gatt_if_t gatts_if, esp_ble_gatts_cb_param_t* param) {
        (void)gatts_if;
        CommsManager* inst = instanceRef();
        if (!inst || !param) return;
        BleDiagEvent ev;
        memset(&ev, 0, sizeof(ev));
        ev.tsMs = millis();
        switch (event) {
            case ESP_GATTS_CONNECT_EVT:
                ev.evType = 1;
                ev.connId = param->connect.conn_id;
                memcpy(ev.bda, param->connect.remote_bda, 6);
                inst->pushDiag(ev);
                break;
            case ESP_GATTS_DISCONNECT_EVT:
                ev.evType = 2;
                ev.connId = param->disconnect.conn_id;
                ev.evVal = (uint16_t)param->disconnect.reason;
                memcpy(ev.bda, param->disconnect.remote_bda, 6);
                inst->pushDiag(ev);
                break;
            case ESP_GATTS_MTU_EVT:
                ev.evType = 3;
                ev.connId = param->mtu.conn_id;
                ev.evVal = param->mtu.mtu;
                inst->pushDiag(ev);
                break;
            case ESP_GATTS_READ_EVT:
                ev.evType = 4;
                ev.connId = param->read.conn_id;
                ev.hdl = param->read.handle;
                ev.evFlags = param->read.need_rsp ? 1 : 0;
                inst->pushDiag(ev);
                break;
            case ESP_GATTS_WRITE_EVT:
                ev.evType = 5;
                ev.connId = param->write.conn_id;
                ev.hdl = param->write.handle;
                ev.evVal = param->write.len;
                ev.evFlags = (param->write.need_rsp ? 1 : 0) | (param->write.is_prep ? 2 : 0);
                if (param->write.len >= 1) ev.b0 = param->write.value[0];
                if (param->write.len >= 2) ev.b1 = param->write.value[1];
                inst->pushDiag(ev);
                break;
            default:
                break;
        }
    }

    static void onCustomGapEvent(esp_gap_ble_cb_event_t event, esp_ble_gap_cb_param_t* param) {
        CommsManager* inst = instanceRef();
        if (!inst || !param) return;
        BleDiagEvent ev;
        memset(&ev, 0, sizeof(ev));
        ev.tsMs = millis();
        switch (event) {
            case ESP_GAP_BLE_UPDATE_CONN_PARAMS_EVT:
                ev.evType = 6;
                ev.evFlags = (uint8_t)param->update_conn_params.status;
                ev.evVal = param->update_conn_params.conn_int;
                ev.aux1 = param->update_conn_params.latency;
                ev.aux2 = param->update_conn_params.timeout;
                inst->pushDiag(ev);
                break;
            case ESP_GAP_BLE_SEC_REQ_EVT:
                ev.evType = 7;
                memcpy(ev.bda, param->ble_security.ble_req.bd_addr, 6);
                inst->pushDiag(ev);
                break;
            case ESP_GAP_BLE_AUTH_CMPL_EVT:
                ev.evType = 8;
                ev.evFlags = param->ble_security.auth_cmpl.success ? 1 : 0;
                ev.evVal = (uint16_t)param->ble_security.auth_cmpl.fail_reason;
                inst->pushDiag(ev);
                break;
            default:
                break;
        }
    }

    void drainDiagEvents() {
        int count = 0;
        while (count < 8) {
            BleDiagEvent ev;
            bool ok = false;
            portENTER_CRITICAL(&diagMux);
            if (diagTail != diagHead) {
                ev = diagQueue[diagTail];
                diagTail = (diagTail + 1) % DIAG_Q_SIZE;
                ok = true;
            }
            portEXIT_CRITICAL(&diagMux);
            if (!ok) break;
            count++;

            switch (ev.evType) {
                case 1:
                    Serial.printf("[t=%lu][GATTS] CONNECT id=%u peer=%02X:%02X:%02X:%02X:%02X:%02X\n",
                                  (unsigned long)ev.tsMs, ev.connId,
                                  ev.bda[0], ev.bda[1], ev.bda[2], ev.bda[3], ev.bda[4], ev.bda[5]);
                    break;
                case 2:
                    Serial.printf("[t=%lu][GATTS] DISCONNECT id=%u reason=0x%02X (%s) peer=%02X:%02X:%02X:%02X:%02X:%02X\n",
                                  (unsigned long)ev.tsMs, ev.connId, ev.evVal, discReasonText(ev.evVal),
                                  ev.bda[0], ev.bda[1], ev.bda[2], ev.bda[3], ev.bda[4], ev.bda[5]);
                    if (gofaConnId == (int32_t)ev.connId || activeClients == 0) {
                        gofaConnId = -1;
                        if (hud) hud->gofaConnected = false;
                    }
                    break;
                case 3:
                    Serial.printf("[t=%lu][GATTS] MTU id=%u mtu=%u\n",
                                  (unsigned long)ev.tsMs, ev.connId, ev.evVal);
                    break;
                case 4:
                    Serial.printf("[t=%lu][GATTS] READ id=%u hdl=%u rsp=%u\n",
                                  (unsigned long)ev.tsMs, ev.connId, ev.hdl, ev.evFlags & 1);
                    if (gofaBle.isGofaHandle(ev.hdl)) {
                        gofaConnId = (int32_t)ev.connId;
                        if (hud) hud->gofaConnected = true;
                    }
                    break;
                case 5:
                    if (!(otaInProgress && otaCharHandle != 0 && ev.hdl == otaCharHandle)) {
                        Serial.printf("[t=%lu][GATTS] WRITE id=%u hdl=%u len=%u rsp=%u prep=%u b=%02X%02X\n",
                                      (unsigned long)ev.tsMs, ev.connId, ev.hdl, ev.evVal,
                                      ev.evFlags & 1, (ev.evFlags >> 1) & 1, ev.b0, ev.b1);
                    }
                    if (gofaBle.isGofaHandle(ev.hdl)) {
                        gofaConnId = (int32_t)ev.connId;
                        if (hud) hud->gofaConnected = true;
                    }
                    break;
                case 6:
                    Serial.printf("[t=%lu][GAP] CONN_PARAMS st=%u int=%u lat=%u tout=%u\n",
                                  (unsigned long)ev.tsMs, ev.evFlags, ev.evVal, ev.aux1, ev.aux2);
                    break;
                case 7:
                    Serial.printf("[t=%lu][GAP] SEC_REQ peer=%02X:%02X:%02X:%02X:%02X:%02X\n",
                                  (unsigned long)ev.tsMs,
                                  ev.bda[0], ev.bda[1], ev.bda[2], ev.bda[3], ev.bda[4], ev.bda[5]);
                    break;
                case 8:
                    Serial.printf("[t=%lu][GAP] AUTH_CMPL ok=%u reason=0x%02X\n",
                                  (unsigned long)ev.tsMs, ev.evFlags, ev.evVal);
                    break;
                default:
                    break;
            }
        }
    }

    // Wireless BLE OTA state (flushed in loop tick, never inside BLE CB)
    volatile bool otaInProgress = false;
    volatile bool otaFinishedOk = false;
    volatile bool otaOverflow = false;
    size_t otaTotalSize = 0;
    size_t otaFlashedSize = 0;
    size_t otaLastNotifyBytes = 0;
    uint8_t otaProgressPct = 0;
    String otaStatusText = "";
    unsigned long otaRebootAtMs = 0;
    uint8_t otaRing[OTA_RING_SIZE];
    volatile size_t otaRingHead = 0;
    volatile size_t otaRingTail = 0;
    portMUX_TYPE otaMux = portMUX_INITIALIZER_UNLOCKED;

    portMUX_TYPE rxMux = portMUX_INITIALIZER_UNLOCKED;
    String rxQueue[RX_QUEUE_SIZE];
    volatile int rxHead = 0;
    volatile int rxTail = 0;
    String rxAccum = "";

    // Zero-alloc compact binary map buffers (0xA5 header bypasses ArduinoJson & String allocs!)
    //   0xA5 0x01 <scale:u8> <count:u8> [x0,y0,x1,y1,cls] * count  (max 104 bytes)
    //   0xA5 0x02 <scale:u8> <count:u8> <split:u8> [x,y] * count   (max 45 bytes)
    portMUX_TYPE binMux = portMUX_INITIALIZER_UNLOCKED;
    uint8_t binRoadBuf[4 + HudData::MAX_MAP_ROADS * 5] = {0};
    uint8_t binRoadLen = 0;
    volatile bool binRoadPending = false;
    uint8_t binPathZBuf[5 + HudData::MAX_MINI_PATH_PTS * 2] = {0};
    uint8_t binPathZLen = 0;
    volatile bool binPathZPending = false;

    DeviceSettings* settings = nullptr;
    HudData* hud = nullptr;
    void (*onSettingsChanged)() = nullptr;
    void (*onScreenRequest)(const String& page) = nullptr;

    BLECharacteristic* txChar = nullptr;
    BLEServer* bleServer = nullptr;

    void enqueueBleJson(const String& msg) {
        if (msg.length() < 2) return;
        portENTER_CRITICAL(&rxMux);
        int next = (rxHead + 1) % RX_QUEUE_SIZE;
        if (next != rxTail) {
            rxQueue[rxHead] = msg;
            rxHead = next;
        } else {
            // Queue full: drop oldest to keep freshest telemetry
            rxTail = (rxTail + 1) % RX_QUEUE_SIZE;
            rxQueue[rxHead] = msg;
            rxHead = next;
        }
        portEXIT_CRITICAL(&rxMux);
    }

    bool dequeueBleJson(String& out) {
        bool ok = false;
        portENTER_CRITICAL(&rxMux);
        if (rxTail != rxHead) {
            out = rxQueue[rxTail];
            rxQueue[rxTail] = "";
            rxTail = (rxTail + 1) % RX_QUEUE_SIZE;
            ok = true;
        }
        portEXIT_CRITICAL(&rxMux);
        return ok;
    }

    void begin(DeviceSettings* cfg, HudData* hudRef,
               void (*cfgCb)(), void (*scrCb)(const String&)) {
        instanceRef() = this;
        settings = cfg;
        hud = hudRef;
        onSettingsChanged = cfgCb;
        onScreenRequest = scrCb;

        if (settings->bleEnabled) {
            startBle();
        }
    }

    // ---- BLE GATT Server ----
    class ServerCallbacks : public BLEServerCallbacks {
        CommsManager* mgr;
    public:
        explicit ServerCallbacks(CommsManager* m) : mgr(m) {}
        void onConnect(BLEServer* pServer, esp_ble_gatts_cb_param_t* param) override {
            mgr->activeClients = mgr->activeClients + 1;
            mgr->bleConnected = true;
            mgr->lastBlePeer = (mgr->activeClients > 1) ? "CYD + GOFA" : "Smartphone";
            mgr->rxAccum = "";
            snprintf(mgr->lastConnAddr, sizeof(mgr->lastConnAddr), "%02X:%02X:%02X:%02X:%02X:%02X",
                     param->connect.remote_bda[0], param->connect.remote_bda[1],
                     param->connect.remote_bda[2], param->connect.remote_bda[3],
                     param->connect.remote_bda[4], param->connect.remote_bda[5]);
            mgr->logConnectPending = true;
            // Do NOT send unsolicited notifyStatus() or updateConnParams() right on connect;
            // let GOFA complete service discovery, MTU exchange, and 0x180A reads cleanly first.
            if (mgr->activeClients < 2 && !mgr->otaInProgress && mgr->settings && mgr->settings->bleEnabled) {
                mgr->needRestartAdv = true;
                mgr->advRestartAtMs = millis() + 1500UL;
            } else {
                mgr->needRestartAdv = false;
            }
        }
        void onDisconnect(BLEServer* pServer) override {
            if (mgr->activeClients > 0) mgr->activeClients = mgr->activeClients - 1;
            mgr->bleConnected = (mgr->activeClients > 0);
            mgr->lastBlePeer = mgr->bleConnected ? "Smartphone" : "None";
            mgr->rxAccum = "";
            mgr->logDisconnectPending = true;
            if (mgr->otaInProgress && !mgr->otaFinishedOk && !mgr->bleConnected) {
                mgr->otaOverflow = true; // Signal tick() to abort OTA safely
            }
            if (mgr->settings && mgr->settings->bleEnabled && mgr->activeClients < 2) {
                // Defer advertising restart to loop tick() (never delay inside callback!)
                mgr->needRestartAdv = true;
                mgr->advRestartAtMs = millis() + 500UL;
            }
        }
    };

    class RxCallbacks : public BLECharacteristicCallbacks {
        CommsManager* mgr;
    public:
        explicit RxCallbacks(CommsManager* m) : mgr(m) {}
        void onWrite(BLECharacteristic* pChar) override {
            std::string raw = pChar->getValue();
            if (raw.empty()) return;

            // Fast zero-alloc binary packet path (magic 0xA5)
            const uint8_t* bytes = reinterpret_cast<const uint8_t*>(raw.data());
            size_t rlen = raw.size();
            if (mgr->rxAccum.length() == 0 && rlen >= 4 && bytes[0] == 0xA5) {
                if (bytes[1] == 0x01 && rlen <= sizeof(mgr->binRoadBuf)) {
                    portENTER_CRITICAL(&mgr->binMux);
                    memcpy(mgr->binRoadBuf, bytes, rlen);
                    mgr->binRoadLen = (uint8_t)rlen;
                    mgr->binRoadPending = true;
                    portEXIT_CRITICAL(&mgr->binMux);
                    return;
                } else if (bytes[1] == 0x02 && rlen >= 5 && rlen <= sizeof(mgr->binPathZBuf)) {
                    portENTER_CRITICAL(&mgr->binMux);
                    memcpy(mgr->binPathZBuf, bytes, rlen);
                    mgr->binPathZLen = (uint8_t)rlen;
                    mgr->binPathZPending = true;
                    portEXIT_CRITICAL(&mgr->binMux);
                    return;
                }
            }

            for (size_t i = 0; i < rlen; i++) {
                char c = raw[i];
                if (c == '\r') continue;
                if (c == '\n') {
                    if (mgr->rxAccum.length() > 0) {
                        mgr->enqueueBleJson(mgr->rxAccum);
                        mgr->rxAccum = "";
                    }
                    continue;
                }
                if (mgr->rxAccum.length() < 768) {
                    mgr->rxAccum += c;
                } else {
                    mgr->rxAccum = "";
                }
            }

            // Fallback: if sender omitted newline and sent a complete JSON object
            if (mgr->rxAccum.length() >= 2 &&
                mgr->rxAccum[0] == '{' &&
                mgr->rxAccum[mgr->rxAccum.length() - 1] == '}') {
                mgr->enqueueBleJson(mgr->rxAccum);
                mgr->rxAccum = "";
            }
        }
    };

    class OtaDataCallbacks : public BLECharacteristicCallbacks {
        CommsManager* mgr;
    public:
        explicit OtaDataCallbacks(CommsManager* m) : mgr(m) {}
        void onWrite(BLECharacteristic* pChar) override {
            if (!mgr->otaInProgress) return;
            std::string raw = pChar->getValue();
            if (raw.empty()) return;
            const uint8_t* ptr = reinterpret_cast<const uint8_t*>(raw.data());
            size_t len = raw.size();
            portENTER_CRITICAL(&mgr->otaMux);
            for (size_t i = 0; i < len; i++) {
                size_t next = (mgr->otaRingHead + 1) % OTA_RING_SIZE;
                if (next == mgr->otaRingTail) {
                    mgr->otaOverflow = true;
                    break;
                }
                mgr->otaRing[mgr->otaRingHead] = ptr[i];
                mgr->otaRingHead = next;
            }
            portEXIT_CRITICAL(&mgr->otaMux);
        }
    };

    void startBle() {
        if (bleServer) {
            BLEDevice::startAdvertising();
            return;
        }
        // Register raw GAP/GATTS diagnostics BEFORE BLEDevice::init()
        BLEDevice::setCustomGapHandler(&CommsManager::onCustomGapEvent);
        BLEDevice::setCustomGattsHandler(&CommsManager::onCustomGattsEvent);
        BLEDevice::init(BLE_DEVICE_NAME);
        BLEDevice::setMTU(247);
        // Max BLE TX power for reliable scooter-cockpit reception
        esp_ble_tx_power_set(ESP_BLE_PWR_TYPE_DEFAULT, ESP_PWR_LVL_P9);
        esp_ble_tx_power_set(ESP_BLE_PWR_TYPE_ADV, ESP_PWR_LVL_P9);
        esp_ble_tx_power_set(ESP_BLE_PWR_TYPE_CONN_HDL0, ESP_PWR_LVL_P9);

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

        BLECharacteristic* otaChar = service->createCharacteristic(
            CHAR_UUID_OTA_DATA,
            BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR
        );
        otaChar->setCallbacks(new OtaDataCallbacks(this));
        service->start();
        otaCharHandle = otaChar->getHandle();
        Serial.printf("[BLE] UART hdl      : TX=%u RX=%u OTA=%u\n",
                      txChar->getHandle(), rxChar->getHandle(), otaCharHandle);

        // Register GOFA HUD Platform services (0x180A Device Info + 0x2A60 Data)
        String gofaAdvUuid = gofaBle.setupServices(bleServer, hud, &CommsManager::forwardGofaRaw);

        BLEAdvertising* adv = BLEDevice::getAdvertising();
        // Per GOFA docs: identifying 128-bit UUID (<PREFIX>-<MAC12>) MUST be first!
        // CYD MapHUD matches device name "ESP32-CYD-HUD" without scan filter.
        adv->addServiceUUID(BLEUUID(gofaAdvUuid.c_str()));
        adv->setScanResponse(true);
        adv->setMinPreferred(0x06);
        adv->setMaxPreferred(0x12);
        adv->start();
    }

    static void forwardGofaRaw(uint16_t charUuid, uint8_t len, const char* hexStr) {
        CommsManager* inst = instanceRef();
        if (!inst || !inst->bleConnected || !inst->txChar || inst->otaInProgress) return;
        JsonDocument doc;
        doc["t"] = "gofa_raw";
        char cu[8];
        snprintf(cu, sizeof(cu), "%04X", charUuid);
        doc["c"] = cu;
        doc["n"] = len;
        doc["h"] = hexStr;
        String out;
        serializeJson(doc, out);
        inst->txChar->setValue(out.c_str());
        inst->txChar->notify();
    }

    void setBleEnabled(bool en) {
        settings->bleEnabled = en;
        if (!bleServer && en) {
            startBle();
            return;
        }
        if (bleServer) {
            if (en) {
                needRestartAdv = true;
                advRestartAtMs = millis() + 80UL;
            } else {
                needRestartAdv = false;
                BLEDevice::getAdvertising()->stop();
                if (bleConnected) {
                    bleServer->disconnect(bleServer->getConnId());
                }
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
            needRestartAdv = true;
            advRestartAtMs = millis() + 200UL;
        }
    }

    void notifyOta(const char* state, uint8_t pct, size_t rxBytes = 0, const char* msg = nullptr) {
        if (!bleConnected || !txChar) return;
        JsonDocument doc;
        doc["t"] = "ota";
        doc["st"] = state;
        doc["p"] = pct;
        if (rxBytes > 0) doc["rx"] = (uint32_t)rxBytes;
        if (msg != nullptr) doc["m"] = msg;
        String out;
        serializeJson(doc, out);
        txChar->setValue(out.c_str());
        txChar->notify();
    }

    void resetOtaRing() {
        portENTER_CRITICAL(&otaMux);
        otaRingHead = 0;
        otaRingTail = 0;
        otaOverflow = false;
        portEXIT_CRITICAL(&otaMux);
    }

    void flushOtaBuffer() {
        if (!otaInProgress) return;
        uint8_t local[512];
        while (true) {
            size_t count = 0;
            portENTER_CRITICAL(&otaMux);
            while (count < sizeof(local) && otaRingTail != otaRingHead) {
                local[count++] = otaRing[otaRingTail];
                otaRingTail = (otaRingTail + 1) % OTA_RING_SIZE;
            }
            portEXIT_CRITICAL(&otaMux);
            if (count == 0) break;

            size_t written = Update.write(local, count);
            if (written != count) {
                otaInProgress = false;
                otaFinishedOk = false;
                otaStatusText = "Flash write error";
                Update.abort();
                notifyOta("err", otaProgressPct, otaFlashedSize, "Flash write error");
                return;
            }
            otaFlashedSize += written;
            if (otaTotalSize > 0) {
                otaProgressPct = (uint8_t)min<size_t>(100, (otaFlashedSize * 100) / otaTotalSize);
            }
            if (otaFlashedSize - otaLastNotifyBytes >= 4096 || otaFlashedSize >= otaTotalSize) {
                otaLastNotifyBytes = otaFlashedSize;
                notifyOta("prog", otaProgressPct, otaFlashedSize);
            }
        }
    }

    void abortOta(const char* reason) {
        if (otaInProgress) {
            Update.abort();
        }
        otaInProgress = false;
        otaFinishedOk = false;
        otaTotalSize = 0;
        otaFlashedSize = 0;
        otaLastNotifyBytes = 0;
        otaProgressPct = 0;
        otaStatusText = reason ? reason : "OTA aborted";
        resetOtaRing();
        notifyOta("err", 0, 0, otaStatusText.c_str());
    }

    void notifyStatus() {
        if (!bleConnected || !txChar || !settings) return;
        JsonDocument doc;
        doc["t"] = "ack";
        doc["th"] = settings->theme;
        doc["br"] = settings->brightness;
        doc["rt"] = settings->rotation;
        doc["ad"] = settings->autoDim ? 1 : 0;
        doc["ui"] = settings->uiStyle;
        doc["vm"] = settings->voiceMuted ? 1 : 0;
        doc["tc"] = settings->touchEnabled ? 1 : 0;
        doc["rb"] = settings->repinavBg;
        doc["vh"] = settings->vehicleMode;
        String out;
        serializeJson(doc, out);
        txChar->setValue(out.c_str());
        txChar->notify();
    }

    void parseIncomingJson(const String& payload) {
        JsonDocument doc;
        DeserializationError err = deserializeJson(doc, payload);
        if (err != DeserializationError::Ok) {
            Serial.printf("[BLE] JSON error (%s): %s\n", err.c_str(), payload.c_str());
            return;
        }
        const char* type = doc["t"] | "hud";

        if (strcmp(type, "hud") == 0 && hud) {
            // Speed, speed limit, cameras, road signs, GPS live & clock are owned strictly by GOFA BLE (0x2A60).
            // APK BLE UART only supplies Google Maps turn-by-turn navigation (when nav=1) & device settings.
            int navFlag = doc["nav"].is<int>() ? (int)doc["nav"] : -1;
            if (navFlag == 0) {
                bool hadApkNav = (hud->lastApkNavMs > 0);
                hud->lastApkNavMs = 0;
                if (hadApkNav) {
                    hud->maneuver = 0;
                    hud->distValue = 0;
                    hud->distUnit = "m";
                    hud->distText = "";
                    hud->distProgress = 0.0f;
                    hud->street = "";
                    hud->streetVn = "";
                    hud->eta = "--:--";
                    hud->remain = "--";
                    hud->miniPathCount = 0;
                    hud->miniPathSplit = 0;
                    hud->miniPathSeq++;
                    hud->miniPathZCount = 0;
                    hud->miniPathZSplit = 0;
                    hud->miniPathZSeq++;
                    Serial.println("[NAV] APK nav=0 -> GOFA takeover");
                }
            } else {
                bool acceptNav = (navFlag == 1);
                if (navFlag == -1) {
                    // Legacy APK without explicit nav key: ignore idle placeholder packets
                    int mLegacy = doc["m"].is<int>() ? (int)doc["m"] : 0;
                    int dLegacy = doc["d"].is<int>() ? (int)doc["d"] : 0;
                    String stLegacy = doc["st"].is<const char*>() ? doc["st"].as<String>() : "";
                    String svLegacy = doc["sv"].is<const char*>() ? doc["sv"].as<String>() : "";
                    if (mLegacy != 0 || dLegacy > 0 || svLegacy.length() > 0 ||
                        (stLegacy.length() > 0 && stLegacy != "Chua chon diem den")) {
                        acceptNav = true;
                    }
                }
                if (acceptNav) {
                    bool wasApkNav = (hud->lastApkNavMs > 0);
                    if (doc["m"].is<int>()) {
                        hud->maneuver = constrain((int)doc["m"], 0, 9);
                    }
                    if (doc["d"].is<int>()) {
                        hud->distValue = max(0, (int)doc["d"]);
                    }
                    if (doc["du"].is<const char*>()) hud->distUnit = doc["du"].as<String>();
                    if (doc["dt"].is<const char*>()) {
                        hud->distText = doc["dt"].as<String>();
                    } else if (doc["d"].is<int>()) {
                        hud->distText = "";
                    }
                    if (doc["dp"].is<float>() || doc["dp"].is<int>()) hud->distProgress = doc["dp"];
                    if (doc["h"].is<float>() || doc["h"].is<int>())   hud->headingDeg = doc["h"];
                    if (doc["b"].is<float>() || doc["b"].is<int>())   hud->bearingDeg = doc["b"];
                    if (doc["st"].is<const char*>()) hud->street = doc["st"].as<String>();
                    if (doc["sv"].is<const char*>()) hud->streetVn = doc["sv"].as<String>();
                    if (doc["eta"].is<const char*>()) hud->eta = doc["eta"].as<String>();
                    if (doc["rm"].is<const char*>()) hud->remain = doc["rm"].as<String>();
                    hud->lastApkNavMs = millis();
                    if (!wasApkNav) {
                        Serial.printf("[NAV] APK nav=1 m=%u d=%ld%s st=%s\n",
                                      (unsigned)hud->maneuver,
                                      (long)hud->distValue,
                                      hud->distUnit.c_str(),
                                      hud->streetVn.length() > 0 ? hud->streetVn.c_str() : hud->street.c_str());
                    }
                }
            }
            if (doc["cl"].is<const char*>() && !hud->gofaConnected &&
                (hud->clockText == "--:--" || hud->clockText == "00:00" || hud->clockText.length() == 0)) {
                hud->clockText = doc["cl"].as<String>();
            }

            bool cfgDirty = false;
            if (doc["th"].is<int>() && settings->theme != (uint8_t)constrain((int)doc["th"], 0, 3)) {
                settings->theme = (uint8_t)constrain((int)doc["th"], 0, 3); cfgDirty = true;
            }
            if (doc["br"].is<int>() && settings->brightness != (uint8_t)constrain((int)doc["br"], 10, 100)) {
                settings->brightness = (uint8_t)constrain((int)doc["br"], 10, 100); cfgDirty = true;
            }
            if (doc["rt"].is<int>() && settings->rotation != (uint8_t)constrain((int)doc["rt"], 0, 3)) {
                settings->rotation = (uint8_t)constrain((int)doc["rt"], 0, 3); cfgDirty = true;
            }
            if (doc["ad"].is<int>()) {
                bool ad = ((int)doc["ad"] == 1);
                if (settings->autoDim != ad) { settings->autoDim = ad; cfgDirty = true; }
            }
            if (doc["ui"].is<int>()) {
                uint8_t u = (uint8_t)constrain((int)doc["ui"], 0, 2);
                if (settings->uiStyle != u) { settings->uiStyle = u; cfgDirty = true; }
            }
            if (doc["vm"].is<int>()) {
                bool vm = ((int)doc["vm"] == 1);
                if (settings->voiceMuted != vm) { settings->voiceMuted = vm; cfgDirty = true; }
            }
            if (doc["tc"].is<int>()) {
                bool tc = ((int)doc["tc"] == 1);
                if (settings->touchEnabled != tc) { settings->touchEnabled = tc; cfgDirty = true; }
            }
            if (doc["rb"].is<int>()) {
                uint8_t rb = (uint8_t)constrain((int)doc["rb"], 0, 2);
                if (settings->repinavBg != rb) { settings->repinavBg = rb; cfgDirty = true; }
            }
            if (doc["vh"].is<int>()) {
                uint8_t vh = (uint8_t)constrain((int)doc["vh"], 0, 1);
                if (settings->vehicleMode != vh) {
                    settings->vehicleMode = vh;
                    hud->vehicleMode = vh;
                    hud->speedLimit = HudData::applyVehicleSpeedLimit(hud->rawSpeedLimit, vh);
                    cfgDirty = true;
                }
            }
            if (cfgDirty && onSettingsChanged) onSettingsChanged();
        } else if (strcmp(type, "cfg") == 0 && settings) {
            if (doc["th"].is<int>()) settings->theme = (uint8_t)constrain((int)doc["th"], 0, 3);
            if (doc["br"].is<int>()) settings->brightness = (uint8_t)constrain((int)doc["br"], 10, 100);
            if (doc["rt"].is<int>()) settings->rotation = (uint8_t)constrain((int)doc["rt"], 0, 3);
            if (doc["ad"].is<int>()) settings->autoDim = ((int)doc["ad"] == 1);
            if (doc["ui"].is<int>()) {
                settings->uiStyle = (uint8_t)constrain((int)doc["ui"], 0, 2);
                if (onScreenRequest) onScreenRequest("hud");
            }
            if (doc["vm"].is<int>()) settings->voiceMuted = ((int)doc["vm"] == 1);
            if (doc["tc"].is<int>()) settings->touchEnabled = ((int)doc["tc"] == 1);
            if (doc["rb"].is<int>()) settings->repinavBg = (uint8_t)constrain((int)doc["rb"], 0, 2);
            if (doc["vh"].is<int>() && hud) {
                uint8_t vh = (uint8_t)constrain((int)doc["vh"], 0, 1);
                settings->vehicleMode = vh;
                hud->vehicleMode = vh;
                hud->speedLimit = HudData::applyVehicleSpeedLimit(hud->rawSpeedLimit, vh);
            }
            if (onSettingsChanged) onSettingsChanged();
            needNotifyAck = true;
        } else if (strcmp(type, "ota_begin") == 0) {
            size_t sz = doc["sz"] | 0;
            if (sz < 50000 || sz > 1966080) {
                notifyOta("err", 0, 0, "Invalid firmware size");
                return;
            }
            if (otaInProgress) {
                Update.abort();
            }
            resetOtaRing();
            otaFinishedOk = false;
            otaTotalSize = sz;
            otaFlashedSize = 0;
            otaLastNotifyBytes = 0;
            otaProgressPct = 0;
            otaStatusText = "Preparing flash...";
            if (!Update.begin(sz, U_FLASH)) {
                otaInProgress = false;
                otaStatusText = "No OTA slot. Flash 0x0 bin once!";
                notifyOta("err", 0, 0, otaStatusText.c_str());
                return;
            }
            otaInProgress = true;
            otaStatusText = "Receiving firmware...";
            notifyOta("ready", 0, 0);
        } else if (strcmp(type, "ota_end") == 0) {
            if (!otaInProgress) return;
            flushOtaBuffer();
            if (!otaInProgress) return;
            if (otaTotalSize > 0 && otaFlashedSize != otaTotalSize) {
                abortOta("Size mismatch");
                return;
            }
            otaStatusText = "Verifying image...";
            if (Update.end(true)) {
                otaInProgress = false;
                otaFinishedOk = true;
                otaProgressPct = 100;
                otaStatusText = "Update complete! Rebooting...";
                notifyOta("ok", 100, otaFlashedSize);
                otaRebootAtMs = millis() + 900UL;
            } else {
                abortOta("Verify failed");
            }
        } else if (strcmp(type, "ota_abort") == 0) {
            abortOta("Cancelled");
        } else if (strcmp(type, "ap_ota") == 0) {
            if (bleConnected && txChar) {
                txChar->setValue("{\"t\":\"ap\",\"st\":\"rebooting\",\"ssid\":\"CYD-HUD-OTA\",\"pw\":\"12345678\",\"ip\":\"192.168.4.1\"}");
                txChar->notify();
            }
            Serial.println("[AP-OTA] Switching to dedicated Wi-Fi AP OTA mode...");
            requestApOta = true;
            apOtaRebootAtMs = millis() + 350UL;
        } else if (strcmp(type, "reboot") == 0) {
            if (bleConnected && txChar) {
                txChar->setValue("{\"t\":\"ack\",\"rb_ok\":1}");
                txChar->notify();
            }
            Serial.println("[BLE] Reboot requested from app...");
            requestReboot = true;
            rebootAtMs = millis() + 250UL;
        } else if (strcmp(type, "gofa_cfg") == 0) {
            if (doc["px"].is<const char*>()) {
                String px = doc["px"].as<String>();
                if (gofaBle.savePrefix(px)) {
                    Serial.printf("[GOFA-HUD] Saved prefix=%s (reboot to re-advertise)\n", gofaBle.uuidPrefix.c_str());
                    needNotifyAck = true;
                } else {
                    Serial.printf("[GOFA-HUD] Invalid prefix: %s\n", px.c_str());
                }
            }
        } else if (strcmp(type, "sim") == 0 && hud) {
            bool on = doc["on"].is<int>() ? ((int)doc["on"] == 1) : true;
            if (!on) {
                hud->simMode = false;
                hud->leftCamCount = 0;
                hud->rightSignCount = 0;
                for (int i = 0; i < HudData::MAX_LEFT_CAMS; i++) {
                    hud->leftCamIcons[i] = -1;
                    hud->leftCamDists[i] = 0;
                }
                for (int i = 0; i < HudData::MAX_RIGHT_SIGNS; i++) {
                    hud->rightSignIcons[i] = -1;
                    hud->rightSignDists[i] = 0;
                }
                hud->camIcon = -1;
                hud->cameraAlert = SIGN_NONE;
                hud->cameraDist = 0;
                hud->signIcon = -1;
                hud->roadSign = SIGN_NONE;
                hud->signDist = 0;
                hud->speed = 0.0f;
                Serial.println("[SIM] OFF -> GOFA live resumed");
            } else {
                hud->simMode = true;
                if (doc["s"].is<int>() || doc["s"].is<float>()) {
                    hud->speed = (float)constrain((int)doc["s"], 0, 299);
                }
                if (doc["sl"].is<int>()) {
                    hud->speedLimit = (uint16_t)constrain((int)doc["sl"], 0, 200);
                }
                if (doc["rs"].is<JsonArray>()) {
                    JsonArray rs = doc["rs"].as<JsonArray>();
                    JsonArray rd = doc["rd"].as<JsonArray>();
                    hud->rightSignCount = 0;
                    for (int i = 0; i < HudData::MAX_RIGHT_SIGNS; i++) {
                        hud->rightSignIcons[i] = -1;
                        hud->rightSignDists[i] = 0;
                    }
                    int idx = 0;
                    for (JsonVariant v : rs) {
                        if (idx >= HudData::MAX_RIGHT_SIGNS) break;
                        int id = v.as<int>();
                        if (id >= 0 && id < 27) {
                            hud->rightSignIcons[idx] = (int8_t)id;
                            hud->rightSignDists[idx] = (!rd.isNull() && idx < (int)rd.size()) ? max(0, rd[idx].as<int>()) : 0;
                            idx++;
                        }
                    }
                    hud->rightSignCount = (uint8_t)idx;
                    hud->signIcon = (idx > 0) ? hud->rightSignIcons[0] : -1;
                    hud->signDist = (idx > 0) ? hud->rightSignDists[0] : 0;
                    hud->roadSign = SIGN_NONE;
                }
                if (doc["lc"].is<JsonArray>()) {
                    JsonArray lc = doc["lc"].as<JsonArray>();
                    JsonArray ld = doc["ld"].as<JsonArray>();
                    hud->leftCamCount = 0;
                    for (int i = 0; i < HudData::MAX_LEFT_CAMS; i++) {
                        hud->leftCamIcons[i] = -1;
                        hud->leftCamDists[i] = 0;
                    }
                    int idx = 0;
                    for (JsonVariant v : lc) {
                        if (idx >= HudData::MAX_LEFT_CAMS) break;
                        int id = v.as<int>();
                        if (id >= 0 && id < 27) {
                            hud->leftCamIcons[idx] = (int8_t)id;
                            hud->leftCamDists[idx] = (!ld.isNull() && idx < (int)ld.size()) ? max(0, ld[idx].as<int>()) : 0;
                            idx++;
                        }
                    }
                    hud->leftCamCount = (uint8_t)idx;
                    hud->camIcon = (idx > 0) ? hud->leftCamIcons[0] : -1;
                    hud->cameraDist = (idx > 0) ? hud->leftCamDists[0] : 0;
                    hud->cameraAlert = (idx > 0) ? ((hud->leftCamIcons[0] == 25) ? SIGN_RED_LIGHT_CAM : SIGN_SPEED_CAM) : SIGN_NONE;
                }
                Serial.printf("[SIM] ON spd=%.0f lim=%u rs=%u lc=%u\n",
                              hud->speed, (unsigned)hud->speedLimit,
                              (unsigned)hud->rightSignCount, (unsigned)hud->leftCamCount);
            }
        } else if (strcmp(type, "mpath") == 0 && hud) {
            JsonArray p = doc["p"].as<JsonArray>();
            uint8_t n = 0;
            int8_t newX[HudData::MAX_MINI_PATH_PTS] = {0};
            int8_t newY[HudData::MAX_MINI_PATH_PTS] = {0};
            if (!p.isNull()) {
                int pairs = min((int)(p.size() / 2), HudData::MAX_MINI_PATH_PTS);
                for (int i = 0; i < pairs; i++) {
                    newX[i] = (int8_t)constrain(p[i * 2].as<int>(), -44, 44);
                    newY[i] = (int8_t)constrain(p[i * 2 + 1].as<int>(), -44, 44);
                    n++;
                }
            }
            int splitIdx = doc["si"] | -1;
            if (splitIdx < 0) {
                splitIdx = 0;
                for (uint8_t i = 0; i < n; i++) {
                    if (newX[i] == 0 && newY[i] == 0) {
                        splitIdx = i;
                        break;
                    }
                }
            }
            if (splitIdx >= (int)n) splitIdx = (n > 0) ? (int)(n - 1) : 0;
            bool changed = (n != hud->miniPathCount) || ((uint8_t)splitIdx != hud->miniPathSplit);
            if (!changed) {
                for (uint8_t i = 0; i < n; i++) {
                    if (newX[i] != hud->miniPathX[i] || newY[i] != hud->miniPathY[i]) {
                        changed = true;
                        break;
                    }
                }
            }
            if (changed) {
                for (uint8_t i = 0; i < n; i++) {
                    hud->miniPathX[i] = newX[i];
                    hud->miniPathY[i] = newY[i];
                }
                hud->miniPathCount = n;
                hud->miniPathSplit = (uint8_t)splitIdx;
                hud->miniPathSeq++;
            }
            if (n >= 2) {
                hud->lastApkNavMs = millis();
            }
        } else if (strcmp(type, "mpathz") == 0 && hud) {
            JsonArray p = doc["p"].as<JsonArray>();
            float sc = doc["s"] | 3.0f;
            hud->miniPathZScale = constrain(sc, 1.0f, 200.0f);
            uint8_t n = 0;
            int8_t newX[HudData::MAX_MINI_PATH_PTS] = {0};
            int8_t newY[HudData::MAX_MINI_PATH_PTS] = {0};
            if (!p.isNull()) {
                int pairs = min((int)(p.size() / 2), HudData::MAX_MINI_PATH_PTS);
                for (int i = 0; i < pairs; i++) {
                    newX[i] = (int8_t)constrain(p[i * 2].as<int>(), -120, 120);
                    newY[i] = (int8_t)constrain(p[i * 2 + 1].as<int>(), -120, 120);
                    n++;
                }
            }
            int splitIdx = doc["si"] | -1;
            if (splitIdx < 0) {
                splitIdx = 0;
                for (uint8_t i = 0; i < n; i++) {
                    if (newX[i] == 0 && newY[i] == 0) { splitIdx = i; break; }
                }
            }
            if (splitIdx >= (int)n) splitIdx = (n > 0) ? (int)(n - 1) : 0;
            bool changed = (n != hud->miniPathZCount) || ((uint8_t)splitIdx != hud->miniPathZSplit);
            if (!changed) {
                for (uint8_t i = 0; i < n; i++) {
                    if (newX[i] != hud->miniPathZX[i] || newY[i] != hud->miniPathZY[i]) {
                        changed = true;
                        break;
                    }
                }
            }
            if (changed) {
                for (uint8_t i = 0; i < n; i++) {
                    hud->miniPathZX[i] = newX[i];
                    hud->miniPathZY[i] = newY[i];
                }
                hud->miniPathZCount = n;
                hud->miniPathZSplit = (uint8_t)splitIdx;
                hud->miniPathZSeq++;
            }
        } else if (strcmp(type, "mroad") == 0 && hud) {
            JsonArray r = doc["r"].as<JsonArray>();
            float sc = doc["s"] | 3.0f;
            hud->mapRoadScale = constrain(sc, 1.0f, 100.0f);
            uint8_t n = 0;
            if (!r.isNull()) {
                int segs = min((int)(r.size() / 5), HudData::MAX_MAP_ROADS);
                for (int i = 0; i < segs; i++) {
                    hud->mapRoads[i].x0 = (int8_t)constrain(r[i * 5 + 0].as<int>(), -120, 120);
                    hud->mapRoads[i].y0 = (int8_t)constrain(r[i * 5 + 1].as<int>(), -120, 120);
                    hud->mapRoads[i].x1 = (int8_t)constrain(r[i * 5 + 2].as<int>(), -120, 120);
                    hud->mapRoads[i].y1 = (int8_t)constrain(r[i * 5 + 3].as<int>(), -120, 120);
                    hud->mapRoads[i].cls = (uint8_t)constrain(r[i * 5 + 4].as<int>(), 0, 4);
                    n++;
                }
            }
            hud->mapRoadCount = n;
            hud->mapRoadSeq++;
        } else if (strcmp(type, "mlbl") == 0 && hud) {
            JsonArray l = doc["l"].as<JsonArray>();
            float sc = doc["s"] | 3.0f;
            hud->mapLabelScale = constrain(sc, 1.0f, 100.0f);
            uint8_t n = 0;
            if (!l.isNull()) {
                int cnt = min((int)l.size(), HudData::MAX_MAP_LABELS);
                for (int i = 0; i < cnt; i++) {
                    JsonArray item = l[i].as<JsonArray>();
                    if (item.isNull() || item.size() < 3) continue;
                    const char* rawName = item[2].as<const char*>();
                    if (!rawName || rawName[0] == '\0') continue;
                    hud->mapLabels[n].x = (int8_t)constrain(item[0].as<int>(), -120, 120);
                    hud->mapLabels[n].y = (int8_t)constrain(item[1].as<int>(), -120, 120);
                    // UTF-8 safe copy into char name[28]
                    size_t dst = 0, src = 0;
                    while (rawName[src] != '\0') {
                        uint8_t b = (uint8_t)rawName[src];
                        size_t clen = (b < 0x80) ? 1 : ((b & 0xE0) == 0xC0 ? 2 : ((b & 0xF0) == 0xE0 ? 3 : 4));
                        if (dst + clen >= sizeof(hud->mapLabels[n].name)) break;
                        for (size_t k = 0; k < clen && rawName[src + k] != '\0'; k++) {
                            hud->mapLabels[n].name[dst++] = rawName[src + k];
                        }
                        src += clen;
                    }
                    hud->mapLabels[n].name[dst] = '\0';
                    n++;
                }
            }
            hud->mapLabelCount = n;
            hud->mapLabelSeq++;
        } else if (strcmp(type, "pos") == 0 && hud) {
            if (doc["lat"].is<double>() || doc["lat"].is<float>()) hud->gpsLat = doc["lat"].as<double>();
            if (doc["lon"].is<double>() || doc["lon"].is<float>()) hud->gpsLon = doc["lon"].as<double>();
            if (doc["lat"].is<double>() || doc["lat"].is<float>()) hud->hasGpsPos = true;
            if (doc["hd"].is<float>() || doc["hd"].is<int>()) hud->headingDeg = doc["hd"].as<float>();
        } else if (strcmp(type, "scr") == 0 && onScreenRequest) {
            onScreenRequest(doc["p"] | "hud");
        } else if (strcmp(type, "ping") == 0) {
            needNotifyAck = true;
        }
    }

    void pollSerial() {
        while (Serial.available() > 0) {
            char c = (char)Serial.read();
            if (c == '\r') continue;
            if (c == '\n') {
                serialBuf.trim();
                if (serialBuf.startsWith("gofa_prefix ")) {
                    String px = serialBuf.substring(12);
                    if (gofaBle.savePrefix(px)) {
                        Serial.printf("[GOFA-HUD] Prefix updated to %s — rebooting...\n", gofaBle.uuidPrefix.c_str());
                        delay(200);
                        ESP.restart();
                    } else {
                        Serial.println("[GOFA-HUD] Invalid prefix! Use 23 chars: XXXXXXXX-XXXX-XXXX-XXXX");
                    }
                } else if (serialBuf == "gofa_info") {
                    Serial.printf("[BLE] activeClients=%u lastPeer=%s\n", activeClients, lastConnAddr);
                    gofaBle.printInfo();
                } else if (serialBuf == "ap_ota") {
                    Serial.println("[AP-OTA] Serial trigger — switching to Wi-Fi AP OTA mode...");
                    requestApOta = true;
                    apOtaRebootAtMs = millis() + 150UL;
                } else if (serialBuf == "touch off" && settings) {
                    settings->touchEnabled = false;
                    if (onSettingsChanged) onSettingsChanged();
                    needNotifyAck = true;
                    Serial.println("[TOUCH] Screen touch DISABLED");
                } else if (serialBuf == "touch on" && settings) {
                    settings->touchEnabled = true;
                    if (onSettingsChanged) onSettingsChanged();
                    needNotifyAck = true;
                    Serial.println("[TOUCH] Screen touch ENABLED");
                } else if (serialBuf.startsWith("repinav_bg ") && settings) {
                    int m = constrain(serialBuf.substring(11).toInt(), 0, 2);
                    settings->repinavBg = (uint8_t)m;
                    if (onSettingsChanged) onSettingsChanged();
                    needNotifyAck = true;
                    Serial.printf("[REPINAV] bgMode=%d\n", m);
                }
                serialBuf = "";
            } else if (serialBuf.length() < 80) {
                serialBuf += c;
            }
        }
    }

    void tick() {
        pollSerial();
        drainDiagEvents();
        if (logConnectPending) {
            logConnectPending = false;
            Serial.printf("[BLE] CONNECT peer=%s active=%u\n", lastConnAddr, activeClients);
        }
        if (logDisconnectPending) {
            logDisconnectPending = false;
            Serial.printf("[BLE] DISCONNECT active=%u\n", activeClients);
        }
        gofaBle.tick();

        // Apply zero-alloc binary map frames on Core 1 before JSON queue
        if (binRoadPending && hud) {
            uint8_t local[4 + HudData::MAX_MAP_ROADS * 5];
            uint8_t blen = 0;
            portENTER_CRITICAL(&binMux);
            if (binRoadPending) {
                blen = binRoadLen;
                memcpy(local, binRoadBuf, blen);
                binRoadPending = false;
            }
            portEXIT_CRITICAL(&binMux);
            if (blen >= 4) {
                float sc = constrain((float)local[2], 1.0f, 100.0f);
                uint8_t cnt = min<uint8_t>(local[3], HudData::MAX_MAP_ROADS);
                uint8_t avail = (blen >= 4) ? (uint8_t)((blen - 4) / 5) : 0;
                uint8_t n = min(cnt, avail);
                hud->mapRoadScale = sc;
                for (uint8_t i = 0; i < n; i++) {
                    size_t off = 4 + (size_t)i * 5;
                    hud->mapRoads[i].x0 = (int8_t)constrain((int)(int8_t)local[off + 0], -120, 120);
                    hud->mapRoads[i].y0 = (int8_t)constrain((int)(int8_t)local[off + 1], -120, 120);
                    hud->mapRoads[i].x1 = (int8_t)constrain((int)(int8_t)local[off + 2], -120, 120);
                    hud->mapRoads[i].y1 = (int8_t)constrain((int)(int8_t)local[off + 3], -120, 120);
                    hud->mapRoads[i].cls = (uint8_t)constrain((int)local[off + 4], 0, 4);
                }
                hud->mapRoadCount = n;
                hud->mapRoadSeq++;
            }
        }
        if (binPathZPending && hud) {
            uint8_t local[5 + HudData::MAX_MINI_PATH_PTS * 2];
            uint8_t blen = 0;
            portENTER_CRITICAL(&binMux);
            if (binPathZPending) {
                blen = binPathZLen;
                memcpy(local, binPathZBuf, blen);
                binPathZPending = false;
            }
            portEXIT_CRITICAL(&binMux);
            if (blen >= 5) {
                float sc = constrain((float)local[2], 1.0f, 200.0f);
                uint8_t cnt = min<uint8_t>(local[3], HudData::MAX_MINI_PATH_PTS);
                uint8_t avail = (uint8_t)((blen - 5) / 2);
                uint8_t n = min(cnt, avail);
                uint8_t splitIdx = (n > 0) ? min<uint8_t>(local[4], (uint8_t)(n - 1)) : 0;
                hud->miniPathZScale = sc;
                bool changed = (n != hud->miniPathZCount) || (splitIdx != hud->miniPathZSplit);
                if (!changed) {
                    for (uint8_t i = 0; i < n; i++) {
                        int8_t nx = (int8_t)constrain((int)(int8_t)local[5 + i * 2], -120, 120);
                        int8_t ny = (int8_t)constrain((int)(int8_t)local[5 + i * 2 + 1], -120, 120);
                        if (nx != hud->miniPathZX[i] || ny != hud->miniPathZY[i]) {
                            changed = true;
                            break;
                        }
                    }
                }
                if (changed) {
                    for (uint8_t i = 0; i < n; i++) {
                        hud->miniPathZX[i] = (int8_t)constrain((int)(int8_t)local[5 + i * 2], -120, 120);
                        hud->miniPathZY[i] = (int8_t)constrain((int)(int8_t)local[5 + i * 2 + 1], -120, 120);
                    }
                    hud->miniPathZCount = n;
                    hud->miniPathZSplit = splitIdx;
                    hud->miniPathZSeq++;
                }
                if (n >= 2) {
                    hud->lastApkNavMs = millis();
                }
            }
        }

        String msg;
        int processed = 0;
        while (processed < 4 && dequeueBleJson(msg)) {
            parseIncomingJson(msg);
            processed++;
        }

        if (otaOverflow) {
            abortOta(bleConnected ? "Buffer overflow" : "BLE disconnected");
        } else if (otaInProgress) {
            flushOtaBuffer();
        }

        if (otaFinishedOk && otaRebootAtMs > 0 && millis() >= otaRebootAtMs) {
            ESP.restart();
        }

        if (needRestartAdv && millis() >= advRestartAtMs) {
            needRestartAdv = false;
            if (settings && settings->bleEnabled && activeClients < 2 && !otaInProgress) {
                BLEDevice::startAdvertising();
            }
        }

        if (!otaInProgress && !otaFinishedOk && needNotifyAck && bleConnected) {
            needNotifyAck = false;
            notifyStatus();
        }

        // Gentle 12s heartbeat while connected so Android knows firmware is alive
        if (!otaInProgress && !otaFinishedOk && bleConnected && millis() - lastHeartbeatMs > 12000UL) {
            lastHeartbeatMs = millis();
            notifyStatus();
        }
    }
};
