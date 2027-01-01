package com.yomi.screen;

import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SharedMemory;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.PixelCopy;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.FrameLayout;

import java.nio.ByteBuffer;
import java.util.List;

/**
 * Live view. Everything it needs is created here and released in stop(), so none of it exists while
 * live translation is off. All calls are on the main thread.
 */
final class Live implements SurfaceHolder.Callback {
    private static final int TW = 160, TH = 90;
    private static final long TICK = 220, REST = 700;

    private final Ui ui;
    private final Display target;
    private final int w, h, dpi;
    private final int screen;

    private SurfaceView view;
    private boolean showing, over, copying, reading;
    private Call reader;
    private SharedMemory mem;
    private ByteBuffer buf;
    /** next: being read. done: the picture that the current text came from. */
    private Bitmap next, done, thumb;
    private final int[] px = new int[TW * TH];
    private int[] ref, refNext;
    private long started, readAt;
    private boolean settled;

    Live(Ui ui, Display target, boolean mirror) {
        this.ui = ui;
        this.target = target;
        screen = target.getDisplayId();
        DisplayMetrics m = new DisplayMetrics();
        target.getRealMetrics(m);
        float s = Shots.scale(m.widthPixels, m.heightPixels);
        w = Math.round(m.widthPixels * s);
        h = Math.round(m.heightPixels * s);
        dpi = m.densityDpi;
        reader = new Call(ReadService.class, 20000);
        started = SystemClock.uptimeMillis();
        ui.face.liveSize(w, h);
        if (mirror) {
            thumb = Bitmap.createBitmap(TW, TH, Bitmap.Config.ARGB_8888);
            view = new SurfaceView(ui.getContext());
            view.getHolder().setFixedSize(w, h);
            view.getHolder().addCallback(this);
            ui.root.addView(view, 0, new FrameLayout.LayoutParams(1, 1));
            place();
        }
        App.self.main.post(tick);
    }

    boolean mirrored() { return view != null; }

