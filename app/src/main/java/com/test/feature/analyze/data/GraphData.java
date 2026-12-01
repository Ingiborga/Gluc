package com.test.feature.analyze.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.test.core.database.DBHelper;
import com.test.core.database.DbTools;

public class GraphData {
    private static SharedPreferences prefs;
    private static SharedPreferences.Editor editor;
    public GraphData(Context context) {
        this.prefs = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE);
        this.editor = prefs.edit();
        // Инициализация БД тоже требует контекст
        DBHelper dbHelper = new DBHelper(context);
        DbTools.init(dbHelper);
    }
    public SharedPreferences.Editor getEditor() {
        return editor;
    }
    public static String getLowerLimit(){
        return prefs.getString("lower_limit_glucose","4");
    }
    public static String getUpperLimit(){
        return prefs.getString("upper_limit_glucose","10");
    }
    public static float GetLastGlucose(){
        if (prefs.contains("last_glucose_timestamp")) return prefs.getFloat("last_glucose_Mmoll", 0);
        else return -1f;
    }
    public static long GetLastGlucoseTimestamp(){
        if (prefs.contains("last_glucose_timestamp")) return prefs.getLong("timestamp", System.currentTimeMillis());
        else return -1;
    }
}
