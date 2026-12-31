// ============================================================================
// gofa_hud_ble.h — GOFA HUD Platform BLE GATT Receiver & Protobuf Decoder
// Spec: https://hud.platform.gofa.vn/docs
//   - Device Information Service (0x180A): 0x2A26, 0x2A27, 0x2A24, 0x2A3F
//   - GOFA Data Service (0x2A60): 0x3030..0x3033, 0x3038, 0x3039 (WRITE)
//   - Advertising Service UUID (128-bit, first element): <PREFIX>-<MAC12>
//   - Thread-safe 6-slot raw packet queue (zero Serial/String work in BLE CB)
//   - Logs full raw hex + wire-decoded protobuf fields to Serial & BLE TX
// ============================================================================
#pragma once
#include <Arduino.h>
#include <Preferences.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <BLEUUID.h>
#include "hud_ui.h"

#define GOFA_DEFAULT_UUID_PREFIX "00002A60-0000-1000-8000"

#define GOFA_DIS_SERVICE_UUID    ((uint16_t)0x180A)
#define GOFA_DIS_FW_UUID         ((uint16_t)0x2A26)
#define GOFA_DIS_HW_UUID         ((uint16_t)0x2A27)
#define GOFA_DIS_MODEL_UUID      ((uint16_t)0x2A24)
#define GOFA_DIS_ERR_UUID        ((uint16_t)0x2A3F)

#define GOFA_SERVICE_UUID        ((uint16_t)0x2A60)
#define GOFA_CHAR_SIGNS_UUID     ((uint16_t)0x3030)
#define GOFA_CHAR_SPEED_UUID     ((uint16_t)0x3031)
#define GOFA_CHAR_AUDIO_UUID     ((uint16_t)0x3032)
#define GOFA_CHAR_OVER_UUID      ((uint16_t)0x3033)
#define GOFA_CHAR_NAV_UUID       ((uint16_t)0x3038)
#define GOFA_CHAR_TIME_UUID      ((uint16_t)0x3039)

#define GOFA_FW_VER_STR          "G1.1.2"
#define GOFA_HW_VER_STR          "CYD-REV1"
#define GOFA_MODEL_STR           "CYD-HUD"

class GofaHudBle {
public:
    static constexpr int QUEUE_SIZE = 6;
    static constexpr size_t MAX_PKT_LEN = 160;

    struct RawPacket {
        uint16_t charUuid;
        uint8_t  len;
        uint8_t  data[MAX_PKT_LEN];
    };

    String uuidPrefix = GOFA_DEFAULT_UUID_PREFIX;
    String macHex12 = "";
    String advUuid128 = "";
    String lastRxSummary = "";
    uint32_t rxCount = 0;
    volatile uint32_t writeCbCount = 0;
    volatile uint16_t lastWriteUuid = 0;
    volatile uint8_t disReadMask = 0;
    volatile uint8_t disReadPending = 0;
    volatile uint32_t disReadTotal = 0;
    uint16_t trackedHandles[10] = {0};

    bool isGofaHandle(uint16_t h) const {
        if (h == 0) return false;
        for (int i = 0; i < 10; i++) {
            if (trackedHandles[i] == h) return true;
        }
        return false;
    }

    // Last decoded GOFA sign IDs (so speed limit & signs stay consistent)
    uint32_t lastPos1 = 0;
    uint32_t lastPos2 = 0;
    uint32_t lastDist2 = 0;
    uint32_t lastPos3 = 0;
    uint32_t lastDist3 = 0;

    HudData* hud = nullptr;
    void (*onRawForward)(uint16_t charUuid, uint8_t len, const char* hexStr) = nullptr;

    portMUX_TYPE qMux = portMUX_INITIALIZER_UNLOCKED;
    RawPacket queue[QUEUE_SIZE];
    volatile int qHead = 0;
    volatile int qTail = 0;

