package com.tapfx.app;

import android.app.*;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.*;
import android.view.*;
import android.widget.Toast;
import java.io.*;
import java.lang.Process;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.*;
import rikka.shizuku.Shizuku;

/** Держит прозрачное окно и читает сенсор через Shizuku. */
public class OverlayService extends Service {
    static volatile boolean running;
    static volatile String status = "Выключено";
    private final List<Process> readers = new CopyOnWriteArrayList<>();
    private final AtomicInteger touches = new AtomicInteger();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private EffectView view;
    private WindowManager wm;
    private volatile boolean stopped;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (running) return START_NOT_STICKY;
        running = true;
        status = "Запускаюсь…";

        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("fx", "TapFX", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, OverlayService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "fx")
                .setSmallIcon(android.R.drawable.star_on)
                .setContentTitle("TapFX работает")
                .setContentText("Нажми, чтобы выключить")
                .setContentIntent(stop).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, n);

        wm = getSystemService(WindowManager.class);
        view = new EffectView(this);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.alpha = 0.8f; // выше 0.8 Android 12+ блокирует касания под окном
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        lp.setFitInsetsTypes(0);
        wm.addView(view, lp);

        new Thread(this::readTouches).start();
        return START_NOT_STICKY;
    }

    private Process shell(String cmd) throws Exception {
        Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
        m.setAccessible(true);
        return (Process) m.invoke(null, new String[]{"sh", "-c", cmd}, null, null);
    }

    private void readTouches() {
        try {
            // Ищем сенсорный экран и его диапазон координат
            BufferedReader r = new BufferedReader(new InputStreamReader(shell("getevent -lp").getInputStream()));
            Pattern max = Pattern.compile("max (\\d+)");
            // Подходящих устройств может быть несколько (например, датчик у Samsung): читаем все
            List<Touch> found = new ArrayList<>();
            String line, dev = null;
            int x = 0, y = 0;
            boolean direct = false;
            while (true) {
                line = r.readLine();
                if (line == null || line.startsWith("add device")) {
                    if (direct && x > 0 && y > 0) found.add(new Touch(dev, x, y));
                    if (line == null) break;
                    dev = line.substring(line.indexOf("/dev/"));
                    x = y = 0; direct = false;
                    continue;
                }
                Matcher mt = max.matcher(line);
                if (line.contains("ABS_MT_POSITION_X") && mt.find()) x = Integer.parseInt(mt.group(1));
                else if (line.contains("ABS_MT_POSITION_Y") && mt.find()) y = Integer.parseInt(mt.group(1));
                else if (line.contains("INPUT_PROP_DIRECT")) direct = true;
            }
            if (found.isEmpty()) throw new IOException("сенсорный экран не найден");
            StringBuilder names = new StringBuilder();
            for (Touch t : found) names.append(' ').append(t.path);
            status = "Жду касаний. Устройства:" + names;
            for (int n = 0; n < found.size(); n++) {
                final Touch t = found.get(n);
                final int base = n * 20;
                new Thread(() -> readDevice(t, base)).start();
            }
        } catch (Exception e) {
            fail(e);
        }
    }

    private void readDevice(Touch t, int base) {
        try {
            // Читаем сырые события: cat не буферизует вывод
            Process process = shell("cat " + t.path);
            readers.add(process);
            if (stopped) { process.destroy(); return; }
            DataInputStream in = new DataInputStream(process.getInputStream());
            int size = Build.SUPPORTED_64_BIT_ABIS.length > 0 ? 24 : 16;
            byte[] b = new byte[size];
            Slot[] slots = new Slot[20];
            for (int i = 0; i < slots.length; i++) slots[i] = new Slot();
            int slot = 0;
            while (!stopped) {
                in.readFully(b);
                int type = u16(b, size - 8), code = u16(b, size - 6);
                int value = u16(b, size - 4) | u16(b, size - 2) << 16;
                if (type == 3) { // EV_ABS
                    if (code == 0x2f) slot = Math.max(0, Math.min(19, value));
                    Slot s = slots[slot];
                    if (code == 0x39) { if (value == -1) s.up = true; else s.fresh = true; }
                    if (code == 0x35) { s.x = value; s.moved = true; }
                    if (code == 0x36) { s.y = value; s.moved = true; }
                } else if (type == 0 && code == 0) { // SYN_REPORT
                    for (int i = 0; i < slots.length; i++) {
                        Slot s = slots[i];
                        if (!s.fresh && !s.up && !s.moved) continue;
                        final int id = base + i;
                        final float nx = s.x / (float) t.maxX, ny = s.y / (float) t.maxY;
                        final boolean fresh = s.fresh, up = s.up;
                        if (fresh) status = "Работает. Касаний: " + touches.incrementAndGet();
                        s.fresh = s.up = s.moved = false;
                        ui.post(() -> apply(id, nx, ny, fresh, up));
                    }
                }
            }
        } catch (Exception e) {
            fail(e);
        }
    }

    private void fail(Exception e) {
        if (stopped) return;
        Throwable c = e.getCause() != null ? e.getCause() : e;
        status = "Ошибка: " + c;
        ui.post(() -> {
            Toast.makeText(this, "TapFX: " + c, Toast.LENGTH_LONG).show();
            stopSelf();
        });
    }

    private static class Touch {
        final String path; final int maxX, maxY;
        Touch(String path, int maxX, int maxY) { this.path = path; this.maxX = maxX; this.maxY = maxY; }
    }

    private static class Slot { int x, y; boolean fresh, up, moved; }

    private static int u16(byte[] b, int o) { return (b[o] & 255) | (b[o + 1] & 255) << 8; }

    /** nx, ny заданы в портретной ориентации сенсора: учитываем поворот. */
    private void apply(int id, float nx, float ny, boolean fresh, boolean up) {
        if (view == null) return;
        if (up) { view.release(id); return; }
        Rect screen = wm.getMaximumWindowMetrics().getBounds();
        int rot = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRotation();
        float x = nx, y = ny;
        if (rot == Surface.ROTATION_90) { x = ny; y = 1 - nx; }
        else if (rot == Surface.ROTATION_180) { x = 1 - nx; y = 1 - ny; }
        else if (rot == Surface.ROTATION_270) { x = 1 - ny; y = nx; }
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        float px = x * screen.width() - at[0], py = y * screen.height() - at[1];
        if (fresh) view.press(id, px, py); else view.move(id, px, py);
    }

    @Override public void onDestroy() {
        stopped = true;
        running = false;
        for (Process p : readers) p.destroy();
        if (!status.startsWith("Ошибка")) status = "Выключено";
        if (view != null) { wm.removeView(view); view = null; }
        super.onDestroy();
    }
}
