package com.test.core.ble.mock;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.test.core.database.DbTools;

public class GlucoseAlarmReceiver extends BroadcastReceiver {

    private static final String TAG = "GlucoseAlarm";

    @Override
    public void onReceive(Context context, Intent intent) {
        Log.d(TAG, "Alarm fired — generating glucose value");

        float value = GlucoseSimulator.generateNextValue();
        long timestamp = System.currentTimeMillis();

        DbTools.add_data(value, timestamp);

        GlucoseSimulator.notifyCallback(value, timestamp);

        GlucoseSimulator.scheduleNext(context);
    }
}