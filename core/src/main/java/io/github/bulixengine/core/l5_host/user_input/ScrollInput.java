package io.github.bulixengine.core.l5_host.user_input;

import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.InputDevice;
import io.github.bulixengine.core.l5_host.live_view.PanelSpace;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.SmoothScrolls;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;

import java.util.List;

/**
 * 1 つのビューのスクロールの入力（BX-247A で {@code UiView} から分けた入力の部品。{@link UiInput#scrolling()}）: ホイールでカーソルの下の
 * スクロールする箱を動かす（すぐに・減速して）・アンカーへ寄せる・スクロールバーの溝の押下とつまみのドラッグ。スクロール量はビューの {@link ScrollState} が持ち、ここは動かすだけ。
 * 座標は文書の CSS px。
 */
public final class ScrollInput {
    /** スクロールバーの部品の描画 ID 接尾辞（持ち主の節の ID に続く部分）。 */
    public static final String SB_V_TRACK = "_sb_vt";
    public static final String SB_H_TRACK = "_sb_ht";
    public static final String SB_V_THUMB = "_sb_v";
    public static final String SB_H_THUMB = "_sb_h";

    private final EngineView view;
    private final InputDevice device;

    ScrollInput(EngineView view, InputDevice device) {
        this.view = view;
        this.device = device;
    }

    /** 窓のホイールの 1 目盛りで減速して動かす量（CSS px。{@link #glide}）。 */
    private static final float GLIDE_PIXELS_PER_NOTCH = 40f;

    /**
     * 上・左に回すと正の目盛りを、DOM の {@code WheelEvent} の量（UI Events §6.2: 下・右へ動かす向きが正、単位は {@code DOM_DELTA_PIXEL}）へ写す。
     * {@code glide} なら窓の 1 目盛り、そうでなければ {@link InputDevice#wheelStep(float)} の量で掛ける。
     */
    double domDelta(double notches, boolean glide) {
        return notches == 0 ? 0 : -notches * (glide ? GLIDE_PIXELS_PER_NOTCH : device.wheelStep());
    }

    /**
     * カーソルの下の 1 つのスクロールする箱 {@code layer}（要素 {@code node}）を動かす（動かしたか）。{@code limitX}・{@code limitY} はスクロールの範囲。
     * 利用者がスクロールできない軸（{@link SceneLayer#userScrollsX}）は今の位置のまま。
     */
    private interface Mover {
        boolean move(SceneLayer layer, HtmlNode node, float limitX, float limitY);
    }

    /**
     * ホイール（{@code scrollX}・{@code scrollY} は上・左に回すと正）。手前のスクロールする箱から、祖先の変換（回転・拡縮・平行移動）の逆行列と
     * クリップを通した点で当たりを取り、動かせた最初の箱をすぐに動かす（1 目盛りの量は {@link InputDevice#wheelStep(float)}）。動かしたか。
     */
    public boolean wheel(double pixelX, double pixelY, double scrollX, double scrollY) {
        float sens = device.wheelStep();
        ScrollState state = view.scrollState();
        return firstMovable(pixelX, pixelY, (layer, node, limitX, limitY) -> {
            float curX = state.getScrollX(node), curY = state.getScrollY(node);
            float nextX = layer.userScrollsX() ? Math.clamp(curX - (float) scrollX * sens, 0, limitX) : curX;
            float nextY = layer.userScrollsY() ? Math.clamp(curY - (float) scrollY * sens, 0, limitY) : curY;
            if (Math.abs(nextX - curX) <= 0.1f && Math.abs(nextY - curY) <= 0.1f) return false;
            view.smoothScrolls().cancel(node);
            state.setScroll(node, nextX, nextY);
            view.requestScrollReposition();
            return true;
        });
    }