    static bool isValidPrefix(const String& px) {
        if (px.length() != 23) return false;
        // Format: XXXXXXXX-XXXX-XXXX-XXXX
        for (int i = 0; i < 23; i++) {
            char c = px[i];
            if (i == 8 || i == 13 || i == 18) {
                if (c != '-') return false;
            } else {
                bool isHex = (c >= '0' && c <= '9') ||
                             (c >= 'a' && c <= 'f') ||
                             (c >= 'A' && c <= 'F');
                if (!isHex) return false;
            }
        }
        return true;
    }

    void loadPrefix() {
        Preferences p;
        p.begin("gofa_hud", true);
        String saved = p.getString("prefix", GOFA_DEFAULT_UUID_PREFIX);
        p.end();
        saved.trim();
        saved.toUpperCase();
        uuidPrefix = isValidPrefix(saved) ? saved : String(GOFA_DEFAULT_UUID_PREFIX);
    }

    bool savePrefix(const String& newPrefix) {
        String clean = newPrefix;
        clean.trim();
        clean.toUpperCase();
        if (!isValidPrefix(clean)) return false;
        uuidPrefix = clean;
        Preferences p;
        p.begin("gofa_hud", false);
        p.putString("prefix", uuidPrefix);
        p.end();
        if (macHex12.length() == 12) {
            advUuid128 = uuidPrefix + "-" + macHex12;
        }
        return true;
    }

    void enqueue(uint16_t charUuid, const uint8_t* ptr, size_t len) {
        size_t copyLen = (len > MAX_PKT_LEN) ? MAX_PKT_LEN : len;
        if (copyLen > 0 && !ptr) return;
        portENTER_CRITICAL(&qMux);
        int next = (qHead + 1) % QUEUE_SIZE;
        if (next == qTail) {
            qTail = (qTail + 1) % QUEUE_SIZE; // drop oldest
        }
        queue[qHead].charUuid = charUuid;
        queue[qHead].len = (uint8_t)copyLen;
        if (copyLen > 0) {
            memcpy(queue[qHead].data, ptr, copyLen);
        }
        qHead = next;
        portEXIT_CRITICAL(&qMux);
    }

    bool dequeue(RawPacket& out) {
        bool ok = false;
        portENTER_CRITICAL(&qMux);
        if (qTail != qHead) {
            out = queue[qTail];
            qTail = (qTail + 1) % QUEUE_SIZE;
            ok = true;
        }
        portEXIT_CRITICAL(&qMux);
        return ok;
    }

    class ReadCb : public BLECharacteristicCallbacks {
        GofaHudBle* owner;
        uint8_t flagBit;
    public:
        ReadCb(GofaHudBle* o, uint8_t b) : owner(o), flagBit(b) {}
        void onRead(BLECharacteristic* pChar) override {
            owner->disReadMask = owner->disReadMask | flagBit;
            owner->disReadPending = owner->disReadPending | flagBit;
            owner->disReadTotal = owner->disReadTotal + 1;
        }
    };

    class WriteCb : public BLECharacteristicCallbacks {
        GofaHudBle* owner;
        uint16_t uuid16;
    public:
        WriteCb(GofaHudBle* o, uint16_t u) : owner(o), uuid16(u) {}
        void onWrite(BLECharacteristic* pChar) override {
            owner->writeCbCount = owner->writeCbCount + 1;
            owner->lastWriteUuid = uuid16;
            std::string raw = pChar->getValue();
            // 0-byte writes are valid proto3 all-default messages (e.g. speed = 0 on 0x3031)
            owner->enqueue(
                uuid16,
                raw.empty() ? nullptr : reinterpret_cast<const uint8_t*>(raw.data()),
                raw.size()
            );
        }
    };

