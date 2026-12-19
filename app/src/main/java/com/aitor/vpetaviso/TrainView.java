package com.aitor.vpetaviso;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

/**
 * Minijuego de entrenamiento de la app: una flecha va y viene sobre columnas de colores.
 * Tocas una vez: cuanto mas alta la columna, mas potente el golpe (1..4).
 */
public class TrainView extends View {
    interface Listener { void onResult(int power); }

    private static final int[] POWER = {1, 2, 3, 4, 3, 2, 1, 1, 2};
    private static final int[] COLOR = {0, 0xFF3B7BFF, 0xFF2EC27E, 0xFFFFC93C, 0xFFFF5A3C};
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final long start = SystemClock.uptimeMillis();
    private final float d;
    private Listener listener;
    private int chosen = -1;
    private long chosenAt;

    public TrainView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextAlign(Paint.Align.CENTER);
    }

    void setListener(Listener l) { listener = l; }

    private float markerPos() {
        // ida y vuelta: 1,3 s por pasada
        float ph = ((SystemClock.uptimeMillis() - start) % 2600) / 1300f;
        return ph <= 1 ? ph : 2 - ph;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN && chosen < 0) {
            chosen = Math.min(POWER.length - 1, (int) (markerPos() * POWER.length));
            chosenAt = SystemClock.uptimeMillis();
            final int power = POWER[chosen];
            postDelayed(() -> { if (listener != null) listener.onResult(power); }, 1100);
            return true;
        }
        return true;
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        p.setColor(0xF0101828);
        c.drawRoundRect(new RectF(0, 0, w, h), 24 * d, 24 * d, p);
        t.setColor(0xFFFFFFFF); t.setTextSize(22 * d);
        c.drawText(chosen < 0 ? "¡Toca para golpear!" : resultText(POWER[chosen]), w / 2f, 46 * d, t);

        float x0 = 24 * d, x1 = w - 24 * d, base = h - 30 * d, maxH = h - 150 * d;
        float cw = (x1 - x0) / POWER.length;
        int cur = (int) (markerPos() * POWER.length);
        for (int i = 0; i < POWER.length; i++) {
            float ch = maxH * POWER[i] / 4f;
            boolean lit = chosen >= 0 ? i == chosen : i == cur;
            p.setColor(lit ? 0xFFFFFFFF : COLOR[POWER[i]]);
            c.drawRoundRect(new RectF(x0 + i * cw + 4 * d, base - ch, x0 + (i + 1) * cw - 4 * d, base), 8 * d, 8 * d, p);
        }
        if (chosen < 0) {
            float mx = x0 + (x1 - x0) * markerPos();
            float ay = base - maxH - 30 * d;
            arrow.reset();
            arrow.moveTo(mx - 14 * d, ay); arrow.lineTo(mx + 14 * d, ay); arrow.lineTo(mx, ay + 20 * d); arrow.close();
            p.setColor(0xFFFFE066);
            c.drawPath(arrow, p);
        }
        if (chosen < 0 || SystemClock.uptimeMillis() - chosenAt < 1200) postInvalidateOnAnimation();
    }

    private static String resultText(int pw) {
        switch (pw) { case 4: return "¡PERFECTO!"; case 3: return "¡Bien!"; case 2: return "Regular"; default: return "Flojo…"; }
    }
}
