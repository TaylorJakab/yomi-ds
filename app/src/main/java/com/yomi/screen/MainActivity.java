package com.yomi.screen;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Display;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

public class MainActivity extends Activity implements Ui.Host {
    private Ui ui;
    private View keys;
    private Runnable next, denied;
    private int target;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // Touching a window that can't take focus leaves the controller with the game on the other screen.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        ui = new Ui(this, this, false);
        setContentView(ui.root);
    }

    /** An invisible 1px window that holds this screen's focus, so Back still reaches Yomi. */
    @Override public void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (keys != null) return;
        keys = new View(this) {
            @Override public boolean dispatchKeyEvent(KeyEvent e) {
                if (e.getKeyCode() != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e);
                if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) back();
                return true;
            }
        };
        keys.setFocusable(true);
        keys.setFocusableInTouchMode(true);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_APPLICATION,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        p.setTitle("Yomi keys");
        getWindowManager().addView(keys, p);
        keys.requestFocus();
    }

    private void back() {
        if (!ui.face.back()) moveTaskToBack(true);
    }

    @Override protected void onResume() {
        super.onResume();
        if (Reader.self != null) Reader.self.hideDot();
        ui.redraw();
    }

    @Override protected void onStart() {
        super.onStart();
        ui.visible();
    }

    @Override protected void onStop() {
        super.onStop();
        ui.hidden();
        if (Reader.self != null) Reader.self.showDot();
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        ui.redraw();
    }

    @Override protected void onDestroy() {
        if (keys != null) getWindowManager().removeViewImmediate(keys);
        if (isFinishing()) stopService(new Intent(this, Projector.class));
        ui.end();
        super.onDestroy();
    }

    // ---- Ui.Host ----

    @Override public int displayId() {
        Display d = getDisplay();
        return d == null ? Display.DEFAULT_DISPLAY : d.getDisplayId();
    }

    @Override public void allow(Display t, Runnable next, Runnable denied) {
        this.next = next;
        this.denied = denied;
        target = t.getDisplayId();
        startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(), 1);
    }

    @Override protected void onActivityResult(int req, int code, Intent data) {
        if (req != 1 || next == null) return;
        final Runnable ok = next, no = denied;
        next = denied = null;
        if (code != RESULT_OK || data == null) { no.run(); return; }
        // Give the permission dialog a moment to leave before the picture is taken.
        Projector.onReady = () -> App.self.main.postDelayed(ok, 350);
        Projector.start(this, code, data, target);
    }

    @Override public void open(String what) {
        Intent i = what.equals("info")
                ? new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))
                : new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i, ActivityOptions.makeBasic().setLaunchDisplayId(displayId()).toBundle()); }
        catch (Exception e) { startActivity(i); }
    }

    @Override public void dot() {
        if (Reader.self == null) return;
        boolean on = !Reader.dotOn();
        Reader.self.setDot(on, displayId());
        if (on) moveTaskToBack(true);
    }

    @Override public void close() { finish(); }
}