    String setupServices(
        BLEServer* server,
        HudData* hudRef,
        void (*rawCb)(uint16_t, uint8_t, const char*)
    ) {
        hud = hudRef;
        onRawForward = rawCb;
        loadPrefix();

        // Build MAC12 from actual BLE advertising address (uppercase, no colons)
        std::string addrStr = BLEDevice::getAddress().toString();
        macHex12 = "";
        for (size_t i = 0; i < addrStr.size(); i++) {
            char c = addrStr[i];
            if (c != ':') {
                macHex12 += (char)toupper((unsigned char)c);
            }
        }
        advUuid128 = uuidPrefix + "-" + macHex12;

        // 1) Device Information Service (0x180A)
        BLEService* dis = server->createService(BLEUUID(GOFA_DIS_SERVICE_UUID));
        BLECharacteristic* fwChar = dis->createCharacteristic(
            BLEUUID(GOFA_DIS_FW_UUID), BLECharacteristic::PROPERTY_READ
        );
        fwChar->setValue(GOFA_FW_VER_STR);
        fwChar->setCallbacks(new ReadCb(this, 0x01));

        BLECharacteristic* hwChar = dis->createCharacteristic(
            BLEUUID(GOFA_DIS_HW_UUID), BLECharacteristic::PROPERTY_READ
        );
        hwChar->setValue(GOFA_HW_VER_STR);
        hwChar->setCallbacks(new ReadCb(this, 0x02));

        BLECharacteristic* mdlChar = dis->createCharacteristic(
            BLEUUID(GOFA_DIS_MODEL_UUID), BLECharacteristic::PROPERTY_READ
        );
        mdlChar->setValue(GOFA_MODEL_STR);
        mdlChar->setCallbacks(new ReadCb(this, 0x04));

        BLECharacteristic* errChar = dis->createCharacteristic(
            BLEUUID(GOFA_DIS_ERR_UUID), BLECharacteristic::PROPERTY_READ
        );
        uint8_t errVal = 0x00;
        errChar->setValue(&errVal, 1);
        errChar->setCallbacks(new ReadCb(this, 0x08));
        dis->start();
        trackedHandles[0] = fwChar->getHandle();
        trackedHandles[1] = hwChar->getHandle();
        trackedHandles[2] = mdlChar->getHandle();
        trackedHandles[3] = errChar->getHandle();
        Serial.printf("[GOFA-HUD] DIS hdl   : 2A26=%u 2A27=%u 2A24=%u 2A3F=%u\n",
                      trackedHandles[0], trackedHandles[1],
                      trackedHandles[2], trackedHandles[3]);

        // 2) GOFA Data Service (0x2A60) — WRITE with ATT response per GOFA docs
        BLEService* gofa = server->createService(BLEUUID(GOFA_SERVICE_UUID), (uint32_t)20);
        const uint16_t writeChars[] = {
            GOFA_CHAR_SIGNS_UUID,
            GOFA_CHAR_SPEED_UUID,
            GOFA_CHAR_AUDIO_UUID,
            GOFA_CHAR_OVER_UUID,
            GOFA_CHAR_NAV_UUID,
            GOFA_CHAR_TIME_UUID
        };
        uint16_t gofaHandles[6] = {0};
        for (size_t i = 0; i < 6; i++) {
            uint16_t u = writeChars[i];
            BLECharacteristic* c = gofa->createCharacteristic(
                BLEUUID(u),
                BLECharacteristic::PROPERTY_WRITE
            );
            c->setCallbacks(new WriteCb(this, u));
            gofaHandles[i] = c->getHandle();
            trackedHandles[4 + i] = gofaHandles[i];
        }
        gofa->start();
        Serial.printf("[GOFA-HUD] DATA hdl  : 3030=%u 3031=%u 3032=%u 3033=%u 3038=%u 3039=%u\n",
                      gofaHandles[0], gofaHandles[1], gofaHandles[2],
                      gofaHandles[3], gofaHandles[4], gofaHandles[5]);

        printInfo();
        return advUuid128;
    }

