package com.yomi.screen;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

/** Japanese text detection + recognition (PP-OCRv6). No Android types, so it can be tested on a desktop. */
public final class Ocr {

    public interface Net {
        /** in: 1x3xHxW, out: HxW probability map */
        float[] detect(FloatBuffer chw, int h, int w) throws Exception;
        /** in: 1x3x48xW, fills idx/prob with T values, returns T */
        int recognize(FloatBuffer chw, int w, long[][] idx, float[][] prob) throws Exception;
    }

    public static final class Line {
        public float x0, y0, x1, y1, conf;
        public String text = "";
        /** where each character sits along the line, 0..1 */
        public float[] at = new float[0];
        public boolean vertical;
        private int[] look;
        public float w() { return x1 - x0; }
        public float h() { return y1 - y0; }
        /** glyph size */
        public float size() { return vertical ? w() : h(); }
    }

    private static final int MAX_SIDE = 960;
    private static final int REC_H = 48;
    private static final int MAX_REC_W = 1600;

    private final Net net;
    private final String[] chars;

    public Ocr(Net net, String[] chars) { this.net = net; this.chars = chars; }

    /** Live view only: lines from the last picture, so that unchanged ones needn't be read again. */
    private List<Line> last;
    void remember() { if (last == null) last = new ArrayList<>(); }

    /** A coarse print of a line: average brightness of 64 slices in two halves. */
    private static int[] look(int[] px, int w, Line l) {
        int[] sum = new int[128];
        int x0 = (int) l.x0, y0 = (int) l.y0;
        float lw = l.w(), lh = l.h();
        for (int i = 0; i < 128; i++) {
            float a = i % 64, b = i / 64;
            int s = 0;
            for (int k = 0; k < 24; k++) {
                float u = (a + (k % 3 + .5f) / 3) / 64, v = (b + (k / 3 + .5f) / 8) / 2;
                if (l.vertical) { float t = u; u = v; v = t; }
                s += Sentence.luma(px[(y0 + (int) (v * (lh - 1))) * w + x0 + (int) (u * (lw - 1))]);
            }
            sum[i] = s / 24;
        }
        return sum;
    }

    private Line same(Line l) {
        for (Line o : last) {
            if (o.vertical != l.vertical || Math.abs(o.x0 - l.x0) > 5 || Math.abs(o.x1 - l.x1) > 5 || Math.abs(o.y0 - l.y0) > 5 || Math.abs(o.y1 - l.y1) > 5) continue;
            int off = 0;
            for (int i = 0; i < 128; i++) if (Math.abs(o.look[i] - l.look[i]) > 26) off++;
            if (off <= 2) return o;
        }
        return null;
    }

    public List<Line> run(int[] px, int w, int h) throws Exception { return run(px, w, h, 0, h); }

    /** Live view: looks again only between two rows, and keeps what was found elsewhere last time. */
    public List<Line> run(int[] px, int w, int h, int top, int bottom) throws Exception {
        if (top > 0 || bottom < h) {
            // Use the whole picture's grid, so letters keep the exact shape and position they have there.
            float s = Math.min(1f, MAX_SIDE / (float) Math.max(w, h)), cell = h / (float) Math.max(1, Math.round(h * s / 32f));
            top = Math.round((int) (top / cell) * cell);
            bottom = Math.min(h, Math.round((int) Math.ceil(bottom / cell) * cell));
        }
        List<Line> lines = detect(px, w, h, top, bottom);
        if (last != null && (top > 0 || bottom < h)) {
            // Text cut by the edge of the strip means the strip is in the wrong place now.
            for (Line l : lines) if (top > 0 && l.y0 <= top + 2 || bottom < h && l.y1 >= bottom - 2) return run(px, w, h, 0, h);
            for (Line l : last) if ((l.y0 + l.y1) / 2 < top || (l.y0 + l.y1) / 2 >= bottom) lines.add(l);
        }
        recognize(px, w, h, lines);
        List<Line> out = new ArrayList<>();
        for (Line l : lines) if (l.conf >= 0.6f && !l.text.trim().isEmpty()) out.add(l);
        return out;
    }

    // ---- detection ----

