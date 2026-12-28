package com.tapfx.app;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.View;
import android.widget.*;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    private SharedPreferences prefs;
    private LinearLayout root;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("fx", MODE_PRIVATE);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 40, 40, 40);
        root.setFitsSystemWindows(true);

        choice("Форма", "shape", EffectView.SHAPES, 2);
        choice("Цвет", "color", EffectView.COLORS, 0);
        choice("Анимация", "anim", EffectView.ANIMS, 0);

        label("Размер");
        SeekBar size = new SeekBar(this);
        size.setMin(12);
        size.setMax(80);
        size.setProgress(prefs.getInt("size", 30));
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) { prefs.edit().putInt("size", v).apply(); }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });
        root.addView(size);

        Switch trail = new Switch(this);
        trail.setText("След за пальцем");
        trail.setChecked(prefs.getBoolean("trail", true));
        trail.setOnCheckedChangeListener((b, on) -> prefs.edit().putBoolean("trail", on).apply());
        root.addView(trail);

        button("Включить поверх всех приложений", v -> start());
        button("Выключить", v -> stopService(new Intent(this, OverlayService.class)));

        TextView status = new TextView(this);
        root.addView(status);
        Handler ticker = new Handler(Looper.getMainLooper());
        ticker.post(new Runnable() {
            public void run() {
                if (isDestroyed()) return;
                status.setText("Shizuku: " + (Shizuku.pingBinder() ? "запущен" : "НЕ запущен")
                        + "\n" + OverlayService.status);
                ticker.postDelayed(this, 500);
            }
        });
        label("Проверь здесь:");
        EffectView preview = new EffectView(this);
        preview.setBackgroundColor(Color.BLACK);
        root.addView(preview, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    }

    private void start() {
        if (!Settings.canDrawOverlays(this)) {
            toast("Разреши показ поверх других окон и нажми ещё раз");
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            return;
        }
        if (!Shizuku.pingBinder()) { toast("Сначала установи и запусти Shizuku"); return; }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            toast("Разреши доступ и нажми ещё раз");
            Shizuku.requestPermission(2);
            return;
        }
        startForegroundService(new Intent(this, OverlayService.class));
    }

    private void choice(String title, String key, String[] items, int def) {
        label(title);
        Spinner s = new Spinner(this);
        s.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, items));
        s.setSelection(prefs.getInt(key, def));
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> a, View v, int pos, long id) { prefs.edit().putInt(key, pos).apply(); }
            public void onNothingSelected(AdapterView<?> a) {}
        });
        root.addView(s);
    }

    private void label(String t) { TextView v = new TextView(this); v.setText(t); root.addView(v); }

    private void button(String t, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(t);
        b.setOnClickListener(l);
        root.addView(b);
    }

    private void toast(String t) { Toast.makeText(this, t, Toast.LENGTH_LONG).show(); }
}