    void place() {
        if (view == null) return;
        float[] b = ui.face.liveBox();
        float dp = ui.dp();
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) view.getLayoutParams();
        p.leftMargin = Math.round(b[0] * dp);
        p.topMargin = Math.round(b[1] * dp);
        p.width = Math.round(b[2] * dp);
        p.height = Math.round(b[3] * dp);
        view.setLayoutParams(p);
    }

    /** The picture that belongs to the text on show, in the compact format. */
    Bitmap still() { return done == null ? null : done.copy(Bitmap.Config.RGB_565, false); }

    void stop() {
        over = true;
        App.self.main.removeCallbacks(tick);
        Projector.unmirror();
        if (view != null) { view.getHolder().removeCallback(this); ui.root.removeView(view); }
        view = null;
        if (reader != null) reader.end();
        reader = null;
        if (buf != null) SharedMemory.unmap(buf);
        if (mem != null) mem.close();
        buf = null;
        mem = null;
        // A copy may still be running into these, so let go of them rather than recycle.
        next = done = thumb = null;
    }

    @Override public void surfaceCreated(SurfaceHolder s) { }
    @Override public void surfaceChanged(SurfaceHolder s, int f, int sw, int sh) {
        if (over || showing || sw != w || sh != h) return;
        showing = Projector.mirror(s.getSurface(), w, h, dpi);
        if (!showing) App.self.main.post(() -> { if (!over) ui.face.liveFailed("denied"); });
    }
    @Override public void surfaceDestroyed(SurfaceHolder s) { showing = false; Projector.unmirror(); }

    private final Runnable tick = this::tick;
    private void again(long ms) { if (!over) { App.self.main.removeCallbacks(tick); App.self.main.postDelayed(tick, ms); } }

    private void tick() {
        if (over) return;
        long now = SystemClock.uptimeMillis();
        if (view == null) { still(now); return; }
        if (!showing || copying) { again(TICK); return; }
        if (!Projector.ready()) { ui.face.liveFailed("denied"); return; }
        copying = true;
        final Bitmap t = thumb;
        try {
            PixelCopy.request(view, t, r -> {
                copying = false;
                if (over) return;
                if (r == PixelCopy.SUCCESS) { t.getPixels(px, 0, TW, 0, 0, TW, TH); look(now); }
                again(TICK);
            }, App.self.main);
        } catch (IllegalArgumentException e) { copying = false; again(TICK); }
    }

    /** Four times a second: hide English whose text has left, and read again if anything changed. */
    private void look(long now) {
        for (int i = 0; i < px.length; i++) px[i] = Sentence.luma(px[i]);
        boolean waiting = false;
        if (ref != null) for (Sentence s : ui.face.text) {
            if (s.en == null) waiting = true;
            if (!s.gone && changed(s)) ui.face.liveGone(s);
        }
        if (reading) return;
        long took = readAt - started;
        // Resting at least as long as reading took keeps most of the processor free for the game.
        if (ref != null && now - readAt < Math.max(REST, took)) return;
        if (ref != null && settled && !waiting && !moved()) return;
        settled = !(ref == null || moved());
        refNext = px.clone();
        full(now);
    }

    private boolean moved() {
        int n = 0;
        for (int i = 0; i < px.length; i++) if (Math.abs(px[i] - ref[i]) > 14 && ++n > 5) return true;
        return false;
    }

    private boolean changed(Sentence s) {
        int x0 = Math.max(0, (int) (s.x * TW)), x1 = Math.min(TW - 1, (int) ((s.x + s.w) * TW)), y0 = Math.max(0, (int) (s.y * TH)), y1 = Math.min(TH - 1, (int) ((s.y + s.h) * TH));
        int sum = 0, n = 0;
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++, n++) sum += Math.abs(px[y * TW + x] - ref[y * TW + x]);
        return n > 0 && sum / (float) n > 20;
    }

    private void full(long now) {
        reading = true;
        started = SystemClock.uptimeMillis();
        if (next == null) next = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        final Bitmap b = next;
        try {
            PixelCopy.request(view, b, r -> {
                if (over) return;
                if (r == PixelCopy.SUCCESS) send(b); else reading = false;
            }, App.self.main);
        } catch (IllegalArgumentException e) { reading = false; }
    }

    /** Without the mirror: one still after another. */
    private void still(long now) {
        if (reading) { again(TICK); return; }
        if (Reader.self == null) { ui.face.liveFailed("setup"); return; }
        reading = true;
        started = now;
        Reader.self.grab(screen, new App.Shot() {
            @Override public void ok(Bitmap b) { App.self.main.post(() -> { if (!over) { next = b; send(b); } }); }
            @Override public void fail(String why) { App.self.main.post(() -> { reading = false; again(1500); }); }
        });
    }

    private void send(Bitmap b) {
        try {
            int bytes = b.getWidth() * b.getHeight() * 4;
            if (mem == null) { mem = SharedMemory.create("live", bytes); buf = mem.mapReadWrite(); }
            buf.rewind();
            b.copyPixelsToBuffer(buf);
            Bundle q = new Bundle();
            q.putInt("w", b.getWidth());
            q.putInt("h", b.getHeight());
            q.putBoolean("live", true);
            q.putParcelable("px", mem);
            reader.send(q, this::read);
        } catch (Exception e) {
            reading = false;
            ui.face.liveFailed("error");
        }
    }

    private void read(Bundle r) {
        if (over) return;
        reading = false;
        readAt = SystemClock.uptimeMillis();
        if (r == null) { ui.face.liveFailed("memory"); return; }
        if (r.getString("error") != null) { ui.face.liveFailed(r.getString("error")); return; }
        try {
            List<Sentence> s = Sentence.unpack(r.getByteArray("text"));
            Bitmap old = done;
            done = next;
            next = view != null ? old : null;
            ref = refNext;
            if (view == null) { if (old != null) old.recycle(); ui.liveStill(still()); }
            ui.face.liveFound(s, readAt);
        } catch (Exception e) { ui.face.liveFailed("error"); return; }
        again(view != null ? 30 : Math.max(REST, readAt - started));
    }
}
