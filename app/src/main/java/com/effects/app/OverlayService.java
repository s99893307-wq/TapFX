package com.effects.app;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

/** Прозрачное окно с эффектами поверх всех приложений. Касания проходят сквозь него. */
public class OverlayService extends Service {
    private static OverlayService instance;
    private WebView web;

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (web == null) return;
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) web.onPause(); else web.onResume();
        }
    };

    static boolean running() { return instance != null; }

    static void update(String json) {
        if (instance != null && instance.web != null) instance.web.evaluateJavascript("apply(" + json + ")", null);
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (instance != null) return START_NOT_STICKY;

        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("fx", "Эффекты", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, OverlayService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "fx")
                .setSmallIcon(android.R.drawable.star_on)
                .setContentTitle("Эффекты включены")
                .setContentText("Нажми, чтобы выключить")
                .setContentIntent(stop).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, n);

        if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY; }

        web = new WebView(this);
        web.setBackgroundColor(0);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.loadUrl("file:///android_asset/index.html#overlay");

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.alpha = 0.8f; // выше 0.8 Android 12+ блокирует касания под окном
        getSystemService(WindowManager.class).addView(web, lp);

        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screen, filter);
        instance = this;
        return START_NOT_STICKY;
    }

    private class Bridge {
        @JavascriptInterface public String load() {
            return getSharedPreferences("fx", MODE_PRIVATE).getString("json", "{}");
        }
        @JavascriptInterface public void save(String json) {}
        @JavascriptInterface public boolean isOn() { return true; }
    }

    @Override public void onDestroy() {
        if (instance == this) {
            unregisterReceiver(screen);
            getSystemService(WindowManager.class).removeView(web);
            web.destroy();
            web = null;
            instance = null;
        }
        super.onDestroy();
    }
}
