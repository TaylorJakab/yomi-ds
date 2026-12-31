package com.yomi.screen;

import android.accessibilityservice.AccessibilityService;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.hardware.HardwareBuffer;
import android.hardware.display.DisplayManager;
import android.util.DisplayMetrics;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/** Optional. Reads either screen without asking each launch, and shows the floating dot. */
public class Reader extends AccessibilityService implements Ui.Host {
    static volatile Reader self;

    private Context shown;
    private int display;
    private View dot;
    private Ui panel;
    private boolean panelOpen;

    private static SharedPreferences prefs() { return App.self.getSharedPreferences("yomi", 0); }
    static boolean dotOn() { return self != null && prefs().getBoolean("dot", false); }

    @Override protected void onServiceConnected() {
        self = this;
        showDot();
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }
    @Override public boolean onUnbind(android.content.Intent i) { clear(); self = null; return super.onUnbind(i); }
    @Override public void onDestroy() { clear(); self = null; super.onDestroy(); }

    void grab(int id, App.Shot cb) { grab(id, cb, 3); }

    private void grab(int id, App.Shot cb, int tries) {
        takeScreenshot(id, getMainExecutor(), new TakeScreenshotCallback() {
            @Override public void onSuccess(ScreenshotResult r) {
                Bitmap soft = null;
                try (HardwareBuffer hb = r.getHardwareBuffer()) {
                    Bitmap hard = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                    if (hard != null) soft = small(hard);
                } catch (Exception ignored) { }
                if (soft == null) cb.fail("error"); else cb.ok(soft);
            }
            @Override public void onFailure(int code) {
                if (code == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT && tries > 0)
                    App.self.main.postDelayed(() -> grab(id, cb, tries - 1), 400);
                else cb.fail(code == 4 /* invalid display */ ? "timeout" : "error");
            }
        });
    }

    private static Bitmap small(Bitmap hard) {
        Bitmap full = hard.copy(Bitmap.Config.ARGB_8888, false);
        hard.recycle();
        float s = Shots.scale(full.getWidth(), full.getHeight());
        if (s == 1) return full;
        Bitmap b = Bitmap.createScaledBitmap(full, Math.round(full.getWidth() * s), Math.round(full.getHeight() * s), true);
        full.recycle();
        return b;
    }

    // ---- floating dot ----

    void setDot(boolean on, int id) {
        prefs().edit().putBoolean("dot", on).putInt("display", id).apply();
        if (!on) clear();
    }

    void hideDot() {
        if (panelOpen) close();
        remove(dot);
        dot = null;
    }

    void showDot() {
        if (!dotOn() || dot != null || panelOpen) return;
        Display d = getSystemService(DisplayManager.class).getDisplay(prefs().getInt("display", 0));
        if (d == null) return;
        if (shown == null || display != d.getDisplayId()) {
            if (panel != null) { panel.end(); panel = null; }
            display = d.getDisplayId();
            shown = new ContextThemeWrapper(createDisplayContext(d), R.style.Yomi);
        }
        DisplayMetrics m = new DisplayMetrics();
        d.getRealMetrics(m);
        int size = Math.round(44 * m.density);
        WindowManager.LayoutParams p = params(size, size, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.x = prefs().getInt("x", m.widthPixels - size);
        p.y = prefs().getInt("y", m.heightPixels / 2);
        dot = new Dot(shown, p, m);
        try { wm().addView(dot, p); } catch (Exception e) { dot = null; }
    }

    private WindowManager wm() { return (WindowManager) shown.getSystemService(Context.WINDOW_SERVICE); }

    private static WindowManager.LayoutParams params(int w, int h, int format) {
        return new WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, format);
    }

    private void remove(View v) {
        if (v != null) try { wm().removeViewImmediate(v); } catch (Exception ignored) { }
    }

    private void clear() {
        hideDot();
        if (panel != null) panel.end();
        panel = null;
    }

    private void openPanel() {
        remove(dot);
        dot = null;
        if (panel == null) panel = new Ui(shown, this, true);
        try {
            wm().addView(panel.root, params(-1, -1, PixelFormat.OPAQUE));
            panelOpen = true;
            if (panel.face.live) panel.face.startLive(); else panel.face.scan();
        } catch (Exception e) {
            panel = null;
            showDot();
        }
    }

    @Override public int displayId() { return display; }
    @Override public void allow(Display t, Runnable next, Runnable denied) { denied.run(); }
    @Override public void open(String what) { }
    @Override public void dot() { }
    @Override public void close() {
        if (!panelOpen) return;
        panelOpen = false;
        panel.end();
        remove(panel.root);
        panel = null;
        showDot();
    }

    private final class Dot extends View {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final WindowManager.LayoutParams p;
        private final DisplayMetrics m;
        private float downX, downY;
        private int startX, startY;
        private boolean moved;

        Dot(Context c, WindowManager.LayoutParams p, DisplayMetrics m) {
            super(c);
            this.p = p;
            this.m = m;
            setAlpha(.55f);
            setContentDescription("Translate the other screen");
        }

        @Override protected void onDraw(Canvas c) {
            float x = getWidth() / 2f, y = getHeight() / 2f;
            ink.setColor(0x99000000);
            c.drawCircle(x, y, 9 * m.density, ink);
            ink.setColor(0xFFFFFFFF);
            c.drawCircle(x, y, 4.5f * m.density, ink);
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX(); downY = e.getRawY();
                    startX = p.x; startY = p.y;
                    moved = false;
                    setAlpha(1);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (!moved && Math.hypot(dx, dy) < ViewConfiguration.get(getContext()).getScaledTouchSlop()) return true;
                    moved = true;
                    p.x = Math.max(0, Math.min(m.widthPixels - getWidth(), startX + Math.round(dx)));
                    p.y = Math.max(0, Math.min(m.heightPixels - getHeight(), startY + Math.round(dy)));
                    try { wm().updateViewLayout(this, p); } catch (Exception ignored) { }
                    return true;
                case MotionEvent.ACTION_UP:
                    setAlpha(.55f);
                    if (moved) prefs().edit().putInt("x", p.x).putInt("y", p.y).apply();
                    else post(Reader.this::openPanel);
                    return true;
                default:
                    setAlpha(.55f);
                    return true;
            }
        }
    }
}
