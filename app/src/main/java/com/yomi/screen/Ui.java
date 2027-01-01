package com.yomi.screen;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.SharedMemory;
import android.os.SystemClock;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import org.json.JSONArray;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Puts the interface on screen and connects it to capture, reading and translation. */
@SuppressLint("ViewConstructor")
final class Ui extends View implements Pen, Face.Host {
    interface Host {
        int displayId();
        /** Ask to see the other screen, then run next. */
        void allow(Display target, Runnable next, Runnable denied);
        void open(String what);
        void dot();
        void close();
    }

    private final Host host;
    private final boolean overlay;
    final Face face;
    /** the window content: this view, plus the moving picture behind it while live view runs */
    final FrameLayout root;
    private Live live;
    private boolean asking, asleep;
    private final float dp;
    private Bitmap photo;
    private Call reader, local;
    private boolean localBusy;
    private final List<Runnable> later = new ArrayList<>();
    private final Runnable dropLocal = () -> { if (local != null) local.end(); local = null; drained(); };

    Ui(Context c, Host host, boolean overlay) {
        super(c);
        this.host = host;
        this.overlay = overlay;
        dp = getResources().getDisplayMetrics().density;
        face = new Face(this, overlay);
        SharedPreferences p = prefs();
        face.online = p.getBoolean("online", true);
        face.english = p.getBoolean("english", false);
        face.live = p.getBoolean("live", false);
        face.furigana = p.getBoolean("furigana", true);
        face.size = p.getInt("size", 1);
        regular = Typeface.createFromAsset(c.getAssets(), "g4.ttf");
        bold = Typeface.createFromAsset(c.getAssets(), "g5.ttf");
        ink.setTextLocale(Locale.JAPAN);
        ink.setStrokeCap(Paint.Cap.ROUND);
        setHapticFeedbackEnabled(false);
        root = new FrameLayout(c);
        root.addView(this, new FrameLayout.LayoutParams(-1, -1));
    }

    private static SharedPreferences prefs() { return App.self.getSharedPreferences("yomi", 0); }

    /** Called when the window is hidden or shown again: live view never runs unseen. */
    void hidden() { if (!asking) asleep = face.sleep() || asleep; }
    void visible() { if (asleep && !asking) { asleep = false; if (face.live) face.startLive(); } }

    void end() {
        live(false);
        if (reader != null) reader.end();
        reader = null;
        removeCallbacks(dropLocal);
        App.self.main.removeCallbacks(dropLocal);
        dropLocal.run();
        dropPhoto();
        face.clear();
    }

    private void dropPhoto() { photo = null; }
    private void drained() { localBusy = false; later.clear(); }

    // ---- Face.Host ----

    @Override public void redraw() { postInvalidateOnAnimation(); }
    @Override public String target() { Display o = App.other(host.displayId()); return o == null ? null : App.side(o.getDisplayId()); }
    @Override public boolean access() { return Reader.self != null; }
    @Override public boolean dotOn() { return Reader.dotOn(); }
    @Override public void save() { prefs().edit().putBoolean("online", face.online).putBoolean("english", face.english).putBoolean("live", face.live).putBoolean("furigana", face.furigana).putInt("size", face.size).apply(); }
    @Override public void act(String what) {
        switch (what) {
            case "close": host.close(); break;
            case "dot": host.dot(); break;
            case "drop": dropPhoto(); break;
            default: host.open(what);
        }
    }

    @Override public boolean mirrored() { return live != null && live.mirrored(); }

    @Override public boolean freeze() {
        Bitmap b = live == null ? null : live.still();
        if (b == null) return false;
        photo = b;
        return true;
    }

    @Override public void live(boolean on) {
        if (live != null) live.stop();
        live = null;
        if (!on) return;
        endReader();
        final Display t = App.other(host.displayId());
        if (t == null) { App.self.main.post(() -> face.liveFailed("error")); return; }
        final Runnable begin = () -> {
            asking = false;
            if (face.state != Face.LIVE || live != null) return;
            live = new Live(this, t, Projector.ready() && t.getDisplayId() == Display.DEFAULT_DISPLAY);
        };
        // The system's screen mirror covers the main screen. Anything else is read as a series of stills.
        if (t.getDisplayId() != Display.DEFAULT_DISPLAY) {
            if (Reader.self == null) App.self.main.post(() -> face.liveFailed("setup")); else begin.run();
        } else if (Projector.ready()) begin.run();
        else {
            asking = true;
            host.allow(t, begin, () -> {
                asking = false;
                // The floating panel can't ask, but it can still take stills.
                if (Reader.self != null && overlay) begin.run(); else face.liveFailed("denied");
            });
        }
    }

