package com.yomi.screen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The whole interface: state, layout, drawing and touch, in dp. One flat view, no web engine.
 */
final class Face {
    interface Reply { void done(List<String> english, String error); }

    interface Host {
        void scan(int job);
        /** force: run the offline translator even when memory is short */
        void translate(List<String> texts, boolean force, Reply r);
        void act(String what);
        void redraw();
        /** target screen name, or null when there is only one screen */
        String target();
        boolean access();
        boolean dotOn();
        void save();
        /** starts or stops the live picture */
        void live(boolean on);
        /** true when the moving picture sits behind this view, so its place must stay empty */
        boolean mirrored();
        /** keeps the last read picture as a still; false when there is none yet */
        boolean freeze();
    }

    static final int IDLE = 0, BUSY = 1, PHOTO = 2, NOTE = 3, SETTINGS = 4, SETUP = 5, LIVE = 6;
    private static final int INK = 0xFFFFFFFF, MID = 0xFF9A9A9A, LOW = 0xFF6A6A6A, FILL = 0xFF1C1C1C, LINE = 0xFF3A3A3A;
    private static final float BAR = 76, PAD = 22;

    // settings
    boolean online = true, english = false, furigana = true, live = false;
    int size = 1;

    private final Host host;
    private final boolean overlay;
    int state = IDLE;
    private int before = IDLE, job;
    private float W = 538, H = 468;
    private long now, shown, scanStart;
    private String busy = "", note = "", noteBtn;
    private Runnable noteAct;

    // picture
    List<Sentence> text = new ArrayList<>();
    private float photoW, photoH, baseW, baseH;
    private float k = 1, ox, oy, tk = 1, tox, toy;
    private List<Patch> patches;
    private boolean allAsked;

