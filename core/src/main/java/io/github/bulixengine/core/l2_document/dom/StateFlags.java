package io.github.bulixengine.core.l2_document.dom;

import io.github.bulixengine.core.l2_document.css.element_state.ElementState;

/**
 * 1 つのビュー（{@link InteractionState}）が 1 つの節について持つ状態: 操作で決まる疑似クラスのビット・Top Layer の番号・問い合わせコンテナの寸法
 * （BX-199 で {@code InteractionState} の入れ子から出した）。{@code :checked}・{@code :disabled}・{@code :open}・{@code :indeterminate} は属性だけで決まり、
 * ここには写さない（BX-386）。再スタイルの汚れの印も持たない: 変化の入口は変更台帳（{@link io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger}）
 * 1 本で、「仕事があるか」も台帳で答える（BX-284。{@code EngineStateGuardTest#domNodesCarryNoDirtyMarks}）。
 */
public final class StateFlags {
    /** 操作で決まる状態のビット（{@link ElementState} の HOVER / ACTIVE / FOCUS / FOCUS_VISIBLE / FOCUS_WITHIN / MODAL / POPOVER_OPEN）。 */
    int state;

    /**
     * Top Layer の表示順の番号（BX-313A。入っていなければ 0。大きいほど前面）。振るのは {@code InteractionChains#topLayerChanged} だけで、
     * 箱の木が {@code BoxExtras#topLayer} へ写し、描画と当たり判定はその写しで並べる。
     */
    int topLayerOrder;

    /** 問い合わせコンテナとして測った内容ボックスの寸法（px）。測っていなければ NaN。 */
    float containerWidth = Float.NaN;
    float containerHeight = Float.NaN;

    public boolean isHovered() { return (state & ElementState.HOVER) != 0; }
    public boolean isActive() { return (state & ElementState.ACTIVE) != 0; }
    public boolean isFocusVisible() { return (state & ElementState.FOCUS_VISIBLE) != 0; }

    /** ビットを書く。変わったら true。 */
    boolean setBit(int bit, boolean on) {
        int next = on ? (state | bit) : (state & ~bit);
        if (next == state) return false;
        state = next;
        return true;
    }
}
