package com.aitor.vpetaviso;

import android.annotation.SuppressLint;
import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

@SuppressLint("MissingPermission")
public class MainActivity extends Activity {
    private static final int REQ_PERMS = 1;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView status;

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            status.setText(VpetService.lastText);
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        status = findViewById(R.id.status);

        findViewById(R.id.btnStart).setOnClickListener(v -> askPermissionsThenStart());
        findViewById(R.id.btnStop).setOnClickListener(v -> stopService(new Intent(this, VpetService.class)));
        findViewById(R.id.btnForget).setOnClickListener(v -> {
            stopService(new Intent(this, VpetService.class));
            VpetService.forget(this);
            status.setText("Vpet olvidado. Dale a Conectar para buscarlo otra vez.");
        });
        findViewById(R.id.btnBattery).setOnClickListener(v -> {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
            startActivity(i);
        });
    }

    @Override protected void onResume() { super.onResume(); handler.post(refresh); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(refresh); }

    private String[] neededPermissions() {
        List<String> p = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            p.add(Manifest.permission.BLUETOOTH_SCAN);
            p.add(Manifest.permission.BLUETOOTH_CONNECT);
        } else {
            p.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS);
        List<String> missing = new ArrayList<>();
        for (String s : p) if (checkSelfPermission(s) != PackageManager.PERMISSION_GRANTED) missing.add(s);
        return missing.toArray(new String[0]);
    }

    private void askPermissionsThenStart() {
        String[] missing = neededPermissions();
        if (missing.length > 0) requestPermissions(missing, REQ_PERMS);
        else startListening();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code != REQ_PERMS) return;
        if (neededPermissions().length == 0) startListening();
        else status.setText("Sin los permisos de Bluetooth y notificaciones no puedo avisarte.");
    }

    private void startListening() {
        startForegroundService(new Intent(this, VpetService.class));
        status.setText("Buscando tu vpet…");
    }
}
