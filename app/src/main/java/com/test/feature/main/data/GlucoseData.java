package com.test.feature.main.data;

public interface GlucoseData {
    void onGlucose(float mmol, long timestamp);
    void onStatus(String status);
}