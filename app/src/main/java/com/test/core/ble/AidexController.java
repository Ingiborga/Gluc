package com.test.core.ble;

import android.bluetooth.BluetoothGattCharacteristic;

import java.util.UUID;

/**
 * Контроллер протокола AiDEX X — Java-порт нативной логики Juggluco
 * (Common/src/main/cpp/aidexx/java.cpp + Common/src/dex/java/tk/glucodata/AidexXGattCallback.java).
 *
 * <p>Воспроизводит последовательность handshake-а:
 * <ol>
 *   <li>onServicesDiscovered → enableNotification(f001 privateUnbonded)</li>
 *   <li>onNotifyEnabled(f001) → enableNotification(f002 charact)</li>
 *   <li>onNotifyEnabled(f002) → write askkey (16B MD5 от serial) в f001 (WRITE_TYPE_DEFAULT)</li>
 *   <li>Сенсор notify 16B на f001 → masterKey (keys[0]); + write confirmed → readCharacteristic(f002)</li>
 *   <li>onCharacteristicRead(f002) (17B) → AES-CFB128 decrypt с masterKey → sessionKey (16B) + CRC8 → verify</li>
 *   <li>write CMD_0x10 (encrypted sessionKey) в f002 (WRITE_TYPE_NO_RESPONSE)</li>
 *   <li>onCharacteristicChanged(f002) → history packets (opcodes 0x110/0x111/0x121/0x122/0x123...)</li>
 *   <li>onCharacteristicChanged(f003) → current glucose (после bonding)</li>
 * </ol>
 *
 * <p>Контроллер НЕ зависит от Android BLE API (кроме констант write type) — вся работа с GATT
 * идёт через {@link Callback}, который реализует сервис.
 */
public class AidexController {

    private static final String TAG = "AidexController";

    // ─────────── UUID (из AidexXGattCallback.java строки 179-185) ───────────
    public static final UUID SERVICE_UUID =
            UUID.fromString("0000181f-0000-1000-8000-00805f9b34fb");
    public static final UUID CHAR_MAIN =          // f002 — команды + history data
            UUID.fromString("0000f002-0000-1000-8000-00805f9b34fb");
    public static final UUID CHAR_UNBONDED =      // f001 — key exchange до bonding
            UUID.fromString("0000f001-0000-1000-8000-00805f9b34fb");
    public static final UUID CHAR_BONDED =        // f003 — current glucose после bonding
            UUID.fromString("0000f003-0000-1000-8000-00805f9b34fb");

    // ─── Готовые plaintext-команды (opcode + CRC16 LE уже посчитан) ───
    // Из java.cpp: static constexpr uint8_t cmd0x10[]{ 0x10, 0xc1, 0xf3 }; и т.д.
    // CRC16 проверены: crc16({0x10})=0xf3c1 → LE c1 f3; crc16({0x35,0x01})=0xf74e → LE 4e f7; ...
    private static final byte[] CMD_START    = {0x10, (byte) 0xc1, (byte) 0xf3};  // старт
    private static final byte[] CMD_CONTINUE = {0x21, (byte) 0xb3, (byte) 0xd5};  // продолжить
    private static final byte[] CMD_ASK_LAST = {0x22, (byte) 0xd0, (byte) 0xe5};  // запрос last ID
    private static final byte[] CMD_LATE     = {0x35, 0x01, 0x4e, (byte) 0xf7};   // поздний старт
    private static final byte[] CMD_0x31     = {0x31, 0x01, (byte) 0x8a, 0x3b};
    private static final byte[] CMD_0x11     = {0x11, (byte) 0xe0, (byte) 0xe3};
    private static final byte[] CMD_0x34     = {0x34, 0x01, 0x7f, (byte) 0xc4};

    // ──────────────────────── Callback в сервис ────────────────────────
    public interface Callback {
        /** Записать зашифрованные байты в характеристику. */
        void writeCommand(UUID charUuid, byte[] encryptedData, int writeType);
        /** Включить notify/indicate на характеристике. */
        void enableNotify(UUID charUuid);
        /** Прочитать характеристику (readCharacteristic). */
        void readCharacteristic(UUID charUuid);
        /** Распарсенное значение глюкозы. */
        void onGlucose(int glucoseMgDl, float mmolL, int trend, int minFromStart);
        /** Изменение состояния state machine. */
        void onState(String state);
        /** Лог. */
        void onLog(String msg);
    }

    private final Callback cb;

