package com.yomi.screen;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits Japanese into words and finds how the kanji are read. Works directly on the mapped file,
 * so only the few pages a sentence touches are ever in memory.
 */
final class Dict {
    /** cuts: word boundaries. ruby: {from, to} spans of kanji, with their hiragana in read. */
    static final class Parse { int[] cuts; int[][] ruby; String[] read; }

    private static final class Node { int start, end, right, cost, entry; Node prev; }

    private final ByteBuffer b;
    private final int n, m, so, eo, ch, en, mx, po;

    Dict(ByteBuffer file) {
        b = file.order(ByteOrder.LITTLE_ENDIAN);
        n = b.getInt(0); m = b.getInt(4); so = b.getInt(8); eo = b.getInt(12); ch = b.getInt(16); en = b.getInt(20); mx = b.getInt(24); po = b.getInt(28);
    }

    Parse parse(String t) {
        List<Integer> cuts = new ArrayList<>();
        List<int[]> ruby = new ArrayList<>();
        List<String> read = new ArrayList<>();
        cuts.add(0);
        // Kana-only games put spaces between phrases, which is a better guide than the dictionary.
        boolean spaced = t.indexOf('\u3000') > 0;
        for (int i = 0; i < t.length(); i++) if (kanji(t.charAt(i))) spaced = false;
        for (int i = 0; i < t.length(); ) {
            int e = i;
            while (e < t.length() && !gap(t.charAt(e))) e++;
            if (e > i) {
                List<Node> path = path(t, i, e);
                Node was = null;
                for (Node k : path) {
                    // だっ + た and され + ます read as one word, so they stay together.
                    if (was != null && (ending(t.substring(was.start, was.end), t.substring(k.start, k.end)) || scrap(t, was, k, spaced))) cuts.remove(cuts.size() - 1);
                    was = k;
                    cuts.add(k.end);
                    if (k.entry >= 0) furigana(t, k.start, k.end, reading(k.entry), ruby, read);
                }
            }
            for (i = e; i < t.length() && gap(t.charAt(i)); ) cuts.add(++i);
        }
        Parse p = new Parse();
        p.cuts = new int[cuts.size()];
        for (int i = 0; i < p.cuts.length; i++) p.cuts[i] = cuts.get(i);
        p.ruby = ruby.toArray(new int[0][]);
        p.read = read.toArray(new String[0]);
        return p;
    }

    /** Pieces of a word the dictionary broke up: き + かい in spaced kana, or ゴマ + ナ in a name. */
    private static boolean scrap(String t, Node a, Node z, boolean spaced) {
        String p = t.substring(a.start, a.end), q = t.substring(z.start, z.end);
        if (kind(p.charAt(0)) == 1 && kind(q.charAt(0)) == 1) return p.length() == 1 || q.length() == 1;
        if (!spaced || p.length() > 2 || q.length() > 2 || kind(p.charAt(0)) == 1 || kind(q.charAt(0)) == 1) return false;
        String small = " を は が に の で と も へ や か な ね よ ぞ だ た て から まで のに ので です ます この その あの ";
        return Words.letter(p.charAt(0)) && Words.letter(q.charAt(0)) && !small.contains(" " + p + " ") && !small.contains(" " + q + " ");
    }

    boolean has(String w) {
        int lo = 0, hi = n;
        for (int i = 0; i < w.length(); i++) { lo = bound(lo, hi, i, w.charAt(i), false); hi = bound(lo, hi, i, w.charAt(i), true); if (lo >= hi) return false; }
        return b.getInt(so + lo * 4 + 4) - b.getInt(so + lo * 4) == w.length();
    }

    /** ボ and ポ look alike in small type. When a katakana word isn't known but its twin is, use the twin. */
    String mend(String t) {
        StringBuilder sb = new StringBuilder(t);
        for (int i = 0; i < t.length(); ) {
            int e = i;
            while (e < t.length() && kind(t.charAt(e)) == 1) e++;
            if (e - i >= 4 && !has(t.substring(i, e))) for (int k = i; k < e; k++) {
                int p = "バパビピブプベペボポ".indexOf(t.charAt(k));
                if (p < 0) continue;
                String w = t.substring(i, k) + "バパビピブプベペボポ".charAt(p ^ 1) + t.substring(k + 1, e);
                if (has(w)) { sb.replace(i, e, w); break; }
            }
            i = Math.max(e, i + 1);
        }
        return sb.toString();
    }

    private static boolean ending(String a, String b) {
        char z = a.charAt(a.length() - 1);
        for (int i = 0; i < a.length(); i++) if (a.charAt(i) < 'ぁ' || a.charAt(i) > 'ん') return false;
        if (b.equals("だ") || b.equals("で")) return a.endsWith("ん");
        if (a.endsWith("さ") && (b.equals("れ") || b.equals("れる"))) return true;
        return "っれしきちりけせてめべげま".indexOf(z) >= 0 && (b.equals("た") || b.equals("て") || b.equals("ます") || b.equals("まし") || b.equals("ませ") || b.equals("ない") || b.equals("たい"));
    }

