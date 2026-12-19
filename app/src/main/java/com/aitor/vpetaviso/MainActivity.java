package com.aitor.vpetaviso;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

@SuppressLint("MissingPermission")
public class MainActivity extends Activity {
    private static final int REQ_PERMS = 1;
    private static final int BG = 0xFF101828, CARD = 0xFF1E2A44, ACCENT = 0xFF7FE3B0, TEXT2 = 0xFF9FB3D9;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private float d;
    private View pageHome, pageAlerts, pageSettings;
    private final TextView[] tabs = new TextView[3];
    private StatsView stats;
    private TextView alertsText, settingsStatus;
    private SharedPreferences prefs;

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            stats.invalidate();
            String log = VpetService.log(MainActivity.this);
            alertsText.setText(log.isEmpty() ? "Aún no hay avisos.\n\nCuando tu Digimon te llame, enferme o muera, aparecerá aquí." : log);
            settingsStatus.setText(VpetService.lastText);
            handler.postDelayed(this, 700);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("vpet", MODE_PRIVATE);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(CARD);
        if (getActionBar() != null) getActionBar().hide();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        pageHome = buildHome();
        pageAlerts = buildAlerts();
        pageSettings = buildSettings();
        content.addView(pageHome);
        content.addView(pageAlerts);
        content.addView(pageSettings);

        root.addView(buildNav(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (64 * d)));
        // Android 15 dibuja la app por debajo de las barras del sistema: dejamos su hueco arriba y abajo
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom, left, right;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout());
                top = bars.top; bottom = bars.bottom; left = bars.left; right = bars.right;
            } else {
                top = insets.getSystemWindowInsetTop(); bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft(); right = insets.getSystemWindowInsetRight();
            }
            v.setPadding(left, top, right, bottom);
            return insets;
        });
        setContentView(root);
        select(0);

        // si ya hay permisos, empieza a escuchar solo al abrir la app
        if (neededPermissions().length == 0 && !VpetService.running) startListening();
    }

    @Override protected void onResume() { super.onResume(); handler.post(refresh); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(refresh); }

    // ------------------------------------------------------------------ paginas

    private View buildHome() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        VpetView scene = new VpetView(this);
        FrameLayout sceneBox = new FrameLayout(this);
        GradientDrawable clip = new GradientDrawable();
        clip.setCornerRadius(26 * d);
        clip.setColor(CARD);
        sceneBox.setBackground(clip);
        sceneBox.setClipToOutline(true);
        sceneBox.addView(scene);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        lp.setMargins((int) (12 * d), (int) (12 * d), (int) (12 * d), (int) (4 * d));
        l.addView(sceneBox, lp);
        stats = new StatsView(this);
        l.addView(stats);
        return l;
    }

    private View buildAlerts() {
        ScrollView sv = new ScrollView(this);
        LinearLayout l = column();
        l.addView(title("Historial de avisos"));
        alertsText = new TextView(this);
        alertsText.setTextColor(Color.WHITE);
        alertsText.setTextSize(15);
        alertsText.setLineSpacing(8 * d, 1);
        alertsText.setPadding((int) (18 * d), (int) (16 * d), (int) (18 * d), (int) (16 * d));
        alertsText.setBackground(round(CARD, 18));
        l.addView(alertsText, wrap());
        l.addView(button("Borrar historial", 0xFF3B4A6B, v -> prefs.edit().remove("log").apply()));
        sv.addView(l);
        return sv;
    }

    private View buildSettings() {
        ScrollView sv = new ScrollView(this);
        LinearLayout l = column();
        l.addView(title("Ajustes"));
        settingsStatus = new TextView(this);
        settingsStatus.setTextColor(TEXT2);
        settingsStatus.setTextSize(14);
        settingsStatus.setPadding((int) (16 * d), (int) (12 * d), (int) (16 * d), (int) (12 * d));
        settingsStatus.setBackground(round(CARD, 14));
        l.addView(settingsStatus, wrap());

        l.addView(button("Conectar con mi vpet", 0xFF2E7D5B, v -> askPermissionsThenStart()));
        l.addView(button("Dejar de escuchar", 0xFF3B4A6B, v -> stopService(new Intent(this, VpetService.class))));
        l.addView(button("Olvidar vpet (buscar otro)", 0xFF3B4A6B, v -> {
            stopService(new Intent(this, VpetService.class));
            VpetService.forget(this);
            askPermissionsThenStart();
        }));

        Switch vib = new Switch(this);
        vib.setText("Vibrar con los avisos");
        vib.setTextColor(Color.WHITE);
        vib.setTextSize(16);
        vib.setChecked(prefs.getBoolean("vibrate", true));
        vib.setPadding((int) (16 * d), (int) (14 * d), (int) (16 * d), (int) (14 * d));
        vib.setBackground(round(CARD, 14));
        vib.setOnCheckedChangeListener((btn, on) -> prefs.edit().putBoolean("vibrate", on).apply());
        l.addView(vib, wrap());

        l.addView(button("Batería: que no cierre la app", 0xFF8A5A2B, v ->
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())))));

        TextView help = new TextView(this);
        help.setTextColor(TEXT2);
        help.setTextSize(13);
        help.setText("La app se queda escuchando aunque bloquees el móvil. Si apagas el vpet, lo vuelve a buscar sola y se reconecta al encenderlo. Si el móvil la cierra, en Batería elige \"Sin restricciones\".");
        help.setPadding((int) (6 * d), (int) (14 * d), (int) (6 * d), 0);
        l.addView(help, wrap());
        sv.addView(l);
        return sv;
    }

    private View buildNav() {
        LinearLayout nav = new LinearLayout(this);
        nav.setBackgroundColor(CARD);
        String[] names = {"🏠  Inicio", "🔔  Avisos", "⚙️  Ajustes"};
        for (int i = 0; i < 3; i++) {
            TextView tv = new TextView(this);
            tv.setText(names[i]);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(15);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            final int idx = i;
            tv.setOnClickListener(v -> select(idx));
            tabs[i] = tv;
            nav.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
        return nav;
    }

    private void select(int i) {
        pageHome.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
        pageAlerts.setVisibility(i == 1 ? View.VISIBLE : View.GONE);
        pageSettings.setVisibility(i == 2 ? View.VISIBLE : View.GONE);
        for (int k = 0; k < 3; k++) tabs[k].setTextColor(k == i ? ACCENT : TEXT2);
    }

    // ------------------------------------------------------------------ piezas de interfaz

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding((int) (16 * d), (int) (16 * d), (int) (16 * d), (int) (16 * d));
        return l;
    }

    private TextView title(String s) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(24);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding((int) (4 * d), (int) (6 * d), 0, (int) (14 * d));
        return tv;
    }

    private GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusDp * d);
        return g;
    }

    private LinearLayout.LayoutParams wrap() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, (int) (6 * d), 0, (int) (6 * d));
        return lp;
    }

    private TextView button(String s, int color, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(16);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, (int) (16 * d), 0, (int) (16 * d));
        tv.setBackground(round(color, 16));
        tv.setOnClickListener(l);
        tv.setLayoutParams(wrap());
        return tv;
    }

    // ------------------------------------------------------------------ permisos y servicio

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
        else VpetService.lastText = "Sin los permisos de Bluetooth y notificaciones no puedo avisarte.";
    }

    private void startListening() {
        startForegroundService(new Intent(this, VpetService.class));
    }
}
