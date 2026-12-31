package io.github.bulixengine.core.l3_layout.constraint_space;

/**
 * 断片化で切り出した断片が、箱の全体のどこからどこまでを持つかの印（CSS Fragmentation 3。BX-309。決定 CV）。LayoutNG の {@code BreakToken} にあたり、
 * 中断したかと再開したかの両方を 1 つの値で表す。{@link ConstraintSpace} の欄 {@code breakToken}（値等価）に載り、他の付加の入力（表の枠線・サブグリッドの軸）と
 * 排他にならず合成できる。印を持つ断片は箱の全体の断片としては照合されない。
 *
 * <p>切り出した位置は持たない（BX-399E。以前は {@code offset}）: 切り出した断片は毎回全体の断片から作り、前回の切り出しを引かないので、同じ箱の別の
 * 切り出しと分ける相手がいない。</p>
 *
 * <p>将来の鍵（BX-343）: 切り出した断片そのものを次のフレームへ持ち越すなら、再開の位置を足す。</p>
 *
 * @param resumed  前の断片から続く（この断片は箱の途中から始まる。上辺の枠線・パディングは描き分ける対象）
 * @param continues 次の断片へ続く（この断片は箱の途中で終わる）
 */
public record BreakToken(boolean resumed, boolean continues) {
    /** 前の断片から続くか、次の断片へ続くか（全体ではなく、切り出した断片か）。 */
    public boolean isSlice() {
        return resumed || continues;
    }
}