    // selection
    Sentence pick;
    int from, to;
    private boolean sheet;
    private float open;
    private String answer, wait;
    private boolean offerForce, force;
    private int ask;
    private final Map<String, String> cache = new LinkedHashMap<String, String>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > 200; }
    };

    // word buttons
    private static final class Chip { float x, y, w, size; int a, z; boolean word; List<Part> parts = new ArrayList<>(); }
    /** a stretch of a word, with the reading that sits above it if it is kanji */
    private static final class Part { String s, read; float w, sw, rw; }
    private List<Chip> chips = new ArrayList<>();
    private Sentence chipsFor;
    private float chipsW, chipH, chipsH, scroll;
    private int chipsSize;
    private boolean chipsRuby;

    // buttons on screen right now
    private static final class Btn { float l, t, r, b; Runnable act; }
    private final List<Btn> btns = new ArrayList<>();
    private Btn down;

    Face(Host h, boolean overlay) { host = h; this.overlay = overlay; }

    // ---- outside events ----

    void size(float w, float h) { if (w != W || h != H) { W = w; H = h; fitPhoto(); chipsFor = null; patches = null; if (state == PHOTO || state == LIVE) aim(true); } }

    void scan() {
        if (state == BUSY) return;
        held = false;
        job++;
        clear();
        state = BUSY;
        busy = "Reading";
        scanStart = now;
        host.scan(job);
        host.redraw();
    }

    void clear() { text = new ArrayList<>(); pick = null; sheet = false; open = 0; patches = null; chips = new ArrayList<>(); chipsFor = null; allAsked = false; ask++; }

    int job() { return job; }

    void found(int id, List<Sentence> s, float pw, float ph) {
        if (id != job || state != BUSY) return;
        if (s.isEmpty()) { note("No Japanese text on the " + (host.target() == null ? "" : host.target() + " ") + "screen right now.", null, null); return; }
        text = s;
        photoW = pw; photoH = ph;
        state = PHOTO;
        shown = now;
        fitPhoto();
        aim(true);
        for (Sentence q : text) { String g = Words.lookup(q.t); q.en = g != null ? g : cache.get(q.t); }
        // Online answers cost no memory, so fetch them all now and taps are instant.
        if (online || english) translateAll();
        host.redraw();
    }

    void failed(int id, String why) {
        if (id != job || state != BUSY) return;
        fail(why);
    }

    private void fail(String why) {
        switch (why) {
            case "setup": before = IDLE; state = SETUP; break;
            case "denied": note("Yomi-DS needs to see the other screen to read it. Tap " + main() + ", then choose Start now.", null, null); break;
            case "black": note("That app blocks screen capture, so there is nothing to read.", null, null); break;
            case "memory": note("Memory ran out before the text could be read. Close another app, then tap " + main() + ".", null, null); break;
            default: note("The screen couldn’t be read. Tap " + main() + " to try again.", null, null);
        }
        host.redraw();
    }

    // ---- live view ----

    private boolean held, tapped;
    private long retry;
    private String liveNote;

    private String main() { return live ? "Live" : "Scan"; }
    private void go() { if (live) startLive(); else scan(); }

    void startLive() {
        job++;
        clear();
        host.act("drop");
        held = tapped = false;
        pending.clear();
        asks = 0;
        hotTop = 0;
        hotBottom = 1;
        retry = 0;
        liveNote = "Starting";
        photoW = 0;
        state = LIVE;
        host.live(true);
        host.redraw();
    }

    private void stopLive() { if (state == LIVE) host.live(false); }

    /** Leaves the screen quietly; returns whether live view was running. */
    boolean sleep() {
        if (state != LIVE) return false;
        host.live(false);
        clear();
        state = IDLE;
        return true;
    }

    /** The live picture is about to appear with these proportions. */
    void liveSize(float w, float h) { photoW = w; photoH = h; fitPhoto(); aim(true); host.redraw(); }

    /** Where the live picture goes, in dp. */
    float[] liveBox() { return new float[]{tox, toy, baseW, baseH}; }

    void liveFailed(String why) {
        if (state != LIVE) return;
        host.live(false);
        clear();
        if (why.equals("memory")) note("Live view stopped because memory ran low.", null, null); else fail(why);
        host.redraw();
    }

    private final java.util.Set<String> pending = new java.util.HashSet<>();
    private int asks;
    /** rows, as fractions, where text appeared most recently */
    private float hotTop, hotBottom = 1;

    /** The strip worth watching closely, or null when text is spread over the whole picture. */
    float[] hot() { return hotBottom - hotTop > .5f ? null : new float[]{hotTop, hotBottom}; }

    /** Text found in the latest live picture. strip: the rows that were read, or null for all of it. */
    void liveFound(List<Sentence> fresh, float[] strip, long time) {
        if (state != LIVE) return;
        if ("Starting".equals(liveNote)) liveNote = null;
        List<Sentence> next = new ArrayList<>();
        float top = 1, bottom = 0;
        for (Sentence f : fresh) {
            Sentence keep = f;
            f.seen = 1;
            float mid = f.y + f.h / 2;
            boolean read = strip == null || mid >= strip[0] && mid < strip[1];
            for (Sentence o : text) {
                if (o.v != f.v || Math.abs(o.x + o.w / 2 - f.x - f.w / 2) > .03f || Math.abs(o.y + o.h / 2 - mid) > .03f || !Sentence.same(o.t, f.t)) continue;
                // Holding on to the first position stops the English from trembling.
                if (Math.abs(o.x - f.x) < .008f && Math.abs(o.y - f.y) < .008f) keep = o; else f.en = o.en;
                keep.seen = o.seen + (read ? 1 : 0);
                // Outside the strip nothing was checked, so what had left is still gone.
                keep.gone = !read && o.gone;
                break;
            }
            if (keep.seen == 1 && read && f.t.length() > 3) {
                top = Math.min(top, f.y - f.size * 2);
                bottom = Math.max(bottom, f.y + f.h + f.size * 2.4f);
            }
            next.add(keep);
            if (keep.en == null) keep.en = Words.lookup(keep.t);
            if (keep.en == null) keep.en = cache.get(keep.t);
        }
        if (bottom > top) { hotTop = Math.max(0, top); hotBottom = Math.min(1, bottom); }
        text = next;
        patches = null;
        liveAsk(time);
        host.redraw();
    }

    /** Translates whatever is ready. Dialogue often types itself out, so a sentence must have ended or stopped growing. */
    void liveAsk(final long time) {
        if (state != LIVE || asks >= 3 || time < retry) return;
        final List<String> q = new ArrayList<>();
        for (Sentence s : text) {
            if (s.en != null || s.gone || pending.contains(s.t) || q.contains(s.t)) continue;
            if (s.steady || s.seen > 1 || "。！？!?」』".indexOf(s.t.charAt(s.t.length() - 1)) >= 0) q.add(s.t);
        }
        if (q.isEmpty()) return;
        pending.addAll(q);
        asks++;
        final int id = job;
        host.translate(q, false, (en, err) -> {
            if (id != job) return;
            asks--;
            pending.removeAll(q);
            if (en == null) {
                // Leave the server and the game alone for a while before trying again.
                retry = time + 8000;
                liveNote = "lowmem".equals(err) && !online ? "Live needs Online translation while a game is running" : "No connection, trying again soon";
            } else {
                liveNote = null;
                for (int i = 0; i < q.size(); i++) cache.put(q.get(i), Words.clean(en.get(i)));
                for (Sentence s : text) if (s.en == null) s.en = cache.get(s.t);
                patches = null;
            }
            host.redraw();
        });
    }

    /** A sentence's place on the screen has changed, so its English no longer belongs there. */
    void liveGone(Sentence s) { if (state == LIVE && !s.gone) { s.gone = true; patches = null; host.redraw(); } }

    /** Stops on the current picture, where words can be picked as usual. */
    private void hold(float x, float y, boolean tap) {
        List<Sentence> now = text;
        Object[] h = tap ? nearest(x, y, null) : null;
        if (tap && h == null || !host.freeze()) return;
        host.live(false);
        job++;
        state = PHOTO;
        held = true;
        tapped = tap;
        shown = this.now;
        text = now;
        patches = null;
        for (Sentence s : now) s.gone = false;
        if (tap) { select((Sentence) h[0], 0, ((Sentence) h[0]).t.length()); chosen(); }
        host.redraw();
    }

    private void live(Pen p) {
        if (photoW == 0) { centre(p, liveNote == null ? "" : liveNote, W / 2, (H - BAR) / 2, 16, false, MID); corner(p); return; }
        if (!host.mirrored()) p.photo(ox, oy, ox + baseW, oy + baseH);
        p.clip(ox, oy, ox + baseW, oy + baseH, 0);
        p.place(ox, oy, 1);
        english(p);
        p.pop();
        p.pop();
        float y = H - BAR / 2, w = p.width("Pause", 19, true) / 2 + 36;
        p.ring(W / 2 - w, y - 28, W / 2 + w, y + 28, 28, 1.5f, 0xFF4A4A4A);
        centre(p, "Pause", W / 2, y + 6.8f, 19, true, INK);
        button(W / 2 - w, y - 28, W / 2 + w, y + 28, () -> hold(0, 0, false));
        if (liveNote != null) for (List<String> l = wrap(p, liveNote, W / 2 - w - PAD - 12, 13, false); !l.isEmpty(); ) {
            float ty = y - l.size() * 8 + 12;
            for (String s : l) { p.text(s, PAD, ty, 13, false, MID); ty += 17; }
            break;
        }
        corner(p);
    }

    boolean back() {
        if (state == SETUP) state = before == SETTINGS ? SETTINGS : IDLE;
        else if (state == SETTINGS) { if (resume && live) { startLive(); return true; } state = text.isEmpty() ? IDLE : PHOTO; }
        else if (state == PHOTO && pick != null) { deselect(); return true; }
        else if (state != IDLE) { stopLive(); job++; clear(); host.act("drop"); state = IDLE; shown = now; }
        else return false;
        host.redraw();
        return true;
    }

    private void note(String s, String btn, Runnable act) { state = NOTE; note = s; noteBtn = btn; noteAct = act; host.redraw(); }

    // ---- translation ----

    private void translateAll() {
        if (allAsked) return;
        final List<Sentence> todo = new ArrayList<>();
        List<String> q = new ArrayList<>();
        for (Sentence s : text) if (s.en == null) { todo.add(s); q.add(s.t); }
        if (todo.isEmpty()) return;
        allAsked = true;
        final int id = job;
        host.translate(q, force, (en, err) -> {
            if (id != job) return;
            allAsked = false;
            if (en != null) {
                for (int i = 0; i < todo.size(); i++) { todo.get(i).en = Words.clean(en.get(i)); cache.put(todo.get(i).t, todo.get(i).en); }
                patches = null;
            } else if (english) {
                english = false;
                if (pick == null) offer(err);
            }
            if (sheet && answer == null && whole()) answerNow();
            host.redraw();
        });
    }

    private void offer(String err) {
        if ("lowmem".equals(err)) note((online ? "No connection. " : "") + "Offline translation needs about 650 MB of memory, which would likely close your game.", "Use it anyway",
                () -> { force = true; english = true; state = PHOTO; translateAll(); });
        else note("Translation didn’t work this time. Tap " + main() + " to try again.", null, null);
    }

    private boolean whole() { return pick != null && from == 0 && to == pick.t.length(); }

    /** Shows the translation of the current selection. */
    private void answerNow() {
        final int id = ++ask;
        answer = null; wait = "Translating"; offerForce = false;
        if (whole() && pick.en != null) { answer = pick.en; return; }
        if (whole() && allAsked) return;
        final Sentence s = pick;
        final boolean all = whole();
        final String t = s.t.substring(from, to).replaceAll("^[\\s\u3000]+|[\\s\u3000]+$", "");
        String g = Words.lookup(t);
        if (g == null) g = cache.get(t);
        if (g != null) { answer = all ? g : Words.fragment(t, g); return; }
        host.translate(Arrays.asList(t), force, (en, err) -> {
            if (en != null) cache.put(t, Words.clean(en.get(0)));
            if (id != ask) return;
            if (en != null) { answer = all ? cache.get(t) : Words.fragment(t, cache.get(t)); if (all) { s.en = answer; patches = null; } }
            else if ("lowmem".equals(err)) { wait = "Offline needs about 650 MB, which would likely close your game."; offerForce = true; }
            else wait = "That didn’t work. Tap the word again.";
            host.redraw();
        });
    }

    // ---- picture geometry ----

    private void fitPhoto() {
        if (photoW == 0) return;
        float f = Math.min(W / photoW, (H - BAR) / photoH);
        baseW = photoW * f; baseH = photoH * f;
    }

    private float zone() { return Math.max(96, H * .27f); }

    /** Chooses where the picture should sit: whole, or zoomed to the selected line. */
    private void aim(boolean jump) {
        if (sheet && pick != null) {
            float x = 0, y = 0; int n = 0;
            for (int i = from; i < to; i++) if (pick.cx[i] == pick.cx[i]) { x += pick.cx[i]; y += pick.cy[i]; n++; }
            if (n == 0) { x = pick.x + pick.w / 2; y = pick.y + pick.h / 2; n = 1; }
            float z = zone();
            tk = Math.max(1, Math.min(5, (pick.v ? 24 : 32) / (pick.size * baseH)));
            tox = limit(W / 2 - x / n * baseW * tk, W, baseW * tk);
            toy = limit(z / 2 - y / n * baseH * tk, z, baseH * tk);
        } else {
            tk = 1;
            tox = (W - baseW) / 2;
            toy = (H - BAR - baseH) / 2;
        }
        if (jump) { k = tk; ox = tox; oy = toy; }
    }

    private static float limit(float o, float room, float len) { return len <= room ? (room - len) / 2 : Math.max(room - len, Math.min(0, o)); }

    /** Boxes, one per printed line, around characters a..z, as {l, t, r, b} in picture dp at zoom 1. */
    private List<float[]> runs(Sentence s, int a, int z, float grow) {
        List<float[]> out = new ArrayList<>();
        float[] r = null;
        float line = 0;
        for (int i = a; i < z; i++) {
            if (s.cx[i] != s.cx[i]) continue;
            float x = s.cx[i] * baseW, y = s.cy[i] * baseH, l = s.v ? x : y;
            if (r == null || Math.abs(l - line) > 1) { line = l; out.add(r = new float[]{x, y, x, y}); }
            r[0] = Math.min(r[0], x); r[1] = Math.min(r[1], y); r[2] = Math.max(r[2], x); r[3] = Math.max(r[3], y);
        }
        float p = s.size * baseH * grow;
        for (float[] q : out) { q[0] -= p; q[1] -= p; q[2] += p; q[3] += p; }
        return out;
    }

    private Object[] nearest(float sx, float sy, Sentence only) {
        float x = (sx - ox) / k, y = (sy - oy) / k, far = Float.MAX_VALUE;
        Sentence best = null;
        int at = 0;
        for (Sentence s : text) {
            if (only != null && s != only) continue;
            for (int i = 0; i < s.cx.length; i++) {
                if (s.cx[i] != s.cx[i]) continue;
                float d = (float) Math.hypot(s.cx[i] * baseW - x, s.cy[i] * baseH - y);
                if (d < far) { far = d; best = s; at = i; }
            }
        }
        if (best == null || only == null && far * k > Math.max(30, best.size * baseH * k)) return null;
        return new Object[]{best, at};
    }

    // ---- touch ----

    private static final int NONE = 0, TEXT = 1, PAN = 2, CHIPS = 3, SCROLL = 4, PINCH = 5, LIST = 6;
    private int mode;
    private float dx, dy, lx, ly, pinch;
    private int[] anchor;
    private boolean moved;

    void touchDown(float x, float y) {
        dx = lx = x; dy = ly = y; moved = false; mode = NONE; down = null;
        for (int i = btns.size() - 1; i >= 0; i--) { Btn b = btns.get(i); if (x >= b.l && x <= b.r && y >= b.t && y <= b.b) { down = b; host.redraw(); return; } }
        if (state != PHOTO) return;
        if (sheet && y > zone()) {
            mode = CHIPS;
            Chip c = chipAt(x, y);
            anchor = c == null ? null : new int[]{c.a, c.z};
            return;
        }
        Object[] h = nearest(x, y, null);
        if (h == null) { mode = PAN; return; }
        mode = TEXT;
        Sentence s = (Sentence) h[0];
        // On the English picture there are no words to aim at, so a tap takes the sentence.
        anchor = english && !sheet ? new int[]{0, s.t.length()} : s.wordAt((Integer) h[1]);
        select(s, anchor[0], anchor[1]);
    }

    void touchMove(float x, float y) {
        if (state == SETTINGS && settingsMax > 0 && (mode == LIST || Math.abs(y - dy) > 10)) {
            if (mode != LIST) { mode = LIST; ly = y; down = null; }
            settingsScroll = Math.max(0, Math.min(settingsMax, settingsScroll + ly - y));
            ly = y;
            host.redraw();
            return;
        }
        if (mode == PINCH || down != null) return;
        if (!moved && Math.hypot(x - dx, y - dy) < 9) return;
        if (!moved && mode == CHIPS && Math.abs(y - dy) > Math.abs(x - dx) * 1.2f && chipsH > chipRoom()) mode = SCROLL;
        moved = true;
        if (mode == TEXT) {
            Object[] h = nearest(x, y, pick);
            if (h != null) { int[] w = pick.wordAt((Integer) h[1]); select(pick, Math.min(anchor[0], w[0]), Math.max(anchor[1], w[1])); }
        } else if (mode == CHIPS && anchor != null) {
            Chip c = chipAt(x, y);
            if (c != null) select(pick, Math.min(anchor[0], c.a), Math.max(anchor[1], c.z));
        } else if (mode == SCROLL) {
            scroll = Math.max(0, Math.min(Math.max(0, chipsH - chipRoom()), scroll + ly - y));
        } else if (mode == PAN && k > 1.01f) pan(x - lx, y - ly);
        lx = x; ly = y;
        host.redraw();
    }

    void touchUp(float x, float y) {
        if (down != null) {
            Btn b = down;
            down = null;
            if (x >= b.l - 12 && x <= b.r + 12 && y >= b.t - 12 && y <= b.b + 12) b.act.run();
        } else if (state == IDLE) go();
        else if (state == LIVE) { if (Math.hypot(x - dx, y - dy) < 14) hold(x, y, true); }
        else if (mode == TEXT) { touchMove(x, y); chosen(); }
        else if (mode == CHIPS && anchor != null) {
            if (!moved) select(pick, anchor[0], anchor[1]);
            chosen();
        } else if (mode == PAN && !moved && pick != null) deselect();
        mode = NONE;
        host.redraw();
    }

    void touchCancel() { down = null; if (mode == TEXT && !sheet) pick = null; mode = NONE; host.redraw(); }

    /** Two fingers on the picture. */
    void pinchStart(float x, float y, float d) { if (state != PHOTO || sheet) return; if (mode == TEXT) pick = null; down = null; mode = PINCH; pinch = d; lx = x; ly = y; }
    void pinchMove(float x, float y, float d) {
        if (mode != PINCH || d < 10) return;
        float nk = Math.max(1, Math.min(5, k * d / pinch)), f = nk / k;
        ox = x - (lx - ox) * f; oy = y - (ly - oy) * f;
        k = tk = nk; pinch = d; lx = x; ly = y;
        pan(0, 0);
        host.redraw();
    }
    private void pan(float mx, float my) {
        float room = sheet ? zone() : H - BAR;
        ox = tox = limit(ox + mx, W, baseW * k);
        oy = toy = limit(oy + my, room, baseH * k);
    }

    private void select(Sentence s, int a, int z) { if (s != pick) scroll = 0; pick = s; from = a; to = z; }
    private void chosen() {
        sheet = true;
        aim(false);
        answerNow();
    }
    private void deselect() {
        if (held && tapped && live) { startLive(); return; }
        pick = null; sheet = false; ask++; aim(false); host.redraw(); }

    // ---- drawing ----

    /** Draws one frame. Returns true while something is still moving. */
    boolean draw(Pen p, long time) {
        now = time;
        btns.clear();
        if (state == LIVE && photoW > 0 && host.mirrored()) {
            // Paint around the moving picture, never over it.
            p.rect(0, 0, W, oy, 0, 0xFF000000);
            p.rect(0, oy + baseH, W, H, 0, 0xFF000000);
            p.rect(0, oy, ox, oy + baseH, 0, 0xFF000000);
            p.rect(ox + baseW, oy, W, oy + baseH, 0, 0xFF000000);
        } else p.rect(0, 0, W, H, 0, 0xFF000000);
        boolean busy = false;
        switch (state) {
            case IDLE: busy = idle(p, 1); break;
            case BUSY: idle(p, 1); busy = true; break;
            case PHOTO: busy = picture(p); break;
            case NOTE: noteView(p); break;
            case LIVE: live(p); break;
            case SETTINGS: settings(p); break;
            case SETUP: setup(p); break;
        }
        return busy;
    }

    private boolean idle(Pen p, float a) {
        float x = W / 2, y = H / 2 - 22, s = state == BUSY ? .9f : 1, w = 84 * s, h = 47 * s;
        p.ring(x - w, y - h, x + w, y + h, 9, 2, INK);
        p.rect(x - w + 18, y - h - 3, x + w - 18, y + h + 3, 0, 0xFF000000);
        p.rect(x - w - 3, y - h + 18, x + w + 3, y + h - 18, 0, 0xFF000000);
        if (state == BUSY) {
            float t = (float) (.5 - .5 * Math.cos((now - scanStart) / 1100.0 * Math.PI)), ly = y - h * .7f + t * h * 1.4f;
            p.line(x - w + 18, ly, x + w - 18, ly, 2, INK);
        }
        String to = host.target();
        centre(p, state == BUSY ? this.busy : live ? "Tap to start live translation" : to == null ? "Tap to translate" : "Tap to translate the " + to + " screen", x, y + h + 42, 16, false, MID);
        if (state == IDLE) corner(p);
        return false;
    }

    /** Settings, or Close in the floating panel. */
    private void corner(Pen p) {
        float x = W - 44, y = H - BAR / 2;
        if (overlay) { cross(p, x, y); button(x - 30, y - 30, x + 30, y + 30, () -> host.act("close")); }
        else {
            for (int i = -1; i < 2; i += 2) {
                p.line(x - 11, y + i * 6, x + 11, y + i * 6, 2, INK);
                p.rect(x - i * 4 - 4.5f, y + i * 6 - 4.5f, x - i * 4 + 4.5f, y + i * 6 + 4.5f, 4.5f, 0xFF000000);
                p.ring(x - i * 4 - 3.5f, y + i * 6 - 3.5f, x - i * 4 + 3.5f, y + i * 6 + 3.5f, 3.5f, 2, INK);
            }
            button(x - 30, y - 30, x + 30, y + 30, () -> { resume = state == LIVE; if (resume) { stopLive(); job++; clear(); } state = SETTINGS; settingsScroll = 0; host.redraw(); });
        }
    }
    private void cross(Pen p, float x, float y) { p.line(x - 9, y - 9, x + 9, y + 9, 2.2f, INK); p.line(x + 9, y - 9, x - 9, y + 9, 2.2f, INK); }

    private boolean picture(Pen p) {
        // ease the zoom and the panel towards their targets
        float e = .26f, want = sheet ? 1 : 0;
        boolean live = Math.abs(tk - k) > .004f || Math.abs(tox - ox) > .4f || Math.abs(toy - oy) > .4f || Math.abs(want - open) > .004f;
        if (mode != PINCH) { k += (tk - k) * e; ox += (tox - ox) * e; oy += (toy - oy) * e; }
        open += (want - open) * e;
        if (!live) { k = tk; ox = tox; oy = toy; open = want; }

        float room = (H - BAR) + (zone() - (H - BAR)) * open;
        p.clip(0, 0, W, room, 0);
        p.place(ox, oy, k);
        p.photo(0, 0, baseW, baseH);
        float appear = Math.min(1, (now - shown) / 260f);
        if (english && !sheet && pick == null) english(p);
        else {
            // Dim everything except the text, so what can be tapped stands out.
            p.rect(0, 0, baseW, baseH, 0, (int) (0x82 * appear) << 24);
            for (Sentence s : text) for (float[] r : runs(s, 0, s.t.length(), .56f)) {
                p.clip(r[0], r[1], r[2], r[3], 4);
                p.photo(0, 0, baseW, baseH);
                p.pop();
                int tint = Sentence.luma(s.bg) > 140 ? 0x00000000 : 0x2EFFFFFF;
                p.rect(r[0], r[1], r[2], r[3], 4, tint);
            }
            if (pick != null) for (float[] r : runs(pick, from, to, .56f)) {
                boolean light = Sentence.luma(pick.bg) > 140;
                p.rect(r[0], r[1], r[2], r[3], 4, light ? 0x30000000 : 0x40FFFFFF);
                p.ring(r[0], r[1], r[2], r[3], 4, 2.4f / k, light ? 0xFF000000 : INK);
            }
        }
        p.pop();
        p.pop();
        if (open > .5f && pick != null) sheet(p, (1 - open) * 60);
        else if (open < .5f) {
            float y = H - BAR / 2;
            toggle(p, 20, y, "English", english, () -> {
                english = !english;
                host.save();
                patches = null;
                if (english) translateAll();
                host.redraw();
            });
            primary(p, W / 2, y);
            corner(p);
            if (english && allAsked) centre(p, "Translating", W / 2, 24, 14, false, INK);
        }
        return live || appear < 1;
    }

    // ---- English over the picture ----

    private static final class Patch { float l, t, r, b, size; List<String> lines; int bg, ink; }

    private void english(Pen p) {
        if (patches == null) layoutEnglish(p);
        for (Patch a : patches) {
            p.rect(a.l, a.t, a.r, a.b, 4, a.bg);
            float y = (a.t + a.b - a.lines.size() * a.size * 1.2f) / 2 + a.size * .93f;
            for (String s : a.lines) { p.text(s, a.l + 5, y, a.size, true, a.ink); y += a.size * 1.2f; }
        }
    }

    /** Whether the original lines are centred, so the English should be too. */
    private boolean centred(Sentence s) {
        List<float[]> l = runs(s, 0, s.t.length(), 0);
        float u = s.size * baseH * .6f;
        if (l.size() == 1) return Math.abs(s.x + s.w / 2 - .5f) < .02f;
        for (float[] r : l) if (Math.abs(r[0] + r[2] - l.get(0)[0] - l.get(0)[2]) > 2 * u) return false;
        for (float[] r : l) if (Math.abs(r[0] - l.get(0)[0]) > u) return true;
        return Math.abs(s.x + s.w / 2 - .5f) < .02f;
    }

    private void layoutEnglish(Pen p) {
        patches = new ArrayList<>();
        for (Sentence s : text) {
            if (s.en == null || s.gone) continue;
            float x = s.x * baseW, y = s.y * baseH, w = Math.max(40, s.w * baseW), h = Math.max(16, s.h * baseH);
            // Borrow the empty space to the right, and below when nothing is there.
            float right = baseW - 2, floor = baseH, left = 2;
            for (Sentence q : text) {
                if (q == s) continue;
                float qx = q.x * baseW, qy = q.y * baseH;
                if (qy < y + h && qy + q.h * baseH > y && qx >= x + w - 4) right = Math.min(right, qx - 3);
                if (qy < y + h && qy + q.h * baseH > y && qx + q.w * baseW <= x + 4) left = Math.max(left, qx + q.w * baseW + 3);
                if (qy >= y + h - 2 && qx < x + w && qx + q.w * baseW > x) floor = Math.min(floor, qy - 1);
            }
            float wide = Math.max(w, Math.min(right - x, s.v ? 150 : w * 1.6f)), tall = Math.max(h, Math.min(floor - y, h * 1.5f));
            Patch a = new Patch();
            float want = Math.max(12, Math.min(20, s.size * baseH * .8f));
            for (a.size = want; ; a.size -= .5f) {
                float tw = w, need = 0;
                for (int i = 0; i < 2; i++, tw = wide) { a.lines = wrap(p, s.en, tw - 10, a.size, true); need = a.lines.size() * a.size * 1.2f + 2; if (need <= (i == 0 ? h : tall)) break; }
                if (need <= tall || a.size <= 9) {
                    float widest = 0;
                    for (String l : a.lines) widest = Math.max(widest, p.width(l, a.size, true));
                    a.l = x; a.t = y; a.r = Math.max(x + s.w * baseW, x + widest + 10); a.b = y + Math.max(h, need);
                    float extra = a.r - x - s.w * baseW;
                    if (state == LIVE && extra > 0 && centred(s)) { float by = Math.min(extra / 2, Math.max(0, x - left)); a.l -= by; a.r -= by; }
                    if (a.r > baseW) { a.l -= a.r - baseW; a.r = baseW; }
                    if (a.b > baseH) { a.t = Math.max(0, a.t - (a.b - baseH)); a.b = baseH; }
                    break;
                }
            }
            a.bg = s.bg;
            a.ink = Sentence.luma(s.bg) > 140 ? 0xFF000000 : INK;
            patches.add(a);
        }
    }

    // ---- word panel ----

    private static final float ANSWER = 84;
    private float chipTop() { return zone() + ANSWER; }
    private float chipRoom() { return H - BAR - chipTop(); }

    private void sheet(Pen p, float lift) {
        p.place(0, lift, 1);
        float z = zone();
        // the answer
        String s = answer != null ? answer : wait;
        float fs = answer == null ? 17 : 26, max = W - PAD - (offerForce ? 150 : PAD);
        List<String> l;
        while ((l = wrap(p, s, max, fs, true)).size() * fs * 1.22f > ANSWER - 14 && fs > 14) fs--;
        float y = z + 8 + (ANSWER - 10 - l.size() * fs * 1.22f) / 2 + fs * .94f;
        for (String q : l) { p.text(q, PAD, y, fs, true, answer != null ? INK : MID); y += fs * 1.22f; }
        if (offerForce) outline(p, W - PAD - 118, z + ANSWER / 2, 118, "Use it", () -> { force = true; answerNow(); host.redraw(); });

        // the sentence as large word buttons
        layoutChips(p);
        float top = chipTop(), room = chipRoom();
        scroll = Math.max(0, Math.min(Math.max(0, chipsH - room), scroll));
        p.clip(0, top, W, top + room, 0);
        for (Chip c : chips) {
            float cy = top + c.y - scroll;
            if (cy > top + room || cy + chipH < top) continue;
            boolean on = c.word && c.a < to && c.z > from;
            if (c.word) p.rect(c.x, cy, c.x + c.w, cy + chipH, 14, on ? INK : FILL);
            float tx = c.x, base = cy + chipH / 2 + c.size * .36f + (furigana ? c.size * .23f : 0), rs = c.size * RUBY;
            for (Part q : c.parts) tx += q.w;
            tx = c.x + (c.w - (tx - c.x)) / 2;
            for (Part q : c.parts) {
                p.text(q.s, tx + (q.w - q.sw) / 2, base, c.size, false, on ? 0xFF000000 : c.word ? INK : LOW);
                if (q.read != null) p.text(q.read, tx + (q.w - q.rw) / 2, base - c.size * 1.02f, rs, false, on ? 0xFF3A3A3A : 0xFFBDBDBD);
                tx += q.w;
            }
        }
        p.pop();
        if (chipsH > room) {
            float len = room * room / chipsH, at = top + (room - len) * scroll / (chipsH - room);
            p.rect(W - 7, at, W - 4, at + len, 1.5f, LINE);
        }
        p.pop();
        float by = H - BAR / 2;
        toggle(p, 20, by, "Sentence", whole(), () -> {
            if (whole()) { int[] w = pick.words()[0]; for (int[] q : pick.words()) if (Words.letter(pick.t.charAt(q[0]))) { w = q; break; } select(pick, w[0], w[1]); }
            else select(pick, 0, pick.t.length());
            chosen();
            host.redraw();
        });
        primary(p, W / 2, by);
        cross(p, W - 44, by);
        button(W - 74, by - 30, W - 14, by + 30, this::deselect);
    }

    private void layoutChips(Pen p) {
        if (chipsFor == pick && chipsW == W && chipsSize == size && chipsRuby == furigana) return;
        chipsFor = pick; chipsW = W; chipsSize = size; chipsRuby = furigana;
        chips = new ArrayList<>();
        float fs = new float[]{25, 30, 37}[size], gap = 7, x = PAD, y = 0, max = W - PAD;
        chipH = fs + (furigana ? 34 : 28);
        for (int[] w : pick.words()) {
            String t = pick.t.substring(w[0], w[1]);
            boolean word = Words.letter(t.charAt(0));
            if (!word) {
                if (t.startsWith("\n")) { if (x > PAD) { x = PAD; y += chipH + gap; } continue; }
                if (t.replaceAll("[\\s\u3000]+", "").isEmpty()) continue;
            }
            Chip c = new Chip();
            c.a = w[0]; c.z = w[1]; c.word = word; c.size = fs;
            float tw = parts(p, c), most = max - PAD - 28;
            if (tw > most) { c.size = fs * most / tw; tw = parts(p, c); }
            c.w = word ? Math.max(58, tw + 28) : tw + 2;
            if (x + c.w > max && x > PAD) { x = PAD; y += chipH + gap; }
            c.x = x; c.y = y;
            x += c.w + gap;
            chips.add(c);
        }
        chipsH = y + chipH;
        // bring the tapped word into view
        for (Chip c : chips) if (from >= c.a && from < c.z) scroll = Math.max(0, c.y - (chipRoom() > chipH * 1.8f ? chipH + gap : 0));
    }

    private static final float RUBY = .5f;

    /** Splits a word at its readings and measures it. A long reading makes room for itself. */
    private float parts(Pen p, Chip c) {
        c.parts.clear();
        float w = 0;
        for (int i = c.a; i < c.z; ) {
            Part q = new Part();
            int e = c.z;
            if (furigana) for (int k = 0; k < pick.ruby.length; k++) {
                int[] r = pick.ruby[k];
                if (r[0] == i && r[1] <= c.z) { q.read = pick.read[k]; e = r[1]; break; }
                if (r[0] > i && r[0] < e && r[1] <= c.z) e = r[0];
            }
            q.s = pick.t.substring(i, e);
            q.sw = p.width(q.s, c.size, false);
            q.rw = q.read == null ? 0 : p.width(q.read, c.size * RUBY, false);
            q.w = Math.max(q.sw, q.rw + (q.read == null ? 0 : 2));
            w += q.w;
            c.parts.add(q);
            i = e;
        }
        return w;
    }

    private Chip chipAt(float x, float y) {
        float ty = y - chipTop() + scroll;
        if (y < chipTop() - 8) return null;
        Chip best = null;
        float far = 40;
        for (Chip c : chips) {
            if (!c.word) continue;
            float ex = Math.max(0, Math.max(c.x - x, x - c.x - c.w)), ey = Math.max(0, Math.max(c.y - ty, ty - c.y - chipH)), d = ex + ey * 2;
            if (d < far) { far = d; best = c; }
        }
        return best;
    }

    // ---- other views ----

    private void noteView(Pen p) {
        List<String> l = wrap(p, note, Math.min(400, W - 60), 19, false);
        float y = (H - BAR) / 2 - l.size() * 13 - (noteBtn == null ? 0 : 30);
        for (String s : l) { centre(p, s, W / 2, y + 19, 19, false, 0xFFD6D6D6); y += 27; }
        if (noteBtn != null) { float w = p.width(noteBtn, 16, true) + 44; outline(p, W / 2 - w / 2, y + 46, w, noteBtn, noteAct); }
        primary(p, W / 2, H - BAR / 2);
        corner(p);
    }

    private boolean resume;
    private float settingsScroll, settingsMax;

    private void settings(Pen p) {
        float room = H - BAR, h = 80, y = 62 - settingsScroll;
        p.clip(0, 0, W, room, 0);
        p.text("Settings", PAD, 46 - settingsScroll, 26, true, INK);
        row(p, y, h, "Live translation", "Mirrors the other screen in English as you play. Uses more memory and battery.");
        knob(p, y + h / 2, live);
        button(0, y, W, y + h, () -> { live = !live; resume = live; job++; clear(); host.act("drop"); host.save(); host.redraw(); });
        y += h;
        row(p, y, h, "Online translation", "Sends the text to Google, never the picture. Offline needs about 650 MB more memory.");
        knob(p, y + h / 2, online);
        button(0, y, W, y + h, () -> { online = !online; host.save(); host.redraw(); });
        y += h;
        row(p, y, h, "Furigana", "Small hiragana above kanji to show the reading.");
        knob(p, y + h / 2, furigana);
        button(0, y, W, y + h, () -> { furigana = !furigana; host.save(); host.redraw(); });
        y += h;
        float cy = y + h / 2;
        row(p, y, h, "Word size", "How large the word buttons are.");
        for (int i = 0; i < 3; i++) {
            final int n = i;
            float x = W - PAD - 27 - (2 - i) * 58, fs = 17 + i * 6;
            if (size == i) p.rect(x - 27, cy - 27, x + 27, cy + 27, 27, FILL);
            centre(p, "A", x, cy + fs * .36f, fs, false, size == i ? INK : LOW);
            button(x - 29, cy - 30, x + 29, cy + 30, () -> { size = n; host.save(); host.redraw(); });
        }
        y += h; cy = y + h / 2;
        row(p, y, h, "Floating dot", "A small dot over any app. Tap it to translate the other screen.");
        outline(p, W - PAD - 100, cy, 100, host.access() ? host.dotOn() ? "Hide" : "Show" : "Set up", () -> {
            if (host.access()) host.act("dot"); else { before = SETTINGS; state = SETUP; }
            host.redraw();
        });
        p.pop();
        settingsMax = Math.max(0, 62 + h * 5 + 8 - room);
        if (settingsMax > 0) {
            float all = room + settingsMax, len = room * room / all;
            p.rect(W - 7, (room - len) * settingsScroll / settingsMax, W - 4, (room - len) * settingsScroll / settingsMax + len, 1.5f, LINE);
        }
        // Rows that have scrolled under the bar can't be pressed.
        for (java.util.Iterator<Btn> it = btns.iterator(); it.hasNext(); ) if (it.next().t > room - 20) it.remove();
        for (Btn b : btns) b.b = Math.min(b.b, room);
        backBtn(p);
    }

    private void knob(Pen p, float cy, boolean on) {
        p.rect(W - PAD - 58, cy - 17, W - PAD, cy + 17, 17, on ? INK : 0xFF2A2A2A);
        float x = on ? W - PAD - 17 : W - PAD - 41;
        p.rect(x - 12, cy - 12, x + 12, cy + 12, 12, on ? 0xFF000000 : MID);
    }

    private void row(Pen p, float y, float h, String title, String sub) {
        List<String> l = wrap(p, sub, W - PAD * 2 - 180, 14, false);
        float ty = y + (h - 22 - l.size() * 18) / 2 + 16;
        p.text(title, PAD, ty, 18, false, INK);
        for (String s : l) p.text(s, PAD, ty += 18, 14, false, MID);
    }

    private void setup(Pen p) {
        p.text("One switch to turn on", PAD, 46, 26, true, INK);
        float y = 74;
        for (String s : wrap(p, "Android needs your permission for the floating dot, and for reading the bottom screen from the top one.", W - PAD * 2 - 40, 15, false)) { p.text(s, PAD, y, 15, false, MID); y += 21; }
        y += 8;
        String[] steps = {"Open Accessibility, choose Yomi-DS and turn it on.", "If the switch is greyed out, open App info, tap the three dots, choose “Allow restricted settings”, then repeat step 1."};
        String[] names = {"Open", "App info"}, acts = {"access", "info"};
        for (int i = 0; i < 2; i++) {
            final String act = acts[i];
            List<String> l = wrap(p, steps[i], W - PAD * 2 - 160, 17, false);
            float h = Math.max(78, l.size() * 24 + 22), ty = y + (h - l.size() * 24) / 2 + 18;
            p.text(String.valueOf(i + 1), PAD, ty, 17, false, LOW);
            for (String s : l) { p.text(s, PAD + 26, ty, 17, false, INK); ty += 24; }
            outline(p, W - PAD - 108, y + h / 2, 108, names[i], () -> host.act(act));
            y += h;
        }
        backBtn(p);
    }

    private void backBtn(Pen p) {
        float x = 42, y = H - BAR / 2;
        p.line(x + 4, y - 9, x - 5, y, 2.2f, INK);
        p.line(x - 5, y, x + 4, y + 9, 2.2f, INK);
        button(x - 30, y - 30, x + 30, y + 30, this::back);
    }

    // ---- parts ----

    private Btn button(float l, float t, float r, float b, Runnable act) {
        Btn q = new Btn();
        q.l = l; q.t = t; q.r = r; q.b = b; q.act = act;
        btns.add(q);
        // keep the finger's button alive across redraws
        if (down != null && down.l == l && down.t == t && down.r == r) down = q;
        return q;
    }
    private boolean held(float l, float t) { return down != null && down.l == l && down.t == t; }

    private void primary(Pen p, float x, float y) {
        float w = p.width(main(), 19, true) / 2 + 36, s = held(x - w, y - 28) ? 2 : 0;
        p.rect(x - w + s, y - 28 + s, x + w - s, y + 28 - s, 28, INK);
        centre(p, main(), x, y + 6.8f, 19, true, 0xFF000000);
        button(x - w, y - 28, x + w, y + 28, this::go);
    }

    private void toggle(Pen p, float x, float y, String s, boolean on, Runnable act) {
        float w = p.width(s, 16, true) + 36;
        if (on) p.rect(x, y - 25, x + w, y + 25, 25, 0xFF3A3A3A);
        p.ring(x, y - 25, x + w, y + 25, 25, 1.5f, on ? 0xFF3A3A3A : 0xFF4A4A4A);
        p.text(s, x + 18, y + 5.7f, 16, true, INK);
        button(x, y - 28, x + w, y + 28, act);
    }

    private void outline(Pen p, float x, float cy, float w, String s, Runnable act) {
        boolean hold = held(x, cy - 25);
        if (hold) p.rect(x, cy - 25, x + w, cy + 25, 25, INK);
        else p.ring(x, cy - 25, x + w, cy + 25, 25, 1.5f, 0xFF4A4A4A);
        centre(p, s, x + w / 2, cy + 5.7f, 16, true, hold ? 0xFF000000 : INK);
        button(x, cy - 25, x + w, cy + 25, act);
    }

    private static void centre(Pen p, String s, float x, float base, float size, boolean bold, int c) { p.text(s, x - p.width(s, size, bold) / 2, base, size, bold, c); }

    static List<String> wrap(Pen p, String s, float max, float size, boolean bold) {
        List<String> out = new ArrayList<>();
        for (String par : s.split("\n")) {
            StringBuilder line = new StringBuilder();
            for (String w : par.split(" ")) {
                if (line.length() > 0 && p.width(line + " " + w, size, bold) > max) { out.add(line.toString()); line.setLength(0); }
                if (line.length() > 0) line.append(' ');
                line.append(w);
            }
            out.add(line.toString());
        }
        return out;
    }
}
