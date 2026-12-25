package io.github.bulixengine.common.view;

import io.github.bulixengine.core.dom.node.EventScope;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.scene.SceneHit;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * 1 つのビューの入力のジェスチャの途中経過（{@link EngineView#inputState()}。文書ごとに 1 つ。M4-4a で {@code UiView} の入れ子から出した）。
 * ホバー・押下・フォーカスの節は {@link io.github.bulixengine.core.dom.InteractionState} が持つので、ここにはドラッグ・クリック・送信の途中の値だけを
 * 置く。
 */
public final class InputSessionState {
    /** スクロールバーかつまみ（{@code <input type=range>}）をつかんでいる要素（つかんでいなければ null）。 */
    public HtmlNode dragging;
    /** スクロールバーの部品をつかんでいる間の接尾辞。つかんでいなければ空。 */
    public String draggingScrollbarPart = "";
    /** つまんでいる {@code <input type=range>} の位置（0〜1。つまんでいなければ負）。 */
    public float lastRatio = -1.0f;
    /** ドラッグの間に最後に送ったポインタの位置（ビューポートの座標。{@code dragend} の {@code clientX} / {@code clientY}）。 */
    public double lastSentX = -1, lastSentY = -1;
    public double lastEventTime = Double.NEGATIVE_INFINITY;
    public double hoverX = -1, hoverY = -1;
    /** 最後に送った移動のイベントの後に動いた量（{@code movementX}・{@code movementY}）。 */
    private double movedX, movedY;
    public int pressedButton = 0;
    /** ポインターの状態（修飾キー・押しているボタン・種別・時刻）。 */
    public final PointerTracker pointer;
    /**
     * 入力のイベントを送る口（{@link EventScope}）: 入力は、ビューの今の文書の中だけで続く。入力の部品は節の {@code dispatchEvent} を直に呼ばない
     * （{@code InputEventScopeGuardTest}）。
     */
    public final EventScope events;
    /** 押下時にヒットした描画層の結果。click のアクション名を GUI へ返すときに使う。 */
    public SceneHit pressedHit = null;
    /** 押下を握っている要素（ボタンを押した要素。離すまで。文書の外で押したか、押した要素が文書から外れたら null）。 */
    @Nullable
    private HtmlNode pressed;

    /** ダブルクリック判定（旧 ClientDomEventDispatcher.ClickState）。 */
    public HtmlNode lastClickNode = null;
    public double lastClickTime = Double.NEGATIVE_INFINITY;

    /** {@code pointer} はビューの持ち物（文書が替わっても、押しているボタンと修飾キーは続く）。 */
    InputSessionState(PointerTracker pointer, Supplier<@Nullable HtmlNode> root) {
        this.pointer = pointer;
        this.events = new EventScope(root);
    }

    /** 要素 {@code target}（{@code hit} を当てた所。無ければ null）を押した。 */
    public void press(@Nullable HtmlNode target, @Nullable SceneHit hit) {
        pressed = target;
        pressedHit = hit;
    }

    /** 押下を握っている要素。押した後で文書から外れていれば（すぐ戻しても）null で、離しても {@code click} は起きない（Chrome と同じ）。 */
    @Nullable
    public HtmlNode pressed() { return pressed; }

    /** 部分木 {@code subtree} が文書から外れた: 中の節への押下・つかんでいる操作と、クリックの数えは続かない。 */
    void removed(HtmlNode subtree) {
        if (subtree.contains(lastClickNode)) lastClickNode = null;
        if (dragging != null && subtree.contains(dragging)) {
            dragging = null;
            lastRatio = -1.0f;
        }
        if (pressedHit != null && subtree.contains(pressedHit.node())) pressedHit = null;
        if (subtree.contains(pressed)) pressed = null;
    }

    public void addMove(double dx, double dy) {
        movedX += dx;
        movedY += dy;
    }

    public double movedX() { return movedX; }
    public double movedY() { return movedY; }

    /** 溜めた移動量を送った。 */
    public void moveSent() { movedX = movedY = 0; }
}
