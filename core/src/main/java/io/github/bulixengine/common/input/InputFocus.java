package io.github.bulixengine.common.input;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.core.dom.node.HtmlNode;

/**
 * 1 つのビューの入力の行き先（M4-3b。計画書 §3.6 の {@code InputController} のフォーカスとポインタの部品）: キーボードのフォーカスの移動
 * （{@code Tab} 順・十字キーの空間移動・押下した要素から近い祖先。規則は {@link UiFocus}）と、ポインタの捕捉。スタンドアロンのビューと
 * MOD の画面が同じ部品を使う（以前は MOD がフォーカスの読み書きと候補の並べ直しを別に持っていた）。
 *
 * <p><b>ポインタの捕捉</b>（機能拡張の P6c が使う口）: 捕捉している間、ポインタの移動は相対の移動として {@link PointerCapture} へ渡り、
 * キーも先に渡る（ゲームの視点の操作・WASD）。文書のホバー・押下・キーの既定動作には届かない。{@code Esc} で放す（ブラウザのポインタの
 * ロックと同じ）。ホストはカーソルを隠すかどうかを {@link #pointerCaptured()} で決める。</p>
 */
public final class InputFocus {

    /** ポインタを捕捉した受け手（ゲームの操作など）。座標と移動は CSS px。 */
    public interface PointerCapture {
        /** ポインタが {@code dx}・{@code dy} だけ動いた（捕捉した後の最初の移動は 0 から数える）。 */
        void moved(double dx, double dy);

        /** ボタン（GLFW の番号: 0=左・1=右・2=中）の押下と解放。 */
        default void button(int hostButton, boolean down) {
        }

        /** キー（GLFW のキーコードと修飾キー）。使ったか（使わなければ文書へ渡る）。 */
        default boolean key(int key, int mods, boolean down) {
            return false;
        }

        /** 捕捉を放した（{@code Esc}・{@link #releasePointer}）。 */
        default void released() {
        }
    }

    private final EngineView view;
    private PointerCapture capture;
    private double lastX = Double.NaN, lastY = Double.NaN;

    InputFocus(EngineView view) {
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
        view.edits().focus(node != null ? node.key() : "", visible);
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

    /** 押下した要素から近い、フォーカスできる祖先（自分を含む）へ移す（無ければフォーカスを外す）。移した先。 */
    public HtmlNode press(HtmlNode pressed) {
        HtmlNode to = UiFocus.nearestFocusable(pressed);
        if (to != focused()) focus(to, false);
        return to;
    }

    // ------------------------------------------------------------------
    // ポインタの捕捉（P6c の口）
    // ------------------------------------------------------------------

    /** ポインタを {@code target} が捕捉する（前の受け手は放す）。 */
    public void capturePointer(PointerCapture target) {
        if (capture != null && capture != target) capture.released();
        capture = target;
        lastX = lastY = Double.NaN;
    }

    /** 捕捉を放す。 */
    public void releasePointer() {
        PointerCapture was = capture;
        capture = null;
        if (was != null) was.released();
    }

    public boolean pointerCaptured() {
        return capture != null;
    }

    /** ポインタの位置。捕捉していれば相対の移動にして受け手へ渡し、true（文書のホバーへは渡さない）。 */
    public boolean pointerMoved(double x, double y) {
        if (capture == null) return false;
        double dx = Double.isNaN(lastX) ? 0 : x - lastX, dy = Double.isNaN(lastY) ? 0 : y - lastY;
        lastX = x;
        lastY = y;
        capture.moved(dx, dy);
        return true;
    }

    /** ボタン。捕捉していれば受け手へ渡し、true（文書の押下・クリックへは渡さない）。 */
    public boolean pointerButton(int hostButton, boolean down) {
        if (capture == null) return false;
        capture.button(hostButton, down);
        return true;
    }

    /** キー。捕捉していれば、{@code Esc} の押下は捕捉を放し、ほかは受け手へ先に渡す。使ったか。 */
    public boolean key(int key, int mods, boolean down) {
        if (capture == null) return false;
        if (key == KeyCodes.ESCAPE) {
            if (down) releasePointer();
            return true;
        }
        return capture.key(key, mods, down);
    }
}
