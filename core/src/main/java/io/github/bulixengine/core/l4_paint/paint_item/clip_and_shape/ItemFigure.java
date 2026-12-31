package io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape;

import java.util.Arrays;

/**
 * 項目の箱に相対の原始的な図形の並び（BX-323C ②・決定 DM）。フォームの部品（チェックの印・ラジオの点・スライダーの溝とつまみ・ゲージの値）は、
 * 部品の関数がこの図形を載せた普通の矩形の項目を出し、描画器は部品の種類を知らずにこの図形だけを描く。
 *
 * <p>座標は描くときに解く: 1 つの長さは {@code 画素 + 割合W × 項目の幅 + 割合H × 項目の高さ}（{@link Len}）。項目の箱は描画器が組み立てで
 * 整数に丸めるので（{@code ItemComposer#place}）、図形を組み立ての時点の座標で持たず、丸めた箱に対して解く（部品の画素を保つ）。</p>
 *
 * <p>図形は 2 種類: 角丸の矩形（{@link #RECT}）と、両端の丸い線分（{@link #LINE}）。角の丸みは、画素の上限つきの「短い辺の半分」
 * （{@link #PILL}。円・溝・つまみ）か、項目の角の丸み（{@link #ITEM}）を、角の印（{@link #ALL_CORNERS} ほか）の角にだけ掛ける。
 * 色は項目の色（補間が動かす色）か固定の色で、上に固定の半透明の色を重ねられる（{@link Ink}）。</p>
 *
 * <p>不変の値で、組み立てのたびに同じ図形を作れば {@code equals} が等しい（命令の参照の表に載る）。</p>
 */
public final class ItemFigure {
    /** 角丸の矩形（x0・y0・x1・y1）。 */
    public static final int RECT = 0;
    /** 両端の丸い線分（始点・終点。太さは 5 つ目の長さ）。 */
    public static final int LINE = 1;

    /** 角を丸めない。 */
    public static final int SQUARE = 0;
    /** 解いた矩形の短い辺の半分（上限は 5 つ目の長さ）。 */
    public static final int PILL = 1;
    /** 項目の角の丸み（描画器が項目の箱に収めた値）。 */
    public static final int ITEM = 2;

    /** 角の印（左上・右上・右下・左下の順のビット）。 */
    public static final int TOP_LEFT = 1, TOP_RIGHT = 2, BOTTOM_RIGHT = 4, BOTTOM_LEFT = 8;
    public static final int ALL_CORNERS = TOP_LEFT | TOP_RIGHT | BOTTOM_RIGHT | BOTTOM_LEFT;
    public static final int LEFT_CORNERS = TOP_LEFT | BOTTOM_LEFT;

    /** 色の出所: 固定の色・項目の色・項目の色を不透明にしたもの。 */
    public static final int LITERAL = 0, COLOR = 1, COLOR_OPAQUE = 2;

    /** 図形 1 つの長さの数（x0・y0・x1・y1・5 つ目）× 3 つの係数。 */
    private static final int GEO = 15;
    /** 図形 1 つの整数の語（種類・丸み・角の印・色の出所・固定の色・重ねる色）。 */
    private static final int WORDS = 6;

    private final float[] geo;
    private final int[] words;

    private ItemFigure(float[] geo, int[] words) {
        this.geo = geo;
        this.words = words;
    }

    /**
     * 1 つの長さ: {@code px + fw × 幅 + fh × 高さ}。
     *
     * @param px 画素（CSS px）
     * @param fw 項目の幅の割合
     * @param fh 項目の高さの割合
     */
    public record Len(float px, float fw, float fh) {
        public static final Len ZERO = new Len(0f, 0f, 0f);
        /** 上限の無い長さ（{@link #PILL} の上限の既定）。 */
        public static final Len UNBOUNDED = new Len(Float.POSITIVE_INFINITY, 0f, 0f);

        public static Len px(float px) { return new Len(px, 0f, 0f); }
        public static Len ofW(float fw) { return new Len(0f, fw, 0f); }
        public static Len ofH(float fh) { return new Len(0f, 0f, fh); }
        public Len plus(float morePx) { return new Len(px + morePx, fw, fh); }
    }

    /**
     * 塗りの色: 出所 {@code source}（{@link #LITERAL}・{@link #COLOR}・{@link #COLOR_OPAQUE}）の色に、{@code tint}（0 なら無し）を
     * sRGB のまま重ねた色。
     */
    public record Ink(int source, int argb, int tint) {
        public static Ink literal(int argb) { return new Ink(LITERAL, argb, 0); }
        public static final Ink ITEM_COLOR = new Ink(COLOR, 0, 0);
        public static final Ink ITEM_COLOR_OPAQUE = new Ink(COLOR_OPAQUE, 0, 0);
        public Ink under(int tintArgb) { return new Ink(source, argb, tintArgb); }
    }

