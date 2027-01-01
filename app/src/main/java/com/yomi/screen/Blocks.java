package com.yomi.screen;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Turns raw text lines into readable blocks: drops furigana and noise, joins wrapped sentences. */
public final class Blocks {

    public static final class Block {
        public float x0, y0, x1, y1, size;
        public String text;
        /** centre of every character of text, null for added spaces and line breaks */
        public List<float[]> pos;
        public boolean vertical;
        final List<Ocr.Line> lines = new ArrayList<>();
    }

    public static List<Block> group(List<Ocr.Line> in) {
        List<Ocr.Line> lines = new ArrayList<>();
        for (Ocr.Line l : in) respace(l);
        for (Ocr.Line l : in) if (!l.text.trim().isEmpty() && japanese(l.text) && !noise(l) && !furigana(l, in)) lines.add(l);
        for (Ocr.Line l : lines) if (l.text.length() == 1) l.vertical = false;

        List<Block> out = new ArrayList<>();
        List<Ocr.Line> hor = new ArrayList<>(), ver = new ArrayList<>();
        for (Ocr.Line l : lines) (l.vertical ? ver : hor).add(l);
        Collections.sort(hor, (a, b) -> Float.compare(a.y0, b.y0));
        Collections.sort(ver, (a, b) -> Float.compare(b.x1, a.x1));
        join(hor, out);
        join(ver, out);
        for (Block b : out) finish(b);
        order(out);
        return out;
    }

    private static void join(List<Ocr.Line> lines, List<Block> out) {
        List<Block> open = new ArrayList<>();
        for (Ocr.Line l : lines) {
            Block best = null;
            for (Block b : open) if (continues(b.lines.get(b.lines.size() - 1), l)) best = b;
            if (best == null) { best = new Block(); best.vertical = l.vertical; open.add(best); }
            best.lines.add(l);
        }
        out.addAll(open);
    }

    /** Is b the next line of the paragraph that a belongs to? */
    private static boolean continues(Ocr.Line a, Ocr.Line b) {
        float sz = Math.min(a.size(), b.size()), big = Math.max(a.size(), b.size());
        if (big > sz * 1.45f) return false;
        // Short entries stacked on top of each other are menu items, not sentences.
        if (!a.vertical && Math.max(a.text.length(), b.text.length()) < 8) return false;
        // An opening quote starts a new line of dialogue; whatever is above it is usually a name tag.
        if ("「『【".indexOf(b.text.trim().charAt(0)) >= 0) return false;
        if (!a.vertical && a.w() < b.w() * 0.5f && a.text.length() < 8) return false;
        if (a.vertical) {
            float gap = a.x0 - b.x1;
            return gap < sz * 0.9f && gap > -sz * 0.6f && Math.abs(a.y0 - b.y0) < sz * 1.6f;
        }
        float gap = b.y0 - a.y1;
        if (gap > sz * 0.75f || gap < -sz * 0.5f) return false;
        boolean left = Math.abs(a.x0 - b.x0) < sz * 1.6f;
        boolean centre = Math.abs((a.x0 + a.x1) - (b.x0 + b.x1)) / 2 < sz * 0.8f;
        return left || centre;
    }

    private static void finish(Block b) {
        StringBuilder sb = new StringBuilder();
        List<float[]> pos = new ArrayList<>();
        b.x0 = b.y0 = Float.MAX_VALUE;
        for (Ocr.Line l : b.lines) {
            if (sb.length() > 0 && "。！？!?」』…".indexOf(sb.charAt(sb.length() - 1)) >= 0) sb.append('\n');
            else if (sb.indexOf("\u3000") > 0) sb.append('\u3000');
            while (pos.size() < sb.length()) pos.add(null);
            tidy(l, sb, pos);
            b.x0 = Math.min(b.x0, l.x0);
            b.y0 = Math.min(b.y0, l.y0);
            b.x1 = Math.max(b.x1, l.x1);
            b.y1 = Math.max(b.y1, l.y1);
            b.size += l.size() / b.lines.size();
        }
        b.text = mend(sb.toString());
        b.pos = pos;
    }

    /** Reading order: rows top to bottom, left to right inside a row. */
    private static void order(List<Block> bs) {
        Collections.sort(bs, (a, b) -> Float.compare(a.y0, b.y0));
        for (int i = 0; i < bs.size(); ) {
            Block f = bs.get(i);
            float mid = f.y0 + Math.min(f.size, f.y1 - f.y0) * 0.6f;
            int j = i + 1;
            while (j < bs.size() && bs.get(j).y0 < mid) j++;
            boolean vert = true;
            for (Block b : bs.subList(i, j)) vert &= b.vertical;
            final int dir = vert ? -1 : 1;
            Collections.sort(bs.subList(i, j), (a, b) -> dir * Float.compare(a.x0, b.x0));
            i = j;
        }
    }

