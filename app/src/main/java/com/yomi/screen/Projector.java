package com.yomi.screen;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.view.Display;

import java.nio.ByteBuffer;

/** Takes single pictures of the main screen after the user allows it once per launch. */
public class Projector extends Service {
    static final String NAME = "yomi-shot";
    private static Projector self;
    static Runnable onReady;

    private MediaProjection projection;
    private HandlerThread thread;
    private Handler bg;

    static boolean ready() { return self != null && self.projection != null; }

    static void start(Context c, int code, Intent data, int display) {
        c.startForegroundService(new Intent(c, Projector.class).putExtra("code", code).putExtra("data", data).putExtra("display", display));
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("read", "Screen reading", NotificationManager.IMPORTANCE_MIN));
        Notification n = new Notification.Builder(this, "read").setSmallIcon(R.drawable.stat)
                .setContentTitle("Yomi-DS can read the other screen").setContentText("Only when you scan or use live translation").build();
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        try {
            thread = new HandlerThread("shot");
            thread.start();
            bg = new Handler(thread.getLooper());
            // The picture comes from the display this context belongs to, so it must be the other screen's.
            Display d = getSystemService(DisplayManager.class).getDisplay(i.getIntExtra("display", 0));
            MediaProjectionManager pm = createDisplayContext(d).getSystemService(MediaProjectionManager.class);
            projection = pm.getMediaProjection(i.getIntExtra("code", Activity.RESULT_CANCELED), (Intent) i.getParcelableExtra("data"));
            final MediaProjection mine = projection;
            mine.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { if (projection == mine) { projection = null; stopSelf(); } }
            }, App.self.main);
            self = this;
        } catch (Exception e) {
            projection = null;
            stopSelf();
        }
        Runnable r = onReady;
        onReady = null;
        if (r != null) r.run();
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        unmirror();
        if (self == this) self = null;
        MediaProjection p = projection;
        projection = null;
        if (p != null) p.stop();
        if (thread != null) thread.quitSafely();
        super.onDestroy();
    }

    // ---- live view ----

    private VirtualDisplay mirror;

    /** Shows the other screen on a surface, moving. The system does the copying, so it costs almost nothing. */
    static boolean mirror(android.view.Surface to, int w, int h, int dpi) {
        unmirror();
        Projector p = self;
        if (p == null || p.projection == null) return false;
        try {
            p.mirror = p.projection.createVirtualDisplay(NAME, w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, to, null, null);
            return p.mirror != null;
        } catch (Exception e) {
            MediaProjection old = p.projection;
            p.projection = null;
            if (old != null) old.stop();
            p.stopSelf();
            return false;
        }
    }

    static void unmirror() {
        if (self == null || self.mirror == null) return;
        self.mirror.release();
        self.mirror = null;
    }

    static void grab(Display target, App.Shot cb) {
        Projector p = self;
        if (p == null || p.projection == null) { cb.fail("denied"); return; }
        p.bg.post(() -> p.shoot(target, cb));
    }

    private void shoot(Display target, App.Shot cb) {
        DisplayMetrics m = new DisplayMetrics();
        target.getRealMetrics(m);
        final float s = Shots.scale(m.widthPixels, m.heightPixels);
        final int w = Math.round(m.widthPixels * s), h = Math.round(m.heightPixels * s);
        final ImageReader reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
        final VirtualDisplay[] vd = new VirtualDisplay[1];
        final boolean[] done = {false}, seen = {false};
        final Runnable end = () -> {
            done[0] = true;
            reader.setOnImageAvailableListener(null, null);
            if (vd[0] != null) vd[0].release();
            reader.close();
        };
        final Runnable timeout = () -> {
            if (done[0]) return;
            end.run();
            cb.fail(seen[0] ? "black" : "timeout");
        };
        // The first frames can arrive before the game's own picture is part of them, so keep the newest
        // for a moment and only then use it. A still screen may send a single frame, hence the timer.
        final Bitmap[] held = new Bitmap[1];
        final Runnable settled = () -> {
            if (done[0]) return;
            bg.removeCallbacks(timeout);
            end.run();
            Bitmap wide = held[0], b = wide.getWidth() == w ? wide : Bitmap.createBitmap(wide, 0, 0, w, h);
            if (b != wide) wide.recycle();
            cb.ok(b);
        };
        reader.setOnImageAvailableListener(r -> {
            if (done[0]) return;
            try (Image img = r.acquireLatestImage()) {
                if (img == null) return;
                seen[0] = true;
                Image.Plane pl = img.getPlanes()[0];
                ByteBuffer buf = pl.getBuffer();
                if (blank(buf, w, h, pl.getRowStride())) return;
                boolean first = held[0] == null;
                if (first) held[0] = Bitmap.createBitmap(pl.getRowStride() / pl.getPixelStride(), h, Bitmap.Config.ARGB_8888);
                buf.rewind();
                held[0].copyPixelsFromBuffer(buf);
                if (first) bg.postDelayed(settled, 180);
            } catch (Exception e) {
                bg.removeCallbacks(timeout);
                bg.removeCallbacks(settled);
                end.run();
                cb.fail("error");
            }
        }, bg);
        bg.postDelayed(timeout, 2000);
        try {
            vd[0] = projection.createVirtualDisplay(NAME, w, h, m.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, bg);
        } catch (Exception e) {
            // The permission was withdrawn: forget it so the next tap asks again.
            bg.removeCallbacks(timeout);
            end.run();
            MediaProjection old = projection;
            projection = null;
            if (old != null) old.stop();
            stopSelf();
            cb.fail("denied");
        }
    }

    private static boolean blank(ByteBuffer b, int w, int h, int stride) {
        for (int y = 4; y < h; y += 9) for (int x = 4; x < w; x += 9) {
            int o = y * stride + x * 4;
            if ((b.get(o) & 255) + (b.get(o + 1) & 255) + (b.get(o + 2) & 255) > 60) return false;
        }
        return true;
    }
}