    /**
     * 窓のホイール（BX-247B で {@code StandaloneView} から移した）: {@link #wheel} と同じ箱を、1 目盛り 40 px ずつ減速して動かす
     * （{@link SmoothScrolls}。ビューの時刻で毎フレーム進む）。続けて回したときは、今の位置ではなく前に置いた目標から積む。動かしたか。
     */
    public boolean glide(double pixelX, double pixelY, double notchesX, double notchesY) {
        SmoothScrolls smooth = view.smoothScrolls();
        ScrollState state = view.scrollState();
        return firstMovable(pixelX, pixelY, (layer, node, limitX, limitY) -> {
            float[] base = smooth.target(node);
            float curX = base != null ? base[0] : state.getScrollX(node);
            float curY = base != null ? base[1] : state.getScrollY(node);
            float nextX = layer.userScrollsX() ? SmoothScrolls.snap(SmoothScrolls.clamp(curX - (float) notchesX * GLIDE_PIXELS_PER_NOTCH, limitX), limitX) : curX;
            float nextY = layer.userScrollsY() ? SmoothScrolls.snap(SmoothScrolls.clamp(curY - (float) notchesY * GLIDE_PIXELS_PER_NOTCH, limitY), limitY) : curY;
            if (Math.abs(nextX - curX) <= 0.1f && Math.abs(nextY - curY) <= 0.1f) return false;
            smooth.scrollTo(node, nextX, nextY, limitX, limitY);
            return true;
        });
    }

    /** 手前から、inert でなく動かせる量のある箱を {@code mover} へ渡し、最初に動いた箱で止める。 */
    private boolean firstMovable(double pixelX, double pixelY, Mover mover) {
        List<SceneHit> hits = view.scrollContainersAt(pixelX, pixelY);
        for (int i = 0, hn = hits.size(); i < hn; i++) {
            SceneHit h = hits.get(i);
            HtmlNode scrollNode = h.node();
            if (!view.inputState().events.shows(scrollNode) || view.interactionState().isInert(scrollNode)) continue; // 描いた後に文書から出た箱もある
            float limitX = Math.max(0, h.layer().scrollWidth() - h.width()), limitY = Math.max(0, h.layer().scrollHeight() - h.height());
            if (limitX <= 0 && limitY <= 0) continue;
            if (mover.move(h.layer(), scrollNode, limitX, limitY)) return true;
        }
        return false;
    }

    /** {@code #id} の要素へ、それを囲む最も近い縦にスクロールする箱を減速して寄せる（BX-247B で {@code StandaloneView} から移した）。寄せたか。 */
    public boolean scrollToAnchor(String id) {
        HtmlNode node = id == null || id.isEmpty() ? null : view.rootNode().getElementById(id);
        if (node != null && node.getOwnerDocument() instanceof io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument doc && doc.revealUntilFound(node)) {
            view.queryFrame(); // 見せた中身を組んでから位置を読む
        }
        SceneLocation target = node != null ? view.locate(node) : null;
        if (target == null) return false;
        ScrollState state = view.scrollState();
        for (HtmlNode p = PanelSpace.outer(view, node); p != null; p = PanelSpace.outer(view, p)) {
            SceneLocation box = view.locate(p);
            if (box == null || !box.isScrollContainer()) continue;
            float limit = Math.max(0f, box.scrollHeight() - box.h());
            if (limit <= 0f) continue;
            float x = state.getScrollX(p), y = target.y();
            if (PanelSpace.panelOf(node) != PanelSpace.panelOf(p)) { // 3D の板の中の的を、板の外の箱で寄せる（BX-213J）
                float[] seen = PanelSpace.toScreen(view, node, new float[]{target.x(), target.y(), target.w(), target.h()});
                if (seen == null) return false;
                y = seen[1];
            }
            view.smoothScrolls().scrollTo(p, x, state.getScrollY(p) + (y - box.y()), x, limit);
            return true;
        }
        return false;
    }

    /** 矢印のキーの 1 回で動かす量（CSS px）。 */
    private static final float ARROW_STEP = 40f;

