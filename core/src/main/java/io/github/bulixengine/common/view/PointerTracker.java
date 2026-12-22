package io.github.bulixengine.common.view;

import io.github.bulixengine.core.dom.node.PointerSample;
import io.github.bulixengine.host.PointerState;
import io.github.bulixengine.platform.window.KeyCodes;

/**
 * 1 つのビューのポインターの状態（M6f-9。{@link InputSessionState#pointer}。論理の側だけが触る）。ホストが決めなかった修飾キーとボタンを、押下を受けて
 * まだ離されていないもので埋める。利用者の手の状態なので、文書を替えても残す。
 */
public final class PointerTracker {
    /** 押下を受けて、まだ離されていない修飾キー（{@code KeyMods} のビット）とボタン（DOM の {@code buttons} のビット）。 */
    private int heldModifiers, heldButtons;
    private PointerSample current = PointerSample.MOUSE;

    /** 最後の入力のときの状態（イベントに載せる値）。 */
    public PointerSample current() {
        return current;
    }

    /**
     * ポインターの入力 1 つの状態 {@code at} を今の状態にする。決めた値はその入力だけに効き、次の入力の決めていない値にはならない。
     *
     * @param button 押した・離したボタン（DOM の {@code buttons} のビット。ボタンの入力でなければ 0）
     */
    public void input(PointerState at, int button, boolean down) {
        heldButtons = down ? heldButtons | button : heldButtons & ~button;
        String type = switch (at.type()) {
            case MOUSE -> "mouse";
            case PEN -> "pen";
            case TOUCH -> "touch";
        };
        current = current.with(at.modifiers().orElse(heldModifiers), at.buttons().orElse(heldButtons), type, at.id(), at.time().orElse(Double.NaN));
    }

    /**
     * キーの入力 {@code key} の修飾キー {@code mods} を今の状態にする（修飾キー自身の押下・解放では、{@code mods} がまだ前の状態の窓の系がある）。
     * 後の入力まで覚えるのは修飾キー自身の押下だけ: {@code Ctrl+A} だけを渡すホスト（台本・自動の試験）の次のクリックを Ctrl＋クリックにしない。
     */
    public void key(int key, int mods, boolean down) {
        int own = switch (key) { // 左右の修飾キー（KeyCodes の表: 340〜347）
            case 340, 344 -> KeyCodes.MOD_SHIFT;
            case 341, 345 -> KeyCodes.MOD_CONTROL;
            case 342, 346 -> KeyCodes.MOD_ALT;
            case 343, 347 -> KeyCodes.MOD_SUPER;
            default -> 0;
        };
        heldModifiers = down ? heldModifiers | own : heldModifiers & ~own;
        modifiers(down ? mods | own : mods & ~own);
    }

    /** ほかの入力（キー・外のドラッグ）から分かった修飾キー。 */
    public void modifiers(int mods) {
        current = current.withModifiers(mods);
    }

    /** 入力ではない変化（スクロールで下の要素が替わった）のイベントに、前の入力の時刻を付けない。 */
    public void untimed() {
        current = current.untimed();
    }
}
