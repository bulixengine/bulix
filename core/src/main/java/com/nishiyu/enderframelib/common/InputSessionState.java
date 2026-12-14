package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.paint.scene.SceneHit;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 1 つのビューの入力のジェスチャの途中経過（{@link EngineView#inputState()}。文書を捨てると消える。M4-4a で {@code UiView} の入れ子から出した）。
 * ホバー・押下・フォーカスの節は {@link com.nishiyu.enderframelib.core.dom.InteractionState} が持つので、ここには描画・編集の境界でしか使わない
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
    public long lastEventTime = 0;
    public double hoverX = -1, hoverY = -1;
    public int pressedButton = 0;
    /** 押下時にヒットした描画層の結果。click のアクション名を GUI へ返すときに使う。 */
    public SceneHit pressedHit = null;
    public String lastSubmittedId = "";
    public String lastSubmittedText = "";
    public long lastSubmitTime = 0;
    public final Map<String, String> localInputCache = new ConcurrentHashMap<>();
    public final Map<String, String> lastCommittedValues = new ConcurrentHashMap<>();

    /** ダブルクリック判定（旧 ClientDomEventDispatcher.ClickState）。 */
    public HtmlNode lastClickNode = null;
    public long lastClickTime = 0;

    public void clear() {
        draggingId = ""; draggingScrollbarPart = "";
        lastRatio = -1.0f; lastRangeText = "";
        lastSentX = -1; lastSentY = -1; lastEventTime = 0;
        hoverX = -1; hoverY = -1;
        pressedButton = 0; pressedHit = null;
        lastSubmittedId = ""; lastSubmittedText = ""; lastSubmitTime = 0;
        localInputCache.clear(); lastCommittedValues.clear();
        lastClickNode = null; lastClickTime = 0;
    }
}
