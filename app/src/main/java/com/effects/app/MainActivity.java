package com.effects.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.widget.Toast;
import android.webkit.WebView;

public class MainActivity extends Activity {
    private WebView web;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xFF1B3FB8);
        getWindow().setNavigationBarColor(0xFF03051A);
        web = new WebView(this);
        web.setBackgroundColor(0xFF080C33);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    }

    private class Bridge {
        @JavascriptInterface public void save(String json) {
            getSharedPreferences("fx", MODE_PRIVATE).edit().putString("json", json).apply();
            runOnUiThread(() -> OverlayService.update(json));
        }

        @JavascriptInterface public boolean isOn() { return OverlayService.running(); }

        @JavascriptInterface public void toggle(String json) {
            save(json);
            runOnUiThread(() -> {
                Intent service = new Intent(MainActivity.this, OverlayService.class);
                if (OverlayService.running()) {
                    stopService(service);
                } else if (!Settings.canDrawOverlays(MainActivity.this)) {
                    Toast.makeText(MainActivity.this, "Разреши показ поверх других окон и нажми ещё раз", Toast.LENGTH_LONG).show();
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())));
                } else {
                    startForegroundService(service);
                }
            });
        }
    }

    @Override protected void onPause() { super.onPause(); web.onPause(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); }
}