    private List<Line> detect(int[] px, int w, int h, int top, int bottom) throws Exception {
        float s = Math.min(1f, MAX_SIDE / (float) Math.max(w, h));
        int dw = Math.max(32, Math.round(w * s / 32f) * 32), dh = Math.max(32, Math.round((bottom - top) * s / 32f) * 32);
        FloatBuffer in = floats(3 * dw * dh);
        sample(px, w, h, 0, top, w, bottom, false, in, dw, dh, dw);
        float[] map = net.detect(in, dh, dw);
        in = null;

        boolean[] on = new boolean[dw * dh];
        for (int i = 0; i < on.length; i++) on[i] = map[i] > 0.3f;
        int[] stack = new int[dw * dh];
        float kx = w / (float) dw, ky = (bottom - top) / (float) dh;
        List<Line> res = new ArrayList<>();
        for (int start = 0; start < on.length; start++) {
            if (!on[start]) continue;
            int sp = 0, n = 0, x0 = dw, y0 = dh, x1 = 0, y1 = 0;
            double sum = 0;
            stack[sp++] = start;
            on[start] = false;
            while (sp > 0) {
                int p = stack[--sp], x = p % dw, y = p / dw;
                n++;
                sum += map[p];
                if (x < x0) x0 = x;
                if (x > x1) x1 = x;
                if (y < y0) y0 = y;
                if (y > y1) y1 = y;
                for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                    int nx = x + dx, ny = y + dy;
                    if (nx < 0 || ny < 0 || nx >= dw || ny >= dh) continue;
                    int q = ny * dw + nx;
                    if (on[q]) { on[q] = false; stack[sp++] = q; }
                }
            }
            float bw = x1 - x0 + 1, bh = y1 - y0 + 1;
            if (n < 12 || bw < 3 || bh < 3 || sum / n < 0.5) continue;
            // The network predicts a shrunken text core; grow it back to the real glyph bounds.
            float grow = bw * bh * 1.6f / (2 * (bw + bh));
            Line l = new Line();
            l.x0 = Math.max(0, (x0 - grow) * kx);
            l.y0 = Math.max(top, top + (y0 - grow) * ky);
            l.x1 = Math.min(w, (x1 + 1 + grow) * kx);
            l.y1 = Math.min(bottom, top + (y1 + 1 + grow) * ky);
            l.vertical = l.h() >= l.w() * 1.7f;
            if (l.w() >= 6 && l.h() >= 6) res.add(l);
        }
        return res;
    }

    // ---- recognition ----

    /** One line at a time: batches are no faster on a phone chip and need several times the memory. */
    private void recognize(int[] px, int w, int h, List<Line> lines) throws Exception {
        long[][] idx = new long[1][];
        float[][] prob = new float[1][];
        for (Line l : lines) {
            if (last != null) {
                if (l.look != null && last.contains(l)) continue;
                l.look = look(px, w, l);
                Line o = same(l);
                if (o != null) { l.text = o.text; l.at = o.at; l.conf = o.conf; continue; }
            }
            int rw = recWidth(l), bw = (rw + 31) / 32 * 32;
            FloatBuffer in = floats(3 * REC_H * bw);
            sample(px, w, h, l.x0, l.y0, l.x1, l.y1, l.vertical, in, rw, REC_H, bw);
            decode(l, idx, prob, net.recognize(in, bw, idx, prob), bw / (float) rw);
        }
        if (last != null) last = lines;
    }

    private static FloatBuffer floats(int n) { return ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer(); }

    private static int recWidth(Line l) {
        float r = l.vertical ? l.h() / l.w() : l.w() / l.h();
        return Math.max(16, Math.min(MAX_REC_W, Math.round(REC_H * r)));
    }

    private void decode(Line l, long[][] idx, float[][] prob, int t, float stretch) {
        StringBuilder sb = new StringBuilder();
        float[] at = new float[t * 2];
        long prev = 0;
        float sum = 0;
        int n = 0;
        for (int i = 0; i < t; i++) {
            long c = idx[0][i];
            if (c != 0 && c != prev) {
                int k = (int) c - 1;
                String s = k < chars.length ? chars[k] : " ";
                for (int q = 0; q < s.length() && sb.length() + q < at.length; q++) at[sb.length() + q] = Math.min(1, (i + .5f) / t * stretch);
                sb.append(s);
                sum += prob[0][i];
                n++;
            }
            prev = c;
        }
        l.text = sb.toString();
        l.at = java.util.Arrays.copyOf(at, sb.length());
        l.conf = n == 0 ? 0 : sum / n;
    }

    /**
     * Area-averaged / bilinear resample of a source rectangle into normalised planar BGR.
     * When rot is set, the crop is turned 90 degrees counter-clockwise (vertical text).
     */
    private static void sample(int[] px, int w, int h, float x0, float y0, float x1, float y1, boolean rot,
                               FloatBuffer out, int dw, int dh, int stride) {
        int plane = stride * dh;
        float sx = (rot ? y1 - y0 : x1 - x0) / dw, sy = (rot ? x1 - x0 : y1 - y0) / dh;
        int nx = Math.max(1, Math.min(4, (int) Math.ceil(sx))), ny = Math.max(1, Math.min(4, (int) Math.ceil(sy)));
        float inv = 1f / (nx * ny * 127.5f);
        for (int y = 0; y < dh; y++) for (int x = 0; x < dw; x++) {
            float r = 0, g = 0, b = 0;
            for (int j = 0; j < ny; j++) for (int i = 0; i < nx; i++) {
                float u = (x + (i + .5f) / nx) * sx, v = (y + (j + .5f) / ny) * sy;
                float fx = (rot ? x1 - v : x0 + u) - .5f, fy = (rot ? y0 + u : y0 + v) - .5f;
                int ix = (int) Math.floor(fx), iy = (int) Math.floor(fy);
                float ax = fx - ix, ay = fy - iy;
                int xa = clamp(ix, w), xb = clamp(ix + 1, w), ya = clamp(iy, h) * w, yb = clamp(iy + 1, h) * w;
                int p = px[ya + xa], q = px[ya + xb], s = px[yb + xa], t = px[yb + xb];
                float a = (1 - ax) * (1 - ay), c = ax * (1 - ay), d = (1 - ax) * ay, e = ax * ay;
                r += a * (p >> 16 & 255) + c * (q >> 16 & 255) + d * (s >> 16 & 255) + e * (t >> 16 & 255);
                g += a * (p >> 8 & 255) + c * (q >> 8 & 255) + d * (s >> 8 & 255) + e * (t >> 8 & 255);
                b += a * (p & 255) + c * (q & 255) + d * (s & 255) + e * (t & 255);
            }
            int o = y * stride + x;
            out.put(o, b * inv - 1f);
            out.put(o + plane, g * inv - 1f);
            out.put(o + 2 * plane, r * inv - 1f);
        }
    }

    private static int clamp(int v, int n) { return v < 0 ? 0 : v >= n ? n - 1 : v; }
}
