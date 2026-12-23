package io.github.bulixengine.common.view;

import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.scene.SceneHit;


/**
 * 1 つのビューの入力のジェスチャの途中経過（{@link EngineView#inputState()}。文書を捨てると消える。M4-4a で {@code UiView} の入れ子から出した）。
 * ホバー・押下・フォーカスの節は {@link io.github.bulixengine.core.dom.InteractionState} が持つので、ここには描画・編集の境界でしか使わない
 * 文字列 ID と、ドラッグ・クリック・送信の途中の値だけを置く。
 */
public final class InputSessionState {
    public String draggingId = "";
    /** スクロールバーの部品をつかんでいる間の接尾辞。つかんでいなければ空。 */
    public String draggingScrollbarPart = "";
    public float lastRatio = -1.0f;
    public String lastRangeText = "";
    /** ドラッグの間に最後に送ったポインタの位置（ビューポートの座標。{@code dragend} の {@code clientX} / {@code clientY}）。 */
    public double lastSentX = -1, lastSentY = -1;
    public double lastEventTime = Double.NEGATIVE_INFINITY;
    public double hoverX = -1, hoverY = -1;
    /** 最後に送った移動のイベントの後に動いた量（{@code movementX}・{@code movementY}）。 */
    private double movedX, movedY;
    public int pressedButton = 0;
    /** ポインターの状態（修飾キー・押しているボタン・種別・時刻）。 */
    public final PointerTracker pointer = new PointerTracker();
    /** 押下時にヒットした描画層の結果。click のアクション名を GUI へ返すときに使う。 */
    public SceneHit pressedHit = null;

    /** ダブルクリック判定（旧 ClientDomEventDispatcher.ClickState）。 */
    public HtmlNode lastClickNode = null;
    public double lastClickTime = Double.NEGATIVE_INFINITY;

    public void addMove(double dx, double dy) {
        movedX += dx;
        movedY += dy;
    }

    public double movedX() { return movedX; }
    public double movedY() { return movedY; }

    /** 溜めた移動量を送った。 */
    public void moveSent() { movedX = movedY = 0; }

    public void clear() {
        draggingId = ""; draggingScrollbarPart = "";
        lastRatio = -1.0f; lastRangeText = "";
        lastSentX = -1; lastSentY = -1; lastEventTime = Double.NEGATIVE_INFINITY;
        hoverX = -1; hoverY = -1; movedX = 0; movedY = 0;
        pressedButton = 0; pressedHit = null;
        lastClickNode = null; lastClickTime = Double.NEGATIVE_INFINITY;
    }
}
