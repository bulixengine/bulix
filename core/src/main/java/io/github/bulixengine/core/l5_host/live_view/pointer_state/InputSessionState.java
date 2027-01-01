package io.github.bulixengine.core.l5_host.live_view.pointer_state;

import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.InputAnswers;
import org.jetbrains.annotations.Nullable;

/**
 * 1 つのビューの入力のジェスチャの途中経過（{@code EngineView#inputState()}。文書ごとに 1 つ。BX-247A で {@code UiView} の入れ子から出した）。
 * ホバー・押下・フォーカスの節は {@link io.github.bulixengine.core.l2_document.dom.InteractionState} が持つので、ここにはドラッグ・クリック・送信の途中の値だけを
 * 置く。
 */
public final class InputSessionState {
    /** スクロールバーかつまみ（{@code <input type=range>}）をつかんでいる要素（つかんでいなければ null）。 */
    public HtmlNode dragging;
    /** スクロールバーの部品をつかんでいる間の接尾辞。つかんでいなければ空。 */
    public String draggingScrollbarPart = "";
    /** ドラッグの間に最後に送ったポインタの位置（ビューポートの座標。{@code dragend} の {@code clientX} / {@code clientY}）。 */
    public double lastSentX = -1, lastSentY = -1;
    public double lastEventTime = Double.NEGATIVE_INFINITY;
    public double hoverX = -1, hoverY = -1;
    /** 最後に送った移動のイベントの後に動いた量（{@code movementX}・{@code movementY}）。 */
    private double movedX, movedY;
    public int pressedButton = 0;
    /** ポインターの状態（修飾キー・押しているボタン・種別・時刻）。 */
    public final PointerTracker pointer;
    /** 入力の部品がビューへ答える口（{@link InputAnswers}）。 */
    public final InputAnswers answers;
    /**
     * 入力のイベントを送る口（{@link EventScope}）: 入力は、この文書の中だけで続く（文書が替われば、この状態ごと新しくなる）。入力の部品は節の
     * {@code dispatchEvent} を直に呼ばない（{@code EventScopeGuardTest}）。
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

    /** {@code pointer} と {@code answers} はビューの持ち物（文書が替わっても、押しているボタンと修飾キーは続く）。 */
    public InputSessionState(PointerTracker pointer, InputAnswers answers, EventScope events) {
        this.pointer = pointer;
        this.answers = answers;
        this.events = events;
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
    public void removed(HtmlNode subtree) {
        if (subtree.contains(lastClickNode)) lastClickNode = null;
        if (dragging != null && subtree.contains(dragging)) dragging = null;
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
