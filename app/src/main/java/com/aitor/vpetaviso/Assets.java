package com.aitor.vpetaviso;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Carga (una sola vez) los sprites, fondos y datos de zonas y evoluciones que van dentro de la app. */
final class Assets {
    static final String[] STAGES = {"Bebé I", "Bebé II", "Infantil", "Adulto", "Perfecto", "Definitivo", "Super Def."};

    static class Digi { int id, stage; String name, attr; List<int[]> evTo = new ArrayList<>(); List<String> evText = new ArrayList<>(); List<Integer> from = new ArrayList<>(); }
    static class Area { String name, field; int boss, stage; }

    private static final Map<String, Bitmap> bitmaps = new HashMap<>();
    static final List<Digi> digis = new ArrayList<>();
    static final Map<Integer, Digi> byId = new HashMap<>();
    static final List<Area> areas = new ArrayList<>();
    private static boolean loaded = false;

    static synchronized void load(Context c) {
        if (loaded) return;
        loaded = true;
        try {
            JSONObject root = new JSONObject(text(c, "data.json"));
            JSONArray a = root.getJSONArray("areas");
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Area ar = new Area();
                ar.name = o.getString("name"); ar.field = o.optString("field"); ar.boss = o.getInt("boss"); ar.stage = o.optInt("stage");
                areas.add(ar);
            }
            JSONArray d = root.getJSONArray("digi");
            for (int i = 0; i < d.length(); i++) {
                JSONObject o = d.getJSONObject(i);
                Digi g = new Digi();
                g.id = o.getInt("id"); g.name = o.getString("n"); g.stage = o.getInt("s"); g.attr = o.optString("a");
                JSONArray ev = o.getJSONArray("ev");
                for (int k = 0; k < ev.length(); k++) {
                    JSONArray e = ev.getJSONArray(k);
                    g.evTo.add(new int[]{e.getInt(0)});
                    g.evText.add(e.optString(1));
                }
                digis.add(g);
                byId.put(g.id, g);
            }
            for (Digi g : digis) for (int[] t : g.evTo) { Digi to = byId.get(t[0]); if (to != null && !to.from.contains(g.id)) to.from.add(g.id); }
        } catch (Exception ignored) { }
    }

    static String text(Context c, String path) throws Exception {
        InputStream in = c.getAssets().open(path);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return bo.toString("UTF-8");
    }

    static synchronized Bitmap bitmap(Context c, String path) {
        if (bitmaps.containsKey(path)) return bitmaps.get(path);
        Bitmap b = null;
        try { InputStream in = c.getAssets().open(path); b = BitmapFactory.decodeStream(in); in.close(); } catch (Exception ignored) { }
        bitmaps.put(path, b);
        return b;
    }

    /** Primer dibujo del Digimon (para listas). */
    static Bitmap sprite(Context c, int id) { return bitmap(c, "sprites/" + id + "_0.png"); }
    static Bitmap homeBg(Context c, int n) { return bitmap(c, String.format("bg/home_%02d.png", n)); }
    static Bitmap areaBg(Context c, int n) { return bitmap(c, String.format("bg/area_%02d.png", n)); }

    /** Pixel art nitido (sin suavizar) al escalar. */
    static Drawable crisp(Context c, Bitmap b) {
        BitmapDrawable d = new BitmapDrawable(c.getResources(), b);
        d.setFilterBitmap(false);
        d.setAntiAlias(false);
        return d;
    }

    static String name(int id) { Digi d = byId.get(id); return d != null ? d.name : "?"; }
}
