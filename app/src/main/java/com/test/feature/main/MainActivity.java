package com.test.feature.main;

import static com.test.core.server.ServerConnector.SendDataRequest;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;
import android.widget.Toast;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.test.R;
import com.test.core.ble.BleFactory;
import com.test.feature.auth.data.AuthData;
import com.test.feature.main.data.GlucoseData;
import com.test.feature.main.data.GlucoseSource;
import com.test.feature.main.data.MainData;
import com.test.feature.profile.ProfileActivity;
import com.test.core.ble.BleDataCallback;
import com.test.core.ble.mock.GlucoseSimulator;
import com.test.feature.analyze.GraphActivity;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {
    private static final int PERMISSION_REQUEST_CODE = 100;

    //private BroadcastReceiver libreReceiver;
    private TextView glucoseValueText;
    private String TAG = "MAIN";
    private TextView timestampText;
    private TextView statusText;
    private SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private GlucoseSource glucoseSource;
    private MainData mainData;
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        glucoseSource = new GlucoseSource(getApplicationContext());
        Log.e(TAG, "Glucose started");

        glucoseValueText = findViewById(R.id.glucoseValueText);
        mainData = new MainData(this);

        timestampText = findViewById(R.id.timestampText);
        statusText = findViewById(R.id.statusText);
        float curr_gluc = MainData.GetLastGlucose();

        if (curr_gluc>0){
            glucoseValueText.setText(String.format(Locale.US, "%.1f", curr_gluc));
            long timestamp = MainData.GetLastGlucoseTimestamp();
            SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
            timestampText.setText("Last update: " + sdf.format(new Date(timestamp)));
        }
        else {
            glucoseValueText.setText(String.format(Locale.US, "%.1f", "???"));
            long timestamp = 000000;
            SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
            timestampText.setText("Last update: " + sdf.format(new Date(timestamp)));
        }

        BottomNavigationView bottomNavigationView = findViewById(R.id.bottomNavigationView);
        bottomNavigationView.setSelectedItemId(R.id.action_glucose);

        bottomNavigationView.setOnItemSelectedListener(item -> {
            int id = item.getItemId();

            if (id == R.id.action_glucose) {
                // Остаемся на главном экране
                return true;
            } else if (id == R.id.action_profile) {
                startActivity(new Intent(this, ProfileActivity.class));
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
        checkPermissions();
        BleFactory.init(getApplicationContext());

        BleFactory.setCallback(new BleDataCallback() {
            @Override public void onGlucoseDataReceived(float v, long ts) {
                runOnUiThread(() -> updateGlucoseDisplay(v, ts));
            }
            @Override
            public void onDeviceStatusChanged(String status) {
                // "scanning", "connecting", "connected", "auth_ok", "disconnected"...
                if (statusText != null) statusText.setText("Status: " + status);            }

            @Override
            public void onCurrentGlucose(float mmol, long ts) {

            }

            @Override
            public void onError(String error) {
                if (statusText != null) statusText.setText("Status: " + error);
            }

            @Override
            public void onDeviceFound(String deviceName, String deviceAddress, int rssi) {
                // опционально — показать найденные устройства в списке
            }
        });
        BleFactory.connect("AiDEX X-XXXXXXXX");



        /*glucoseSource.start(new GlucoseData() {
            @Override public void onGlucose(float mmol, long ts) {
                main.post(() -> updateGlucoseDisplay(mmol, ts));
            }
            @Override public void onStatus(String status) {
                main.post(() -> {
                    if (statusText != null) statusText.setText("Status: " + status);
                });
            }
        });*/


    }
    private void updateGlucoseDisplay(float glucoseMmolL, long timestamp) {//в окошечки приходят значения клюкозы
        if (glucoseValueText != null) {
            glucoseValueText.setText(String.format(Locale.US, "%.1f", glucoseMmolL));
        }
        if (timestampText != null) {
            SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
            timestampText.setText("Last update: " + sdf.format(new Date(timestamp)));
        }
        Log.e("MainActivity", String.format("Glucose updated: %.1f mmol/L (%.0f mg/dL)",
                glucoseMmolL, glucoseMmolL * 18.0f));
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

    private void checkPermissions() {
        String[] permissions;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions = new String[]{
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.POST_NOTIFICATIONS
            };
        } else {
            permissions = new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
            };
        }

        boolean allGranted = true;
        for (String permission : permissions) {
            if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
                allGranted = false;
                break;
            }
        }

        if (!allGranted) {
            ActivityCompat.requestPermissions(this, permissions, PERMISSION_REQUEST_CODE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST_CODE) {
            boolean allGranted = true;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
            }
            if (allGranted) {
                Toast.makeText(this, "Permissions granted", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Permissions required", Toast.LENGTH_LONG).show();
            }
        }
    }
}