    /** Appends a line. Spaces next to Japanese characters become one full-width space. */
    private static void tidy(Ocr.Line l, StringBuilder sb, List<float[]> pos) {
        String s = l.text;
        int from = 0, to = s.length();
        while (from < to && space(s.charAt(from))) from++;
        while (to > from && space(s.charAt(to - 1))) to--;
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            if (space(c)) {
                if (space(s.charAt(i - 1))) continue;
                c = c == '\u3000' || wide(s.charAt(i - 1)) || wide(s.charAt(i + 1)) ? '\u3000' : ' ';
                sb.append(c);
                pos.add(null);
                continue;
            }
            sb.append(c);
            pos.add(l.vertical ? new float[]{(l.x0 + l.x1) / 2, l.y0 + l.h() * l.at[i]} : new float[]{l.x0 + l.w() * l.at[i], (l.y0 + l.y1) / 2});
        }
    }

    private static boolean space(char c) { return c == ' ' || c == '\u3000' || c == '\t'; }
    static boolean wide(char c) { return kana(c) || kanji(c) || c >= '\u3000' && c <= '\u303f' || c >= '\uff01' && c <= '\uff60'; }
    static boolean kana(char c) { return c >= '\u3041' && c <= '\u30ff' || c >= '\uff66' && c <= '\uff9f'; }
    static boolean kanji(char c) { return c >= '\u4e00' && c <= '\u9fff' || c == '\u3005' || c >= '\u3400' && c <= '\u4dbf'; }

    static boolean japanese(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (kanji(c) || kana(c) && c != '\u30fb' && c != '\u30fc') return true;
        }
        return false;
    }

    private static boolean noise(Ocr.Line l) {
        int n = l.text.length();
        // Icons and borders often read as a lone simple glyph.
        if (n == 1) return l.conf < 0.93f || "一ーノ口ロ二ニ三ミ十ハ八へヘトエ工くしつ丁了日田回".indexOf(l.text) >= 0;
        return n == 2 && l.conf < 0.75f;
    }

    /** The game's own furigana: a small line sitting right on top of a larger one that has kanji. */
    private static boolean furigana(Ocr.Line l, List<Ocr.Line> all) {
        boolean plain = true;
        for (int i = 0; i < l.text.length(); i++) if (!kana(l.text.charAt(i)) && " \u3000、。,.・".indexOf(l.text.charAt(i)) < 0) plain = false;
        for (Ocr.Line o : all) {
            float s = o.size(), ratio = l.size() / s;
            // Tiny kana is often misread, so far smaller text counts whatever it seems to say.
            if (o == l || ratio > .95f || !plain && ratio > .78f) continue;
            // Close in size: only furigana sits so tight that the boxes overlap.
            if (ratio > .78f && (o.vertical ? l.x0 >= o.x1 : l.y1 <= o.y0)) continue;
            boolean kanji = false;
            for (int i = 0; i < o.text.length(); i++) kanji |= kanji(o.text.charAt(i));
            if (!kanji) continue;
            if (o.vertical) {
                if (l.x0 > o.x1 - s * .5f && l.x0 < o.x1 + s * .4f && l.y0 > o.y0 - s && l.y1 < o.y1 + s) return true;
            } else if (l.y1 < o.y0 + s * .5f && l.y1 > o.y0 - s * .4f && l.x0 > o.x0 - s && l.x1 < o.x1 + s) return true;
        }
        return false;
    }

    /** Puts back spaces that the recogniser skipped, going by how far apart the characters are. */
    static void respace(Ocr.Line l) {
        int n = l.text.length();
        if (l.vertical || n < 6) return;
        for (int i = 0; i < n; i++) if (kanji(l.text.charAt(i))) return;
        float[] d = new float[n - 1];
        for (int i = 0; i < n - 1; i++) d[i] = l.at[i + 1] - l.at[i];
        float[] o = d.clone();
        java.util.Arrays.sort(o);
        float mid = o[o.length / 2];
        StringBuilder sb = new StringBuilder();
        float[] at = new float[n * 2];
        for (int i = 0; i < n; i++) {
            at[sb.length()] = l.at[i];
            sb.append(l.text.charAt(i));
            if (i < n - 1 && d[i] > mid * 1.6f && kana(l.text.charAt(i)) && kana(l.text.charAt(i + 1))) { at[sb.length()] = l.at[i]; sb.append(' '); }
        }
        l.at = java.util.Arrays.copyOf(at, sb.length());
        l.text = sb.toString();
    }

    private static final String ODD = "增増戶戸說説靑青黃黄內内眞真值値敎教吳呉綠緑錄録擊撃顏顔產産卽即旣既淸清溫温";

    /** Same-length repairs: Chinese letter forms, and small っ mixed up with つ. */
    static String mend(String t) {
        char[] c = t.toCharArray();
        for (int i = 0; i < c.length; i++) {
            int k = ODD.indexOf(c[i]);
            if (k >= 0 && k % 2 == 0) c[i] = ODD.charAt(k + 1);
            char next = i + 1 < c.length ? c[i + 1] : ' ';
            if (c[i] == 'っ' && i > 0 && (next == ' ' || next == '\u3000' || next == '\n')) c[i] = 'つ';
            if (c[i] == 'つ' && i == 1 && "えあ".indexOf(c[0]) >= 0 && "…！!？?・".indexOf(next) >= 0) c[i] = 'っ';
        }
        return new String(c);
    }
}
