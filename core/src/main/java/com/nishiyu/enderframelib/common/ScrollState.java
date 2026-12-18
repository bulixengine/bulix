package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.layout.model.ScrollOffsets;
import com.nishiyu.enderframelib.core.layout.model.ScrollPositions;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * スクロール位置（px。小数を持つ。丸めは描画の 1 箇所）。節そのものをキーにするので、同じ id を持つ別の節とは混ざらない。
 * 節が文書から外れたら位置も一緒に回収されるよう、キーは弱参照で持つ。
 *
 * <p>論理の側（ビュー・レイアウト・入力）が書いて読む表。描画の側へは {@link #offsets()} の不変の写しだけを渡す（M4-5a。論理と描画の境界）。
 * 写しは量が変わったときだけ作り直す。写しは節の番号（{@code HtmlNode#paintHandle}）も写しを作るときに写す（M9-3D・決定 DN: 描画の側は
 * 節の番号を読まずにシーンの層を引く）。論理の側の状態なので {@code common} に置く（M9-3D で {@code core.layout.model} から移した。描画と
 * レイアウトの境界の番人は {@code core.layout} の DOM の読みを数える）。</p>
 */
public class ScrollState implements ScrollPositions {
    private final Map<HtmlNode, float[]> offsetsByNode = Collections.synchronizedMap(new WeakHashMap<>());
    /** 一度でも位置が書かれたか。書かれていなければ、レイアウトが箱ごとに引く同期付きの弱参照の表を見ずに 0 を返す。 */
    private volatile boolean anyScroll;
    /** 量が変わるたびに進む版（このインスタンスの欄。{@link #offsets()} の写しを作り直すか）。 */
    private int version;
    private int offsetsVersion;
    private ScrollOffsets offsets = ScrollOffsets.EMPTY;
    /** 前の {@link #takeScrolled} から量が変わった節（{@code scroll} イベントを送る相手。書いた順。M8-23）。 */
    private final java.util.ArrayList<HtmlNode> scrolled = new java.util.ArrayList<>(2);

    @Override
    public float getScrollX(HtmlNode node) {
        if (!anyScroll) return 0;
        float[] offset = node != null ? offsetsByNode.get(node) : null;
        return offset != null ? offset[0] : 0;
    }

    @Override
    public float getScrollY(HtmlNode node) {
        if (!anyScroll) return 0;
        float[] offset = node != null ? offsetsByNode.get(node) : null;
        return offset != null ? offset[1] : 0;
    }

    public void setScroll(HtmlNode node, float x, float y) {
        if (node == null) return;
        anyScroll = true;
        synchronized (offsetsByNode) {
            float[] cur = offsetsByNode.get(node);
            if (cur != null) {
                if (cur[0] == x && cur[1] == y) return;
                cur[0] = x;
                cur[1] = y;
            } else {
                offsetsByNode.put(node, new float[]{x, y});
            }
            version++;
            if (!scrolled.contains(node)) scrolled.add(node); // 量の変わる箱は 1 フレームに数個
        }
    }

    /** 量が変わるたびに進む版（スクロールで中身がポインタの下を動いたかを入力が見る。{@link InputRouter#hoverAfterScroll}）。 */
    public int version() {
        synchronized (offsetsByNode) {
            return version;
        }
    }

    /**
     * 今のスクロール位置の不変の写し（0 でない量の節だけ）。量が変わっていなければ前と同じ実体を返すので、描画器は参照で比べられる。
     */
    public ScrollOffsets offsets() {
        synchronized (offsetsByNode) {
            if (offsetsVersion != version) {
                offsets = copy();
                offsetsVersion = version;
            }
            return offsets;
        }
    }

    /** 0 でない量を写す（{@code offsetsByNode} の同期の中で呼ぶ）。節の番号もここで写す。 */
    private ScrollOffsets copy() {
        int n = 0;
        for (float[] v : offsetsByNode.values()) if (v[0] != 0f || v[1] != 0f) n++;
        if (n == 0) return ScrollOffsets.EMPTY;
        HtmlNode[] nodes = new HtmlNode[n];
        int[] numbers = new int[n];
        float[] xy = new float[2 * n];
        int i = 0;
        for (Map.Entry<HtmlNode, float[]> e : offsetsByNode.entrySet()) {
            float[] v = e.getValue();
            if (v[0] == 0f && v[1] == 0f) continue;
            nodes[i] = e.getKey();
            numbers[i] = e.getKey().paintHandle();
            xy[2 * i] = v[0];
            xy[2 * i + 1] = v[1];
            i++;
        }
        return ScrollOffsets.of(nodes, numbers, xy);
    }

    /**
     * 前の呼び出しから量が変わった節を {@code into}（呼び手が使い回す列）の末尾へ移して空にする（書いた順）。ビューがフレームの初めに
     * {@code scroll} イベントを送る（CSSOM View §13.1 の scroll の手順。M8-23）。確保しない。
     */
    public void takeScrolled(java.util.List<HtmlNode> into) {
        synchronized (offsetsByNode) {
            if (scrolled.isEmpty()) return;
            into.addAll(scrolled);
            scrolled.clear();
        }
    }

    public void clear() {
        synchronized (offsetsByNode) {
            scrolled.clear();
            offsetsByNode.clear();
            anyScroll = false;
            version++;
        }
    }
}
