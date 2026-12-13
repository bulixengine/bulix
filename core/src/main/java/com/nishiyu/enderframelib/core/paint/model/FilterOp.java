package com.nishiyu.enderframelib.core.paint.model;

import com.nishiyu.enderframelib.core.css.FilterList;

import java.util.ArrayList;
import java.util.List;

/**
 * CSS の {@code filter}（Filter Effects 1）を、レイヤーの合成が順に適用できる操作の列に解く。
 *
 * <p>色を変える関数（{@code brightness} / {@code contrast} / {@code grayscale} / {@code hue-rotate} / {@code invert} /
 * {@code saturate} / {@code sepia}）はどれも sRGB の色（アルファで割った値）への 3x4 の線形変換なので、
 * 隣り合うものは 1 つの行列に畳める（{@link #optimize}）。{@code opacity} はアルファへの倍率、{@code blur} と
 * {@code drop-shadow} は周りの画素を使うので別の操作として残る。{@code url()} は読めない（その値は無効で、フィルターなし）。
 * 字句は算出値を組むときに {@link FilterList} が 1 回だけ読み、ここは長さを解いて行列を作るだけ（M9-3A。以前は層を組むたびに読み直した）。
 *
 * <p>シェーダーは {@link #matrix} をそのまま uniform に渡す。ここの {@link #applyColor} は同じ変換の CPU 版で、
 * テストと参照描画（AWT）が使う。
 *
 * @param matrix {@code COLOR_MATRIX} の 3x4（行 R・G・B が {@code r g b offset} の 12 値）
 * @param amount {@code OPACITY} の倍率と {@code BLUR} の標準偏差（px）。{@code DROP_SHADOW} ではぼかしの標準偏差
 * @param dx     {@code DROP_SHADOW} の横のずれ
 * @param dy     同じく縦のずれ
 * @param color  {@code DROP_SHADOW} の色（ARGB）
 */
public record FilterOp(Kind kind, float[] matrix, float amount, float dx, float dy, int color) {

    public enum Kind { COLOR_MATRIX, OPACITY, BLUR, DROP_SHADOW }

    /** 値で比べる（行列の配列は中身で。M9-1 ⑥: 以前は記録の既定の比べ方で配列を参照で比べ、同じフィルターを作り直すと違う値になった）。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof FilterOp f && kind == f.kind && java.util.Arrays.equals(matrix, f.matrix) && Float.compare(amount, f.amount) == 0
                && Float.compare(dx, f.dx) == 0 && Float.compare(dy, f.dy) == 0 && color == f.color;
    }

    @Override
    public int hashCode() {
        int h = kind.hashCode() * 31 + java.util.Arrays.hashCode(matrix);
        h = h * 31 + Float.hashCode(amount);
        h = h * 31 + Float.hashCode(dx);
        h = h * 31 + Float.hashCode(dy);
        return h * 31 + color;
    }

    public static FilterOp color(float[] m) {
        return new FilterOp(Kind.COLOR_MATRIX, m, 0f, 0f, 0f, 0);
    }

    public static FilterOp opacity(float a) {
        return new FilterOp(Kind.OPACITY, null, a, 0f, 0f, 0);
    }

    public static FilterOp blur(float sigma) {
        return new FilterOp(Kind.BLUR, null, sigma, 0f, 0f, 0);
    }

    public static FilterOp dropShadow(float dx, float dy, float sigma, int color) {
        return new FilterOp(Kind.DROP_SHADOW, null, sigma, dx, dy, color);
    }

    /** 長さを px にする文脈（{@code blur()} と {@code drop-shadow()} の長さ）。 */
    public record Context(float rootW, float rootH, float fontSize, float rootFontSize, int currentColor) {}