    private static boolean gap(char c) { return c == ' ' || c == '\u3000' || c == '\n'; }

    /** The cheapest way through one unbroken stretch of text. */
    @SuppressWarnings("unchecked")
    private List<Node> path(String t, int from, int to) {
        List<Node>[] ends = new List[to - from + 1];
        ends[0] = new ArrayList<>();
        ends[0].add(new Node());
        for (int i = from; i < to; i++) {
            if (ends[i - from] == null) continue;
            boolean any = false;
            int lo = 0, hi = n;
            for (int len = 1; i + len <= to && len <= 30; len++) {
                lo = bound(lo, hi, len - 1, t.charAt(i + len - 1), false);
                hi = bound(lo, hi, len - 1, t.charAt(i + len - 1), true);
                if (lo >= hi) break;
                if (b.getInt(so + lo * 4 + 4) - b.getInt(so + lo * 4) != len) continue;
                for (int e = b.getInt(eo + lo * 4), z = b.getInt(eo + lo * 4 + 4); e < z; e++) {
                    int p = en + e * 12;
                    add(ends, from, i, i + len, b.getShort(p) & 0xFFFF, b.getShort(p + 2) & 0xFFFF, b.getShort(p + 4), e);
                    any = true;
                }
            }
            // Words the dictionary doesn't know: runs of katakana, letters or digits, else one character.
            int kind = kind(t.charAt(i));
            if (kind > 0 && (i == from || kind(t.charAt(i - 1)) != kind)) {
                int z = i + 1;
                while (z < to && kind(t.charAt(z)) == kind) z++;
                add(ends, from, i, z, 1285, 1285, 9500, -1);
            }
            if (!any) add(ends, from, i, i + 1, 1285, 1285, 13000, -1);
        }
        List<Node> out = new ArrayList<>();
        Node best = null;
        int cheap = Integer.MAX_VALUE;
        for (Node k : ends[to - from]) { int c = k.cost + join(k.right, 0); if (c < cheap) { cheap = c; best = k; } }
        for (; best.prev != null; best = best.prev) out.add(0, best);
        return out;
    }

    private void add(List<Node>[] ends, int from, int s, int e, int left, int right, int cost, int entry) {
        Node k = new Node();
        k.start = s; k.end = e; k.right = right; k.entry = entry; k.cost = Integer.MAX_VALUE;
        for (Node p : ends[s - from]) { int c = p.cost + join(p.right, left) + cost; if (c < k.cost) { k.cost = c; k.prev = p; } }
        if (ends[e - from] == null) ends[e - from] = new ArrayList<>();
        ends[e - from].add(k);
    }

    private int join(int right, int left) { return b.getShort(mx + (right * m + left) * 2); }

    /** First key in [lo, hi) whose character at pos is >= c, or > c when after is set. Shorter keys sort first. */
    private int bound(int lo, int hi, int pos, char c, boolean after) {
        while (lo < hi) {
            int mid = (lo + hi) >>> 1, a = b.getInt(so + mid * 4), z = b.getInt(so + mid * 4 + 4);
            int q = pos < z - a ? b.getChar(ch + (a + pos) * 2) : -1;
            if (after ? q <= c : q < c) lo = mid + 1; else hi = mid;
        }
        return lo;
    }

    private static int kind(char c) { return c >= 'ァ' && c <= 'ー' ? 1 : c < 128 && Character.isLetter(c) ? 2 : Character.isDigit(c) ? 3 : 0; }

    private String reading(int e) {
        int p = en + e * 12, len = b.getShort(p + 6), at = po + b.getInt(p + 8);
        char[] c = new char[len];
        for (int i = 0; i < len; i++) { int v = b.get(at + i); c[i] = v == 0x5a ? 'ー' : (char) (0x3040 + v); }
        return new String(c);
    }

    static boolean kanji(char c) { return Blocks.kanji(c) || c == '〆' || c == 'ヶ'; }

    /** Keeps only the part of the reading that belongs to kanji: 忘れ + わすれ gives わす over 忘. */
    private static void furigana(String t, int from, int to, String r, List<int[]> ruby, List<String> read) {
        if (r.isEmpty()) return;
        StringBuilder re = new StringBuilder();
        List<int[]> spans = new ArrayList<>();
        for (int i = from; i < to; ) {
            int e = i;
            if (kanji(t.charAt(i))) {
                while (e < to && kanji(t.charAt(e))) e++;
                re.append("(.+?)");
                spans.add(new int[]{i, e});
            } else {
                char c = t.charAt(e++);
                re.append(Pattern.quote(String.valueOf(c >= 'ァ' && c <= 'ヶ' ? (char) (c - 0x60) : c)));
            }
            i = e;
        }
        Matcher x = Pattern.compile(re.toString()).matcher(r);
        if (!x.matches()) { ruby.add(new int[]{from, to}); read.add(r); return; }
        for (int i = 0; i < spans.size(); i++) { ruby.add(spans.get(i)); read.add(x.group(i + 1)); }
    }
}
