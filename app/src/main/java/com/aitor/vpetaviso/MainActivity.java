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
import android.app.AlertDialog;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.Toast;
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
    private View pageHome, pageAlerts, pageSettings, pageMap, pageGuide;
    private final TextView[] tabs = new TextView[5];
    private LinearLayout mapList, guideList;
    private int mapShownArea = -1, mapShownUnl = -1, guideShownFor = -2;
    private int guideFocus = -1;           // Digimon que se ensena en la guia (-1 = el tuyo)
    private boolean guideFilter = true;
    private FrameLayout overlay;
    private TextView headName, headEvo, banner;
    private int shownMsgSeq = -1;
    private long expectReplyUntil = 0;
    private int currentTab = 0;
    private StatsView stats;
    private TextView alertsText, settingsStatus;
    private SharedPreferences prefs;

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            stats.invalidate();
            updateHeader();
            if (VpetService.vMsgSeq != shownMsgSeq) {
                if (shownMsgSeq != -1 && System.currentTimeMillis() < expectReplyUntil) { showReply(VpetService.vMsg); expectReplyUntil = 0; }
                shownMsgSeq = VpetService.vMsgSeq;
            } else if (expectReplyUntil != 0 && System.currentTimeMillis() > expectReplyUntil) {
                // la orden no tuvo respuesta: lo decimos en vez de no hacer nada
                expectReplyUntil = 0;
                String e = VpetService.lastSendError;
                showReply(e.isEmpty() ? "No hubo respuesta del vpet, prueba otra vez" : e);
            }
            String log = VpetService.log(MainActivity.this);
            alertsText.setText(log.isEmpty() ? "Aún no hay avisos.\n\nCuando tu Digimon te llame, enferme o muera, aparecerá aquí." : log);
            settingsStatus.setText(VpetService.lastText);
            if (VpetService.vArea != mapShownArea || VpetService.vAreaUnl != mapShownUnl) buildMapList();
            if (guideFocus < 0 && guideFilter && VpetService.vId != guideShownFor) buildGuideList();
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
        Assets.load(this);
        pageHome = buildHome();
        pageMap = buildMap();
        pageGuide = buildGuide();
        pageAlerts = buildAlerts();
        pageSettings = buildSettings();
        content.addView(pageHome);
        content.addView(pageMap);
        content.addView(pageGuide);
        content.addView(pageAlerts);
        content.addView(pageSettings);
        overlay = new FrameLayout(this);
        overlay.setVisibility(View.GONE);
        overlay.setBackgroundColor(0xAA000000);
        content.addView(overlay);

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
        currentTab = -1;
        select(0);

        // si ya hay permisos, empieza a escuchar solo al abrir la app
        if (neededPermissions().length == 0 && !VpetService.running) startListening();
    }

    @Override protected void onResume() { super.onResume(); handler.post(refresh); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(refresh); }

    // ------------------------------------------------------------------ paginas

    private View buildHome() {
        ScrollView sv = new ScrollView(this);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(0, (int) (6 * d), 0, (int) (10 * d));

        // cabecera: nombre y tiempo para digievolucionar
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding((int) (18 * d), (int) (6 * d), (int) (18 * d), (int) (4 * d));
        headName = new TextView(this);
        headName.setTextColor(Color.WHITE);
        headName.setTextSize(26);
        headName.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        headName.setShadowLayer(12 * d, 0, 0, 0x887FE3B0);
        headEvo = new TextView(this);
        headEvo.setTextColor(ACCENT);
        headEvo.setTextSize(14);
        headEvo.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(headName);
        head.addView(headEvo);
        l.addView(head);

        // escena del Digimon (mas pequena) con el cartel de respuesta encima
        FrameLayout sceneBox = new FrameLayout(this);
        GradientDrawable clip = new GradientDrawable();
        clip.setCornerRadius(26 * d);
        clip.setColor(CARD);
        clip.setStroke((int) (3 * d), 0xFF2C3E66);
        sceneBox.setBackground(clip);
        sceneBox.setClipToOutline(true);
        sceneBox.addView(new VpetView(this));
        banner = new TextView(this);
        banner.setTextColor(Color.WHITE);
        banner.setTextSize(16);
        banner.setTypeface(Typeface.DEFAULT_BOLD);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding((int) (18 * d), (int) (8 * d), (int) (18 * d), (int) (8 * d));
        banner.setBackground(round(0xDD101828, 20));
        banner.setAlpha(0f);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        bp.topMargin = (int) (12 * d);
        sceneBox.addView(banner, bp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (300 * d), (int) (210 * d));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.setMargins(0, (int) (6 * d), 0, (int) (10 * d));
        l.addView(sceneBox, lp);

        l.addView(buildActions());
        stats = new StatsView(this);
        l.addView(stats);
        sv.addView(l);
        return sv;
    }

    private void updateHeader() {
        boolean live = VpetService.connected && VpetService.vId >= 0;
        String name = live ? VpetService.vName : prefs.getString("lastName", "Tu Digimon");
        headName.setText(name);
        String evo;
        if (!live) evo = VpetService.running ? "Buscando tu vpet…" : "Sin conectar";
        else if (VpetService.vDead != 0) evo = "Ha muerto…";
        else if (VpetService.vEvoMin < 0) evo = VpetService.version >= 3 ? "✨ Forma final" : "Actualiza el vpet para ver la evolución";
        else if (VpetService.vEvoMin == 0) evo = "✨ ¡Va a digievolucionar!";
        else {
            int m = VpetService.vEvoMin, dd = m / 1440, hh = (m % 1440) / 60, mm = m % 60;
            evo = "⏳ Digievoluciona en " + (dd > 0 ? dd + " d " : "") + (hh > 0 || dd > 0 ? hh + " h " : "") + mm + " min";
        }
        headEvo.setText(evo);
    }

    private void showReply(String msg) {
        if (msg == null || msg.isEmpty()) return;
        boolean bad = msg.startsWith("No") || msg.startsWith("El vpet") || msg.startsWith("Esta") || msg.startsWith("Es ") || msg.startsWith("Ocupado")
                || msg.startsWith("Zona bloq") || msg.startsWith("Aun");
        if (bad) Sfx.error(this); else if (msg.contains("PERFECTO")) Sfx.fanfare(this); else Sfx.ok(this);
        banner.setText((bad ? "⚠️ " : "✅ ") + msg);
        banner.animate().cancel();
        banner.setTranslationY(-30 * d);
        banner.animate().alpha(1f).translationY(0).setStartDelay(0).setDuration(220)
                .setInterpolator(new android.view.animation.OvershootInterpolator(2f))
                .withEndAction(() -> banner.animate().alpha(0f).setStartDelay(1800).setDuration(400).start())
                .start();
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

        Switch snd = new Switch(this);
        snd.setText("Sonidos 8 bits");
        snd.setTextColor(Color.WHITE);
        snd.setTextSize(16);
        snd.setChecked(prefs.getBoolean("sounds", true));
        snd.setPadding((int) (16 * d), (int) (14 * d), (int) (16 * d), (int) (14 * d));
        snd.setBackground(round(CARD, 14));
        snd.setOnCheckedChangeListener((btn, on) -> { prefs.edit().putBoolean("sounds", on).apply(); if (on) Sfx.ok(this); });
        l.addView(snd, wrap());

        l.addView(button("🔔 Probar un aviso", 0xFF2E5B8A, v -> VpetService.testAlert(this)));
        l.addView(button("Notificaciones de la app", 0xFF3B4A6B, v -> {
            Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(i);
        }));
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
        String[] icons = {"home", "map", "book", "bell", "gear"};
        String[] names = {"Inicio", "Mapa", "Guía", "Avisos", "Ajustes"};
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            final String ic = icons[i];
            TextView tv = new TextView(this) {
                @Override protected void onDraw(android.graphics.Canvas c) {
                    float w = getWidth(), h = getHeight(), s = h * 0.42f;
                    if (currentTab == idx) {
                        android.graphics.Paint g = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                        g.setColor(0x337FE3B0);
                        c.drawRoundRect(new android.graphics.RectF(w * 0.12f, h * 0.08f, w * 0.88f, h * 0.92f), 16 * d, 16 * d, g);
                    }
                    Icons.draw(c, ic, new android.graphics.RectF(w / 2 - s / 2, h * 0.1f, w / 2 + s / 2, h * 0.1f + s));
                    super.onDraw(c);
                }
            };
            tv.setText(names[i]);
            tv.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
            tv.setPadding(0, 0, 0, (int) (8 * d));
            tv.setTextSize(11);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setOnClickListener(v -> {
                if (currentTab != idx) Sfx.tab(this);
                v.setScaleX(0.85f); v.setScaleY(0.85f);
                v.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start();
                select(idx);
            });
            tabs[i] = tv;
            nav.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
        return nav;
    }

    private void select(int i) {
        View[] pages = {pageHome, pageMap, pageGuide, pageAlerts, pageSettings};
        boolean changed = i != currentTab;
        currentTab = i;
        for (int k = 0; k < 5; k++) {
            if (k == i) {
                pages[k].setVisibility(View.VISIBLE);
                if (changed) {   // transicion: aparece subiendo un poco
                    pages[k].setAlpha(0f);
                    pages[k].setTranslationY(24 * d);
                    pages[k].animate().alpha(1f).translationY(0).setDuration(240).start();
                }
            } else pages[k].setVisibility(View.GONE);
            tabs[k].setTextColor(k == i ? ACCENT : TEXT2);
            tabs[k].invalidate();
        }
    }

    // ------------------------------------------------------------------ acciones (mandan ordenes al vpet)

    private View buildActions() {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding((int) (10 * d), 0, (int) (10 * d), 0);
        Object[][] acts = {
                {"meat", "Comer", 0xFFFF8A5B, 0xFFB8412A, (Runnable) () -> act((byte) 2)},
                {"pill", "Vitamina", 0xFFFF6FA0, 0xFFA02458, (Runnable) () -> act((byte) 3)},
                {"dumbbell", "Entrenar", 0xFF6C8CFF, 0xFF2A3F9E, (Runnable) this::showTrain},
                {"heal", "Curar", 0xFF4FD68C, 0xFF1C7A4A, (Runnable) () -> act((byte) 5)},
                {"bulb", "Luz", 0xFFFFC94D, 0xFFB57A12, (Runnable) () -> act((byte) 6, (byte) (VpetService.vLights != 0 ? 0 : 1))},
                {"broom", "Limpiar", 0xFF4CC3D9, 0xFF1D6F86, (Runnable) () -> act((byte) 7)},
                {"swords", "Pelear", 0xFFFF5A5F, 0xFF9B1F2F, (Runnable) this::showBattle},
                {"map", "Zonas", 0xFFB68CFF, 0xFF5B34B5, (Runnable) () -> select(1)},
        };
        LinearLayout row = null;
        for (int i = 0; i < acts.length; i++) {
            if (i % 4 == 0) {
                row = new LinearLayout(this);
                grid.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (88 * d)));
            }
            Object[] a = acts[i];
            GameButton gb = new GameButton(this, (String) a[0], (String) a[1], (int) a[2], (int) a[3]);
            gb.onPress((Runnable) a[4]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            lp.setMargins((int) (4 * d), (int) (4 * d), (int) (4 * d), (int) (4 * d));
            row.addView(gb, lp);
        }
        return grid;
    }

    /** Manda la orden; si no se puede, explica por que. */
    private boolean act(byte... cmd) {
        if (VpetService.send(cmd)) { expectReplyUntil = System.currentTimeMillis() + 5000; return true; }
        Sfx.error(this);
        String why = !VpetService.connected ? "El vpet no está conectado"
                : "Sube el firmware nuevo al vpet para usar esto";
        Toast.makeText(this, why, Toast.LENGTH_SHORT).show();
        return false;
    }

    private void showTrain() {
        if (!VpetService.connected || VpetService.version < 2) { act((byte) 4, (byte) 1); return; }
        overlay.removeAllViews();
        TrainView tv = new TrainView(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (360 * d), Gravity.CENTER);
        lp.setMargins((int) (16 * d), 0, (int) (16 * d), 0);
        overlay.addView(tv, lp);
        overlay.setVisibility(View.VISIBLE);
        overlay.setOnClickListener(v -> overlay.setVisibility(View.GONE));     // tocar fuera = cancelar
        tv.setListener(power -> {
            overlay.setVisibility(View.GONE);
            if (power == 4) Sfx.fanfare(this);
            act((byte) 4, (byte) power);
        });
    }

    private void showBattle() {
        String[] opts = {"Combate libre", "Combate en tu zona (" + areaName(VpetService.vArea) + ")", "Contra el móvil de un amigo (próximamente)"};
        new AlertDialog.Builder(this)
                .setTitle("¿Contra quién?")
                .setItems(opts, (dlg, which) -> {
                    if (which == 0) act((byte) 9, (byte) 0);
                    else if (which == 1) act((byte) 9, (byte) 1);
                    else Toast.makeText(this, "Lo terminamos más adelante 😉", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private String areaName(int i) { return i >= 0 && i < Assets.areas.size() ? Assets.areas.get(i).name : "?"; }

    // ------------------------------------------------------------------ mapa de zonas

    private View buildMap() {
        ScrollView sv = new ScrollView(this);
        LinearLayout l = column();
        l.addView(title("Mapa"));
        TextView help = new TextView(this);
        help.setTextColor(TEXT2);
        help.setTextSize(13);
        help.setText("Toca una zona para llevar a tu Digimon. Las zonas se desbloquean al vencer al jefe de la anterior.");
        help.setPadding((int) (4 * d), 0, 0, (int) (8 * d));
        l.addView(help);
        mapList = new LinearLayout(this);
        mapList.setOrientation(LinearLayout.VERTICAL);
        l.addView(mapList);
        sv.addView(l);
        buildMapList();
        return sv;
    }

    private void buildMapList() {
        if (mapList == null) return;
        mapShownArea = VpetService.vArea; mapShownUnl = VpetService.vAreaUnl;
        mapList.removeAllViews();
        boolean live = VpetService.connected && VpetService.version >= 2;
        for (int i = 0; i < Assets.areas.size(); i++) {
            Assets.Area a = Assets.areas.get(i);
            boolean here = live && i == VpetService.vArea;
            boolean open = live && i <= VpetService.vAreaUnl;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding((int) (10 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
            GradientDrawable bg = round(here ? 0xFF24456B : CARD, 18);
            if (here) bg.setStroke((int) (2 * d), ACCENT);
            card.setBackground(bg);

            ImageView thumb = new ImageView(this);
            android.graphics.Bitmap tb = Assets.areaBg(this, i);
            if (tb != null) thumb.setImageDrawable(Assets.crisp(this, tb));
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setClipToOutline(true);
            thumb.setBackground(round(0xFF000000, 12));
            if (!open) thumb.setAlpha(0.35f);
            card.addView(thumb, new LinearLayout.LayoutParams((int) (84 * d), (int) (64 * d)));

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding((int) (12 * d), 0, (int) (6 * d), 0);
            TextView n = new TextView(this);
            n.setText((i + 1) + ". " + a.name);
            n.setTextColor(open ? Color.WHITE : TEXT2);
            n.setTextSize(16);
            n.setTypeface(Typeface.DEFAULT_BOLD);
            TextView sub = new TextView(this);
            sub.setText("Jefe: " + Assets.name(a.boss) + "  ·  " + Assets.STAGES[Math.min(a.stage, 6)]);
            sub.setTextColor(TEXT2);
            sub.setTextSize(12);
            texts.addView(n);
            texts.addView(sub);
            card.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            ImageView boss = new ImageView(this);
            android.graphics.Bitmap bb = Assets.sprite(this, a.boss);
            if (bb != null) boss.setImageDrawable(Assets.crisp(this, bb));
            boss.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if (!open) boss.setAlpha(0.3f);
            card.addView(boss, new LinearLayout.LayoutParams((int) (48 * d), (int) (48 * d)));

            TextView state = new TextView(this);
            state.setText(here ? "Aquí" : (open ? "Ir" : "🔒"));
            state.setTextColor(here ? ACCENT : Color.WHITE);
            state.setTextSize(14);
            state.setTypeface(Typeface.DEFAULT_BOLD);
            state.setGravity(Gravity.CENTER);
            card.addView(state, new LinearLayout.LayoutParams((int) (46 * d), ViewGroup.LayoutParams.WRAP_CONTENT));

            final int idx = i;
            card.setOnClickListener(v -> {
                if (!VpetService.connected) { act((byte) 8, (byte) idx); return; }
                if (idx > VpetService.vAreaUnl) { Toast.makeText(this, "Zona bloqueada: vence antes al jefe de la anterior", Toast.LENGTH_SHORT).show(); return; }
                if (idx == VpetService.vArea) {
                    new AlertDialog.Builder(this).setTitle(a.name)
                            .setItems(new String[]{"Pelear aquí", "Cancelar"}, (dl, w) -> { if (w == 0) act((byte) 9, (byte) 1); })
                            .show();
                } else if (act((byte) 8, (byte) idx)) {
                    Toast.makeText(this, "Llevando a tu Digimon a " + a.name, Toast.LENGTH_SHORT).show();
                }
            });
            mapList.addView(card, wrap());
        }
    }

    // ------------------------------------------------------------------ guia de evoluciones

    private View buildGuide() {
        ScrollView sv = new ScrollView(this);
        LinearLayout l = column();
        l.addView(title("Guía de evoluciones"));
        Switch f = new Switch(this);
        f.setText("Solo mi Digimon (y su línea)");
        f.setTextColor(Color.WHITE);
        f.setTextSize(15);
        f.setChecked(true);
        f.setPadding((int) (16 * d), (int) (12 * d), (int) (16 * d), (int) (12 * d));
        f.setBackground(round(CARD, 14));
        f.setOnCheckedChangeListener((b, on) -> { guideFilter = on; guideFocus = -1; buildGuideList(); });
        l.addView(f, wrap());
        guideList = new LinearLayout(this);
        guideList.setOrientation(LinearLayout.VERTICAL);
        l.addView(guideList);
        sv.addView(l);
        buildGuideList();
        return sv;
    }

    private void buildGuideList() {
        if (guideList == null) return;
        guideList.removeAllViews();
        int me = VpetService.vId >= 0 ? VpetService.vId : prefs.getInt("lastId", -1);
        guideShownFor = VpetService.vId;
        if (guideFilter || guideFocus >= 0) {
            int id = guideFocus >= 0 ? guideFocus : me;
            Assets.Digi g = Assets.byId.get(id);
            if (g == null) { guideList.addView(note("Conecta el vpet para ver la línea de tu Digimon, o quita el filtro para ver todos.")); return; }
            if (guideFocus >= 0 && guideFocus != me && me >= 0) {
                TextView back = button("← Volver a mi Digimon", 0xFF3B4A6B, v -> { guideFocus = -1; buildGuideList(); });
                guideList.addView(back);
            }
            guideList.addView(digiCard(g, id == me));
            guideList.addView(section("Viene de"));
            if (g.from.isEmpty()) guideList.addView(note(g.stage == 0 ? "Sale de un huevo." : "—"));
            for (int f : g.from) {
                Assets.Digi p = Assets.byId.get(f);
                if (p == null) continue;
                String cond = "";
                for (int k = 0; k < p.evTo.size(); k++) if (p.evTo.get(k)[0] == id) cond = p.evText.get(k);
                guideList.addView(digiRow(p, cond));
            }
            guideList.addView(section("Evoluciona a"));
            if (g.evTo.isEmpty()) guideList.addView(note("Es su forma final."));
            for (int k = 0; k < g.evTo.size(); k++) {
                Assets.Digi n = Assets.byId.get(g.evTo.get(k)[0]);
                if (n != null) guideList.addView(digiRow(n, g.evText.get(k)));
            }
        } else {
            int lastStage = -1;
            for (Assets.Digi g : Assets.digis) {
                if (g.stage != lastStage) { guideList.addView(section(Assets.STAGES[Math.min(g.stage, 6)])); lastStage = g.stage; }
                guideList.addView(digiRow(g, g.evTo.isEmpty() ? "Forma final" : g.evTo.size() + " evoluciones"));
            }
        }
    }

    private View digiCard(Assets.Digi g, boolean mine) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding((int) (14 * d), (int) (14 * d), (int) (14 * d), (int) (14 * d));
        GradientDrawable bg = round(0xFF24456B, 20);
        if (mine) bg.setStroke((int) (2 * d), ACCENT);
        c.setBackground(bg);
        ImageView iv = new ImageView(this);
        android.graphics.Bitmap b = Assets.sprite(this, g.id);
        if (b != null) iv.setImageDrawable(Assets.crisp(this, b));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        c.addView(iv, new LinearLayout.LayoutParams((int) (96 * d), (int) (96 * d)));
        TextView t = new TextView(this);
        t.setText(g.name + (mine ? "  (el tuyo)" : "") + "\n" + Assets.STAGES[Math.min(g.stage, 6)] + (g.attr.isEmpty() ? "" : "  ·  " + g.attr));
        t.setTextColor(Color.WHITE);
        t.setTextSize(17);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding((int) (14 * d), 0, 0, 0);
        c.addView(t);
        LinearLayout.LayoutParams lp = wrap();
        c.setLayoutParams(lp);
        return c;
    }

    private View digiRow(Assets.Digi g, String sub) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding((int) (10 * d), (int) (8 * d), (int) (10 * d), (int) (8 * d));
        r.setBackground(round(CARD, 14));
        ImageView iv = new ImageView(this);
        android.graphics.Bitmap b = Assets.sprite(this, g.id);
        if (b != null) iv.setImageDrawable(Assets.crisp(this, b));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        r.addView(iv, new LinearLayout.LayoutParams((int) (52 * d), (int) (52 * d)));
        TextView t = new TextView(this);
        t.setText(g.name + "\n" + sub);
        t.setTextColor(Color.WHITE);
        t.setTextSize(14);
        t.setPadding((int) (12 * d), 0, 0, 0);
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        r.setOnClickListener(v -> { guideFocus = g.id; buildGuideList(); });
        r.setLayoutParams(wrap());
        return r;
    }

    private TextView section(String s) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextColor(ACCENT);
        tv.setTextSize(15);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding((int) (4 * d), (int) (14 * d), 0, (int) (4 * d));
        return tv;
    }

    private TextView note(String s) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextColor(TEXT2);
        tv.setTextSize(14);
        tv.setPadding((int) (4 * d), (int) (6 * d), 0, (int) (6 * d));
        return tv;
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
