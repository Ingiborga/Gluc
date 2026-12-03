package com.test.feature.main.data;

import android.content.Context;

import com.test.core.ble.BleDataCallback;
import com.test.core.ble.mock.GlucoseSimulator;

public class GlucoseSource {
    private final Context appContext;

    public GlucoseSource(Context context) {
        // Сохраняем Application Context, чтобы избежать утечек
        this.appContext = context.getApplicationContext();
    }

    public void start(GlucoseData observer) {
        GlucoseSimulator.start(appContext, new BleDataCallback() {
            @Override public void onGlucoseDataReceived(float v, long ts) {
                observer.onGlucose(v, ts);
            }
            @Override public void onDeviceStatusChanged(String s) {
                observer.onStatus(s);
            }

            @Override
            public void onCurrentGlucose(float mmol, long ts) {

            }

            @Override public void onError(String e) { }
            @Override public void onDeviceFound(String n, String a, int r) { }
        });
    }

    public void stop() {
        // Используем сохраненный appContext
        GlucoseSimulator.stop(appContext);
    }
}