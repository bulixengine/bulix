package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.dom.element.ElementRole;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.layout.model.ScrollOffsets;

import java.util.ArrayList;
import java.util.List;

/**
 * スクロールの中身の保つ層（M9-2F。計画書 §3.5 の M9-2F）: スクロールしたコンテナの中身を層割り（{@link Layerization}）の 1 層にする候補。
 * 中身の層は中身の座標（スクロール量に依らない）の画素を窓の分だけ持ち、スクロールは層を重ねる位置を変えるだけ（固定されたクリップの中で中身が
 * 動く）。描画器は補間の層と同じ置き場・簿記（{@code RetainedLayers}・{@code LayerStore}）で持つ（以前は GPU の描画器だけが別の型で持った）。
 *
 * <p><b>候補</b>: 値で決める（シーンとスクロール量の写しだけ。描画器の覚えを読まない。一から描いた描画器も同じ層割りになる）。スクロール量が 0 で
 * ないコンテナのうち、中身を 1 つの節にまとめて描く順で続けて描けるもの（{@link #eligible}）。量が 0 のコンテナは層にしない（静止した絵は
 * 層を介さずに描く）。文書のスクロールとアンカーが追従するスクロールは対象外（描き直す範囲が全面）。</p>
 *
 * <p><b>別々に扱うもの</b>: コンテナの切り取りは中身の層を重ねるときに掛ける（中身の節の錨のクリップ）。スクロールバーはコンテナの錨の下で
 * 段に描く（中身と一緒に動かない）。sticky・アンカーに従う箱・最上位の層へ出る箱（{@code hasDynamicBounds}・{@code LAYER_HOIST}）を中身に持つ
 * コンテナ、包含ブロックが外にある流れの外の箱を通すコンテナ（{@code passesOof}）、背景を読む効果と混ぜる要素を中身に持つコンテナは層にしない
 * （中身と一緒に動かない・層の中で下の絵を読めない）。</p>
 */
public final class ScrollLayering {
    private ScrollLayering() {
    }

    /**
     * スクロール量の写し {@code offsets} のうち 0 でない量を持ち、中身を層にできるコンテナの層（節の鍵の昇順）。アンカーが追従する箱のある
     * シーンでは空。費用は 0 でない量を持つ節の数に比例する。
     */
    public static List<SceneLayer> scrolled(DisplayScene scene, ScrollOffsets offsets) {
        if (scene == null || scene.root == null || offsets == null || offsets.size() == 0 || scene.hasAnchoredDescendants()) return List.of();
        List<SceneLayer> out = null;
        for (int i = 0, n = offsets.size(); i < n; i++) {
            HtmlNode node = offsets.node(i);
            if (node == null || (offsets.getScrollX(node) == 0f && offsets.getScrollY(node) == 0f)) continue;
            SceneLayer l = scene.layerByNodeId(node.nodeId());
            if (!eligible(l)) continue;
            if (out == null) out = new ArrayList<>(2);
            if (!out.contains(l)) out.add(l);
        }
        if (out == null) return List.of();
        out.sort((a, b) -> Integer.compare(MotionFrame.keyOf(a), MotionFrame.keyOf(b)));
        return out;
    }

    /**
     * コンテナ {@code c} の中身を層にできるか（値で決める）: 両方向を切るスクロールコンテナ（文書のスクロールでない・匿名でない・大きさがある・
     * 補間の鍵がある）で、中身が描く順で続けて描かれ（{@link #together}）、中身と一緒に動かない子孫（sticky・アンカーに従う箱・最上位の層へ
     * 出る箱・包含ブロックが外にある流れの外の箱）と、層の中で下の絵を読む子孫（背景のフィルター・混ぜる要素）を持たない。
     */
    public static boolean eligible(SceneLayer c) {
        if (c == null || !c.isScrollContainer() || c.anonymous() || c.w <= 0f || c.h <= 0f || c.follow != null) return false;
        ElementRole role = c.def.role();
        if (role == ElementRole.DOCUMENT || role == ElementRole.HTML || role == ElementRole.BODY) return false;
        if (!c.clipsDescendants() || c.passesOof() || MotionFrame.keyOf(c) == 0) return false;
        SceneChildren k = c.children;
        if ((k.propagatedLayers & SceneLayer.LAYER_HOIST) != 0 || k.hasDynamicBounds || k.backdropBelow || k.propagatesBlend) return false;
        return together(c);
    }

    /**
     * コンテナ {@code c} の中身が、コンテナの子を描く段の中で続けて描かれるか（重ねの文脈なら最上位の層へ出る子が無い、位置指定・float・原子的
     * インラインなら重ねの文脈の段へ出る子が無い、ブロックなら子がブロックの段だけ）。走査器が中身を 1 つの節にまとめる判定と同じ値。
     */
    public static boolean together(SceneLayer c) {
        int kids = c.children.propagatedLayers;
        final int scMask = SceneLayer.LAYER_NEG | SceneLayer.LAYER_POS0 | SceneLayer.LAYER_POSZ | SceneLayer.LAYER_HOIST;
        return switch (c.stackingKind) {
            case STACKING -> (kids & SceneLayer.LAYER_HOIST) == 0;
            case POSITIONED, FLOAT, ATOMIC -> (kids & scMask) == 0;
            case BLOCK -> (kids & ~SceneLayer.LAYER_BLOCK) == 0;
            default -> false;
        };
    }

    /** 中身の層の鍵（コンテナの補間の鍵 {@code containerKey} の符号を返したもの。補間の層の鍵は正なので重ならない）。 */
    public static int contentKey(int containerKey) {
        return -containerKey;
    }
}
