package com.yomi.screen;

/** Pictures are taken no larger than the text reader needs. */
final class Shots {
    static final int MAX = 1280;
    static float scale(int w, int h) { return Math.min(1f, MAX / (float) Math.max(w, h)); }
}
