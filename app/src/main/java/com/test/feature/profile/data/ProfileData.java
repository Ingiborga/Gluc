package com.test.feature.profile.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.test.core.database.DBHelper;
import com.test.core.database.DbTools;

public class ProfileData {
    private static SharedPreferences prefs;
    private static SharedPreferences.Editor editor;
    public ProfileData(Context context) {
        this.prefs = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE);
        this.editor = prefs.edit();
        // Инициализация БД тоже требует контекст
        DBHelper dbHelper = new DBHelper(context);
        DbTools.init(dbHelper);
    }
    public static String getUsername(){
        return prefs.getString("username", "user");
    }
    public static String getLowerLimit(){
        return prefs.getString("lower_limit_glucose","4");
    }
    public static String getUpperLimit(){
        return prefs.getString("upper_limit_glucose","10");
    }
    public static String getGlucometer(){
        return prefs.getString("glucometer", "aidex");
    }
    public static void changeGlucometer(String text){
        switch(text) {
            case "Ottai":
                editor.putString("glucometer", "ottai");
                editor.apply();
                break;
            case "Aidex":
                editor.putString("glucometer", "aidex");
                editor.apply();
                break;
            default: break;
        }
    }
    public static void changeLimits(String lowerLimit,String upperLimit){
        if (lowerLimit!=""){
            editor.putString("lower_limit_glucose", lowerLimit);
        }
        if (upperLimit!=""){
            editor.putString("upper_limit_glucose", upperLimit);
        }
        editor.apply();
    }
    public static void logout(){
        prefs.edit().remove("email").apply();
        prefs.edit().remove("password").apply();
        editor.apply();
    }
}