    void printInfo() {
        Serial.println("[GOFA-HUD] Ready!");
        Serial.printf("[GOFA-HUD] BLE MAC   : %s\n", BLEDevice::getAddress().toString().c_str());
        Serial.printf("[GOFA-HUD] Prefix    : %s\n", uuidPrefix.c_str());
        Serial.printf("[GOFA-HUD] Adv UUID  : %s\n", advUuid128.c_str());
        Serial.printf("[GOFA-HUD] DIS reads : %lu (mask=0x%02X)\n",
                      (unsigned long)disReadTotal, disReadMask);
        Serial.printf("[GOFA-HUD] Write CBs : %lu (last=0x%04X), RX=%lu\n",
                      (unsigned long)writeCbCount, lastWriteUuid, (unsigned long)rxCount);
    }

    // ---- Protobuf wire-format helpers ----
    static bool readVarint(const uint8_t* buf, size_t len, size_t& pos, uint64_t& out) {
        out = 0;
        uint8_t shift = 0;
        while (pos < len && shift < 64) {
            uint8_t b = buf[pos++];
            out |= (uint64_t)(b & 0x7F) << shift;
            if ((b & 0x80) == 0) return true;
            shift += 7;
        }
        return false;
    }

    static String toHex(const uint8_t* buf, size_t len, size_t maxBytes = 64) {
        static const char HEXC[] = "0123456789ABCDEF";
        size_t n = (len > maxBytes) ? maxBytes : len;
        String s;
        s.reserve(n * 2);
        for (size_t i = 0; i < n; i++) {
            s += HEXC[(buf[i] >> 4) & 0x0F];
            s += HEXC[buf[i] & 0x0F];
        }
        return s;
    }

    static String copyUtf8(const uint8_t* buf, size_t len) {
        size_t n = (len > 64) ? 64 : len;
        // Avoid slicing in the middle of a multi-byte UTF-8 sequence
        while (n > 0 && n < len && (buf[n] & 0xC0) == 0x80) {
            n--;
        }
        String s;
        s.reserve(n);
        for (size_t i = 0; i < n; i++) {
            s += (char)buf[i];
        }
        return s;
    }

    // Maps GOFA docs sign IDs (3..36) -> speed limit (km/h) or 0
    static uint16_t speedLimitFromGofaId(uint32_t id) {
        switch (id) {
            case 3:  return 30;
            case 4:  return 40;
            case 5:  return 50;
            case 6:  return 60;
            case 7:  return 70;
            case 8:  return 80;
            case 9:  return 90;
            case 10: return 100;
            case 11: return 120;
            default: return 0;
        }
    }

    // Maps GOFA docs sign IDs -> gofa_icons.h index (-1 if unsupported)
    static int8_t iconIdxFromGofaId(uint32_t id) {
        switch (id) {
            case 3:  return 0;  // speed_30
            case 4:  return 1;  // speed_40
            case 5:  return 2;  // speed_50
            case 6:  return 3;  // speed_60
            case 7:  return 4;  // speed_70
            case 8:  return 5;  // speed_80
            case 9:  return 6;  // speed_90
            case 10: return 7;  // speed_100
            case 11: return 8;  // speed_120
            case 14: return 9;  // no_overtaking
            case 15: return 10; // end_no_overtaking
            case 12: return 11; // urban_start
            case 13: return 12; // urban_end
            case 21: return 17; // no_left
            case 22: return 18; // no_right
            case 25: return 19; // no_uturn_left
            case 26: return 20; // no_uturn_right
            case 23: return 21; // no_left_uturn
            case 24: return 22; // no_right_uturn
            case 32: return 23; // cam
            case 33: return 24; // cam_speed
            case 34: return 25; // cam_redlight
            case 36: return 26; // cam_ai
            default: return -1;
        }
    }

    static bool isGofaCameraId(uint32_t id) {
        return id == 32 || id == 33 || id == 34 || id == 36;
    }

    static uint8_t roadSignCodeFromGofaId(uint32_t id) {
        switch (id) {
            case 12: return SIGN_RESIDENTIAL_IN;
            case 13: return SIGN_RESIDENTIAL_OUT;
            case 14: return SIGN_NO_OVERTAKE;
            case 15: return SIGN_END_NO_OVERTAKE;
            case 21:
            case 23: return SIGN_NO_LEFT_TURN;
            case 22:
            case 24: return SIGN_NO_RIGHT_TURN;
            case 25:
            case 26: return SIGN_NO_UTURN;
            case 32:
            case 33:
            case 36: return SIGN_SPEED_CAM;
            case 34: return SIGN_RED_LIGHT_CAM;
            default: return SIGN_NONE;
        }
    }