    // Ключевая крипто-материя
    private String serial;
    private byte[] iv;         // MD5(affine17(snToBytes(serial))) — переиспользуется для всех пакетов
    private byte[] askkey;     // MD5(affine13(snToBytes(serial))) — challenge, пишется в f001
    private byte[] masterKey;  // keys[0]: 16B из f001 notification (ответ сенсора на askkey)
    private byte[] sessionKey; // keys[1]: 16B из decrypt(f002 read, masterKey) — рабочий ключ

    private boolean hasSavedKey;
    private boolean isBonded;
    private boolean hasTime;

    // Флаги как в AidexXGattCallback.java: unbondedwrite / unbondedchange
    private boolean unbondedWriteConfirmed;
    private boolean unbondedChangeReceived;

    public AidexController(Callback cb) {
        this.cb = cb;
    }

    // ──────────────────────────── Init ────────────────────────────────

    /**
     * Инициализация из BLE-имени устройства.
     * @param deviceName например "AiDEX X-22222A2WC8"
     * @param hasSavedKey есть ли сохранённый session key (для reconnect)
     * @param isBonded    BOND_BONDED?
     */
    public void init(String deviceName, boolean hasSavedKey, boolean isBonded) {
        this.serial = extractSerial(deviceName);
        this.iv = AidexCrypto.mkIv(serial);
        this.askkey = AidexCrypto.askKey(serial);
        this.masterKey = null;
        this.sessionKey = null;
        this.hasSavedKey = hasSavedKey;
        this.isBonded = isBonded;
        this.hasTime = false;
        this.unbondedWriteConfirmed = false;
        this.unbondedChangeReceived = false;
        cb.onLog("init serial=" + serial
                + " iv=" + AidexCrypto.hex(iv)
                + " askkey=" + AidexCrypto.hex(askkey)
                + " bonded=" + isBonded + " hasSavedKey=" + hasSavedKey);
    }

    /** Серийник = последние 10 символов BLE-имени (как deviceName2name в Juggluco). */
    private static String extractSerial(String deviceName) {
        if (deviceName == null || deviceName.length() < 10) return "";
        return deviceName.substring(deviceName.length() - 10);
    }

    // ──────────────────── Точка входа: services discovered ─────────────

    public void onServicesDiscovered() {
        if (hasSavedKey && isBonded) {
            // Reconnect: enable f003 (privateBonded) first
            cb.onState("ENABLING_F003");
            cb.enableNotify(CHAR_BONDED);
        } else {
            // First connection: enable f001 (privateUnbonded) first
            cb.onState("ENABLING_F001");
            cb.enableNotify(CHAR_UNBONDED);
        }
    }

    // ─────────── onDescriptorWrite → notify включён (из BleManager) ───────────