    /** Live view without the mirror: the picture itself is drawn here. */
    void liveStill(Bitmap b) { photo = b; redraw(); }

    float dp() { return dp; }

    @Override public void scan(int job) {
        dropPhoto();
        // Never let the two heavy helpers exist at the same time.
        App.self.main.removeCallbacks(dropLocal);
        dropLocal.run();
        Display target = App.other(host.displayId());
        if (target == null) target = getContext().getSystemService(android.hardware.display.DisplayManager.class).getDisplay(host.displayId());
        capture(job, target, 2);
    }

    /** left: how many more times to look before saying there is nothing. */
    private void capture(int job, final Display t, int left) {
        if (job != face.job()) { endReader(); return; }
        final Runnable again = () -> App.self.main.postDelayed(() -> { dropPhoto(); capture(job, t, left - 1); }, 200);
        final App.Shot cb = new App.Shot() {
            @Override public void ok(Bitmap b) { App.self.main.post(() -> read(job, b, left > 0 ? again : null)); }
            @Override public void fail(String why) { App.self.main.post(() -> {
                endReader();
                if (left > 0 && !why.equals("denied")) again.run(); else face.failed(job, why);
            }); }
        };
        if (Reader.self != null) { warm(); Reader.self.grab(t.getDisplayId(), cb); }
        else if (t.getDisplayId() != Display.DEFAULT_DISPLAY) face.failed(job, "setup");
        else if (Projector.ready()) { warm(); Projector.grab(t, cb); }
        else host.allow(t, () -> { warm(); Projector.grab(t, cb); }, () -> face.failed(job, "denied"));
    }

    private void warm() { endReader(); reader = new Call(ReadService.class, 20000); }
    private void endReader() { if (reader != null) reader.end(); reader = null; }

    private void read(int job, Bitmap b, Runnable again) {
        if (job != face.job() || reader == null) { endReader(); return; }
        final int w = b.getWidth(), h = b.getHeight();
        try {
            SharedMemory mem = SharedMemory.create("shot", w * h * 4);
            ByteBuffer buf = mem.mapReadWrite();
            b.copyPixelsToBuffer(buf);
            SharedMemory.unmap(buf);
            // Half the memory of the original, and plenty for a small screen.
            photo = b.copy(Bitmap.Config.RGB_565, false);
            b.recycle();
            Bundle q = new Bundle();
            q.putInt("w", w);
            q.putInt("h", h);
            q.putParcelable("px", mem);
            reader.send(q, r -> {
                mem.close();
                endReader();
                if (r == null) { face.failed(job, "memory"); return; }
                String err = r.getString("error");
                if (err != null) { face.failed(job, err); return; }
                try {
                    List<Sentence> found = Sentence.unpack(r.getByteArray("text"));
                    if (found.isEmpty() && again != null) again.run(); else face.found(job, found, w, h);
                }
                catch (Exception e) { face.failed(job, "error"); }
            });
        } catch (Exception e) {
            endReader();
            face.failed(job, "error");
        }
    }

    @Override public void translate(List<String> texts, boolean force, Face.Reply reply) {
        if (!face.online) { offline(texts, force, reply); return; }
        new Thread(() -> {
            JSONArray in = new JSONArray(texts), out = Online.translate(in);
            List<String> l = null;
            if (out != null) {
                l = new ArrayList<>();
                for (int i = 0; i < out.length(); i++) l.add(out.optString(i));
            }
            final List<String> got = l;
            App.self.main.post(() -> { if (got != null) reply.done(got, null); else offline(texts, force, reply); });
        }).start();
    }

