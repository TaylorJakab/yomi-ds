package com.yomi.screen;

import android.app.Application;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;

public class App extends Application {
    static App self;
    final Handler main = new Handler(Looper.getMainLooper());

    interface Shot {
        void ok(Bitmap b);
        void fail(String why);
    }

    @Override public void onCreate() {
        super.onCreate();
        self = this;
    }

    /** The screen Yomi is not on. Returns null when there is only one. */
    static Display other(int mine) {
        DisplayManager dm = self.getSystemService(DisplayManager.class);
        if (mine != Display.DEFAULT_DISPLAY) return dm.getDisplay(Display.DEFAULT_DISPLAY);
        Display best = null;
        for (Display d : dm.getDisplays()) {
            if (d.getDisplayId() == mine || Projector.NAME.equals(d.getName())) continue;
            if ((d.getFlags() & Display.FLAG_PRIVATE) != 0 || !d.isValid()) continue;
            if (best == null || best.getState() == Display.STATE_OFF && d.getState() != Display.STATE_OFF) best = d;
        }
        return best;
    }

    static String side(int id) { return id == Display.DEFAULT_DISPLAY ? "top" : "bottom"; }
}
