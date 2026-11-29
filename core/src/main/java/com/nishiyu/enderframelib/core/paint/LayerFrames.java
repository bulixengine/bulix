package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.model.ClipShape;
import com.nishiyu.enderframelib.core.paint.model.FilterOp;
import com.nishiyu.enderframelib.core.paint.scene.LayerEffects;
import com.nishiyu.enderframelib.core.paint.scene.PlacedLayer;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * 描き直す範囲（{@link SceneDamage}）の部品: 前後の層の写し方（子孫の位置・変形・効果・切り抜き・重なり）が同じかの比較と、両方向を切る
 * コンテナが子孫へ渡す窓（M3b-4.29。窓の外のチャンクは対にしない）。どれも値だけで決まる関数で、状態を持たない。
 */
final class LayerFrames {
    private LayerFrames() { }

    /**
     * 子孫の写し方（位置・変形・効果・切り抜き・重なり）が同じか。大きさ・枠・余白は、それで子孫を切る・写す箱（はみ出しを切る・
     * スクロールする・変形・効果・切り抜きを持つ）でだけ比べる（それ以外の箱の大きさの違いは自分の描画命令に現れる）。
     */
    static boolean sameFrame(PlacedLayer a, PlacedLayer b) {
        SceneLayer la = a.layer, lb = b.layer;
        if (a.x != b.x || a.y != b.y) return false; // 動いた（祖先の移動・sticky）
        if (la == lb) return true;
        boolean sizeMatters = framesChildren(la) || framesChildren(lb);
        // スクロールできる範囲（scrollWidth・scrollHeight）は子孫の写し方を変えない（スクロール量は別に比べる）。変わると描き直すのは
        // スクロールバーだけなので、枠ではなく溝の帯を足す（{@link SceneDamage}。M3b-4.29。以前は中身が伸びるたびにコンテナを丸ごと描き直した）
        if (sizeMatters && (la.w != lb.w || la.h != lb.h
                || la.bT != lb.bT || la.bR != lb.bR || la.bB != lb.bB || la.bL != lb.bL
                || la.pT != lb.pT || la.pR != lb.pR || la.pB != lb.pB || la.pL != lb.pL)) return false;
        return la.flags == lb.flags && la.stackingKind == lb.stackingKind && la.zIndex == lb.zIndex
                && Objects.equals(la.transform, lb.transform) && sameEffects(la.effects, lb.effects) && sameClip(la.clip, lb.clip)
                && Objects.equals(la.sticky, lb.sticky) && la.follow == lb.follow;
    }

    /** 大きさ・枠・余白で子孫を切る・写す箱か。 */
    static boolean framesChildren(SceneLayer l) {
        return l.clipsX() || l.clipsY() || l.isScrollContainer() || l.transform != null || l.effects != null || l.clip != null
                || l.sticky != null || l.isCollapsedTable();
    }

    static boolean sameEffects(LayerEffects x, LayerEffects y) {
        if (x == y) return true;
        if (x == null || y == null) return false;
        return x.opacity() == y.opacity() && x.animatesOpacity() == y.animatesOpacity() && x.blendMode() == y.blendMode()
                && x.isolate() == y.isolate() && x.masked() == y.masked() && x.luminanceMask() == y.luminanceMask()
                && sameFilters(x.filters(), y.filters()) && sameFilters(x.backdropFilters(), y.backdropFilters())
                && sameClip(x.backdropShape(), y.backdropShape());
    }

    static boolean sameFilters(List<FilterOp> x, List<FilterOp> y) {
        if (x.size() != y.size()) return false;
        for (int i = 0; i < x.size(); i++) {
            FilterOp p = x.get(i), q = y.get(i);
            if (p.kind() != q.kind() || p.amount() != q.amount() || p.dx() != q.dx() || p.dy() != q.dy() || p.color() != q.color()
                    || !Arrays.equals(p.matrix(), q.matrix())) return false;
        }
        return true;
    }

    static boolean sameClip(ClipShape x, ClipShape y) {
        if (x == y) return true;
        return x != null && y != null && x.kind() == y.kind() && x.evenOdd() == y.evenOdd() && Arrays.equals(x.data(), y.data());
    }

    /**
     * 箱 {@code b} の子へ渡す窓: 祖先の窓 {@code window} に、{@code b} が両方向を切るなら自分のパディングの箱を重ねたもの（中の子は箱の外に塗らない）。
     * 子孫を枠の外へ出す層（{@code LAYER_HOIST}。包含ブロックが外の絶対配置・固定配置）を持つなら祖先の窓のまま。
     */
    static float[] windowFor(PlacedLayer b, float[] window) {
        SceneLayer l = b.layer;
        if (!(l.clipsX() && l.clipsY()) || (l.propagatedLayers & SceneLayer.LAYER_HOIST) != 0) return window;
        float x0 = b.x + l.bL - SceneDamage.PAD, y0 = b.y + l.bT - SceneDamage.PAD, x1 = b.x + l.w - l.bR + SceneDamage.PAD, y1 = b.y + l.h - l.bB + SceneDamage.PAD;
        if (window != null) {
            x0 = Math.max(x0, window[0]);
            y0 = Math.max(y0, window[1]);
            x1 = Math.min(x1, window[2]);
            y1 = Math.min(y1, window[3]);
        }
        return new float[]{x0, y0, x1, y1};
    }

    /** 子 {@code c} の下へ渡す窓（変形・フィルター・補間・sticky・アンカー追従の下は、組む座標が塗る位置を表さないので窓を外す。走査器と同じ規則）。 */
    static float[] windowOfChild(SceneLayer c, float[] window) {
        if (window == null) return null;
        if (c.transform != null || (c.effects != null && !c.effects.filters().isEmpty()) || c.animates() || c.sticky != null || c.follow != null) {
            return null;
        }
        return window;
    }
}
