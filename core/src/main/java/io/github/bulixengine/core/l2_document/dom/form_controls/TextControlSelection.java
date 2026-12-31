package io.github.bulixengine.core.l2_document.dom.form_controls;

import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;

/**
 * 文字の欄（{@code <input>} の文字の種類・{@code <textarea>}）の選択: キャレット（{@link #caret}）と反対端（{@link #anchor}）と、向きが決まって
 * いるか。等しければ選択なし。要素が 1 つだけ持ち（{@link TextControls#selection}）、打鍵・ポインタの編集とページの
 * {@code setSelectionRange} が同じものを読み書きする（BX-374。前は編集の部品の表にあり、ページから読めなかった）。位置は UTF-16 の単位。
 */
public final class TextControlSelection {
    private int anchor;
    private int caret;
    /** 向きの指定の無い範囲（{@code selectionDirection} の {@code "none"}）。 */
    private boolean undirected;
    /** 変わった知らせ（{@link TextControls}）を入れてある文書の範囲（無ければ null）。 */
    EventScope notifying;
    /** 次の知らせに {@code select} を含めるか。 */
    boolean selectEvent;

    public TextControlSelection(int anchor, int caret, boolean undirected) {
        this.anchor = anchor;
        this.caret = caret;
        this.undirected = undirected;
    }

    public int caret() { return caret; }

    public int anchor() { return anchor; }

    public int start() { return Math.min(caret, anchor); }

    public int end() { return Math.max(caret, anchor); }

    /** 向きの指定が無いか（畳んでいる間も覚えている）。 */
    boolean undirected() { return undirected; }

    /** DOM の {@code selectionDirection}。 */
    public String direction() {
        return undirected || caret == anchor ? "none" : caret < anchor ? "backward" : "forward";
    }

    /** 置き換える。変わったか。 */
    public boolean set(int anchor, int caret, boolean undirected) {
        boolean changed = this.anchor != anchor || this.caret != caret || this.undirected != undirected && anchor != caret;
        this.anchor = anchor;
        this.caret = caret;
        this.undirected = undirected;
        return changed;
    }

    /** 値が短くなっても範囲に収める。 */
    public void clampTo(int length) {
        anchor = Math.max(0, Math.min(anchor, length));
        caret = Math.max(0, Math.min(caret, length));
    }
}
