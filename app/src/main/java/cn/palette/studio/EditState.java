package cn.palette.studio;

import java.io.Serializable;
import java.util.Arrays;
import java.util.Objects;

/** Coordinates are normalized in the visible orientation, so preview and export share one edit. */
final class EditState implements Serializable {
    private static final long serialVersionUID = 1;
    static final String[] STYLES = {"标准", "玫瑰金", "中性", "琥珀", "金色", "冷玫瑰", "鲜艳", "自然", "明亮", "静谧", "温暖", "冷色", "柔和"};
    static final int[] COLORS = {0xffb1d7ff, 0xffffaa9d, 0xffc7c6bd, 0xffffb860, 0xffffdc85, 0xffe6a8db,
            0xffff655e, 0xffa0d4b2, 0xffffecba, 0xffa6b8ec, 0xffff975e, 0xff77ccff, 0xffe1c8b6};
    static final String[] TOOLS = {"曝光", "鲜明度", "高光", "阴影", "对比度", "亮度", "黑点", "饱和度",
            "自然饱和度", "色温", "色调", "锐度", "清晰度", "降噪", "晕影"};
    static final String[] FILTERS = {"原图", "鲜明", "鲜暖色", "鲜冷色", "反差色", "反差暖色", "反差冷色", "单色", "银色调", "黑白"};
    static final String[] ASPECTS = {"自由", "1:1", "3:4", "4:3", "9:16", "16:9", "2:3", "3:2"};
    private static final float[] RATIOS = {0, 1, 3f/4, 4f/3, 9f/16, 16f/9, 2f/3, 3f/2};
    // Presets contribute brilliance, highlights, shadows, contrast, black point,
    // saturation, vibrance, temperature and tint independently of manual edits.
    private static final int[] KEYS = {1, 2, 3, 4, 6, 7, 8, 9, 10};
    private static final int[][] PRESETS = {
        { 0,   0,   0,   0,   0,   0,  0,   0,   0},
        {14, -11,   7,  -7,  -5,   4,  9,  18,  18},
        { 3, -13,   8,  -6,  -2, -12,  2,   0,  -2},
        { 7, -14,  -7,  13,   6,   9, 12,  35,   7},
        {16, -17,  10,   3,   1,   0, 15,  29,  -7},
        {10,  -9,   8,   3,   5,  -6, 13, -13,  24},
        {20, -14,   1,  11,   9,  17, 24,   1,   1},
        {15, -19,  15,   0,   3,  -4,  7,   4,  -4},
        {28,  -5,  19,  -9,  -4,   2, 14,   8,   3},
        {-6, -24, -10,  13,   8, -22,  7, -18,   7},
        { 9, -10,   6,   3,   4,   9,  5,  32,  10},
        {11, -10,   3,   8,   3,  -2,  9, -33,   1},
        { 9, -27,  24, -19, -14,  -9,  5,   9,   6}
    };

    int[] values = new int[TOOLS.length];
    int style, tone, color, strength = 100;
    int filter, filterStrength = 100;
    int turns, aspect;
    boolean mirror;
    float left, top, right = 1, bottom = 1;

    EditState() {}

    EditState(EditState other) {
        values = other.values.clone();
        style = other.style;
        tone = other.tone;
        color = other.color;
        strength = other.strength;
        filter = other.filter;
        filterStrength = other.filterStrength;
        turns = other.turns;
        aspect = other.aspect;
        mirror = other.mirror;
        left = other.left;
        top = other.top;
        right = other.right;
        bottom = other.bottom;
    }

    int[] effective() {
        int[] out = values.clone();
        float amount = strength / 100f;
        float[] adjustments = new float[TOOLS.length];
        for (int i = 0; i < KEYS.length; i++) adjustments[KEYS[i]] = PRESETS[style][i];
        adjustments[1] += tone * .33f;
        adjustments[2] -= Math.abs(tone) * .16f;
        adjustments[3] += tone * .44f;
        adjustments[4] -= tone * .19f;
        adjustments[5] += tone * .32f;
        adjustments[6] -= tone * .2f;
        adjustments[7] += color * (color < 0 ? 1f : .64f);
        adjustments[8] += color * .37f;
        for (int i = 0; i < out.length; ++i) {
            out[i] = Math.max(i < 11 ? -100 : 0, Math.min(100, out[i] + Math.round(adjustments[i] * amount)));
        }
        return out;
    }

    float ratio() { return RATIOS[aspect]; }

    void resetCrop() {
        turns = aspect = 0;
        mirror = false;
        left = top = 0;
        right = bottom = 1;
    }

    void selectAspect(int index, float imageAspect) {
        aspect = index;
        if (index == 0) return;
        float relative = ratio() / (turns % 2 == 0 ? imageAspect : 1f / imageAspect);
        float w = Math.min(1f, relative), h = Math.min(1f, 1f / relative);
        left = (1f - w) * .5f;
        top = (1f - h) * .5f;
        right = 1 - left;
        bottom = 1 - top;
    }

    void flip() {
        mirror = !mirror;
        float x = left;
        left = 1 - right;
        right = 1 - x;
    }

    void rotate() {
        // Horizontal reflection reverses the direction of subsequent rotations.
        turns = (turns + (mirror ? 3 : 1)) % 4;
        float x = left, y = top;
        left = 1 - bottom;
        top = x;
        bottom = right;
        right = 1 - y;
        if (aspect > 1) aspect ^= 1;
    }

    @Override public boolean equals(Object obj) {
        if (!(obj instanceof EditState other)) return false;
        return Arrays.equals(values, other.values) && style == other.style && tone == other.tone
                && color == other.color && strength == other.strength && filter == other.filter
                && filterStrength == other.filterStrength && turns == other.turns
                && mirror == other.mirror && aspect == other.aspect && left == other.left
                && top == other.top && right == other.right && bottom == other.bottom;
    }

    @Override public int hashCode() {
        return Objects.hash(Arrays.hashCode(values), style, tone, color, strength, filter, filterStrength,
                turns, mirror, aspect, left, top, right, bottom);
    }
}
