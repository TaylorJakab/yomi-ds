package com.yomi.screen;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.List;

/** One piece of text found on the other screen. Positions are fractions of the picture. */
final class Sentence {
    String t, en;
    boolean v;
    int bg;
    /** live view: how many scans in a row it was seen, and whether it has since left the screen */
    int seen;
    /** live view: it has stopped changing, so it is worth translating */
    boolean steady;
    boolean gone;
    float x, y, w, h, size;
    /** character centres; NaN for characters that were added, such as line breaks */
    float[] cx, cy;
    int[] cuts;
    /** kanji spans and the hiragana that goes above them */
    int[][] ruby = {};
    String[] read = {};
    private int[][] words;

    int[][] words() { return words != null ? words : (words = Words.split(t, cuts)); }
    int[] wordAt(int i) {
        for (int[] w : words()) if (i >= w[0] && i < w[1]) return w;
        return new int[]{i, i + 1};
    }

    static List<Sentence> from(List<Blocks.Block> blocks, int[] px, int pw, int ph, Dict dict) {
        List<Sentence> out = new ArrayList<>();
        for (Blocks.Block b : blocks) {
            Sentence s = new Sentence();
            s.t = dict.mend(b.text); s.v = b.vertical;
            s.x = b.x0 / pw; s.y = b.y0 / ph; s.w = (b.x1 - b.x0) / pw; s.h = (b.y1 - b.y0) / ph; s.size = b.size / ph;
            int n = b.text.length();
            s.cx = new float[n]; s.cy = new float[n];
            for (int i = 0; i < n; i++) {
                float[] p = b.pos.get(i);
                s.cx[i] = p == null ? Float.NaN : p[0] / pw;
                s.cy[i] = p == null ? Float.NaN : p[1] / ph;
            }
            Dict.Parse p = dict.parse(s.t);
            s.cuts = p.cuts; s.ruby = p.ruby; s.read = p.read;
            s.bg = edge(px, pw, ph, b);
            out.add(s);
        }
        return out;
    }

    /** Typical colour around the text, so that the English can sit on a matching patch. */
    private static int edge(int[] px, int w, int h, Blocks.Block b) {
        int x0 = Math.max(0, (int) b.x0), x1 = Math.min(w - 1, (int) b.x1), y0 = Math.max(0, (int) b.y0), y1 = Math.min(h - 1, (int) b.y1);
        List<Integer> c = new ArrayList<>();
        for (int i = 0; i <= 40; i++) {
            int x = x0 + (x1 - x0) * i / 40;
            c.add(px[y0 * w + x]);
            c.add(px[y1 * w + x]);
        }
        java.util.Collections.sort(c, (p, q) -> Integer.compare(luma(p), luma(q)));
        int r = 0, g = 0, bl = 0, n = 0;
        for (int i = c.size() / 3; i < c.size() * 2 / 3; i++, n++) { int p = c.get(i); r += p >> 16 & 255; g += p >> 8 & 255; bl += p & 255; }
        return 0xFF000000 | r / n << 16 | g / n << 8 | bl / n;
    }

    /** The same sentence, allowing for a misread character, but not for a longer one still being typed out. */
    static boolean same(String a, String b) {
        if (a.equals(b)) return true;
        int n = a.length(), m = b.length();
        if (Math.min(n, m) < 6 || Math.abs(n - m) > 1 || !a.replaceAll("[^0-9０-９]", "").equals(b.replaceAll("[^0-9０-９]", ""))) return false;
        if (m > n && b.startsWith(a) || n > m && a.startsWith(b)) return false;
        int[] d = new int[m + 1];
        for (int j = 0; j <= m; j++) d[j] = j;
        for (int i = 1; i <= n; i++) {
            int up = d[0];
            d[0] = i;
            for (int j = 1; j <= m; j++) { int t = d[j]; d[j] = Math.min(Math.min(d[j], d[j - 1]) + 1, up + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1)); up = t; }
        }
        return d[m] <= Math.max(n, m) * .12f;
    }

    static int luma(int c) { return ((c >> 16 & 255) * 3 + (c >> 8 & 255) * 6 + (c & 255)) / 10; }

    static byte[] pack(List<Sentence> l) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DataOutputStream o = new DataOutputStream(b);
        o.writeInt(l.size());
        for (Sentence s : l) {
            o.writeUTF(s.t); o.writeBoolean(s.v); o.writeInt(s.bg);
            for (float f : new float[]{s.x, s.y, s.w, s.h, s.size}) o.writeFloat(f);
            for (int i = 0; i < s.cx.length; i++) { o.writeFloat(s.cx[i]); o.writeFloat(s.cy[i]); }
            o.writeInt(s.cuts.length);
            for (int c : s.cuts) o.writeInt(c);
            o.writeInt(s.read.length);
            for (int i = 0; i < s.read.length; i++) { o.writeInt(s.ruby[i][0]); o.writeInt(s.ruby[i][1]); o.writeUTF(s.read[i]); }
        }
        return b.toByteArray();
    }

    static List<Sentence> unpack(byte[] b) throws Exception {
        DataInputStream i = new DataInputStream(new ByteArrayInputStream(b));
        List<Sentence> l = new ArrayList<>();
        for (int n = i.readInt(); n > 0; n--) {
            Sentence s = new Sentence();
            s.t = i.readUTF(); s.v = i.readBoolean(); s.bg = i.readInt();
            s.x = i.readFloat(); s.y = i.readFloat(); s.w = i.readFloat(); s.h = i.readFloat(); s.size = i.readFloat();
            s.cx = new float[s.t.length()]; s.cy = new float[s.t.length()];
            for (int k = 0; k < s.cx.length; k++) { s.cx[k] = i.readFloat(); s.cy[k] = i.readFloat(); }
            s.cuts = new int[i.readInt()];
            for (int k = 0; k < s.cuts.length; k++) s.cuts[k] = i.readInt();
            s.read = new String[i.readInt()];
            s.ruby = new int[s.read.length][];
            for (int k = 0; k < s.read.length; k++) { s.ruby[k] = new int[]{i.readInt(), i.readInt()}; s.read[k] = i.readUTF(); }
            l.add(s);
        }
        return l;
    }
}