    /**
     * スクロールのキー（{@code PageUp}・{@code PageDown}・{@code Space}〔{@code shift} で上〕・{@code Home}・{@code End}・矢印）の既定動作: {@code from}
     * （フォーカス中の要素。無ければ文書）を囲む最も近い、その軸を利用者がスクロールでき範囲のある箱を減速して動かす。どれも無ければ文書の根の箱
     * （ビューポート）が最後の候補（BX-356）。スクロールのキーでない・動かす箱が無いなら false。
     */
    public boolean key(HtmlNode from, int key, boolean shift) {
        boolean vertical = key == KeyCodes.PAGE_UP || key == KeyCodes.PAGE_DOWN || key == KeyCodes.SPACE || key == KeyCodes.HOME || key == KeyCodes.END
                || key == KeyCodes.UP || key == KeyCodes.DOWN;
        if (!vertical && key != KeyCodes.LEFT && key != KeyCodes.RIGHT) return false;
        ScrollState state = view.scrollState();
        for (HtmlNode p = from != null ? from : view.rootNode(); p != null; p = PanelSpace.outer(view, p)) {
            SceneLocation box = view.locate(p);
            if (box == null || !(vertical ? box.layer().userScrollsY() : box.layer().userScrollsX()) || view.interactionState().isInert(p)) continue;
            float portW = Math.max(0f, box.w() - box.bL() - box.bR()), portH = Math.max(0f, box.h() - box.bT() - box.bB());
            float limit = vertical ? Math.max(0f, box.scrollHeight() - box.h()) : Math.max(0f, box.scrollWidth() - box.w());
            if (limit <= 0f) continue;
            float[] base = view.smoothScrolls().target(p);
            float x = base != null ? base[0] : state.getScrollX(p), y = base != null ? base[1] : state.getScrollY(p);
            float page = Math.max(portH * 0.875f, portH - 40f);
            float cur = vertical ? y : x;
            float next = switch (key) {
                case KeyCodes.PAGE_UP -> cur - page;
                case KeyCodes.PAGE_DOWN -> cur + page;
                case KeyCodes.SPACE -> shift ? cur - page : cur + page;
                case KeyCodes.HOME -> 0f;
                case KeyCodes.END -> limit;
                case KeyCodes.UP, KeyCodes.LEFT -> cur - ARROW_STEP;
                default -> cur + ARROW_STEP;
            };
            next = Math.clamp(next, 0f, limit);
            if (Math.abs(next - cur) <= 0.1f) continue;
            float limitX = Math.max(0f, box.scrollWidth() - box.w()), limitY = Math.max(0f, box.scrollHeight() - box.h());
            view.smoothScrolls().scrollTo(p, vertical ? x : next, vertical ? next : y, limitX, limitY);
            view.requestScrollReposition();
            return true;
        }
        return false;
    }

    /** スクロールバーの溝の押下（つまみの中心をその点へ）。使ったか。 */
    public boolean trackClick(SceneHit hit, double pixelX, double pixelY) {
        if (hit == null || !hit.isScrollbar()) return false;
        String part = hit.scrollbarPart();
        return (SB_V_TRACK.equals(part) || SB_H_TRACK.equals(part)) && drag(hit.node(), part, pixelX, pixelY);
    }

    /** @param scrollNode スクロールする節  @param part つかんでいる部品の接尾辞（{@code SB_*}）。軌道上の点につまみの中心が来るようにスクロールする */
    public boolean drag(HtmlNode scrollNode, String part, double pixelX, double pixelY) {
        if (scrollNode == null || part == null) return false;
        boolean vertical = part.equals(SB_V_THUMB) || part.equals(SB_V_TRACK);
        if (!vertical && !part.equals(SB_H_THUMB) && !part.equals(SB_H_TRACK)) return false;
        SceneLocation box = view.locate(scrollNode);
        double[] at = box == null ? null : PanelSpace.toLayout(view, scrollNode, pixelX, pixelY);
        if (at == null) return false;
        pixelX = at[0];
        pixelY = at[1];
        ScrollState state = view.scrollState();
        view.smoothScrolls().cancel(scrollNode); // つまんだら、前の減速の目標へは行かない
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