    /**
     * 型付きの値（{@link FilterList}。M9-3A）を操作の列にする。{@code none}・読めない値・負のぼかしは空（フィルターなし）。長さは
     * ビューポートと字の大きさで解く（字句は算出値を組むときに 1 回だけ読んである）。
     */
    public static List<FilterOp> resolve(FilterList list, Context ctx) {
        if (list == null || list.size() == 0) return List.of();
        List<FilterOp> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            float a = (float) list.amount(i);
            FilterOp op = switch (list.kind(i)) {
                case BLUR -> {
                    float sigma = length(list, i, 0, ctx);
                    yield sigma < 0 ? null : FilterOp.blur(sigma);
                }
                case BRIGHTNESS -> FilterOp.color(new float[]{a, 0, 0, 0, 0, a, 0, 0, 0, 0, a, 0});
                case CONTRAST -> {
                    float o = 0.5f - 0.5f * a;
                    yield FilterOp.color(new float[]{a, 0, 0, o, 0, a, 0, o, 0, 0, a, o});
                }
                case GRAYSCALE -> FilterOp.color(grayscale(a));
                case SEPIA -> FilterOp.color(sepia(a));
                case SATURATE -> FilterOp.color(saturate(a));
                case INVERT -> {
                    float k = 1f - 2f * a;
                    yield FilterOp.color(new float[]{k, 0, 0, a, 0, k, 0, a, 0, 0, k, a});
                }
                case OPACITY -> FilterOp.opacity(a);
                case HUE_ROTATE -> FilterOp.color(hueRotate(list.amount(i)));
                case DROP_SHADOW -> {
                    // drop-shadow() のぼかしは box-shadow と違い標準偏差そのもの
                    float blur = list.lengthCount(i) > 2 ? length(list, i, 2, ctx) : 0f;
                    int color = list.currentColor(i) ? ctx.currentColor() : list.color(i);
                    yield blur < 0 ? null : FilterOp.dropShadow(length(list, i, 0, ctx), length(list, i, 1, ctx), blur, color);
                }
            };
            if (op == null) return List.of();
            out.add(op);
        }
        return optimize(out);
    }

    private static float length(FilterList list, int i, int k, Context ctx) {
        return list.length(i, k, ctx.rootW(), ctx.rootH(), ctx.fontSize(), ctx.rootFontSize());
    }

    // ---- 行列 ----

    static float[] grayscale(float a) {
        float s = 1f - a;
        return new float[]{
                0.2126f + 0.7874f * s, 0.7152f - 0.7152f * s, 0.0722f - 0.0722f * s, 0,
                0.2126f - 0.2126f * s, 0.7152f + 0.2848f * s, 0.0722f - 0.0722f * s, 0,
                0.2126f - 0.2126f * s, 0.7152f - 0.7152f * s, 0.0722f + 0.9278f * s, 0};
    }

    static float[] sepia(float a) {
        float s = 1f - a;
        return new float[]{
                0.393f + 0.607f * s, 0.769f - 0.769f * s, 0.189f - 0.189f * s, 0,
                0.349f - 0.349f * s, 0.686f + 0.314f * s, 0.168f - 0.168f * s, 0,
                0.272f - 0.272f * s, 0.534f - 0.534f * s, 0.131f + 0.869f * s, 0};
    }

    static float[] saturate(float s) {
        return new float[]{
                0.213f + 0.787f * s, 0.715f - 0.715f * s, 0.072f - 0.072f * s, 0,
                0.213f - 0.213f * s, 0.715f + 0.285f * s, 0.072f - 0.072f * s, 0,
                0.213f - 0.213f * s, 0.715f - 0.715f * s, 0.072f + 0.928f * s, 0};
    }

    static float[] hueRotate(double rad) {
        float c = (float) Math.cos(rad), s = (float) Math.sin(rad);
        return new float[]{
                0.213f + c * 0.787f - s * 0.213f, 0.715f - c * 0.715f - s * 0.715f, 0.072f - c * 0.072f + s * 0.928f, 0,
                0.213f - c * 0.213f + s * 0.143f, 0.715f + c * 0.285f + s * 0.140f, 0.072f - c * 0.072f - s * 0.283f, 0,
                0.213f - c * 0.213f - s * 0.787f, 0.715f - c * 0.715f + s * 0.715f, 0.072f + c * 0.928f + s * 0.072f, 0};
    }

    /** {@code second ∘ first}（先に {@code first}、次に {@code second} を色へ掛ける）の 3x4 行列。 */
    static float[] multiply(float[] second, float[] first) {
        float[] out = new float[12];
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                out[row * 4 + col] = second[row * 4] * first[col] + second[row * 4 + 1] * first[4 + col] + second[row * 4 + 2] * first[8 + col];
            }
            out[row * 4 + 3] = second[row * 4] * first[3] + second[row * 4 + 1] * first[7] + second[row * 4 + 2] * first[11] + second[row * 4 + 3];
        }
        return out;
    }

    /** 隣り合う色の行列を 1 つに畳む。 */
    public static List<FilterOp> optimize(List<FilterOp> ops) {
        List<FilterOp> out = new ArrayList<>();
        for (FilterOp op : ops) {
            if (op.kind() == Kind.COLOR_MATRIX && !out.isEmpty() && out.getLast().kind() == Kind.COLOR_MATRIX) {
                out.set(out.size() - 1, FilterOp.color(multiply(op.matrix(), out.getLast().matrix())));
            } else {
                out.add(op);
            }
        }
        return out;
    }
}
