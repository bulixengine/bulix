package com.nishiyu.enderframelib.core.layout.model;


import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * スクロール位置（px。小数を持つ。丸めは描画の 1 箇所）。節そのものをキーにするので、同じ id を持つ別の節とは混ざらない。
 * 節が文書から外れたら位置も一緒に回収されるよう、キーは弱参照で持つ。
 *
 * <p>論理の側（ビュー・レイアウト・入力）が書いて読む表。描画の側へは {@link #offsets()} の不変の写しだけを渡す（M4-5a。論理と描画の境界）。
 * 写しは量が変わったときだけ作り直す。</p>
 */
public class ScrollState implements ScrollPositions {
    private final Map<HtmlNode, float[]> offsetsByNode = Collections.synchronizedMap(new WeakHashMap<>());
    /** 一度でも位置が書かれたか。書かれていなければ、レイアウトが箱ごとに引く同期付きの弱参照の表を見ずに 0 を返す。 */
    private volatile boolean anyScroll;
    /** 量が変わるたびに進む版（このインスタンスの欄。{@link #offsets()} の写しを作り直すか）。 */
    private int version;
    private int offsetsVersion;
    private ScrollOffsets offsets = ScrollOffsets.EMPTY;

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
        }
    }

    /**
     * 今のスクロール位置の不変の写し（0 でない量の節だけ）。量が変わっていなければ前と同じ実体を返すので、描画器は参照で比べられる。
     */
    public ScrollOffsets offsets() {
        synchronized (offsetsByNode) {
            if (offsetsVersion != version) {
                offsets = ScrollOffsets.copyOf(offsetsByNode);
                offsetsVersion = version;
            }
            return offsets;
        }
    }

    public void clear() {
        synchronized (offsetsByNode) {
            offsetsByNode.clear();
            anyScroll = false;
            version++;
        }
    }
}