    /** The offline model is large, so it only starts when there is room for it next to a game. */
    private void offline(List<String> texts, boolean force, Face.Reply reply) {
        // The helper answers one question at a time.
        if (localBusy) { later.add(() -> offline(texts, force, reply)); return; }
        if (local == null && !force) {
            ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
            getContext().getSystemService(ActivityManager.class).getMemoryInfo(m);
            if (m.lowMemory || m.availMem - m.threshold < 1100L << 20) { reply.done(null, "lowmem"); return; }
        }
        final List<int[]> from = new ArrayList<>();
        final List<String> lines = Words.lines(texts, from);
        App.self.main.removeCallbacks(dropLocal);
        if (local == null || !local.alive()) local = new Call(LocalService.class, 40000);
        Bundle q = new Bundle();
        q.putStringArrayList("lines", new ArrayList<>(lines));
        localBusy = true;
        local.send(q, r -> {
            localBusy = false;
            List<String> l = r == null ? null : r.getStringArrayList("lines");
            if (l == null) { if (local != null) local.end(); local = null; } else App.self.main.postDelayed(dropLocal, 12000);
            if (l == null || l.size() != lines.size()) reply.done(null, "fail");
            else reply.done(Words.join(lines, l, from, texts.size()), null);
            if (!localBusy && !later.isEmpty()) later.remove(0).run();
        });
    }

    // ---- touch ----

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX() / dp, y = e.getY() / dp;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: face.touchDown(x, y); break;
            case MotionEvent.ACTION_POINTER_DOWN: if (e.getPointerCount() == 2) { float[] p = two(e); face.pinchStart(p[0], p[1], p[2]); } break;
            case MotionEvent.ACTION_MOVE:
                if (e.getPointerCount() >= 2) { float[] p = two(e); face.pinchMove(p[0], p[1], p[2]); } else face.touchMove(x, y);
                break;
            case MotionEvent.ACTION_UP: face.touchUp(x, y); break;
            case MotionEvent.ACTION_CANCEL: face.touchCancel(); break;
        }
        return true;
    }

    private float[] two(MotionEvent e) {
        float a = e.getX(0) / dp, b = e.getY(0) / dp, c = e.getX(1) / dp, d = e.getY(1) / dp;
        return new float[]{(a + c) / 2, (b + d) / 2, (float) Math.hypot(a - c, b - d)};
    }

    // ---- Pen ----

    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG | Paint.LINEAR_TEXT_FLAG), pic = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF box = new RectF();
    private final Path path = new Path();
    private final Typeface regular, bold;
    private Canvas canvas;

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { if (w > 0 && h > 0) { face.size(w / dp, h / dp); if (live != null) post(() -> { if (live != null) live.place(); }); } }

    @Override protected void onDraw(Canvas c) {
        canvas = c;
        c.save();
        c.scale(dp, dp);
        boolean more = face.draw(this, SystemClock.uptimeMillis());
        c.restore();
        canvas = null;
        if (more) postInvalidateOnAnimation();
    }

    private RectF box(float l, float t, float r, float b) { box.set(l, t, r, b); return box; }

    @Override public void rect(float l, float t, float r, float b, float q, int color) {
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(color);
        if (q > 0) canvas.drawRoundRect(box(l, t, r, b), q, q, ink); else canvas.drawRect(l, t, r, b, ink);
    }
    @Override public void ring(float l, float t, float r, float b, float q, float s, int color) {
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(s);
        ink.setColor(color);
        canvas.drawRoundRect(box(l, t, r, b), q, q, ink);
    }
    @Override public void line(float x1, float y1, float x2, float y2, float s, int color) {
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(s);
        ink.setColor(color);
        canvas.drawLine(x1, y1, x2, y2, ink);
    }
    private void font(float size, boolean b) { ink.setTypeface(b ? bold : regular); ink.setTextSize(size); }
    @Override public void text(String s, float x, float y, float size, boolean b, int color) {
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(color);
        font(size, b);
        canvas.drawText(s, x, y, ink);
    }
    @Override public float width(String s, float size, boolean b) { font(size, b); return ink.measureText(s); }
    @Override public void photo(float l, float t, float r, float b) { if (photo != null) canvas.drawBitmap(photo, null, box(l, t, r, b), pic); }
    @Override public void clip(float l, float t, float r, float b, float q) {
        canvas.save();
        if (q <= 0) { canvas.clipRect(l, t, r, b); return; }
        path.rewind();
        path.addRoundRect(box(l, t, r, b), q, q, Path.Direction.CW);
        canvas.clipPath(path);
    }
    @Override public void place(float x, float y, float s) { canvas.save(); canvas.translate(x, y); canvas.scale(s, s); }
    @Override public void pop() { canvas.restore(); }
}
