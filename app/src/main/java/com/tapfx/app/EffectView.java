package com.tapfx.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.View;
import java.util.*;

/** Рисует эффекты. Используется и в предпросмотре, и поверх экрана. */
public class EffectView extends View {
    static final String[] SHAPES = {"Круг", "Квадрат", "Звезда", "Треугольник", "Сердце", "Шестиугольник", "Снежинка", "Случайно"};
    static final String[] COLORS = {"Радуга", "Красный", "Оранжевый", "Жёлтый", "Зелёный", "Голубой", "Синий", "Розовый", "Белый"};
    static final int[] RGB = {0, 0xFFFF3B30, 0xFFFF9500, 0xFFFFD60A, 0xFF30D158, 0xFF64D2FF, 0xFF0A84FF, 0xFFFF2D92, 0xFFFFFFFF};
    static final String[] ANIMS = {"Расширение", "Вращение", "Взрыв", "Пульс"};
    private static final long LIFE = 500;

    private static class Fx { float x, y, hue; int shape, color; long born, released; }
    private final SparseArray<Fx> down = new SparseArray<>();
    private final List<Fx> fading = new ArrayList<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random();
    private final SharedPreferences prefs;
    private float hue;

    public EffectView(Context c) {
        super(c);
        prefs = c.getSharedPreferences("fx", Context.MODE_PRIVATE);
    }

    void press(int id, float x, float y) {
        release(id);
        Fx f = new Fx();
        f.x = x; f.y = y;
        f.born = SystemClock.uptimeMillis();
        int s = prefs.getInt("shape", 2);
        f.shape = s == SHAPES.length - 1 ? random.nextInt(SHAPES.length - 1) : s;
        hue = (hue + 47) % 360;
        f.hue = hue;
        f.color = prefs.getInt("color", 0);
        down.put(id, f);
        invalidate();
    }

    void move(int id, float x, float y) {
        Fx f = down.get(id);
        if (f == null) return;
        if (prefs.getBoolean("trail", true) && Math.hypot(x - f.x, y - f.y) > 24) {
            Fx t = new Fx();
            t.x = f.x; t.y = f.y; t.shape = f.shape; t.color = f.color; t.hue = f.hue;
            t.born = t.released = SystemClock.uptimeMillis();
            fading.add(t);
            f.hue = (f.hue + 8) % 360;
        }
        f.x = x; f.y = y;
        invalidate();
    }

    void release(int id) {
        Fx f = down.get(id);
        if (f == null) return;
        f.released = SystemClock.uptimeMillis();
        fading.add(f);
        down.remove(id);
        invalidate();
    }

    void releaseAll() {
        while (down.size() > 0) release(down.keyAt(0));
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked(), i = e.getActionIndex();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) {
            getParent().requestDisallowInterceptTouchEvent(true);
            press(e.getPointerId(i), e.getX(i), e.getY(i));
        } else if (a == MotionEvent.ACTION_MOVE) {
            for (int p = 0; p < e.getPointerCount(); p++) move(e.getPointerId(p), e.getX(p), e.getY(p));
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP) {
            release(e.getPointerId(i));
        } else if (a == MotionEvent.ACTION_CANCEL) {
            releaseAll();
        }
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        for (Iterator<Fx> it = fading.iterator(); it.hasNext(); ) {
            Fx f = it.next();
            float p = (now - f.released) / (float) LIFE;
            if (p >= 1) it.remove(); else draw(c, f, now, p);
        }
        for (int i = 0; i < down.size(); i++) draw(c, down.valueAt(i), now, 0);
        if (down.size() > 0 || !fading.isEmpty()) postInvalidateOnAnimation();
    }

    private void draw(Canvas c, Fx f, long now, float p) {
        float r = prefs.getInt("size", 30) * getResources().getDisplayMetrics().density;
        int anim = prefs.getInt("anim", 0);
        int color = f.color == 0
                ? Color.HSVToColor(new float[]{(f.hue + (now - f.born) * 0.2f) % 360, 0.85f, 1f})
                : RGB[f.color];
        paint.setColor(color);
        paint.setAlpha((int) (255 * (1 - p)));
        float angle = 0;
        if (anim == 0) r *= 1 + p;
        if (anim == 1) { angle = (now - f.born) * 0.3f; r *= 1 - p * 0.5f; }
        if (anim == 3) r *= 1 + 0.2f * (float) Math.sin((now - f.born) / 80.0) + p * 0.3f;
        if (anim == 2 && p > 0) {
            for (int k = 0; k < 8; k++) {
                double a = k * Math.PI / 4;
                shape(c, f.shape, f.x + (float) Math.cos(a) * r * 2.5f * p,
                        f.y + (float) Math.sin(a) * r * 2.5f * p, r * 0.35f, p * 360);
            }
        } else {
            shape(c, f.shape, f.x, f.y, r, angle);
        }
    }

    private void shape(Canvas c, int type, float x, float y, float r, float angle) {
        c.save();
        c.translate(x, y);
        c.rotate(angle);
        paint.setStyle(Paint.Style.FILL);
        Path path = new Path();
        switch (type) {
            case 0: path.addCircle(0, 0, r, Path.Direction.CW); break;
            case 1: path.addRoundRect(-r * .85f, -r * .85f, r * .85f, r * .85f, r * .15f, r * .15f, Path.Direction.CW); break;
            case 2: polygon(path, 10, r * 1.2f, r * .5f); break;
            case 3: polygon(path, 3, r * 1.15f, r * 1.15f); break;
            case 4:
                path.moveTo(0, r);
                path.cubicTo(-r * 1.8f, -r * .2f, -r * .8f, -r * 1.4f, 0, -r * .5f);
                path.cubicTo(r * .8f, -r * 1.4f, r * 1.8f, -r * .2f, 0, r);
                break;
            case 5: polygon(path, 6, r, r); break;
            default:
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(r * .14f);
                for (int k = 0; k < 6; k++) {
                    c.drawLine(0, 0, 0, -r, paint);
                    c.drawLine(0, -r * .6f, -r * .25f, -r * .85f, paint);
                    c.drawLine(0, -r * .6f, r * .25f, -r * .85f, paint);
                    c.rotate(60);
                }
        }
        c.drawPath(path, paint);
        c.restore();
    }

    private void polygon(Path path, int n, float outer, float inner) {
        for (int i = 0; i < n; i++) {
            double a = -Math.PI / 2 + i * 2 * Math.PI / n;
            float r = i % 2 == 0 ? outer : inner;
            float x = (float) Math.cos(a) * r, y = (float) Math.sin(a) * r;
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        path.close();
    }
}
