package com.aitor.vpetaviso;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** Tarjeta con las estadisticas en barras de colores. */
public class StatsView extends View {
    private static final String[] STAGES = {"Bebé I", "Bebé II", "Infantil", "Adulto", "Perfecto", "Definitivo", "Super Def."};
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    public StatsView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        t.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        setMeasuredDimension(MeasureSpec.getSize(wSpec), (int) (250 * d));
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        boolean live = VpetService.connected && VpetService.vId >= 0;
        // tarjeta
        p.setColor(0xFF1E2A44);
        c.drawRoundRect(new RectF(12 * d, 8 * d, w - 12 * d, getHeight() - 8 * d), 22 * d, 22 * d, p);

        // cabecera: nombre, etapa, nivel y hora
        String name = live ? VpetService.vName : getContext().getSharedPreferences("vpet", 0).getString("lastName", "Tu Digimon");
        t.setColor(0xFFFFFFFF); t.setTextSize(22 * d); t.setTextAlign(Paint.Align.LEFT);
        c.drawText(name, 28 * d, 44 * d, t);
        t.setTextSize(14 * d); t.setColor(0xFF9FB3D9);
        String sub = live ? (STAGES[Math.min(VpetService.vStage, 6)] + "  ·  Nv " + VpetService.vLevel) : "sin datos";
        c.drawText(sub, 28 * d, 66 * d, t);
        if (live) {
            t.setTextAlign(Paint.Align.RIGHT); t.setTextSize(20 * d); t.setColor(0xFFFFE066);
            c.drawText(String.format("%02d:%02d", VpetService.vHour, VpetService.vMin), w - 28 * d, 48 * d, t);
            if (VpetService.vBattery <= 100) {
                t.setTextSize(13 * d);
                t.setColor(VpetService.vBattery > 50 ? 0xFF7FE3B0 : (VpetService.vBattery > 20 ? 0xFFFFE066 : 0xFFFF8A80));
                c.drawText("🔋 " + VpetService.vBattery + "%", w - 28 * d, 68 * d, t);
            }
        }

        int hunger = live ? VpetService.vHunger : 0, str = live ? VpetService.vStrength : 0, err = live ? VpetService.vMistakes : 0;
        row(c, w, 100 * d, "Hambre", hunger, 4, 0xFFFFA726, 0xFF4A3B2A);
        row(c, w, 144 * d, "Fuerza", str, 4, 0xFFEF5350, 0xFF4A2A2E);
        row(c, w, 188 * d, "Errores", Math.min(err, 10), 10, 0xFFAB47BC, 0xFF3B2A4A);
        // estado rapido
        t.setTextAlign(Paint.Align.LEFT); t.setTextSize(13 * d);
        String extra = !live ? "Enciende el vpet y acércalo" :
                (VpetService.vDead != 0 ? "Ha muerto…" :
                 VpetService.vCalling != 0 ? "¡Te está llamando!" :
                 VpetService.vSick != 0 ? "Está enfermo" :
                 VpetService.vPoops > 0 ? ("Cacas: " + VpetService.vPoops) : "Todo bien");
        t.setColor(live && (VpetService.vCalling != 0 || VpetService.vSick != 0) ? 0xFFFF8A80 : 0xFF7FE3B0);
        c.drawText(extra, 28 * d, getHeight() - 22 * d, t);
    }

    /** Fila con barra segmentada: cada trozo es un corazon (o un error). */
    private void row(Canvas c, float w, float y, String label, int value, int max, int on, int off) {
        t.setTextAlign(Paint.Align.LEFT); t.setTextSize(15 * d); t.setColor(0xFFFFFFFF);
        c.drawText(label, 28 * d, y + 6 * d, t);
        float x0 = 120 * d, x1 = w - 30 * d, gap = 5 * d;
        float seg = (x1 - x0 - gap * (max - 1)) / max;
        for (int i = 0; i < max; i++) {
            float x = x0 + i * (seg + gap);
            p.setColor(i < value ? on : off);
            c.drawRoundRect(new RectF(x, y - 10 * d, x + seg, y + 10 * d), 7 * d, 7 * d, p);
            if (i < value) {
                p.setColor(0x40FFFFFF);
                c.drawRoundRect(new RectF(x + 3 * d, y - 8 * d, x + seg - 3 * d, y - 3 * d), 3 * d, 3 * d, p);
            }
        }
    }
}
