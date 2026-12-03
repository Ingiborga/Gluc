package com.test.core.ble;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import com.test.feature.main.MainActivity;

import java.util.UUID;

public class GlucoseMonitorService extends Service implements BleManager.BleManagerListener, AidexController.Callback {
    private static final String TAG = "GlucoseMonitorService";
    private static final String CHANNEL_ID = "GlucoseMonitorChannel";
    private static final int NOTIFICATION_ID = 1;
    private BleManager bleManager;
    private BluetoothAdapter bluetoothAdapter;
    private Handler readHandler;
    private Runnable readRunnable;
    private String deviceAddress = null;
    private boolean isReading = false;
    private String deviceName = null;
    private BluetoothScanner scanner;
    private AidexController controller;
    private BluetoothGattCharacteristic charMain;      // f002
    private BluetoothGattCharacteristic charUnbonded;  // f001
    private BluetoothGattCharacteristic charBonded;    // f003

    private static BleDataCallback callback = null;
    public static void setCallback(BleDataCallback cb) {
        callback = cb;
    }
    // Bonding receiver
    private final BroadcastReceiver bondStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            final String action = intent.getAction();
            if (action == null) return;

            if (action.equals(BluetoothDevice.ACTION_BOND_STATE_CHANGED)) {
                BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (device == null) return;

                final int bondState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1);

                if (bondState == BluetoothDevice.BOND_BONDED) {
                    Log.e(TAG, "Bonding completed successfully");
                    if (callback != null) {
                        callback.onDeviceStatusChanged("BOND_COMPLETE");
                    }
                    if (controller != null) {
                        controller.onBonded();
                    }
                } else if (bondState == BluetoothDevice.BOND_BONDING) {
                    Log.e(TAG, "Bonding in progress...");
                    if (callback != null) {
                        callback.onDeviceStatusChanged("BONDING");
                    }
                }
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();

        bleManager = new BleManager(this, this);
        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
        readHandler = new Handler(Looper.getMainLooper());
        controller = new AidexController(this);

        // Регистрируем receiver для bonding
        registerReceiver(bondStateReceiver,
                new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIFICATION_ID, createNotification());
        Log.e("BLE_DBG", "service onStartCommand action=" +
                (intent != null ? intent.getStringExtra("action") : "null"));
        SharedPreferences prefs = getSharedPreferences("glucose_prefs", MODE_PRIVATE);
        deviceAddress = prefs.getString("device_address", null);
        deviceName = prefs.getString("device_name", null);

        if (deviceAddress != null && bluetoothAdapter != null) {
            BluetoothDevice device = bluetoothAdapter.getRemoteDevice(deviceAddress);
            // Если имя не сохранено — пробуем достать из устройства
            if (deviceName == null) {
                try {
                    deviceName = device.getName();
                } catch (SecurityException ignored) {}
            }
            connectToDevice(device);
        } else {
            startDeviceScanning();
        }

