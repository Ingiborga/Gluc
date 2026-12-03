package com.test.core.ble;

import android.util.Log;

import java.security.MessageDigest;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Чистая криптография AiDEX X (прямая Java-порция С++-кода Juggluco из
 * Common/src/main/cpp/aidexx/).
 *
 * Алгоритмы (верифицированы против тестовых векторов из crc.cpp / decrypt.cpp / mkiv.cpp):
 *  - AES-128-CFB128 (полный 128-битный сдвигающий регистр) — симметричный, IV переиспользуется
 *    для каждого пакета (как в Juggluco: AES_cfb128_encrypt вызывается с копией iv).
 *  - MD5 как KDF для вывода IV и askkey из серийного номера.
 *  - CRC8-Maxim/Dallas (poly 0x31, init 0x00, reflected) — для проверки доставленного session key.
 *  - CRC-16/CCITT-FALSE (poly 0x1021, init 0xFFFF, no reflect, no xorout) — для каждого пакета.
 *
 * Эти функции НЕ зависят от Android BLE и могут быть покрыты unit-тестами.
 */
public final class AidexCrypto {

    private static final String TAG = "AidexCrypto";

    private AidexCrypto() {}

    // ──────────────────────────── AES-128-CFB128 ────────────────────────────

    /** AES-128-CFB128 decrypt. Каждый вызов начинается с исходного IV (как в Juggluco). */
    public static byte[] aesCfb128Decrypt(byte[] cipher, byte[] key16, byte[] iv16) {
        if (cipher == null || key16 == null || iv16 == null
                || key16.length != 16 || iv16.length != 16) {
            Log.e(TAG, "aesCfb128Decrypt: bad args");
            return null;
        }
        try {
            Cipher c = Cipher.getInstance("AES/CFB128/NoPadding");
            c.init(Cipher.DECRYPT_MODE,
                    new SecretKeySpec(key16, "AES"),
                    new IvParameterSpec(iv16));
            return c.doFinal(cipher);
        } catch (Exception e) {
            Log.e(TAG, "aesCfb128Decrypt failed", e);
            return null;
        }
    }

    /** AES-128-CFB128 encrypt. Каждый вызов начинается с исходного IV. */
    public static byte[] aesCfb128Encrypt(byte[] plain, byte[] key16, byte[] iv16) {
        if (plain == null || key16 == null || iv16 == null
                || key16.length != 16 || iv16.length != 16) {
            Log.e(TAG, "aesCfb128Encrypt: bad args");
            return null;
        }
        try {
            Cipher c = Cipher.getInstance("AES/CFB128/NoPadding");
            c.init(Cipher.ENCRYPT_MODE,
                    new SecretKeySpec(key16, "AES"),
                    new IvParameterSpec(iv16));
            return c.doFinal(plain);
        } catch (Exception e) {
            Log.e(TAG, "aesCfb128Encrypt failed", e);
            return null;
        }
    }

    // ─────────────────────────────── MD5 KDF ────────────────────────────────

    public static byte[] md5(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            return md.digest(data);
        } catch (Exception e) {
            Log.e(TAG, "md5 failed", e);
            return null;
        }
    }

    /**
     * snCharToVal: символ серийника → значение 0..35 (base-36, нечувствительно к регистру).
     * '0'-'9' -> 0..9, 'A'-'Z'/'a'-'z' -> 0x0A..0x23.
     * Прямой порт snCharToVal() из mkiv.cpp.
     */
    public static int snCharToVal(byte c) {
        int ch = c & 0xFF;
        if (ch >= '0' && ch <= '9') return ch - '0';
        if (ch >= 'A' && ch <= 'Z') return ch - 0x37;   // 'A'(0x41) -> 0x0A
        if (ch >= 'a' && ch <= 'z') return ch - 0x57;   // 'a'(0x61) -> 0x0A
        return ch;
    }

    /** snToBytes: строка серийника → массив base-36 значений. */
    public static byte[] snToBytes(String serial) {
        int len = serial.length();
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            out[i] = (byte) snCharToVal((byte) serial.charAt(i));
        }
        return out;
    }

    /**
     * IV = MD5( affine17( snToBytes(serial) ) ).
     * affine17: bytes[i] = (bytes[i] * 17 + 0x13) & 0xFF.
     * Порт mkiv() из mkiv.cpp.
     */
    public static byte[] mkIv(String serial) {
        byte[] b = snToBytes(serial);
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) ((b[i] * 17 + 0x13) & 0xFF);
        }
        return md5(b);
    }

    /**
     * askkey = MD5( affine13( snToBytes(serial) ) ).
     * affine13: bytes[i] = (bytes[i] * 13 + 61) & 0xFF  (uint8 переполняется естественно).
     * Порт aidexXaskKey() из mkiv.cpp. Это «challenge», который app пишет в f001.
     */
    public static byte[] askKey(String serial) {
        byte[] b = snToBytes(serial);
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) ((b[i] * 13) + 61);
        }
        return md5(b);
    }

    // ──────────────────────────────── CRC ───────────────────────────────────

    /**
     * CRC8-Maxim/Dallas: poly 0x31 (отражённое 0x8C), init 0x00, reflect-in/out, xorout 0x00.
     * Порт crc8_maxim() из crc.cpp. Используется для проверки 17-го байта доставленного
     * session key.
     */
    public static int crc8Maxim(byte[] data, int len) {
        int crc = 0x00;
        for (int i = 0; i < len; i++) {
            crc ^= (data[i] & 0xFF);
            for (int j = 0; j < 8; j++) {
                if ((crc & 1) != 0) {
                    crc = ((crc >>> 1) ^ 0x8C) & 0xFF;
                } else {
                    crc = (crc >>> 1) & 0xFF;
                }
            }
        }
        return crc & 0xFF;
    }

    /**
     * CRC-16/CCITT-FALSE: poly 0x1021, init 0xFFFF, no reflect, no xorout.
     * Порт crc16_ccitt_false() из crc.cpp. Считается по payload (без последних 2 байт CRC),
     * результат хранится в little-endian в конце пакета.
     */
    public static int crc16CcittFalse(byte[] data, int len) {
        int crc = 0xFFFF;
        for (int i = 0; i < len; i++) {
            crc ^= (data[i] & 0xFF) << 8;
            for (int j = 0; j < 8; j++) {
                if ((crc & 0x8000) != 0) {
                    crc = ((crc << 1) ^ 0x1021) & 0xFFFF;
                } else {
                    crc = (crc << 1) & 0xFFFF;
                }
            }
        }
        return crc & 0xFFFF;
    }

    /** Перегрузка для всего массива. */
    public static int crc16CcittFalse(byte[] data) {
        return crc16CcittFalse(data, data.length);
    }

    /**
     * Дописать CRC16 (LE) в data[len], data[len+1]. Порт addcrc16() из crc.cpp.
     * Буфер data должен иметь минимум len+2 байт.
     */
    public static void addCrc16(byte[] data, int len) {
        int crc = crc16CcittFalse(data, len);
        data[len]     = (byte) (crc & 0xFF);
        data[len + 1] = (byte) ((crc >>> 8) & 0xFF);
    }

    // ──────────────────────────── hex-утилиты ───────────────────────────────

    public static String hex(byte[] data) {
        if (data == null) return "null";
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) sb.append(String.format("%02x", b & 0xFF));
        return sb.toString();
    }
}