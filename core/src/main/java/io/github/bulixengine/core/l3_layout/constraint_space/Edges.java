package io.github.bulixengine.core.l3_layout.constraint_space;

/**
 * 箱の 4 辺の値（上・右・下・左。px）。値で比べる不変の値で、4 つとも 0 の組は {@link #ZERO} の 1 個を分け合う（BX-399A 手順 3）。レイアウトの中では、組んで
 * いる流れの書字方向の論理の辺（上はブロックの始め、左は行の左）で、物理の辺へは描画の出口が写す（{@code WritingModeConverter#physical}）。
 */
public record Edges(float top, float right, float bottom, float left) {
    public static final Edges ZERO = new Edges(0, 0, 0, 0);

    public static Edges of(float top, float right, float bottom, float left) {
        return top == 0 && right == 0 && bottom == 0 && left == 0 ? ZERO : new Edges(top, right, bottom, left);
    }
}
