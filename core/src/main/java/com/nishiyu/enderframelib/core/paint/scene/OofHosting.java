package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.layout.fragment.LayoutFragment;
import com.nishiyu.enderframelib.core.layout.fragment.LayoutSession;
import com.nishiyu.enderframelib.core.layout.fragment.PlacedFragment;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 流れの外の層を組んで子の並びへ置く（{@link SceneEmitter} の部品。M9-2C で切り出した）: 包含ブロックが自分で置く層、道の上の層が主として置く層
 * （{@link OofRouter}）、行の中のインラインの箱が主として置く層。並びの中の位置は文書の順（{@link OofOrder}）。記憶は持たない。
 */
final class OofHosting {
    private final SceneEmitter emitter;
    private final OofRouter router;
    private final LatestBoxes latest;

    OofHosting(SceneEmitter emitter, OofRouter router, LatestBoxes latest) {
        this.emitter = emitter;
        this.router = router;
        this.latest = latest;
    }

    /**
     * 行を持つ箱 {@code b}（断片 {@code f}・論理の枠 {@code frame}）の下書きの子の並び {@code d} へ、自分が置く層と主として置く層を差し込む。
     * 描画される {@code <legend>} の箱を返す（無ければ null）。
     */
    BoxNode intoDraft(BoxNode b, LayoutFragment f, SceneInlineBuilder.Frame frame, SceneInlineBuilder.Draft d, PrevLayers kidsIdx,
                      boolean flexGrid, boolean blocksFloat) {
        OofRoute[] hosted = router.hosted();
        if (f.oof == null && hosted == null) return null;
        BoxNode legend = null;
        OofOrder oofs = new OofOrder(SceneNodes.flowOrder(b, latest.of(b)), count(f, hosted), true);
        for (int i = 0, n = f.oof != null ? f.oof.length : 0; i < n; i++) {
            if (router.routedAway(i)) continue; // 道の上の層が置いた
            PlacedFragment p = f.oof[i];
            float[] r = frame.rect(p.x(), p.y(), p.frag().width, p.frag().height);
            SceneLayer placed = build(p, r[0], r[1], kidsIdx, flexGrid, blocksFloat, null);
            if (SceneNodes.renderedLegend(b, p)) legend = placed.box;
            oofs.add(p.via(), placed, r[0], r[1]);
        }
        for (OofRoute r : hosted != null ? hosted : OofRoute.NONE) { // 包含ブロックが通した流れの外の層（M9-2 ①）
            if (r.isPlaced()) continue; // 分割された主の先の断片が置いた
            oofs.add(r.next.box, host(r, kidsIdx, flexGrid, blocksFloat), r.x, r.y);
        }
        oofs.into(d.children, router);
        return legend;
    }

    /**
     * 流れの子のチャンクの並び {@code entries}（箱 {@code f.box} の子）へ、自分が置く層と主として置く層を差し込む。描画される {@code <legend>} の箱を
     * 返す（無ければ null）。
     */
    BoxNode intoChunks(LayoutFragment f, ArrayList<SceneEmitter.ChunkEntry> entries, PrevLayers kidsIdx, boolean flexGrid, boolean blocksFloat) {
        OofRoute[] hosted = router.hosted();
        if (f.oof == null && hosted == null) return null;
        latest.expandSubtree(f.box); // 流れの外の断片は部分木のどこの箱でも指し得る（窓の外の行の子孫も）
        BoxNode legend = null;
        OofOrder oofs = new OofOrder(SceneNodes.flowOrder(f.box, latest.of(f.box)), count(f, hosted), false);
        for (int i = 0, n = f.oof != null ? f.oof.length : 0; i < n; i++) {
            if (router.routedAway(i)) continue; // 道の上の層が置いた
            PlacedFragment p = f.oof[i];
            SceneLayer placed = build(p, p.x(), p.y(), kidsIdx, flexGrid, blocksFloat, null);
            if (SceneNodes.renderedLegend(f.box, p)) legend = placed.box;
            oofs.add(p.via(), placed, placed.x, placed.y);
        }
        for (OofRoute r : hosted != null ? hosted : OofRoute.NONE) { // 包含ブロックが通した流れの外の層（M9-2 ①）
            if (r.isPlaced()) continue; // 分割された主の先の断片が置いた
            SceneLayer placed = host(r, kidsIdx, flexGrid, blocksFloat);
            oofs.add(r.next.box, placed, placed.x, placed.y);
        }
        oofs.intoChunks(entries, router);
        return legend;
    }

