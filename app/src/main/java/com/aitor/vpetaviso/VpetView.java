package com.aitor.vpetaviso;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Escena animada: cielo segun la hora del vpet (dia, atardecer, noche con estrellas),
 * colinas que se mueven, nubes, y tu Digimon paseando con sus sprites.
 */
public class VpetView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sprite = new Paint();          // sin suavizado: pixel art nitido
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Map<Integer, Bitmap[]> frames = new HashMap<>();
    private final Map<Integer, int[]> durations = new HashMap<>();
    private JSONObject index;
    private final long start = SystemClock.uptimeMillis();
    private long last = start;

    private float walkX = 0.5f;      // 0..1
    private int dir = -1;
    private long pauseUntil = 0;
    private final Random rnd = new Random();
    private final float[] starX = new float[45], starY = new float[45], starPh = new float[45];

    public VpetView(Context c) {
        super(c);
        sprite.setFilterBitmap(false);
        sprite.setAntiAlias(false);
        text.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        Random r = new Random(11);
        for (int i = 0; i < starX.length; i++) { starX[i] = r.nextFloat(); starY[i] = r.nextFloat() * 0.55f; starPh[i] = r.nextFloat() * 6.28f; }
        try {
            InputStream in = c.getAssets().open("sprites/index.json");
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            index = new JSONObject(bo.toString("UTF-8"));
        } catch (Exception ignored) { }
    }

    private Bitmap[] load(int id) {
        if (frames.containsKey(id)) return frames.get(id);
        Bitmap[] out = null;
        try {
            JSONObject e = index != null ? index.optJSONObject(String.valueOf(id)) : null;
            if (e != null) {
                int n = e.getInt("n");
                JSONArray d = e.getJSONArray("d");
                out = new Bitmap[n];
                int[] du = new int[n];
                for (int k = 0; k < n; k++) {
                    InputStream in = getContext().getAssets().open("sprites/" + id + "_" + k + ".png");
                    out[k] = BitmapFactory.decodeStream(in);
                    in.close();
                    du[k] = Math.max(80, d.optInt(k, 400));
                }
                durations.put(id, du);
            }
        } catch (Exception ignored) { out = null; }
        frames.put(id, out);
        return out;
    }

    // ---------------------------------------------------------------- colores segun la hora
    private static int mix(int a, int b, float t) {
        t = Math.max(0, Math.min(1, t));
        return Color.rgb((int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    /** 0 = dia, 1 = atardecer, 2 = noche (con transiciones suaves) */
    private float[] skyMix(float hour) {
        float sunset, night;
        if (hour >= 7 && hour < 18) { sunset = 0; night = 0; }
        else if (hour >= 18 && hour < 20) { sunset = (hour - 18) / 2f; night = 0; }
        else if (hour >= 20 && hour < 21.5f) { sunset = 1 - (hour - 20) / 1.5f; night = (hour - 20) / 1.5f; }
        else if (hour >= 21.5f || hour < 5.5f) { sunset = 0; night = 1; }
        else { sunset = (hour - 5.5f) / 1.5f * 0.6f; night = 1 - (hour - 5.5f) / 1.5f; }
        return new float[]{sunset, night};
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float t = (now - start) / 1000f;
        float dt = Math.min(0.1f, (now - last) / 1000f);
        last = now;
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) { postInvalidateOnAnimation(); return; }

        boolean live = VpetService.connected && VpetService.vId >= 0;
        float hour = VpetService.vHour >= 0 ? VpetService.vHour + VpetService.vMin / 60f
                : java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        float[] sm = skyMix(hour);
        float sunset = sm[0], night = sm[1];

        // cielo
        int topDay = 0xFF6EC6FF, botDay = 0xFFD8F3FF;
        int topSun = 0xFF7B4BA8, botSun = 0xFFFFB067;
        int topNight = 0xFF0B1030, botNight = 0xFF2A2F6B;
        int top = mix(mix(topDay, topSun, sunset), topNight, night);
        int bot = mix(mix(botDay, botSun, sunset), botNight, night);
        p.setShader(new LinearGradient(0, 0, 0, h * 0.75f, top, bot, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        // estrellas
        if (night > 0.05f) {
            for (int i = 0; i < starX.length; i++) {
                float a = night * (0.55f + 0.45f * (float) Math.sin(t * 2.2f + starPh[i]));
                p.setColor(Color.argb((int) (255 * a), 255, 255, 230));
                float r = (i % 5 == 0) ? 4f : 2.5f;
                c.drawCircle(starX[i] * w, starY[i] * h, r, p);
            }
        }
        // sol o luna
        float orbX = w * 0.82f, orbY = h * (0.16f + 0.08f * sunset);
        if (night > 0.5f) {
            p.setColor(0xFFFFF4C2); c.drawCircle(orbX, orbY, h * 0.065f, p);
            p.setColor(mix(top, bot, 0.3f)); c.drawCircle(orbX + h * 0.03f, orbY - h * 0.02f, h * 0.055f, p);
        } else {
            p.setColor(sunset > 0.3f ? 0x55FF8A3D : 0x44FFF59D); c.drawCircle(orbX, orbY, h * 0.11f, p);
            p.setColor(sunset > 0.3f ? 0xFFFF8A3D : 0xFFFFE066); c.drawCircle(orbX, orbY, h * 0.07f, p);
        }
        // nubes
        if (night < 0.8f) {
            p.setColor(Color.argb((int) (230 * (1 - night)), 255, 255, 255));
            for (int i = 0; i < 3; i++) {
                float cx = ((t * (12 + i * 7) + i * w * 0.45f) % (w + 300)) - 150;
                float cy = h * (0.12f + 0.1f * i);
                float s = h * (0.045f + 0.01f * i);
                c.drawCircle(cx, cy, s, p);
                c.drawCircle(cx + s * 1.1f, cy - s * 0.4f, s * 1.2f, p);
                c.drawCircle(cx + s * 2.3f, cy, s, p);
                c.drawRect(cx, cy, cx + s * 2.3f, cy + s, p);
            }
        }
        // colinas (dos capas con movimiento lento)
        hills(c, w, h, h * 0.58f, h * 0.05f, 0.006f, t * 6, mix(0xFF7CCB6B, 0xFF1D3B3A, night));
        hills(c, w, h, h * 0.68f, h * 0.035f, 0.011f, t * 14 + 200, mix(0xFF4FAE57, 0xFF16302D, night));
        // suelo
        float ground = h * 0.80f;
        p.setColor(mix(0xFF3E8E46, 0xFF10251F, night));
        c.drawRect(0, ground, w, h, p);
        p.setColor(mix(0xFF5DBB5E, 0xFF1B3A2E, night));
        for (int gx = 0; gx < w; gx += 22) c.drawRect(gx, ground, gx + 10, ground + 6, p);

        // cacas (dibujo propio)
        int poops = live ? VpetService.vPoops : 0;
        for (int i = 0; i < Math.min(poops, 6); i++) poop(c, w - h * 0.08f - i * h * 0.11f, ground);

        // el Digimon
        int id = VpetService.vId >= 0 ? VpetService.vId : getContext().getSharedPreferences("vpet", 0).getInt("lastId", -1);
        Bitmap[] fr = id >= 0 ? load(id) : null;
        boolean sleepy = live && VpetService.vCalling == 3;
        boolean dead = live && VpetService.vDead != 0;
        if (live && !sleepy && !dead) {
            if (now > pauseUntil) {
                walkX += dir * dt * 0.06f;
                if (walkX < 0.22f) { walkX = 0.22f; dir = 1; }
                if (walkX > 0.62f) { walkX = 0.62f; dir = -1; }
                if (rnd.nextInt(400) == 0) { pauseUntil = now + 1500 + rnd.nextInt(2500); if (rnd.nextBoolean()) dir = -dir; }
            }
        }
        float cx = w * walkX, bottom = ground + h * 0.02f;
        if (fr != null && fr.length > 0) {
            int[] du = durations.get(id);
            int total = 0; for (int d : du) total += d;
            long ms = (now - start) % Math.max(1, total);
            int k = 0; while (k < du.length - 1 && ms >= du[k]) { ms -= du[k]; k++; }
            Bitmap b = fr[k];
            float targetH = h * 0.42f;
            float sc = Math.max(1, Math.round(targetH / b.getHeight()));
            if (b.getWidth() * sc > w * 0.6f) sc = Math.max(1, (float) Math.floor(w * 0.6f / b.getWidth()));
            float bw = b.getWidth() * sc, bh = b.getHeight() * sc;
            float bob = (live && !sleepy && !dead && now > pauseUntil) ? (float) Math.abs(Math.sin(t * 6)) * sc * 2 : 0;
            // sombra
            p.setColor(0x33000000);
            c.drawOval(new RectF(cx - bw * 0.35f, bottom - bh * 0.05f, cx + bw * 0.35f, bottom + bh * 0.05f), p);
            if (!live || dead) sprite.setColorFilter(new android.graphics.ColorMatrixColorFilter(gray()));
            else sprite.setColorFilter(null);
            c.save();
            if (dir > 0) c.scale(-1, 1, cx, 0);          // los sprites miran a la izquierda
            c.drawBitmap(b, new Rect(0, 0, b.getWidth(), b.getHeight()),
                    new RectF(cx - bw / 2, bottom - bh - bob, cx + bw / 2, bottom - bob), sprite);
            c.restore();
            float headY = bottom - bh - bob;
            if (live && VpetService.vCalling != 0 && !sleepy) bubble(c, cx + bw * 0.35f, headY, "!", 0xFFE53935, t);
            if (sleepy) zz(c, cx + bw * 0.3f, headY, t);
            if (live && VpetService.vSick != 0) bubble(c, cx - bw * 0.45f, headY, "+", 0xFF2E7D32, t);
            if (dead) bubble(c, cx, headY, "RIP", 0xFF555555, 0);
        } else {
            egg(c, cx, bottom, h * 0.2f, t);
        }

        // cartel de estado arriba
        if (!live) pill(c, w, VpetService.running ? "Buscando tu vpet…" : "Sin conectar");

        postInvalidateOnAnimation();
    }

    private static float[] gray() {
        return new float[]{0.33f, 0.33f, 0.33f, 0, 0, 0.33f, 0.33f, 0.33f, 0, 0, 0.33f, 0.33f, 0.33f, 0, 0, 0, 0, 0, 0.8f, 0};
    }

    private void hills(Canvas c, int w, int h, float base, float amp, float freq, float off, int color) {
        path.reset();
        path.moveTo(0, h);
        for (int x = 0; x <= w + 8; x += 8) {
            float y = base + (float) (Math.sin((x + off) * freq) * amp + Math.sin((x + off) * freq * 2.3f) * amp * 0.4f);
            path.lineTo(x, y);
        }
        path.lineTo(w, h);
        path.close();
        p.setColor(color);
        c.drawPath(path, p);
    }

    private void poop(Canvas c, float x, float ground) {
        float s = getHeight() * 0.03f;
        p.setColor(0xFF7A4A1E);
        c.drawOval(new RectF(x - s * 1.4f, ground - s * 1.2f, x + s * 1.4f, ground), p);
        c.drawOval(new RectF(x - s, ground - s * 2.1f, x + s, ground - s * 0.9f), p);
        c.drawOval(new RectF(x - s * 0.55f, ground - s * 2.9f, x + s * 0.55f, ground - s * 1.8f), p);
        p.setColor(0x55FFFFFF);
        c.drawCircle(x - s * 0.4f, ground - s * 1.6f, s * 0.25f, p);
    }

    private void bubble(Canvas c, float x, float y, String s, int color, float t) {
        float r = getHeight() * 0.05f;
        float yy = y - r - (float) Math.abs(Math.sin(t * 5)) * r * 0.3f;
        p.setColor(Color.WHITE);
        c.drawCircle(x, yy, r, p);
        path.reset(); path.moveTo(x - r * 0.3f, yy + r * 0.8f); path.lineTo(x - r * 0.6f, yy + r * 1.5f); path.lineTo(x + r * 0.2f, yy + r * 0.9f); path.close();
        c.drawPath(path, p);
        text.setColor(color);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(s.length() > 1 ? r * 0.8f : r * 1.4f);
        c.drawText(s, x, yy + text.getTextSize() * 0.36f, text);
    }

    private void zz(Canvas c, float x, float y, float t) {
        text.setColor(Color.WHITE);
        text.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i < 3; i++) {
            float ph = (t * 0.6f + i / 3f) % 1f;
            text.setTextSize(getHeight() * (0.04f + 0.02f * i));
            text.setAlpha((int) (255 * (1 - ph)));
            c.drawText("z", x + ph * 40, y - ph * getHeight() * 0.15f, text);
        }
        text.setAlpha(255);
    }

    private void egg(Canvas c, float x, float bottom, float hh, float t) {
        float wob = (float) Math.sin(t * 3) * 4;
        c.save();
        c.rotate(wob, x, bottom);
        p.setColor(0xFFF4F1E8);
        c.drawOval(new RectF(x - hh * 0.38f, bottom - hh, x + hh * 0.38f, bottom), p);
        p.setColor(0xFF7FE3B0);
        c.drawCircle(x - hh * 0.12f, bottom - hh * 0.6f, hh * 0.07f, p);
        c.drawCircle(x + hh * 0.14f, bottom - hh * 0.35f, hh * 0.09f, p);
        c.restore();
    }

    private void pill(Canvas c, int w, String s) {
        text.setTextSize(getHeight() * 0.045f);
        text.setTextAlign(Paint.Align.CENTER);
        float tw = text.measureText(s);
        float ph = text.getTextSize() * 1.6f;
        p.setColor(0x99000000);
        c.drawRoundRect(new RectF(w / 2f - tw / 2 - 24, 20, w / 2f + tw / 2 + 24, 20 + ph), ph / 2, ph / 2, p);
        text.setColor(Color.WHITE);
        c.drawText(s, w / 2f, 20 + ph * 0.68f, text);
    }
}
