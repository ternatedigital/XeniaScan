package id.xeniascan.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

import java.util.Locale;

/** Takometer 0–8 (x1000 rpm) dengan kecepatan di bawahnya. */
class GaugeView extends View {
    private static final float START = 150, SWEEP = 240, MAX = 8000;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private double rpm = Double.NaN, speed = Double.NaN;
    private float shown;
    private final boolean hasSpeed;
    private final int maxHeight;
    private boolean sweeping;
    private Shader arcShader, face;

    GaugeView(Context c, boolean hasSpeed, int maxHeight) { super(c); this.hasSpeed = hasSpeed; this.maxHeight = maxHeight; }

    void setRpm(double v) {
        rpm = v;
        setContentDescription("Putaran mesin " + Pid.RPM.format(v) + " rpm");
        invalidate();
    }
    /** Jarum menyapu ke ujung lalu kembali, seperti panel mobil saat dinyalakan. */
    void sweep() {
        ValueAnimator a = ValueAnimator.ofFloat(0, MAX, 0);
        a.setDuration(1300);
        a.setInterpolator(new AccelerateDecelerateInterpolator());
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator v) {
                sweeping = v.getAnimatedFraction() < 1;
                shown = (Float) v.getAnimatedValue();
                invalidate();
            }
        });
        a.start();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        float cx = w / 2f, cy = h * 0.60f, r = h * 0.52f;
        // Sudut 0 ada di arah jam 3: busur mulai putih di 150 derajat (0,415) dan berakhir jingga di 390 derajat (0,084).
        arcShader = new SweepGradient(cx, cy, new int[]{0xFFFF7452, 0xFFFF5A36, 0xFFECEFF1, 0xFFFF7452}, new float[]{0f, 0.084f, 0.415f, 1f});
        face = new RadialGradient(cx, cy, r, new int[]{0xFF20272C, 0xFF14181B, 0x000D1012}, new float[]{0f, 0.72f, 1f}, Shader.TileMode.CLAMP);
    }

    void setSpeed(double v) { speed = v; invalidate(); }

    @Override protected void onMeasure(int ws, int hs) {
        int w = Math.min(MeasureSpec.getSize(ws), Math.round(440 * getResources().getDisplayMetrics().density));
        setMeasuredDimension(MeasureSpec.getSize(ws), Math.min(maxHeight, Math.round(w * 0.74f)));
    }

    @Override protected void onDraw(Canvas c) {
        float target = Double.isNaN(rpm) ? 0 : (float) Math.max(0, Math.min(MAX, rpm));
        if (!sweeping) shown += (target - shown) * 0.15f;
        if (sweeping) { /* animator yang mengatur jarum */ }
        else if (Math.abs(target - shown) > 2) postInvalidateOnAnimation(); else shown = target;

        float h = getHeight(), u = h / 280f, cx = getWidth() / 2f, cy = h * 0.60f, r = h * 0.52f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        p.setShader(face);
        c.drawCircle(cx, cy, r, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStrokeWidth(5 * u);
        arc.set(cx - r, cy - r, cx + r, cy + r);
        p.setColor(MainActivity.LINE);
        c.drawArc(arc, START, SWEEP, false, p);
        p.setColor(0xFFFFFFFF);
        p.setShader(arcShader);
        for (int i = 3; i >= 0; i--) { // cahaya: garis melebar yang makin tipis
            p.setAlpha(i == 0 ? 255 : 14 * (4 - i));
            p.setStrokeWidth((5 + i * 7) * u);
            c.drawArc(arc, START, SWEEP * shown / MAX, false, p);
        }
        p.setShader(null);
        p.setAlpha(255);

        p.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i <= 40; i++) {
            boolean major = i % 5 == 0;
            double a = Math.toRadians(START + SWEEP * i / 40);
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a), o = r - 9 * u, in = o - (major ? 12 : 6) * u;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth((major ? 2 : 1) * u);
            p.setColor(major ? MainActivity.DIM : MainActivity.LINE);
            c.drawLine(cx + cos * in, cy + sin * in, cx + cos * o, cy + sin * o, p);
            if (major) write(c, String.valueOf(i / 5), cx + cos * (in - 13 * u), cy + sin * (in - 13 * u) + 5 * u, 14 * u, MainActivity.DIM, false);
        }
        double n = Math.toRadians(START + SWEEP * shown / MAX);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3.5f * u);
        p.setColor(MainActivity.NEEDLE);
        float nc = (float) Math.cos(n), ns = (float) Math.sin(n);
        for (int i = 2; i >= 0; i--) {
            p.setAlpha(i == 0 ? 255 : 40 / i);
            p.setStrokeWidth((3.5f + i * 5) * u);
            c.drawLine(cx + nc * (r - 34 * u), cy + ns * (r - 34 * u), cx + nc * (r + 4 * u), cy + ns * (r + 4 * u), p);
        }
        p.setAlpha(255);

        write(c, Pid.RPM.format(rpm), cx, cy + 14 * u, 56 * u, MainActivity.TEXT, true);
        write(c, "rpm", cx, cy + 36 * u, 14 * u, MainActivity.DIM, false);
        if (hasSpeed) write(c, String.format(Locale.ROOT, "%s km/j", Pid.SPEED.format(speed)), cx, cy + 82 * u, 20 * u, MainActivity.TEXT, true);
    }

    private void write(Canvas c, String s, float x, float y, float size, int color, boolean medium) {
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(medium ? MainActivity.MEDIUM : Typeface.DEFAULT);
        p.setTextSize(size);
        p.setColor(color);
        c.drawText(s, x, y, p);
    }
}