    /**
     * 行の中のインラインの箱が主として置く層（{@link OofRouter#inlineHosted}。M9-2C）を、その箱の下書き（{@code drafts} が箱から引く）の子の並びへ
     * 差し込む。位置は行を持つ箱の座標のまま（インラインの箱は座標の原点でない）。中身が流れの外の箱だけで行の無い箱は、行を持つ箱
     * {@code owner}（最新の箱 {@code latestOwner}・下書き {@code ownerDraft}）からの道の下書きをここで作る。
     */
    void intoInlines(List<OofRoute> routes, Map<BoxNode, SceneInlineBuilder.Draft> drafts, Map<BoxNode, SceneInlineBuilder.Draft> more,
                     PrevLayers kidsIdx, BoxNode owner, BoxNode latestOwner, SceneInlineBuilder.Draft ownerDraft, float cbw, LayoutSession session) {
        if (routes == null) return;
        for (int i = 0, n = routes.size(); i < n; i++) {
            OofRoute first = routes.get(i);
            if (first == null) continue;
            BoxNode box = first.host;
            SceneInlineBuilder.Draft dd = drafts.get(box);
            if (dd == null && more != null) dd = more.get(box);
            if (dd == null) dd = SceneInlineBuilder.ancestors(owner, latestOwner, box, ownerDraft, drafts, cbw, true, session);
            if (dd == null) continue;
            OofOrder oofs = null;
            for (int j = i; j < n; j++) {
                OofRoute r = routes.get(j);
                if (r == null || r.host != box) continue;
                routes.set(j, null);
                if (r.isPlaced()) continue;
                if (oofs == null) oofs = new OofOrder(SceneNodes.flowOrder(box, latest.of(box)), n - i, true);
                oofs.add(r.next != null ? r.next.box : null, host(r, kidsIdx, false, false), r.x, r.y);
            }
            if (oofs != null) oofs.into(dd.children, router);
        }
    }

    private static int count(LayoutFragment f, OofRoute[] hosted) {
        return (f.oof != null ? f.oof.length : 0) + (hosted != null ? hosted.length : 0);
    }

    /** 主として通す列の項 {@code r} の流れの外の層を置く（位置は受けた項の値。間の層が動くなら位置の基準 {@link OofRoute#base} から）。 */
    private SceneLayer host(OofRoute r, PrevLayers kidsIdx, boolean flexGrid, boolean blocksFloat) {
        r.markPlaced();
        return build(r.placed, r.x, r.y, kidsIdx, flexGrid, blocksFloat, r.base);
    }

    /**
     * 流れの外の断片 {@code p} の層（{@code (x, y)} は親の border-box の左上からの物理の位置。{@code base} は位置の基準。無ければ null）。
     */
    private SceneLayer build(PlacedFragment p, float x, float y, PrevLayers kidsIdx, boolean flexGrid, boolean blocksFloat, OofBase base) {
        BoxNode cb = p.frag().box;
        boolean tries = (cb != null && cb.style.rare.positionTryFallbacks != null && !cb.style.rare.positionTryFallbacks.isNone()) || p.follow() != null;
        SceneLayer placed = emitter.buildBlock(p.frag(), x, y, tries ? null : kidsIdx, flexGrid, blocksFloat, false,
                Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY);
        float[] m = p.margins();
        AnchorScroll follow = AnchorScroll.of(p.follow(), base); // 論理の追従の入力を物理の枠へ（M8-8 ⑤）
        if (m == null && follow == null) return placed;
        float nmT = m != null ? m[0] : placed.mT, nmR = m != null ? m[1] : placed.mR;
        float nmB = m != null ? m[2] : placed.mB, nmL = m != null ? m[3] : placed.mL;
        StickyConstraint sticky = StickyConstraint.of(placed.style.typed(), nmT, nmR, nmB, nmL);
        return new SceneLayer(placed.nodeId, placed.x, placed.y, placed.w, placed.h,
                placed.transform, placed.clip, placed.corners, placed.effects, sticky,
                placed.ops(), placed.children, placed.box, placed.frag, placed.node, placed.style, placed.display,
                placed.bT, placed.bR, placed.bB, placed.bL, placed.pT, placed.pR, placed.pB, placed.pL,
                nmT, nmR, nmB, nmL, placed.collapsedBorders, placed.tableBorders, placed.scrollWidth, placed.scrollHeight, placed.lineHeight, placed.reach,
                placed.firstLine, placed.firstLineBgRect, null, follow, placed.stackingKind, placed.zIndex,
                placed.flags, placed.propagatedLayers, placed.routes, null);
    }
}
