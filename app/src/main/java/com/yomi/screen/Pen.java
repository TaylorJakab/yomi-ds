package com.yomi.screen;

/** The few drawing operations the interface needs, so it can also be rendered on a desktop for checking. */
interface Pen {
    void rect(float l, float t, float r, float b, float radius, int color);
    void ring(float l, float t, float r, float b, float radius, float stroke, int color);
    void line(float x1, float y1, float x2, float y2, float stroke, int color);
    void text(String s, float x, float base, float size, boolean bold, int color);
    float width(String s, float size, boolean bold);
    /** the captured picture, stretched to this box */
    void photo(float l, float t, float r, float b);
    void clip(float l, float t, float r, float b, float radius);
    void place(float dx, float dy, float scale);
    /** undoes the last clip or place */
    void pop();
}
