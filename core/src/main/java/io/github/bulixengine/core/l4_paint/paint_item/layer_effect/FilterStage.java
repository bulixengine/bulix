package io.github.bulixengine.core.l4_paint.paint_item.layer_effect;

import java.util.ArrayList;
import java.util.List;

/**
 * フィルターの列（{@link FilterOp}）を層へ掛ける段に分けたもの。色の行列と {@code opacity()} の連続は 1 段（{@link #COLOR}）に畳み、ぼかし
 * （{@link #BLUR}）と影（{@link #DROP}）は 1 つずつ段にする（周りの画素を読むので畳めない）。影を挟んだ色の段は影の前後で分かれる。
 *
 * <p>CPU の描画器（{@code LayerFx}）と GPU の描画器（{@code GpuEffects}）が同じ段の列を読む（BX-357 B4。以前は両方が段の種類・作業用の型・
 * 分け方を 1 つずつ持っていた）。最後の色の段を合成の最終色に回すこと、作業用の層の予算、画素の処理は描画器ごとに持つ。</p>
 */
public final class FilterStage {
    /** 色の行列と不透明度を畳んだ段。 */
    public static final int COLOR = 0;
    /** ぼかしの段。 */
    public static final int BLUR = 1;
    /** 影の段。 */
    public static final int DROP = 2;

    private final int kind;
    private float[] matrix;
    private float opacity = 1f;
    private final float sigma, dx, dy;
    private final int color;

    private FilterStage(int kind, float sigma, float dx, float dy, int color) {
        this.kind = kind;
        this.sigma = sigma;
        this.dx = dx;
        this.dy = dy;
        this.color = color;
    }

    /** {@code ops} を順に段へ分けた列（呼び出し側が並びを変えてよい新しい列）。 */
    public static List<FilterStage> of(List<FilterOp> ops) {
        List<FilterStage> out = new ArrayList<>();
        for (FilterOp op : ops) {
            switch (op.kind()) {
                case COLOR_MATRIX, OPACITY -> {
                    FilterStage s = out.isEmpty() || out.getLast().kind != COLOR ? null : out.getLast();
                    if (s == null) {
                        s = new FilterStage(COLOR, 0f, 0f, 0f, 0);
                        out.add(s);
                    }
                    if (op.matrix() == null) { // OPACITY
                        s.opacity *= op.amount();
                    } else {
                        s.matrix = s.matrix == null ? op.matrix() : FilterOp.multiply(op.matrix(), s.matrix);
                    }
                }
                case BLUR -> out.add(new FilterStage(BLUR, op.amount(), 0f, 0f, 0));
                case DROP_SHADOW -> out.add(new FilterStage(DROP, op.amount(), op.dx(), op.dy(), op.color()));
            }
        }
        return out;
    }

    /** 段の種類（{@link #COLOR}・{@link #BLUR}・{@link #DROP}）。 */
    public int kind() {
        return kind;
    }

    /** 色の段の 3x4 の行列（色を変える関数が無ければ null。配列は書き換えない）。 */
    public float[] matrix() {
        return matrix;
    }

    /** 色の段のアルファへの倍率（{@code opacity()} の積）。 */
    public float opacity() {
        return opacity;
    }

    /** ぼかし・影の標準偏差（CSS の px）。 */
    public float sigma() {
        return sigma;
    }

    /** 影の横のずれ（CSS の px）。 */
    public float dx() {
        return dx;
    }

    /** 影の縦のずれ（CSS の px）。 */
    public float dy() {
        return dy;
    }

    /** 影の色（ARGB）。 */
    public int color() {
        return color;
    }
}
