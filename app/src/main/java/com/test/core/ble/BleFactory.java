package com.test.core.ble;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.test.core.ble.mock.BleMockImpl;
public class BleFactory {

    private static final boolean USE_REAL_BLE = true;
    private static Context appContext;

    public static void init(Context ctx) {
        Log.e("BLE_DBG", "BleFactory.init real=" + USE_REAL_BLE);

        appContext = ctx.getApplicationContext();
        //if (!USE_REAL_BLE) BleMockImpl.init(appContext);
    }

    public static void setCallback(BleDataCallback callback) {
        Log.e("BLE_DBG", "BleFactory.setCallback real=" + USE_REAL_BLE);
        if (USE_REAL_BLE) {
            GlucoseMonitorService.setCallback(callback);
        } else {
            BleMockImpl.setCallback(callback);
        }
    }

    public static void connect(@NonNull String serial) {
        Log.e("BLE_DBG", "BleFactory.connect serial=" + serial);

        if (USE_REAL_BLE) {
            Intent i = new Intent(appContext, GlucoseMonitorService.class);
            i.putExtra("action", "connect");
            i.putExtra("serial", serial);
            ContextCompat.startForegroundService(appContext, i);
        } else {
            //BleMockImpl.startSimulation(serial);
        }
    }

    public static void stop() {
        if (USE_REAL_BLE) {
            if (appContext != null) {
                Intent i = new Intent(appContext, GlucoseMonitorService.class);
                appContext.stopService(i);
            }
        } else {
            BleMockImpl.stopSimulation();
        }
    }
}