    public static Builder builder() {
        return new Builder();
    }

    /** 図形の数。 */
    public int size() {
        return words.length / WORDS;
    }

    public int kind(int i) { return words[i * WORDS]; }

    public int rounding(int i) { return words[i * WORDS + 1]; }

    public int corners(int i) { return words[i * WORDS + 2]; }

    /** 図形 {@code i} の長さ {@code k}（0〜3 が x0・y0・x1・y1、4 が丸みの上限か線の太さ）を、項目の幅 {@code w}・高さ {@code h} で解く。 */
    public float len(int i, int k, float w, float h) {
        int o = i * GEO + k * 3;
        return geo[o] + geo[o + 1] * w + geo[o + 2] * h;
    }

    /** 図形 {@code i} の塗りの色（非乗算 ARGB）。{@code itemColor} は項目の今の色（補間の値）。 */
    public int color(int i, int itemColor) {
        int o = i * WORDS;
        int base = switch (words[o + 3]) {
            case COLOR -> itemColor;
            case COLOR_OPAQUE -> itemColor | 0xFF000000;
            default -> words[o + 4];
        };
        int tint = words[o + 5];
        return tint == 0 ? base : over(tint, base);
    }

    /** 半透明の {@code top} を不透明な {@code bottom} に重ねた色（sRGB のまま合成。{@code bottom} の不透明度を保つ）。 */
    public static int over(int top, int bottom) {
        float a = ((top >>> 24) & 0xFF) / 255f;
        int out = bottom & 0xFF000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            float t = (top >>> shift) & 0xFF, b = (bottom >>> shift) & 0xFF;
            out |= Math.round(t * a + b * (1 - a)) << shift;
        }
        return out;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ItemFigure f && Arrays.equals(geo, f.geo) && Arrays.equals(words, f.words);
    }

    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(geo) + Arrays.hashCode(words);
    }

    @Override
    public String toString() {
        return "ItemFigure[" + size() + "]";
    }

    /** 図形を順に足す組み立て器（足した順に描く）。 */
    public static final class Builder {
        private float[] geo = new float[GEO * 4];
        private int[] words = new int[WORDS * 4];
        private int n;

        private Builder() { }

        /** 角丸の矩形。{@code rounding} は {@link #SQUARE}・{@link #PILL}（上限 {@code cap}）・{@link #ITEM}、{@code corners} は丸める角の印。 */
        public Builder rect(Len x0, Len y0, Len x1, Len y1, int rounding, Len cap, int corners, Ink ink) {
            return add(RECT, x0, y0, x1, y1, cap, rounding, corners, ink);
        }

        /** 短い辺の半分で四隅を丸めた矩形（円・溝・つまみ）。 */
        public Builder pill(Len x0, Len y0, Len x1, Len y1, Ink ink) {
            return rect(x0, y0, x1, y1, PILL, Len.UNBOUNDED, ALL_CORNERS, ink);
        }

        /** 太さ {@code width} の両端の丸い線分。 */
        public Builder line(Len x0, Len y0, Len x1, Len y1, Len width, Ink ink) {
            return add(LINE, x0, y0, x1, y1, width, SQUARE, 0, ink);
        }

        private Builder add(int kind, Len x0, Len y0, Len x1, Len y1, Len fifth, int rounding, int corners, Ink ink) {
            if (n * GEO + GEO > geo.length) {
                geo = Arrays.copyOf(geo, geo.length * 2);
                words = Arrays.copyOf(words, words.length * 2);
            }
            int g = n * GEO;
            for (Len l : new Len[]{x0, y0, x1, y1, fifth}) {
                geo[g++] = l.px();
                geo[g++] = l.fw();
                geo[g++] = l.fh();
            }
            int o = n * WORDS;
            words[o] = kind;
            words[o + 1] = rounding;
            words[o + 2] = corners;
            words[o + 3] = ink.source();
            words[o + 4] = ink.argb();
            words[o + 5] = ink.tint();
            n++;
            return this;
        }

        /** 図形が 1 つも無ければ null。 */
        public ItemFigure build() {
            return n == 0 ? null : new ItemFigure(Arrays.copyOf(geo, n * GEO), Arrays.copyOf(words, n * WORDS));
        }
    }
}
