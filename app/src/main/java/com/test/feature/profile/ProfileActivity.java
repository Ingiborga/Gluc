package com.test.feature.profile;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.test.R;
import com.test.core.database.DbTools;
import com.test.core.server.ServerConnector;
import com.test.feature.analyze.GraphActivity;
import com.test.feature.auth.AuthActivity;
import com.test.feature.auth.data.AuthCallback;
import com.test.feature.auth.data.AuthData;
import com.test.feature.main.MainActivity;
import com.test.feature.profile.data.ProfileCallback;
import com.test.feature.profile.data.ProfileData;

import java.io.IOException;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class ProfileActivity extends AppCompatActivity {
    TextView upper_limit_glucose;
    TextView lower_limit_glucose;
    ProfileData profileData;
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_account);
        profileData = new ProfileData(this);
        TextView user_login=findViewById(R.id.user_login);
        user_login.setText(profileData.getUsername());

        upper_limit_glucose=findViewById(R.id.upper_limit_glucose);
        upper_limit_glucose.setHint("Верхняя граница: "+profileData.getUpperLimit());

        lower_limit_glucose=findViewById(R.id.lower_limit_glucose);
        lower_limit_glucose.setHint("Нижняя граница: "+profileData.getLowerLimit());

        findViewById(R.id.ottai).setOnClickListener((view)->onRadioButtonClicked(view));
        // устанавливаем обработчики для кнопок
        findViewById(R.id.aidex).setOnClickListener((view)->onRadioButtonClicked(view));
        RadioGroup radioGroup = findViewById(R.id.group);
        String sensorType = profileData.getGlucometer();
        if (sensorType.equals("ottai")) {
            radioGroup.check(R.id.ottai);
        } else {
            radioGroup.check(R.id.aidex);
        }

        BottomNavigationView bottomNavigationView = findViewById(R.id.bottomNavigationView);
        bottomNavigationView.setSelectedItemId(R.id.action_profile);

        bottomNavigationView.setOnItemSelectedListener(item -> {
            int id = item.getItemId();

            if (id == R.id.action_profile) {
                // Остаемся на главном экране
                return true;
            } else if (id == R.id.action_glucose) {
                startActivity(new Intent(this, MainActivity.class));
                overridePendingTransition(0, 0);
                finish();
                return true;
            } else if (id == R.id.action_graph) {
                startActivity(new Intent(this, GraphActivity.class));
                overridePendingTransition(0, 0);
                finish();
                return true;
            }

            return false;
        });

        String login = profileData.getUsername();
        List<ServerConnector.GlucoseRecord> data = DbTools.get_data_to_server(ProfileActivity.this);
        ServerConnector.SendDataRequest(
                getApplicationContext(),
                login,
                data,
                new ProfileCallback(this, body -> {
                    Log.d("ServerConnector", "Access Token: " + body.status);
                    // Обновление UI
                })
        );
    }
    public void onRadioButtonClicked(View view) {
        RadioButton radio = (RadioButton) view;
        // если переключатель отмечен
        boolean checked = radio.isChecked();
        // получаем текст нажатой радиокнопки
        String text = radio.getText().toString();
        // Получаем нажатый переключатель
        profileData.changeGlucometer(text);
    }
    public void ApplySettings(View view){
        ProfileData.changeLimits(String.valueOf(lower_limit_glucose.getText()),String.valueOf(upper_limit_glucose.getText()));
        Toast.makeText(this, "Настройки сохранены", Toast.LENGTH_SHORT).show();

    }
    public void LogoutAcc(View view){
        profileData.logout();
        startActivity(new Intent(this, AuthActivity.class));
        overridePendingTransition(0, 0);
        finish();
    }
    @Override
    protected void onResume() {//при запуске страницы запускаются сервисы по чтению глюкозы
        super.onResume();

        //при нажатии кнопок сохранение данных локально и отправка на сервер

    }

    @Override
    protected void onPause() {
        super.onPause();

    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        //Intent intent = new Intent(this, BroadcastService.class);
        //stopService(intent);
        //BroadcastReceiver.setCallback(null);
    }

}