    // Maps GOFA NavigationManeuver (0..9) -> CYD hud_ui.h maneuver (0..9)
    static uint8_t maneuverFromGofa(uint32_t m) {
        switch (m) {
            case 0:  return 0; // unknown -> straight
            case 1:  return 0; // straight
            case 2:  return 7; // u-turn
            case 3:  return 2; // left
            case 4:  return 5; // right
            case 5:  return 1; // slight left
            case 6:  return 4; // slight right
            case 7:  return 3; // sharp left
            case 8:  return 6; // sharp right
            case 9:  return 8; // roundabout
            default: return 0;
        }
    }

    void pushLeftCam(int8_t icon, int32_t distM) {
        if (icon < 0) return;
        for (int i = 0; i < hud->leftCamCount; i++) {
            if (hud->leftCamIcons[i] == icon) {
                hud->leftCamDists[i] = distM;
                return;
            }
        }
        if (hud->leftCamCount < HudData::MAX_LEFT_CAMS) {
            int idx = hud->leftCamCount++;
            hud->leftCamIcons[idx] = icon;
            hud->leftCamDists[idx] = distM;
        }
    }

    void pushRightSign(int8_t icon, int32_t distM) {
        if (icon < 0) return;
        for (int i = 0; i < hud->rightSignCount; i++) {
            if (hud->rightSignIcons[i] == icon) {
                hud->rightSignDists[i] = distM;
                return;
            }
        }
        if (hud->rightSignCount < HudData::MAX_RIGHT_SIGNS) {
            int idx = hud->rightSignCount++;
            hud->rightSignIcons[idx] = icon;
            hud->rightSignDists[idx] = distM;
        }
    }

    void applySecondarySlot(uint32_t id, uint32_t distM, bool& gotCam, bool& gotSign) {
        if (id == 0) return;
        int8_t icon = iconIdxFromGofaId(id);
        uint8_t code = roadSignCodeFromGofaId(id);
        if (isGofaCameraId(id)) {
            pushLeftCam(icon, (int32_t)distM);
            if (!gotCam) {
                hud->camIcon = icon;
                hud->cameraAlert = code;
                hud->cameraDist = (int32_t)distM;
                gotCam = true;
            }
        } else if (code != SIGN_NONE || icon >= 0) {
            pushRightSign(icon, (int32_t)distM);
            if (!gotSign) {
                hud->signIcon = icon;
                hud->roadSign = code;
                hud->signDist = (int32_t)distM;
                gotSign = true;
            }
        }
    }