    /**
     * Вызывается после успешной записи CCC-дескриптора.
     * Воспроизводит onDescriptorWrite из AidexXGattCallback.java (строки 74-114).
     */
    public void onNotifyEnabled(UUID charUuid) {
        if (charUuid.equals(CHAR_BONDED) || charUuid.equals(CHAR_UNBONDED)) {
            // f003 или f001 notify включён → включить f002 (charact)
            cb.onState("ENABLING_F002");
            cb.enableNotify(CHAR_MAIN);
        } else if (charUuid.equals(CHAR_MAIN)) {
            // f002 notify включён → начать key exchange
            if (hasSavedKey && isBonded) {
                // Reconnect: сразу читать f002 для session key
                cb.onState("READING_SESSION_KEY");
                cb.readCharacteristic(CHAR_MAIN);
            } else {
                // First connection: write askkey в f001
                cb.onState("WRITING_ASKKEY");
                unbondedWriteConfirmed = false;
                unbondedChangeReceived = false;
                cb.writeCommand(CHAR_UNBONDED, askkey,
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            }
        }
    }

    // ──────────────────── onCharacteristicWrite ────────────────────────

    public void onCharacteristicWrite(UUID charUuid) {
        if (charUuid.equals(CHAR_UNBONDED)) {
            // askkey записан в f001 (строки 367-382 AidexXGattCallback)
            unbondedWriteConfirmed = true;
            cb.onLog("askkey write confirmed, changeReceived=" + unbondedChangeReceived);
            if (unbondedChangeReceived) {
                // Сенсор уже прислал 16B → читаем f002
                cb.onState("READING_SESSION_KEY");
                cb.readCharacteristic(CHAR_MAIN);
            }
        }
    }

    // ──────────────────── onCharacteristicRead ────────────────────────

    public void onCharacteristicRead(UUID charUuid, byte[] data) {
        if (CHAR_MAIN.equals(charUuid) && data != null && data.length == 17) {
            handleSessionKeyDelivery(data);
        }
    }

    // ─────────────────── onCharacteristicChanged ───────────────────────

    public void onCharacteristicChanged(UUID charUuid, byte[] data) {
        if (data == null || data.length == 0) return;
        if (charUuid.equals(CHAR_UNBONDED)) {
            handleUnbondedNotification(data);
        } else if (charUuid.equals(CHAR_BONDED)) {
            handleCurrentGlucose(data);
        } else if (charUuid.equals(CHAR_MAIN)) {
            handleHistoryData(data);
        }
    }

    // ─────────────────── Bonding completed (внешний сигнал) ────────────

    /**
     * Вызывается сервисом при BOND_BONDED (из BroadcastReceiver).
     * Если session key уже установлен — включаем f003 для current glucose.
     */
    public void onBonded() {
        isBonded = true;
        cb.onLog("bonded; sessionKey=" + (sessionKey != null ? "ready" : "null"));
        if (sessionKey != null) {
            cb.enableNotify(CHAR_BONDED);
        }
    }

    // ───────────────────────── Key exchange (f001) ─────────────────────
    // Порт onCharacteristicChanged для privateUnbonded (строки 528-546).

    private void handleUnbondedNotification(byte[] data) {
        if (!unbondedChangeReceived) {
            // Первая notification на f001: сохраняем 16B как masterKey (aidexXSaveKey)
            if (data.length == 16 && masterKey == null) {
                masterKey = data.clone();
                cb.onLog("Master key (keys[0]) received: " + AidexCrypto.hex(masterKey));
            }
        }
        unbondedChangeReceived = true;
        if (unbondedWriteConfirmed) {
            // Write уже подтверждён → читать f002 (строки 538-540)
            cb.onState("READING_SESSION_KEY");
            cb.readCharacteristic(CHAR_MAIN);
        }
    }

    // ──────────────── Session key delivery (f002 read, 17B) ────────────
    // Порт characterRead + aidexXstartCommand (строки 313-331 + java.cpp:930).

    private void handleSessionKeyDelivery(byte[] encrypted17) {
        if (masterKey == null) {
            cb.onLog("ERROR: no master key, cannot decrypt session key");
            cb.onState("ERROR");
            return;
        }
        byte[] decrypted = AidexCrypto.aesCfb128Decrypt(encrypted17, masterKey, iv);
        if (decrypted == null || decrypted.length != 17) {
            cb.onLog("ERROR: session key decrypt failed (len="
                    + (decrypted != null ? decrypted.length : "null") + ")");
            cb.onState("ERROR");
            return;
        }
        byte[] key = new byte[16];
        System.arraycopy(decrypted, 0, key, 0, 16);
        int crc8 = AidexCrypto.crc8Maxim(key, 16);
        int got = decrypted[16] & 0xFF;
        if (crc8 != got) {
            cb.onLog("ERROR: session key CRC8 mismatch: calc=0x"
                    + Integer.toHexString(crc8) + " got=0x" + Integer.toHexString(got));
            cb.onState("ERROR");
            return;
        }
        sessionKey = key;
        cb.onLog("Session key established: " + AidexCrypto.hex(sessionKey));
        cb.onState("READY");
        // Если уже bonded — включаем f003 для current glucose
        if (isBonded) {
            cb.enableNotify(CHAR_BONDED);
        }
        // Шлём CMD_0x10 (start) зашифрованный session key (строка 329: writeChar(charact, cmd))
        sendEncrypted(CHAR_MAIN, CMD_START);
    }

    // ─────────────────────── History data (f002) ───────────────────────
    // Порт aidexXprocessHistoryData (java.cpp:745-825).

    private void handleHistoryData(byte[] encrypted) {
        if (sessionKey == null) {
            cb.onLog("history data but no session key yet, ignoring");
            return;
        }
        byte[] dec = AidexCrypto.aesCfb128Decrypt(encrypted, sessionKey, iv);
        if (dec == null || dec.length < 2) return;
        // CRC16 по payload (без последних 2 байт)
        int crc = AidexCrypto.crc16CcittFalse(dec, dec.length - 2);
        int got = (dec[dec.length - 2] & 0xFF) | ((dec[dec.length - 1] & 0xFF) << 8);
        if (crc != got) {
            cb.onLog("history CRC16 mismatch: calc=0x" + Integer.toHexString(crc)
                    + " got=0x" + Integer.toHexString(got) + " len=" + dec.length);
            return;
        }
        // Opcode = LE16 первых двух байт (строка 774: uint16_t short1 = *((uint16_t*)deinput))
        int opcode = (dec[0] & 0xFF) | ((dec[1] & 0xFF) << 8);
        cb.onLog("history opcode=0x" + String.format("%04x", opcode) + " len=" + dec.length);

        switch (opcode) {
            case 0x0110: // deviceInfo
                cb.onState("DEVICE_INFO");
                sendEncrypted(CHAR_MAIN, CMD_CONTINUE);
                break;
            case 0x0111: // onceOld — payload = LastPast struct
                parseLastPast(dec, 2, dec.length - 4);
                sendEncrypted(CHAR_MAIN, CMD_CONTINUE);
                break;
            case 0x0120:
                sendEncrypted(CHAR_MAIN, CMD_CONTINUE);
                break;
            case 0x0121: // LocalStartTime
                hasTime = true;
                cb.onState("GOT_STARTTIME");
                sendEncrypted(CHAR_MAIN, CMD_LATE);
                break;
            case 0x0122: // lastValue
                parseLastPast(dec, 2, dec.length - 4);
                sendEncrypted(CHAR_MAIN, CMD_CONTINUE);
                break;
            case 0x0123: // getPastValues — массив HistoryGlucose по 2 байта
                parsePastValues(dec);
                sendEncrypted(CHAR_MAIN, CMD_CONTINUE);
                break;
            case 0x0124: // getRawPastValues
                sendEncrypted(CHAR_MAIN, CMD_CONTINUE);
                break;
            case 0x0131: // writeTime
                sendEncrypted(CHAR_MAIN, CMD_0x31);
                break;
            case 0x0134:
                sendEncrypted(CHAR_MAIN, CMD_0x11);
                break;
            case 0x0135:
                sendEncrypted(CHAR_MAIN, CMD_0x34);
                break;
            case 0x01f2: // unpair success
                cb.onState("UNPAIRED");
                break;
            case 0x00f2: // unpair failure
                sendEncrypted(CHAR_MAIN, CMD_CONTINUE);
                break;
            case 0x01f3: // clear success
                cb.onState("CLEARED");
                break;
            case 0x00f3: // clear failure
                sendEncrypted(CHAR_MAIN, CMD_CONTINUE);
                break;
            default:
                cb.onLog("unknown opcode 0x" + String.format("%04x", opcode)
                        + ", sending CMD_CONTINUE");
                sendEncrypted(CHAR_MAIN, CMD_CONTINUE);
                break;
        }
    }

    // ────────────────────── Current glucose (f003) ─────────────────────
    // Порт aidexXprocessCurrentData (java.cpp:843-884) + CurrentGlucose struct (glucose.h:30).

    private void handleCurrentGlucose(byte[] encrypted) {
        if (sessionKey == null) return;
        byte[] dec = AidexCrypto.aesCfb128Decrypt(encrypted, sessionKey, iv);
        if (dec == null || dec.length < 2) return;
        int crc = AidexCrypto.crc16CcittFalse(dec, dec.length - 2);
        int got = (dec[dec.length - 2] & 0xFF) | ((dec[dec.length - 1] & 0xFF) << 8);
        if (crc != got) {
            cb.onLog("current CRC16 mismatch");
            return;
        }
        int datalen = dec.length - 2;
        // CurrentGlucose struct (15 bytes, packed):
        //   uint16_t one16;        // [0..1]
        //   uint8_t  zero1;        // [2]
        //   int8_t   trend;        // [3]
        //   uint16_t minfromstart; // [4..5] LE
        //   uint16_t flags;        // [6..7] LE: glucose:10 | warmup:1 | unknown:4 | valid:1
        //   uint8_t  rest[7];      // [8..14]
        if (datalen == 15) {
            int type = dec[0] & 0xFF;
            int trend = dec[3];                                  // signed
            int minFromStart = (dec[4] & 0xFF) | ((dec[5] & 0xFF) << 8);
            int flags = (dec[6] & 0xFF) | ((dec[7] & 0xFF) << 8);
            int glucose = flags & 0x3FF;
            int valid = (flags >>> 15) & 1;
            int warmup = (flags >>> 10) & 1;
            cb.onLog("current type=" + type + " glucose=" + glucose + "mg/dL ("
                    + String.format("%.1f", glucose / 18.0f) + " mmol/L) trend=" + trend
                    + " minFromStart=" + minFromStart + " valid=" + valid + " warmup=" + warmup);
            if (valid == 1 && glucose >= 18 && glucose <= 800) {
                cb.onGlucose(glucose, glucose / 18.0f, trend, minFromStart);
            }
            if (type == 3) {
                cb.onState("SENSOR_ENDED");
            }
        }
    }

    // ──────────────────────────── Parsers ──────────────────────────────

    /**
     * LastPast struct (7 bytes, glucose.h:53):
     *   uint16_t minfromstart;   // [off..off+1] LE
     *   uint8_t  status;         // [off+2]
     *   uint8_t  calTemp;        // [off+3] (в Juggluco trend здесь — проверим смещение)
     *   int8_t   trend;          // [off+3] в реальности (см. glucose.h: calTemp, trend рядом)
     *   uint16_t flags;          // [off+4..off+5] LE: glucose:10 | unknown:5 | valid:1
     *   uint8_t  quality;        // [off+6]
     *
     * В glucose.h LastPast: minfromstart(2), status(1), calTemp(1), trend(1), flags(2), quality(1) = 8 bytes.
     * Но в onceOld payload смещение может отличаться. Берём консервативно: glucose в flags.
     */
    private void parseLastPast(byte[] dec, int off, int len) {
        // LastPast = 8 bytes: minfromstart(2) + status(1) + calTemp(1) + trend(1) + flags(2) + quality(1)
        if (len < 8) {
            // Возможно другая структура — пробуем 7-байтный вариант
            if (len >= 7) {
                int minFromStart = (dec[off] & 0xFF) | ((dec[off + 1] & 0xFF) << 8);
                int trend = dec[off + 3];
                int flags = (dec[off + 4] & 0xFF) | ((dec[off + 5] & 0xFF) << 8);
                int glucose = flags & 0x3FF;
                int valid = (flags >>> 15) & 1;
                if (valid == 1 && glucose >= 18 && glucose <= 800) {
                    cb.onGlucose(glucose, glucose / 18.0f, trend, minFromStart);
                }
            }
            return;
        }
        int minFromStart = (dec[off] & 0xFF) | ((dec[off + 1] & 0xFF) << 8);
        int trend = dec[off + 4]; // trend после calTemp
        int flags = (dec[off + 5] & 0xFF) | ((dec[off + 6] & 0xFF) << 8);
        int glucose = flags & 0x3FF;
        int valid = (flags >>> 15) & 1;
        cb.onLog("onceOld/lastValue id=" + minFromStart + " glucose=" + glucose
                + " trend=" + trend + " valid=" + valid);
        if (valid == 1 && glucose >= 18 && glucose <= 800) {
            cb.onGlucose(glucose, glucose / 18.0f, trend, minFromStart);
        }
    }

    /**
     * getPastValues (opcode 0x123): после 2 байт opcode — массив HistoryGlucose по 2 байта.
     * HistoryGlucose (glucose.h:41): uint16 glucose:10 | warmup:1 | unknown:4 | valid:1.
     */
    private void parsePastValues(byte[] dec) {
        int off = 2;
        int end = dec.length - 2;
        int idx = 0;
        while (off + 2 <= end) {
            int flags = (dec[off] & 0xFF) | ((dec[off + 1] & 0xFF) << 8);
            int glucose = flags & 0x3FF;
            int valid = (flags >>> 15) & 1;
            if (valid == 1 && glucose >= 18 && glucose <= 800) {
                cb.onGlucose(glucose, glucose / 18.0f, 0, idx);
            }
            off += 2;
            idx++;
        }
        cb.onLog("getPastValues: parsed " + idx + " entries");
    }

    // ──────────────────────────── Helpers ──────────────────────────────

    private void sendEncrypted(UUID charUuid, byte[] plaintext) {
        if (sessionKey == null) {
            cb.onLog("cannot send: no session key");
            return;
        }
        byte[] enc = AidexCrypto.aesCfb128Encrypt(plaintext, sessionKey, iv);
        if (enc != null) {
            cb.writeCommand(charUuid, enc,
                    BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
        }
    }

    public boolean hasSessionKey() {
        return sessionKey != null;
    }

    public byte[] getSessionKey() {
        return sessionKey != null ? sessionKey.clone() : null;
    }

    /** Для persisting session key между запусками (reconnect). */
    public void setSavedSessionKey(byte[] key) {
        if (key != null && key.length == 16) {
            this.sessionKey = key.clone();
            this.hasSavedKey = true;
        }
    }
}