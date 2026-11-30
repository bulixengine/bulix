package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.layout.model.ScrollState;
import com.nishiyu.enderframelib.core.paint.scene.SceneHit;
import com.nishiyu.enderframelib.core.paint.scene.SceneLocation;

import java.util.List;

/**
 * 1 つのビューのスクロールの入力（M4-4a で {@code UiView} から分けた入力の部品。{@link UiInput#scrolling()}）: ホイールでカーソルの下の
 * スクロールする箱を動かす・スクロールバーの溝の押下とつまみのドラッグ。スクロール量はビューの {@link ScrollState} が持ち、ここは動かすだけ。
 * 座標は文書の CSS px。
 */
public final class ScrollInput {
    /** スクロールバーの部品の描画 ID 接尾辞（持ち主の節の ID に続く部分）。 */
    public static final String SB_V_TRACK = "_sb_vt";
    public static final String SB_H_TRACK = "_sb_ht";
    public static final String SB_V_THUMB = "_sb_v";
    public static final String SB_H_THUMB = "_sb_h";

    private final EngineView view;

    ScrollInput(EngineView view) {
        this.view = view;
    }

    /**
     * ホイール（{@code scrollX}・{@code scrollY} は上・左に回すと正）。手前のスクロールする箱から、祖先の変換（回転・拡縮・平行移動）の逆行列と
     * クリップを通した点で当たりを取り、動かせた最初の箱を動かす。動かしたか。
     */
    public boolean wheel(double pixelX, double pixelY, double scrollX, double scrollY) {
        float sens = EnderFrameBuiltInConfig.scrollSensitivity;
        ScrollState state = view.scrollState();
        List<SceneHit> hits = view.scrollContainersAt(pixelX, pixelY);
        for (int i = 0, hn = hits.size(); i < hn; i++) {
            SceneHit h = hits.get(i);
            HtmlNode scrollNode = h.node() != null ? h.node() : view.findNode(h.baseId());
            if (scrollNode == null || view.interactionState().isInert(scrollNode)) continue;
            float limitX = Math.max(0, h.layer().scrollWidth - h.width()), limitY = Math.max(0, h.layer().scrollHeight - h.height());
            if (limitX <= 0 && limitY <= 0) continue;
            float curX = state.getScrollX(scrollNode), curY = state.getScrollY(scrollNode);
            float nextX = Math.clamp(curX - (float) scrollX * sens, 0, limitX);
            float nextY = Math.clamp(curY - (float) scrollY * sens, 0, limitY);
            if (Math.abs(nextX - curX) > 0.1f || Math.abs(nextY - curY) > 0.1f) {
                state.setScroll(scrollNode, nextX, nextY);
                view.requestScrollReposition();
                return true;
            }
        }
        return false;
    }

    /** スクロールバーの溝の押下（つまみの中心をその点へ）。使ったか。 */
    public boolean trackClick(SceneHit hit, double pixelX, double pixelY) {
        if (hit == null || !hit.isScrollbar()) return false;
        String part = hit.scrollbarPart();
        return (SB_V_TRACK.equals(part) || SB_H_TRACK.equals(part)) && drag(hit.baseId(), part, pixelX, pixelY);
    }

    /** @param nodeId スクロールする節の ID  @param part つかんでいる部品の接尾辞（{@code SB_*}）。軌道上の点につまみの中心が来るようにスクロールする */
    public boolean drag(String nodeId, String part, double pixelX, double pixelY) {
        if (nodeId == null || nodeId.isEmpty() || part == null) return false;
        boolean vertical = part.equals(SB_V_THUMB) || part.equals(SB_V_TRACK);
        if (!vertical && !part.equals(SB_H_THUMB) && !part.equals(SB_H_TRACK)) return false;
        HtmlNode scrollNode = view.findNode(nodeId);
        SceneLocation box = scrollNode == null ? null : view.locate(scrollNode);
        if (box == null) return false;
        ScrollState state = view.scrollState();
        if (vertical) {
            float trackY = box.y() + box.bT() + 2, trackH = box.h() - box.bT() - box.bB() - 4;
            float thumbH = Math.max(12, trackH * (box.h() / (float) Math.max(1, box.scrollHeight())));
            float ratio = Math.clamp((float) (pixelY - trackY - thumbH / 2.0) / (float) Math.max(1, trackH - thumbH), 0f, 1f);
            state.setScroll(scrollNode, state.getScrollX(scrollNode), ratio * Math.max(0, box.scrollHeight() - box.h()));
        } else {
            float trackX = box.x() + box.bL() + 2, trackW = box.w() - box.bL() - box.bR() - 4;
            float thumbW = Math.max(12, trackW * (box.w() / (float) Math.max(1, box.scrollWidth())));
            float ratio = Math.clamp((float) (pixelX - trackX - thumbW / 2.0) / (float) Math.max(1, trackW - thumbW), 0f, 1f);
            state.setScroll(scrollNode, ratio * Math.max(0, box.scrollWidth() - box.w()), state.getScrollY(scrollNode));
        }
        view.requestScrollReposition();
        return true;
    }
}
