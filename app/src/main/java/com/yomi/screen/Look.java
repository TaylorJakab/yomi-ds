package com.yomi.screen;

/** Compares small brightness maps of the live picture. Cheap enough to do many times a second. */
final class Look {
    static final int W = 160, H = 90;

    static boolean moved(int[] a, int[] b) {
        int n = 0;
        for (int i = 0; i < a.length; i++) if (Math.abs(a[i] - b[i]) > 14 && ++n > 5) return true;
        return false;
    }

    /** The text itself has been replaced or has left. */
    static boolean left(int[] a, int[] b, Sentence s) {
        int x0 = cx(s.x), x1 = cx(s.x + s.w), y0 = cy(s.y), y1 = cy(s.y + s.h), sum = 0, n = 0;
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++, n++) sum += Math.abs(a[y * W + x] - b[y * W + x]);
        return n > 0 && sum / (float) n > 20;
    }

    /** Nothing has been added in or around the text: no more letters beside it, and no new line below. */
    static boolean steady(int[] a, int[] b, Sentence s) {
        float side = s.size * H / W * 3;
        int x0 = cx(s.x - side), x1 = cx(s.x + s.w + side), y0 = cy(s.y), y1 = cy(s.y + s.h + s.size * 1.7f), off = 0;
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) if (Math.abs(a[y * W + x] - b[y * W + x]) > 24 && ++off > 2) return false;
        return true;
    }

    private static int cx(float f) { return Math.max(0, Math.min(W - 1, (int) (f * W))); }
    private static int cy(float f) { return Math.max(0, Math.min(H - 1, (int) (f * H))); }
}
