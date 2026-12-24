package io.github.bulixengine.common.view;

import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.scene.SceneHit;


/**
 * 1 つのビューの入力のジェスチャの途中経過（{@link EngineView#inputState()}。文書ごとに 1 つ。M4-4a で {@code UiView} の入れ子から出した）。
 * ホバー・押下・フォーカスの節は {@link io.github.bulixengine.core.dom.InteractionState} が持つので、ここには描画・編集の境界でしか使わない
 * 文字列 ID と、ドラッグ・クリック・送信の途中の値だけを置く。
 */
public final class InputSessionState {
    public String draggingId = "";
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
    /** 押下時にヒットした描画層の結果。click のアクション名を GUI へ返すときに使う。 */
    public SceneHit pressedHit = null;

    /** ダブルクリック判定（旧 ClientDomEventDispatcher.ClickState）。 */
    public HtmlNode lastClickNode = null;
    public double lastClickTime = Double.NEGATIVE_INFINITY;

    /** {@code pointer} はビューの持ち物（文書が替わっても、押しているボタンと修飾キーは続く）。 */
    InputSessionState(PointerTracker pointer) {
        this.pointer = pointer;
    }

    /** 部分木 {@code subtree} が文書から外れた: 中の節への押下と、クリックの数えは続かない。 */
    void removed(HtmlNode subtree) {
        if (subtree.contains(lastClickNode)) lastClickNode = null;
        if (pressedHit != null && subtree.contains(pressedHit.node())) pressedHit = null;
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