        return START_STICKY;
    }

    private void startDeviceScanning() {
        scanner = new BluetoothScanner(new BluetoothScanner.ScanCallbackListener() {
            @Override
            public void onDeviceFound(BluetoothDevice device, int rssi, byte[] scanRecord) {
                String name = null;
                try {
                    name = device.getName();
                } catch (SecurityException e) {
                    name = "Unknown";
                }
                deviceName = name;
                Log.e(TAG, "Found AiDEX device: " + name + " [" + device.getAddress() + "]");

                if (callback != null) {
                    callback.onDeviceFound(name != null ? name : "Unknown",
                            device.getAddress(), rssi);
                }

                // Сохраняем и адрес, и имя (имя нужно для серийника)
                SharedPreferences prefs = getSharedPreferences("glucose_prefs", MODE_PRIVATE);
                prefs.edit()
                        .putString("device_address", device.getAddress())
                        .putString("device_name", deviceName)
                        .apply();
                deviceAddress = device.getAddress();

                connectToDevice(device);

                if (scanner != null) {
                    scanner.stopScan();
                }
            }

            @Override
            public void onScanFailed(int errorCode) {
                Log.e(TAG, "Scan failed: " + errorCode);
                if (callback != null) {
                    callback.onError("Scan failed: " + errorCode);
                }
            }
        });

        scanner.startScan(this);

        readHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (scanner != null) {
                    scanner.stopScan();
                }
            }
        }, 30000);
    }

    private void connectToDevice(BluetoothDevice device) {
        Log.e(TAG, "Connecting to device: " + device.getAddress());
        bleManager.connect(device);
    }

    // Реализация BleManagerListener
    @Override
    public void onConnected() {
        // onServicesDiscovered отработал — ищем характеристики AiDEX
        BluetoothGattService service = bleManager.getService(AidexController.SERVICE_UUID);
        if (service == null) {
            Log.e(TAG, "AiDEX service 0x181F not found!");
            if (callback != null) {
                callback.onError("AiDEX service not found");
            }
            return;
        }

        charMain = bleManager.getCharacteristic(service, AidexController.CHAR_MAIN);
        charUnbonded = bleManager.getCharacteristic(service, AidexController.CHAR_UNBONDED);
        charBonded = bleManager.getCharacteristic(service, AidexController.CHAR_BONDED);

        Log.e(TAG, "AiDEX characteristics: main(f002)=" + (charMain != null)
                + " unbonded(f001)=" + (charUnbonded != null)
                + " bonded(f003)=" + (charBonded != null));

        if (charMain == null || charUnbonded == null) {
            Log.e(TAG, "Missing required AiDEX characteristics");
            if (callback != null) {
                callback.onError("Missing AiDEX characteristics");
            }
            return;
        }

        // Определяем bonding state
        boolean isBonded = false;
        if (deviceAddress != null && bluetoothAdapter != null) {
            try {
                BluetoothDevice dev = bluetoothAdapter.getRemoteDevice(deviceAddress);
                isBonded = (dev.getBondState() == BluetoothDevice.BOND_BONDED);
            } catch (SecurityException ignored) {}
        }

        // Проверяем, есть ли сохранённый session key (persisted)
        SharedPreferences prefs = getSharedPreferences("glucose_prefs", MODE_PRIVATE);
        String savedKeyHex = prefs.getString("session_key", null);
        boolean hasSavedKey = savedKeyHex != null && savedKeyHex.length() == 32;
        if (hasSavedKey) {
            byte[] savedKey = hexToBytes(savedKeyHex);
            controller.setSavedSessionKey(savedKey);
        }

        // Инициализируем контроллер: serial = последние 10 символов имени
        controller.init(deviceName, hasSavedKey, isBonded);

        if (callback != null) {
            callback.onDeviceStatusChanged("CONNECTED");
        }

        // Запускаем state machine
        controller.onServicesDiscovered();
    }

    @Override
    public void onDisconnected() {
        Log.e(TAG, "Device disconnected");
        if (callback != null) {
            callback.onDeviceStatusChanged("DISCONNECTED");
        }

        // Переподключение через 10 секунд
        readHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (deviceAddress != null && bluetoothAdapter != null) {
                    BluetoothDevice device = bluetoothAdapter.getRemoteDevice(deviceAddress);
                    connectToDevice(device);
                }
            }
        }, 10000);
    }

    @Override
    public void onConnectionFailed(String error) {
        Log.e(TAG, "Connection failed: " + error);
        if (callback != null) {
            callback.onError(error);
        }
        isReading = false;
    }

    @Override
    public void onDataReceived(byte[] data, BluetoothGattCharacteristic characteristic) {
        if (controller != null && characteristic != null) {
            controller.onCharacteristicChanged(characteristic.getUuid(), data);
        }
    }

    @Override
    public void onBondingRequired() {
        Log.e(TAG, "Bonding required");
        if (callback != null) {
            callback.onDeviceStatusChanged("BONDING_REQUIRED");
        }    }

    @Override
    public void onBondingComplete() {
        Log.e(TAG, "Bonding complete");
        if (callback != null) {
            callback.onDeviceStatusChanged("BONDING_COMPLETE");
        }
    }

    @Override
    public void onNotifyEnabled(UUID characteristicUuid) {
        if (controller != null) {
            controller.onNotifyEnabled(characteristicUuid);
        }
    }

    @Override
    public void onCharacteristicRead(BluetoothGattCharacteristic characteristic, byte[] data) {
        if (controller != null) {
            controller.onCharacteristicRead(characteristic.getUuid(), data);
        }
    }

    @Override
    public void onCharacteristicWriteConfirmed(UUID characteristicUuid) {
        if (controller != null) {
            controller.onCharacteristicWrite(characteristicUuid);
        }
    }

    @Override
    public void writeCommand(UUID charUuid, byte[] encryptedData, int writeType) {
        BluetoothGattCharacteristic ch = findChar(charUuid);
        if (ch != null) {
            bleManager.writeCharacteristic(ch, encryptedData, writeType);
        } else {
            Log.e(TAG, "writeCommand: char not found " + charUuid);
        }
    }

    @Override
    public void enableNotify(UUID charUuid) {
        BluetoothGattCharacteristic ch = findChar(charUuid);
        if (ch != null) {
            bleManager.enableNotifications(ch, true);
        } else {
            Log.e(TAG, "enableNotify: char not found " + charUuid);
        }
    }

    @Override
    public void readCharacteristic(UUID charUuid) {
        BluetoothGattCharacteristic ch = findChar(charUuid);
        if (ch != null) {
            bleManager.readCharacteristic(ch);
        } else {
            Log.e(TAG, "readCharacteristic: char not found " + charUuid);
        }
    }

    @Override
    public void onGlucose(int glucoseMgDl, float mmolL, int trend, int minFromStart) {
        Log.e(TAG, "GLUCOSE: " + glucoseMgDl + " mg/dL (" + mmolL + " mmol/L)"
                + " trend=" + trend + " minFromStart=" + minFromStart);
        if (callback != null) {
            callback.onGlucoseDataReceived(glucoseMgDl, System.currentTimeMillis());
        }
    }

    @Override
    public void onState(String state) {
        Log.e(TAG, "Controller state: " + state);
        if (callback != null) {
            callback.onDeviceStatusChanged(state);
        }
        // Как только session key установлен — сохраняем его для будущих reconnect-ов
        if ("READY".equals(state) && controller != null && controller.hasSessionKey()) {
            byte[] key = controller.getSessionKey();
            if (key != null) {
                getSharedPreferences("glucose_prefs", MODE_PRIVATE)
                        .edit()
                        .putString("session_key", bytesToHex(key))
                        .apply();
                Log.e(TAG, "Session key persisted for reconnect");
            }
        }
    }

    @Override
    public void onLog(String msg) {
        Log.e(TAG, "[Aidex] " + msg);
    }

    // ─────────────────────── Helpers ───────────────────────

    private BluetoothGattCharacteristic findChar(UUID uuid) {
        if (charMain != null && charMain.getUuid().equals(uuid)) return charMain;
        if (charUnbonded != null && charUnbonded.getUuid().equals(uuid)) return charUnbonded;
        if (charBonded != null && charBonded.getUuid().equals(uuid)) return charBonded;
        // Fallback: lookup через сервис
        BluetoothGattService svc = bleManager.getService(AidexController.SERVICE_UUID);
        return svc != null ? svc.getCharacteristic(uuid) : null;
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b & 0xFF));
        return sb.toString();
    }

    private static byte[] hexToBytes(String hex) {
        int len = hex.length();
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            out[i / 2] = (byte) ((Character.digit(hex.charAt(i), 16) << 4)
                    | Character.digit(hex.charAt(i + 1), 16));
        }
        return out;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Glucose Monitor",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Glucose monitoring service");

            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }
    private Notification createNotification() {
        Intent intent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Glucose Monitor")
                .setContentText("Monitoring glucose levels...")
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .build();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (bleManager != null) {
            bleManager.disconnect();
        }
        try {
            unregisterReceiver(bondStateReceiver);
        } catch (IllegalArgumentException e) {
            Log.e(TAG, "Receiver not registered", e);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}