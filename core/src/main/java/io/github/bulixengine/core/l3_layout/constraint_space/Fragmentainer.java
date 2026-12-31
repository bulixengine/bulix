package io.github.bulixengine.core.l3_layout.constraint_space;

/**
 * 断片化の器（fragmentainer。CSS Fragmentation 3 §1）の制約（BX-309 ①。決定 CV）。外側の段組の列の中にある段組の容器（入れ子の段組）を、外側の列で
 * 分けて組むときに {@link ConstraintSpace} の付加の入力（{@code Extras#fragmentainer}。値等価）として渡す。受け取った段組の容器は列の並びを
 * この高さで区切り、区切りの位置を出力（{@code LayoutFragment#fragmentBreaks()}）に持つ（{@code ColumnFlow}）。それ以外の箱には渡らない
 * （段組の容器が子を組む制約は付加の入力を持たない）。
 *
 * @param first   箱の border-box の上端から、今の器の下端までの寸法（今の器の残り）
 * @param next    次からの器の寸法（外側の列の高さ）
 * @param atStart 箱が今の器の先頭にある（分けない中身が器より高くても、送らずにはみ出させる。送ると無限に送り続ける）
 */
public record Fragmentainer(float first, float next, boolean atStart) {
    /** 位置の比較の許し（配置の格子より細かい）。 */
    public static final float EPS = 0.01f;

    /** 1 つの入れ子の段組を分ける行の数の上限（低い器に高い中身を詰めるときの止め）。 */
    public static final int MAX_ROWS = 1000;
}
