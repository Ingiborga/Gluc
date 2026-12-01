package com.test.feature.auth;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Toast;

import com.test.feature.auth.data.AuthCallback;
import com.test.feature.auth.data.AuthData;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Call;

import androidx.appcompat.app.AppCompatActivity;

import com.test.feature.main.MainActivity;
import com.test.core.server.ServerConnector;

import com.test.R;
import com.test.core.broadcast.BroadcastService;

import java.io.IOException;

public class AuthActivity extends AppCompatActivity {

    //private BroadcastReceiver libreReceiver;
    private AuthData authData;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);
        authData = new AuthData(this);
        /*libreReceiver = new BroadcastReceiver();
        IntentFilter filter = new IntentFilter();
        filter.addAction("com.librelink.app.ThirdPartyIntegration.GLUCOSE_READING");

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(libreReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(libreReceiver, filter);
        }
*/
        Intent serviceIntent = new Intent(this, BroadcastService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
        //проверка авторизации
        if (AuthData.isAuthorized()) {
            navigateToMain();
            return;
        }
        //radiogroup
        findViewById(R.id.ottai).setOnClickListener((view)->onRadioButtonSensorClicked(view));
        // устанавливаем обработчики для кнопок
        findViewById(R.id.aidex).setOnClickListener((view)->onRadioButtonSensorClicked(view));
    }

    public void onRadioButtonSensorClicked(View view) {
        RadioButton radio = (RadioButton) view;
        // если переключатель отмечен
        // получаем текст нажатой радиокнопки
        String text = radio.getText().toString();
        authData.setGLucometer(text);
    }
    public String log_or_auth(View view) {
        RadioGroup radio = findViewById(R.id.login_auth);        // если переключатель отмечен
        // получаем текст нажатой радиокнопки
        int selectedId = radio.getCheckedRadioButtonId();
        String text="";
        if (selectedId == R.id.register) {
            text = ((RadioButton) findViewById(selectedId)).getText().toString();
        } else if (selectedId == R.id.login) {
            text = ((RadioButton) findViewById(selectedId)).getText().toString();
        }
        return text;
    }
    public void PushButton(View view) throws IOException {
        EditText user_email = findViewById(R.id.editTextTextEmailAddress);
        EditText user_pass = findViewById(R.id.editTextTextPassword);
        EditText user_name = findViewById(R.id.editTextTextUsername);

        //сохранение в память
        String mailtext = user_email.getText().toString();
        String passtext = user_pass.getText().toString();
        String nametext = user_name.getText().toString();

        if (passtext.length()<8){
            Toast.makeText(this, "Пароль должен содержать не менее 8 символов", Toast.LENGTH_LONG).show();
            return;
        }
        if (!mailtext.contains("@")){
            Toast.makeText(this, "Некорректный формат почты", Toast.LENGTH_LONG).show();
            return;
        }
        if (mailtext.isEmpty()) {
            Toast.makeText(this, "Введите почту", Toast.LENGTH_SHORT).show();
            return;
        }
        if (passtext.isEmpty()) {
            Toast.makeText(this, "Введите пароль", Toast.LENGTH_SHORT).show();
            return;
        }
        switch(log_or_auth(view)) {
            case "Регистрация":
                if (nametext.isEmpty()) {
                    Toast.makeText(this, "Введите Имя", Toast.LENGTH_SHORT).show();
                    return;
                }
                ServerConnector.RegisterRequest(mailtext, passtext, nametext,
                        new AuthCallback(this, body -> {
                            AuthData.loginUser(nametext, mailtext, passtext, body.access_token);
                            navigateToMain();
                        }));
                //КОСТЫЛЬЬ
                String access_token = "kowefjpkowmvpowskvgko";
                AuthData.registUser(nametext,mailtext,passtext,access_token);
                navigateToMain();
                break;
            case "Вход":
                ServerConnector.LoginRequest(mailtext, passtext, new AuthCallback(this, body -> {
                    AuthData.loginUser(nametext, mailtext, passtext, body.access_token);
                    navigateToMain();
                }));
                break;
            default:
                Toast.makeText(this, "Выберите действие", Toast.LENGTH_SHORT).show();
                break;
        }

    }
    private void navigateToMain() {
        Intent intent = new Intent(AuthActivity.this, MainActivity.class);
        startActivity(intent);
        overridePendingTransition(0, 0);
        finish();
    }
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    @Override
    protected void onResume() {
        super.onResume();
    }
    @Override
    protected void onPause() {
        super.onPause();

    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

    }

}