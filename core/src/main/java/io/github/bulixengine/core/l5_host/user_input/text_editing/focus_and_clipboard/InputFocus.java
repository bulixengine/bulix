package io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard;

import io.github.bulixengine.core.l5_host.live_view.EngineView;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.focus_and_activation.PointerLock;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

/**
 * 1 つのビューの入力の行き先（BX-246B。計画書 §3.6 の {@code InputController} のフォーカスとポインタの部品）: キーボードのフォーカスの移動
 * （{@code Tab} 順・十字キーの空間移動・押下した要素から近い祖先。規則は {@link UiFocus}）と、ポインタの捕捉。スタンドアロンのビューと
 * MOD の画面が同じ部品を使う（以前は MOD がフォーカスの読み書きと候補の並べ直しを別に持っていた）。
 *
 * <p><b>ポインタの捕捉</b>（BX-213J）: 頁が {@code requestPointerLock()} で捕捉した要素（{@link #locked}）へ、移動は相対の量として、ボタンと
 * ホイールは当てずに届く。文書のホバー・押下は動かない。キーはフォーカスのある要素へ届いたままで、{@code Esc} だけが捕捉を放す。</p>
 */
public final class InputFocus {

    private final EngineView view;
    /**
     * 移動量を測る前の位置（捕捉の始まりと終わりでカーソルの位置が飛ぶので、替わった後の最初の移動は 0 から数える）と、そのときまでに捕捉が替わった回数。
     */
    private double lastX = Double.NaN, lastY = Double.NaN;
    private int lastTurns;

    public InputFocus(EngineView view) {
        this.view = view;
    }

    // ------------------------------------------------------------------
    // キーボードのフォーカス
    // ------------------------------------------------------------------

    /** フォーカス中の要素（無ければ null）。 */
    public HtmlNode focused() {
        return view.interactionState().focusedNode();
    }

    /** {@code node} へフォーカスを移す（null なら外す）。{@code visible} はキーボードで移したとき（{@code :focus-visible}）。 */
    public void focus(HtmlNode node, boolean visible) {
        view.edits().focus(node, visible);
    }

    /** {@code Tab} 順（{@code tabindex} の正の値が先、続いて文書順）の次（{@code step} が負なら前）へ移す。移した先（無ければ null）。 */
    public HtmlNode next(int step) {
        HtmlNode to = UiFocus.next(view, focused(), step);
        if (to != null) focus(to, true);
        return to;
    }

    /** 十字キー（GLFW のキーコード）の向きの最も近い候補へ移す。移した先（無ければ null）。 */
    public HtmlNode spatial(int key) {
        HtmlNode to = UiFocus.spatial(view, focused(), key);
        if (to != null) focus(to, true);
        return to;
    }

    /** 押下した要素から近い、フォーカスできる祖先（自分を含む）へ移す（無ければフォーカスを外す）。移した先（受け手がよそへ移していれば null）。 */
    public HtmlNode press(HtmlNode pressed) {
        HtmlNode to = UiFocus.nearestFocusable(pressed);
        if (to != focused()) focus(to, false);
        return to == focused() ? to : null;
    }

    // ------------------------------------------------------------------
    // ポインタの捕捉（BX-213J）
    // ------------------------------------------------------------------

    /** ポインタを捕捉した要素（無ければ null）。 */
    public HtmlNode locked() {
        PointerLock lock = lock();
        return lock == null ? null : lock.element();
    }

    private PointerLock lock() {
        return view.rootNode() instanceof HtmlDocument doc && doc.windowIfCreated() != null ? doc.window().pointerLock : null;
    }

    /** 捕捉を放す。ホストが捕捉できなかったとき（{@code refused}）は {@code pointerlockerror} を送る。 */
    public void unlock(boolean refused) {
        PointerLock lock = lock();
        if (lock == null) return;
        if (refused) lock.refused();
        else lock.release();
    }

    /** ポインタの位置が {@code (x, y)} になった: 前の位置からの移動量を、次の移動のイベントのために足す。 */
    public void movedTo(double x, double y) {
        PointerLock lock = lock();
        int turns = lock == null ? 0 : lock.turns();
        if (turns == lastTurns && !Double.isNaN(lastX)) view.inputState().addMove(x - lastX, y - lastY);
        lastTurns = turns;
        lastX = x;
        lastY = y;
    }

    /** 位置の無い相対の移動。次に位置が届いたら、そこから数え直す（捕捉の前の位置からの隔たりは動いた量ではない）。 */
    public void movedBy(double dx, double dy) {
        left();
        view.inputState().addMove(dx, dy);
    }

    /** ポインタが出た（入り直した所から数え直す）。 */
    public void left() { lastX = lastY = Double.NaN; }
}
