package com.nishiyu.enderframelib.core.layout.fragment;

/**
 * 断片化で切り出した断片が、箱の全体のどこからどこまでを持つかの印（CSS Fragmentation 3。M8-7。決定 CV）。LayoutNG の {@code BreakToken} にあたり、
 * 「中断した位置」と「再開した位置」の両方を 1 つの値で表す。値は列の上端にあたる容器の座標（{@link #offset}）で、同じ箱の別の断片と鍵を
 * 分けるために持つ。{@link ConstraintSpace} の欄 {@code breakToken}（値等価）に載り、他の付加の入力（表の枠線・サブグリッドの軸）と
 * 排他にならず合成できる。印を持つ断片は箱の全体の断片としては照合されない。
 *
 * @param offset   この断片の上端にあたる、断片化の前の箱の座標（箱の上端から）
 * @param resumed  前の断片から続く（この断片は箱の途中から始まる。上辺の枠線・パディングは描き分ける対象）
 * @param continues 次の断片へ続く（この断片は箱の途中で終わる）
 */
public record BreakToken(float offset, boolean resumed, boolean continues) {
    /** 前の断片から続くか、次の断片へ続くか（全体ではなく、切り出した断片か）。 */
    public boolean isSlice() {
        return resumed || continues;
    }
}
