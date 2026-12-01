package com.test.feature.auth.data;

import static android.content.Context.MODE_PRIVATE;

import android.content.Context;
import android.content.SharedPreferences;

import com.test.core.database.DBHelper;
import com.test.core.database.DbTools;

public class AuthData {
    private static SharedPreferences prefs;
    private static SharedPreferences.Editor editor;
    public AuthData(Context context) {
        this.prefs = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE);
        this.editor = prefs.edit();
        // Инициализация БД тоже требует контекст
        DBHelper dbHelper = new DBHelper(context);
        DbTools.init(dbHelper);
    }
    public SharedPreferences.Editor getEditor() {
        return editor;
    }
    public static boolean isAuthorized(){
        return prefs.contains("email");
    }
    public void setGLucometer(String text){
        switch(text) {
            case "Ottai":
                editor.putString("glucometer", "ottai");
                break;
            case "Aidex":
                editor.putString("glucometer", "aidex");
                break;
        }
    }
    public static void registUser(String user_name, String user_email, String user_pass,String access_token){
        editor.putString("email", user_email);
        editor.putString("password", user_pass);
        editor.putString("username", user_name);
        editor.putString("lower_limit_glucose", "5");
        editor.putString("upper_limit_glucose", "10");
        editor.putString("access_token", access_token);
        editor.apply();
    }
    public static void loginUser(String user_name, String user_email, String user_pass,String access_token){
        editor.putString("email", user_email);
        editor.putString("password", user_pass);
        editor.putString("username", user_name);
        editor.putString("access_token", access_token);
        editor.apply();
    }
    public static void getPreferences(){

    }
}
