package com.aitor.vpetaviso;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelUuid;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.UUID;

/**
 * Se queda conectado al vpet por Bluetooth (como la app de un smartwatch) y avisa
 * con una notificacion cuando el Digimon llama, enferma o muere.
 */
@SuppressLint("MissingPermission")
public class VpetService extends Service {
    static final UUID SERVICE_UUID = UUID.fromString("6e5a1c00-7d1b-4c2e-9a51-6f1d2e3a4b00");
    static final UUID STATUS_UUID  = UUID.fromString("6e5a1c01-7d1b-4c2e-9a51-6f1d2e3a4b00");
    static final UUID CMD_UUID     = UUID.fromString("6e5a1c02-7d1b-4c2e-9a51-6f1d2e3a4b00");
    static final UUID CCCD_UUID    = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    static final String CH_STATUS = "estado";
    static final String CH_ALERT  = "avisos";
    static final String CH_ALERT_QUIET = "avisos_sin_vibrar";
    static final int ID_STATUS = 1;
    static final int ID_ALERT  = 2;

    /** Texto que muestra la pantalla de la app. */
    static volatile String lastText = "Sin conectar";
    static volatile boolean running = false;
    static volatile boolean connected = false;
    // ultimo estado recibido del vpet (para dibujarlo en la app)
    static volatile int vId = -1, vStage, vHunger, vStrength, vPoops, vSick, vCalling, vLevel, vMistakes, vHour = -1, vMin, vDead;
    static volatile String vName = "";
    static volatile int vHomeBg = 9, vArea = 0, vAreaUnl = 0, vLights = 1, vAsleep = 0, vBattery = 255;
    static volatile int vEvoMin = -1;           // minutos para evolucionar (-1 = no evoluciona mas / desconocido)
    static volatile int vMsgSeq = -1;           // numero de la ultima respuesta del vpet
    static volatile String vMsg = "";           // respuesta a la ultima orden ("Esta lleno"...)
    static volatile int version = 0;          // 2 = el vpet acepta ordenes
    private static VpetService instance;
    // las ordenes se mandan de una en una (Bluetooth no admite dos escrituras a la vez)
    private final java.util.ArrayDeque<byte[]> outbox = new java.util.ArrayDeque<>();
    private boolean writing = false;
    static volatile String lastSendError = "";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private BluetoothAdapter adapter;
    private BluetoothGatt gatt;
    private boolean scanning = false;
    private int lastCalling = 0, lastSick = 0, lastDead = 0;
    private long lastPacketMs = 0, lastCallAlertMs = 0, lastDiscLogMs = 0;
    private static final long REPEAT_CALL_MS = 10 * 60 * 1000;   // si sigue llamando, recuerda cada 10 min
    private SharedPreferences prefs;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        prefs = getSharedPreferences("vpet", MODE_PRIVATE);
        createChannels();
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = bm != null ? bm.getAdapter() : null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Notification n = statusNotification("Buscando tu vpet…");
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID_STATUS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } else {
            startForeground(ID_STATUS, n);
        }
        running = true;
        connectOrScan();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        connected = false;
        instance = null;
        handler.removeCallbacksAndMessages(null);
        stopScan();
        try { if (gatt != null) { gatt.disconnect(); gatt.close(); } } catch (SecurityException ignored) { }
        gatt = null;
        lastText = "Sin conectar";
        super.onDestroy();
    }

    // ------------------------------------------------------------------ conexion

    private long scanStartedAt = 0;

    /** El vpet manda su estado al menos cada minuto: si en 2,5 min no llega nada, la conexion esta muerta. */
    private final Runnable staleCheck = new Runnable() {
        @Override public void run() {
            if (!connected) return;
            if (System.currentTimeMillis() - lastPacketMs > 150000) {
                addLog("⚠️ Sin datos del vpet: reconectando");
                try { if (gatt != null) gatt.disconnect(); } catch (SecurityException ignored) { }
            } else {
                handler.postDelayed(this, 60000);
            }
        }
    };

    /** Busca el vpet sin parar (con filtro, gasta poco) hasta encontrarlo y conectar. */
    private void connectOrScan() {
        handler.removeCallbacks(scanWatchdog);
        handler.removeCallbacks(connectTimeout);
        if (!running) return;
        if (adapter == null || !adapter.isEnabled()) {
            setStatus("Enciende el Bluetooth del móvil");
            handler.postDelayed(this::connectOrScan, 10000);
            return;
        }
        startScan();
    }

    private void startScan() {
        BluetoothLeScanner sc = adapter.getBluetoothLeScanner();
        if (sc == null) { handler.postDelayed(this::connectOrScan, 5000); return; }
        stopScan();
        ScanFilter f = new ScanFilter.Builder().setServiceUuid(new ParcelUuid(SERVICE_UUID)).build();
        ScanSettings st = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build();
        try {
            sc.startScan(Collections.singletonList(f), st, scanCb);
            scanning = true;
            scanStartedAt = System.currentTimeMillis();
            setStatus("Buscando tu vpet… (enciéndelo y acércalo)");
            // Android corta las busquedas largas: la reiniciamos cada 10 minutos
            handler.postDelayed(scanWatchdog, 10 * 60 * 1000);
        } catch (SecurityException e) {
            setStatus("Falta el permiso de Bluetooth: abre la app y dale a Conectar");
        }
    }

    private final Runnable scanWatchdog = () -> { if (scanning) startScan(); };

    /** Si conectar se queda colgado, cerramos y volvemos a buscar. */
    private final Runnable connectTimeout = () -> {
        if (connected) return;
        try { if (gatt != null) gatt.close(); } catch (SecurityException ignored) { }
        gatt = null;
        connectOrScan();
    };

    private void stopScan() {
        if (!scanning || adapter == null) return;
        try {
            BluetoothLeScanner sc = adapter.getBluetoothLeScanner();
            if (sc != null) sc.stopScan(scanCb);
        } catch (SecurityException ignored) { }
        scanning = false;
        handler.removeCallbacks(scanWatchdog);
    }

    private final ScanCallback scanCb = new ScanCallback() {
        @Override
        public void onScanResult(int type, ScanResult r) {
            if (!scanning) return;
            String saved = prefs.getString("addr", null);
            String addr = r.getDevice().getAddress();
            if (saved != null && !saved.equals(addr)) return;     // es otro vpet
            stopScan();
            if (connected) return;
            prefs.edit().putString("addr", addr).apply();
            try {
                // cerramos la espera automatica (si la habia) y conectamos directo, que es mas rapido
                if (gatt != null) { try { gatt.close(); } catch (SecurityException ignored) { } gatt = null; }
                setStatus("Conectando…");
                gatt = r.getDevice().connectGatt(VpetService.this, false, gattCb, BluetoothDevice.TRANSPORT_LE);
                handler.postDelayed(connectTimeout, 15000);
            } catch (SecurityException e) {
                setStatus("Falta el permiso de Bluetooth");
            }
        }
    };

    private final BluetoothGattCallback gattCb = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            try {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    handler.removeCallbacks(connectTimeout);
                    stopScan();
                    if (gatt != g) { try { if (gatt != null) gatt.close(); } catch (SecurityException ignored) { } gatt = g; }
                    connected = true;
                    lastPacketMs = System.currentTimeMillis();
                    addLog("🔵 Conectado al vpet");
                    handler.removeCallbacks(staleCheck);
                    handler.postDelayed(staleCheck, 60000);
                    handler.removeCallbacks(periodicRead);
                    handler.postDelayed(periodicRead, 30000);
                    setStatus("Conectado, leyendo…");
                    discoverTries = 0;
                    handler.postDelayed(() -> { try { g.discoverServices(); } catch (SecurityException ignored) { } }, 600);
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    connected = false;
                    handler.removeCallbacks(staleCheck);
                    handler.removeCallbacks(periodicRead);
                    if (System.currentTimeMillis() - lastDiscLogMs > 60000) { addLog("⚪ Desconectado del vpet"); lastDiscLogMs = System.currentTimeMillis(); }
                    handler.post(() -> { outbox.clear(); writing = false; });
                    setStatus("Vpet fuera de alcance o apagado, buscando…");
                    g.close();
                    if (gatt == g) gatt = null;
                    // vuelve a buscar solo: al encender el vpet se reconecta sin tocar nada
                    if (running) handler.postDelayed(VpetService.this::connectOrScan, 1500);
                }
            } catch (SecurityException ignored) { }
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            enableNotifications(g);
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            BluetoothGattService svc = g.getService(SERVICE_UUID);
            boolean ok = svc != null && svc.getCharacteristic(STATUS_UUID) != null;
            boolean hasCmd = ok && svc.getCharacteristic(CMD_UUID) != null;
            if ((!ok || !hasCmd) && discoverTries < 3) {
                // Android guarda la lista de servicios antigua: la borramos y volvemos a pedirla
                discoverTries++;
                refreshCache(g);
                handler.postDelayed(() -> { try { g.discoverServices(); } catch (SecurityException ignored) { } }, 700);
                return;
            }
            if (!ok) { setStatus("No encuentro el servicio del vpet: apágalo y enciéndelo"); return; }
            try { g.requestMtu(64); } catch (SecurityException e) { enableNotifications(g); }
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            try { g.readCharacteristic(d.getCharacteristic()); } catch (SecurityException ignored) { }
        }

        // Android 13+
        @Override
        public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value, int status) {
            handle(value);
            syncTime();
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            handler.post(() -> { writing = false; flush(); });
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            handle(value);
        }

        // Android 12 o anterior
        @SuppressWarnings("deprecation")
        @Override
        public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            if (Build.VERSION.SDK_INT < 33) { handle(c.getValue()); syncTime(); }
        }

        @SuppressWarnings("deprecation")
        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            if (Build.VERSION.SDK_INT < 33) handle(c.getValue());
        }
    };

    private int discoverTries = 0;
    private long lastFullRead = 0;

    /** Lee el estado completo del vpet (sirve aunque el mensaje no quepa en una notificacion). */
    private void requestFullRead() {
        long now = System.currentTimeMillis();
        if (now - lastFullRead < 1500 || gatt == null || writing) return;
        lastFullRead = now;
        BluetoothGattService svc = gatt.getService(SERVICE_UUID);
        BluetoothGattCharacteristic c = svc != null ? svc.getCharacteristic(STATUS_UUID) : null;
        if (c == null) return;
        try { gatt.readCharacteristic(c); } catch (SecurityException ignored) { }
    }

    /** Red de seguridad: relee el estado entero cada 30 s mientras este conectado. */
    private final Runnable periodicRead = new Runnable() {
        @Override public void run() {
            if (!connected) return;
            requestFullRead();
            handler.postDelayed(this, 30000);
        }
    };

    /** Borra la cache de servicios de Android para este aparato (metodo oculto, pero estable). */
    private static void refreshCache(BluetoothGatt g) {
        try { g.getClass().getMethod("refresh").invoke(g); } catch (Exception ignored) { }
    }

    private void enableNotifications(BluetoothGatt g) {
        BluetoothGattService svc = g.getService(SERVICE_UUID);
        if (svc == null) return;
        BluetoothGattCharacteristic c = svc.getCharacteristic(STATUS_UUID);
        if (c == null) return;
        try {
            g.setCharacteristicNotification(c, true);
            BluetoothGattDescriptor d = c.getDescriptor(CCCD_UUID);
            if (d != null) {
                if (Build.VERSION.SDK_INT >= 33) {
                    g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                } else {
                    d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    g.writeDescriptor(d);
                }
            } else {
                g.readCharacteristic(c);
            }
        } catch (SecurityException ignored) { }
    }

    // ------------------------------------------------------------------ datos del vpet

    private static final String[] STAGES = {"Bebé I", "Bebé II", "Infantil", "Adulto", "Perfecto", "Definitivo", "Super Def."};

    private void handle(byte[] v) {
        if (v == null || v.length < 13 || v[0] < 1 || v[0] > 3) return;
        version = v[0];
        int stage = v[2] & 0xff, hunger = v[3], strength = v[4], poops = v[5], sick = v[6];
        int calling = v[7], level = v[8] & 0xff, mistakes = v[9] & 0xff, hh = v[10], mm = v[11], dead = v[12];
        String name;
        if (v[0] >= 2 && v.length >= 19) {
            vHomeBg = v[13] & 0xff; vArea = v[14] & 0xff; vAreaUnl = v[15] & 0xff; vLights = v[16]; vAsleep = v[17];
            vBattery = v[18] & 0xff;
        }
        if (v[0] == 3 && (v.length < 20 || v.length < 20 + (v[19] & 0xff) + 4)) {
            requestFullRead();          // llego recortado: lo pedimos entero
            return;
        }
        if (v[0] == 3 && v.length >= 20) {
            int n = v[19] & 0xff, o = 20;
            name = new String(v, o, Math.min(n, v.length - o), StandardCharsets.US_ASCII);
            o += n;
            if (v.length >= o + 4) {
                int mins = (v[o] & 0xff) | ((v[o + 1] & 0xff) << 8);
                vEvoMin = mins == 0xFFFF ? -1 : mins;
                vMsgSeq = v[o + 2] & 0xff;
                int ml = v[o + 3] & 0xff;
                o += 4;
                vMsg = new String(v, o, Math.max(0, Math.min(ml, v.length - o)), StandardCharsets.US_ASCII);
            }
        } else {
            int nameAt = v[0] == 2 ? 19 : 13;
            name = new String(v, nameAt, Math.max(0, v.length - nameAt), StandardCharsets.US_ASCII);
        }

        vId = v[1] & 0xff; vStage = stage; vHunger = hunger; vStrength = strength; vPoops = poops; vSick = sick;
        vCalling = calling; vLevel = level; vMistakes = mistakes; vHour = hh; vMin = mm; vDead = dead; vName = name;
        if (!name.isEmpty()) prefs.edit().putInt("lastId", vId).putString("lastName", name).apply();
        else { Assets.load(this); name = Assets.name(vId); }     // por si acaso: nombre segun el numero

        String st = stage < STAGES.length ? STAGES[stage] : "";
        StringBuilder sb = new StringBuilder();
        sb.append(name).append(" (").append(st).append(", nv ").append(level).append(")\n");
        sb.append("Hambre ").append(hearts(hunger)).append("   Fuerza ").append(hearts(strength)).append('\n');
        if (poops > 0) sb.append("Cacas: ").append(poops).append('\n');
        if (sick != 0) sb.append("¡Está enfermo!\n");
        if (calling != 0) sb.append("¡Te está llamando! ").append(reason(calling)).append('\n');
        sb.append("Errores: ").append(mistakes).append("   Hora del vpet: ")
          .append(String.format("%02d:%02d", hh, mm));
        if (dead != 0) sb = new StringBuilder(name + " ha muerto…");
        setStatus(sb.toString());

        lastPacketMs = System.currentTimeMillis();
        long nowMs = lastPacketMs;
        if (calling != 0 && (lastCalling == 0 || nowMs - lastCallAlertMs > REPEAT_CALL_MS)) {
            alert(name + " te llama", reason(calling));
            lastCallAlertMs = nowMs;
        }
        if (sick != 0 && lastSick == 0) alert(name + " está enfermo", "Dale la medicina");
        if (dead != 0 && lastDead == 0) alert(name + " ha muerto", "Empieza con un huevo nuevo");
        if (calling == 0 && lastCalling != 0 && sick == 0) cancelAlert();
        lastCalling = calling; lastSick = sick; lastDead = dead;
    }

    private static String hearts(int n) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 4; i++) s.append(i < n ? '♥' : '♡');
        return s.toString();
    }

    private static String reason(int calling) {
        switch (calling) {
            case 1: return "Tiene hambre";
            case 2: return "Le falta fuerza: dale proteína";
            case 3: return "Tiene sueño: apaga la luz";
            default: return "Atiéndelo";
        }
    }

    // ------------------------------------------------------------------ notificaciones

    private void createChannels() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel s = new NotificationChannel(CH_STATUS, "Estado del vpet", NotificationManager.IMPORTANCE_LOW);
        s.setShowBadge(false);
        NotificationChannel a = new NotificationChannel(CH_ALERT, "Avisos del Digimon", NotificationManager.IMPORTANCE_HIGH);
        a.enableVibration(true);
        a.setVibrationPattern(new long[]{0, 300, 150, 300, 150, 600});
        NotificationChannel q = new NotificationChannel(CH_ALERT_QUIET, "Avisos sin vibrar", NotificationManager.IMPORTANCE_HIGH);
        q.enableVibration(false);
        nm.createNotificationChannel(s);
        nm.createNotificationChannel(a);
        nm.createNotificationChannel(q);
    }

    private PendingIntent openApp() {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification statusNotification(String text) {
        return new Notification.Builder(this, CH_STATUS)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("VPet Aviso")
                .setContentText(text.split("\n")[0])
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setOngoing(true)
                .setContentIntent(openApp())
                .build();
    }

    private void setStatus(String text) {
        lastText = text;
        try {
            getSystemService(NotificationManager.class).notify(ID_STATUS, statusNotification(text));
        } catch (SecurityException ignored) { }
    }

    private void alert(String title, String text) {
        addLog(title + ": " + text);
        boolean vib = prefs.getBoolean("vibrate", true);
        Notification n = new Notification.Builder(this, vib ? CH_ALERT : CH_ALERT_QUIET)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setCategory(Notification.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setContentIntent(openApp())
                .build();
        try {
            getSystemService(NotificationManager.class).notify(ID_ALERT, n);
        } catch (SecurityException ignored) { }
    }

    private void addLog(String line) {
        String time = new java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.getDefault()).format(new java.util.Date());
        String old = prefs.getString("log", "");
        String all = time + "  " + line + (old.isEmpty() ? "" : "\n" + old);
        String[] lines = all.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(lines.length, 50); i++) { if (i > 0) sb.append('\n'); sb.append(lines[i]); }
        prefs.edit().putString("log", sb.toString()).apply();
    }

    private void cancelAlert() {
        getSystemService(NotificationManager.class).cancel(ID_ALERT);
    }

    /** Olvida el vpet guardado (para emparejar otro). */
    static void forget(Context ctx) {
        ctx.getSharedPreferences("vpet", MODE_PRIVATE).edit().remove("addr").apply();
    }

    // ------------------------------------------------------------------ ordenes al vpet

    /** Manda una orden al vpet (comer, entrenar...). Devuelve false si no esta conectado. */
    static boolean send(byte... cmd) {
        VpetService s = instance;
        if (s == null || !connected || version < 2) return false;
        lastSendError = "";
        s.handler.post(() -> { s.outbox.add(cmd); s.flush(); });
        return true;
    }

    private void flush() {
        if (writing || outbox.isEmpty() || gatt == null) return;
        BluetoothGattService svc = gatt.getService(SERVICE_UUID);
        BluetoothGattCharacteristic c = svc != null ? svc.getCharacteristic(CMD_UUID) : null;
        if (c == null) {
            outbox.clear();
            lastSendError = "El vpet no acepta órdenes: actualiza su firmware o reconecta";
            discoverTries = 0; refreshCache(gatt);
            try { gatt.discoverServices(); } catch (SecurityException ignored) { }
            return;
        }
        byte[] data = outbox.poll();
        try {
            writing = true;
            if (Build.VERSION.SDK_INT >= 33) {
                gatt.writeCharacteristic(c, data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            } else {
                c.setValue(data);
                c.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                gatt.writeCharacteristic(c);
            }
        } catch (SecurityException e) { writing = false; }
        handler.postDelayed(() -> { if (writing) { writing = false; flush(); } }, 1500);   // por si no contesta
    }

    /** Pone el reloj del vpet con la hora del movil. */
    private void syncTime() {
        if (version < 2) return;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        send((byte) 1, (byte) cal.get(java.util.Calendar.HOUR_OF_DAY), (byte) cal.get(java.util.Calendar.MINUTE),
                (byte) cal.get(java.util.Calendar.SECOND));
    }

    /** Notificacion de prueba (boton en Ajustes). */
    static void testAlert(Context ctx) {
        VpetService s = instance;
        if (s != null) { s.alert("Prueba de aviso", "Si ves y notas esto, los avisos funcionan"); return; }
        NotificationManagerHelper.test(ctx);
    }

    static String log(Context ctx) {
        return ctx.getSharedPreferences("vpet", MODE_PRIVATE).getString("log", "");
    }
}
