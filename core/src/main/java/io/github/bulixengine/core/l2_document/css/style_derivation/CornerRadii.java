package io.github.bulixengine.core.l2_document.css.style_derivation;

import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.VisualStyle;
import io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner.CornerRadius;

/** スタイルの四隅の楕円の半径（CSS Backgrounds 3 §5.5）。形の計算は値の側の {@link CornerRadius}。 */
public final class CornerRadii {
    private CornerRadii() {}
    private static CornerRadius cornerRadiusField(VisualStyle v, int i) {
        return switch (i) {
            case 0 -> v.borderTopLeftRadius;
            case 1 -> v.borderTopRightRadius;
            case 2 -> v.borderBottomRightRadius;
            default -> v.borderBottomLeftRadius;
        };
    }

    /**
     * 四隅の楕円の半径。{@code {rx0..rx3, ry0..ry3}}（左上・右上・右下・左下の順）で、横は箱の幅、縦は箱の高さの % を解く。
     * 隣り合う角の半径の和が辺を越えるときは、全部の半径に同じ倍率を掛けて収める（CSS Backgrounds 3 §5.5）。
     * どちらかが 0 の角は直角（両方 0）。
     */
    private static final float[] ZERO_RADII_XY = new float[8];

    public static boolean any(ComputedStyle style) {
        VisualStyle v = style.typed().visual;
        return v.borderTopLeftRadius != null || v.borderTopRightRadius != null
                || v.borderBottomRightRadius != null || v.borderBottomLeftRadius != null;
    }

    private static final Object CORNER_RADII_KEY = new Object();

    /**
     * スタイルだけで決まる四隅の半径の形（BX-286。{@link ComputedStyle#paintMemoSelf} に 1 度だけ置く不変の値）。半径が全部
     * 絶対の長さ（{@code %} を含まない）なら、縮めない半径 {@code unscaled} と、縮めずに収まる箱の大きさの下限
     * {@code needW}・{@code needH} を持ち、読んだ角 {@code corners} は持たない（null）。それ以外は角を持ち、箱の寸法で解く。以前はスタイルに
     * 書き換える 1 枠の記憶を掛け、前に解いた箱の寸法と後から照らしていた。
     */
    private record CornerShape(CornerRadius[] corners, float[] unscaled, float needW, float needH) {
        static CornerShape of(ComputedStyle style) {
            CornerRadius[] corners = new CornerRadius[4];
            boolean fixed = true;
            for (int i = 0; i < 4; i++) {
                corners[i] = cornerRadiusField(style.typed().visual, i);
                if (corners[i] != null && !corners[i].fixed()) fixed = false;
            }
            if (!fixed) return new CornerShape(corners, null, 0f, 0f);
            float[] r = CornerRadius.radii(corners, Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE);
            // 絶対の長さの半径は縮めない値だけを持つ（読んだ角はスタイルごとに持たない。保持ヒープ。BX-325 ①）
            return new CornerShape(null, r, Math.max(r[0] + r[1], r[3] + r[2]), Math.max(r[4] + r[7], r[5] + r[6]));
        }
    }

    private static CornerShape cornerShape(ComputedStyle style) {
        return style.paintMemoSelf(CORNER_RADII_KEY, CornerShape::of);
    }

    /**
     * 半径が全部絶対の長さのとき、縮めない四隅の半径（スタイルごとに 1 つの実体。呼び出し側は書き換えないこと）。{@code %} を
     * 含むか、角丸が無ければ null。{@link #shared} がこの実体を返したら、箱の寸法で縮めていない。
     */
    public static float[] unscaled(ComputedStyle style) {
        return any(style) ? cornerShape(style).unscaled : null;
    }

    /**
     * 読み取り専用の四隅の楕円半径（呼び出し側は配列を書き換えないこと）。スタイルと箱の寸法だけで決まる純な関数で、
     * 縮めずに収まる絶対の長さの半径はスタイルごとの 1 つの実体（{@link #unscaled}）を返す。
     */
    public static float[] shared(ComputedStyle style, float w, float h) {
        if (!any(style)) return ZERO_RADII_XY;
        CornerShape shape = cornerShape(style);
        float[] r = shape.unscaled;
        if (r == null) return CornerRadius.radii(shape.corners, w, h, w, h);
        if (w >= shape.needW && h >= shape.needH) return r;
        // 絶対の長さは箱の寸法に依らないので、縮める倍率だけを掛ける（CSS Backgrounds 3 §5.5）
        float f = CornerRadius.fit(r, w, h);
        float[] out = new float[8];
        for (int i = 0; i < 8; i++) out[i] = r[i] * f;
        return out;
    }
}