    void processPacket(const RawPacket& pkt) {
        rxCount++;
        String hexFull = toHex(pkt.data, pkt.len, MAX_PKT_LEN);
        String fieldsLog = "";

        // Best-effort protobuf wire decode + log every field
        size_t pos = 0;
        uint32_t fVar[10] = {0};
        bool hasVar[10] = {false};
        String fStr[10];
        bool hasStr[10] = {false};
        uint32_t nestedTime[4] = {0};
        bool hasNestedTime = false;
        float firstFloat = -1.0f;

        while (pos < pkt.len) {
            uint64_t tag = 0;
            if (!readVarint(pkt.data, pkt.len, pos, tag)) break;
            uint32_t fn = (uint32_t)(tag >> 3);
            uint8_t wire = (uint8_t)(tag & 0x07);
            if (fn == 0) break;

            if (wire == 0) {
                uint64_t val = 0;
                if (!readVarint(pkt.data, pkt.len, pos, val)) break;
                if (fn < 10) { fVar[fn] = (uint32_t)val; hasVar[fn] = true; }
                fieldsLog += " f" + String(fn) + "=" + String((unsigned long)val);
            } else if (wire == 2) {
                uint64_t subLen = 0;
                if (!readVarint(pkt.data, pkt.len, pos, subLen)) break;
                if (pos + subLen > pkt.len) break;
                const uint8_t* sub = pkt.data + pos;
                pos += (size_t)subLen;

                // Parse nested ClockTime for 0x3039 field 1
                if (pkt.charUuid == GOFA_CHAR_TIME_UUID && fn == 1 && subLen >= 2) {
                    size_t sp = 0;
                    while (sp < subLen) {
                        uint64_t stag = 0, sval = 0;
                        if (!readVarint(sub, (size_t)subLen, sp, stag)) break;
                        uint32_t sfn = (uint32_t)(stag >> 3);
                        if ((stag & 0x07) == 0 && readVarint(sub, (size_t)subLen, sp, sval)) {
                            if (sfn < 4) nestedTime[sfn] = (uint32_t)sval;
                            hasNestedTime = true;
                        } else {
                            break;
                        }
                    }
                    fieldsLog += " f1={h=" + String(nestedTime[1]) + ",m=" + String(nestedTime[2]) + ",s=" + String(nestedTime[3]) + "}";
                } else {
                    String txt = copyUtf8(sub, (size_t)subLen);
                    if (fn < 10) { fStr[fn] = txt; hasStr[fn] = true; }
                    fieldsLog += " f" + String(fn) + "=\"" + txt + "\"";
                }
            } else if (wire == 5) {
                if (pos + 4 > pkt.len) break;
                float fv = 0.0f;
                memcpy(&fv, pkt.data + pos, 4);
                pos += 4;
                if (firstFloat < 0.0f) firstFloat = fv;
                fieldsLog += " f" + String(fn) + "_f=" + String(fv, 1);
            } else if (wire == 1) {
                if (pos + 8 > pkt.len) break;
                pos += 8;
                fieldsLog += " f" + String(fn) + "_64";
            } else {
                break;
            }
        }

        Serial.printf("[GOFA-HUD] RX 0x%04X len=%u hex=%s |%s\n",
                      pkt.charUuid, pkt.len, hexFull.c_str(), fieldsLog.c_str());

        lastRxSummary = String("0x") + String(pkt.charUuid, HEX) + " " + hexFull.substring(0, 32);

        if (onRawForward) {
            String fwdHex = (hexFull.length() > 80) ? hexFull.substring(0, 80) : hexFull;
            onRawForward(pkt.charUuid, pkt.len, fwdHex.c_str());
        }

        if (!hud) return;

        // Best-effort live UI update (matches doc field order; confirm once real hex logs are seen)
        switch (pkt.charUuid) {
            case GOFA_CHAR_SIGNS_UUID: {
                if (hud->simMode) break;
                lastPos1 = hasVar[1] ? fVar[1] : 0;
                lastPos2 = hasVar[2] ? fVar[2] : 0;
                lastDist2 = hasVar[3] ? fVar[3] : 0;
                lastPos3 = hasVar[4] ? fVar[4] : 0;
                lastDist3 = hasVar[5] ? fVar[5] : 0;

                if (lastPos1 > 0) {
                    uint16_t lim = speedLimitFromGofaId(lastPos1);
                    if (lim > 0) {
                        hud->rawSpeedLimit = lim;
                        hud->speedLimit = HudData::applyVehicleSpeedLimit(lim, hud->vehicleMode);
                    }
                }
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
                bool gotCam = false;
                bool gotSign = false;
                applySecondarySlot(lastPos2, lastDist2, gotCam, gotSign);
                applySecondarySlot(lastPos3, lastDist3, gotCam, gotSign);
                if (!gotCam) {
                    hud->camIcon = -1;
                    hud->cameraAlert = SIGN_NONE;
                    hud->cameraDist = 0;
                }
                if (!gotSign) {
                    hud->signIcon = -1;
                    hud->roadSign = SIGN_NONE;
                    hud->signDist = 0;
                }
                break;
            }
            case GOFA_CHAR_SPEED_UUID: {
                if (hud->simMode) break;
                if (hasVar[1]) {
                    hud->speed = (float)constrain((int)fVar[1], 0, 299);
                    hud->gpsLive = true;
                } else if (firstFloat >= 0.0f && firstFloat < 300.0f) {
                    hud->speed = firstFloat;
                    hud->gpsLive = true;
                } else if (pkt.len == 0) {
                    hud->speed = 0.0f;
                    hud->gpsLive = true;
                }
                break;
            }
            case GOFA_CHAR_NAV_UUID: {
                // Keep Google Maps turn-by-turn from APK intact when active (<12s old)
                bool apkNavFresh = (hud->lastApkNavMs > 0 && (millis() - hud->lastApkNavMs) < 12000UL);
                if (apkNavFresh) {
                    static unsigned long lastSkipLogMs = 0;
                    if (millis() - lastSkipLogMs >= 5000UL) {
                        lastSkipLogMs = millis();
                        Serial.println("[GOFA-HUD] 0x3038 skipped (APK Maps nav active)");
                    }
                    break;
                }
                if (hud->lastApkNavMs > 0) {
                    hud->lastApkNavMs = 0;
                    Serial.println("[GOFA-HUD] APK nav timed out -> GOFA 0x3038 resumed");
                }
                // Confirmed from live GOFA hex: f1=state (1=idle, 2=nav), f4=maneuver, f5=distance_m
                uint32_t state = hasVar[1] ? fVar[1] : 0;
                bool isNavigating = (state == 2) || (!hasVar[1] && (hasVar[4] || hasVar[5]));
                if (isNavigating) {
                    String road = (hasStr[3] && fStr[3].length() > 0) ? fStr[3] : (hasStr[2] ? fStr[2] : "");
                    hud->streetVn = road;
                    hud->street = road;
                    hud->maneuver = hasVar[4] ? maneuverFromGofa(fVar[4]) : 0;
                    if (hasVar[5]) {
                        uint32_t d = fVar[5];
                        if (d >= 1000) {
                            hud->distValue = (int32_t)((d + 500) / 1000);
                            hud->distUnit = "km";
                        } else {
                            hud->distValue = (int32_t)d;
                            hud->distUnit = "m";
                        }
                    } else {
                        hud->distValue = 0;
                        hud->distUnit = "m";
                    }
                } else {
                    hud->streetVn = hasStr[2] ? fStr[2] : "";
                    hud->street = hud->streetVn;
                    hud->maneuver = 0;
                    hud->distValue = 0;
                    hud->distUnit = "m";
                }
                break;
            }
            case GOFA_CHAR_TIME_UUID: {
                uint32_t h = hasNestedTime ? nestedTime[1] : (hasVar[1] ? fVar[1] : 99);
                uint32_t m = hasNestedTime ? nestedTime[2] : (hasVar[2] ? fVar[2] : 99);
                if (h < 24 && m < 60) {
                    char buf[8];
                    snprintf(buf, sizeof(buf), "%02u:%02u", (unsigned)h, (unsigned)m);
                    hud->clockText = buf;
                }
                break;
            }
            default:
                break;
        }
    }

    void tick() {
        uint8_t pending = disReadPending;
        if (pending != 0) {
            disReadPending = 0;
            if (pending & 0x01) Serial.println("[GOFA-HUD] DIS READ 0x2A26 (FW=G1.1.2)");
            if (pending & 0x02) Serial.println("[GOFA-HUD] DIS READ 0x2A27 (HW=CYD-REV1)");
            if (pending & 0x04) Serial.println("[GOFA-HUD] DIS READ 0x2A24 (Model=CYD-HUD)");
            if (pending & 0x08) Serial.println("[GOFA-HUD] DIS READ 0x2A3F (Err=0x00)");
        }
        RawPacket pkt;
        int n = 0;
        while (n < 4 && dequeue(pkt)) {
            processPacket(pkt);
            n++;
        }
    }
};
