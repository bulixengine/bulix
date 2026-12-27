package io.github.bulixengine.core.paint.scene;

import io.github.bulixengine.core.box.BoxNode;
import io.github.bulixengine.core.layout.fragment.LayoutFragment;
import io.github.bulixengine.core.layout.fragment.PlacedFragment;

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
    BoxNode intoList(BoxNode b, LayoutFragment f, SceneInlineBuilder.Frame frame, List<SceneInlineBuilder.Child> children, PrevLayers kidsIdx,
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
        oofs.into(children, router);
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
     * 行の中のインラインの箱が主として置く層（{@link OofRouter#throughInlines}。M9-2C）を、その箱の下書き（{@code in}）の子の並びへ差し込み、
     * {@code hosted} から除く。塊の並び（{@link InlineDrafts#cover}）は塊の中の箱の分だけを置く。位置は並びの座標（親の border-box の {@code (ox, oy)}）
     * から（インラインの箱は座標の原点でない）。中身が流れの外の箱だけで行の無い箱の下書きは、ここで作る。
     */
    void intoInlines(Map<BoxNode, List<OofRoute>> hosted, InlineDrafts in, PrevLayers kidsIdx, float ox, float oy) {
        if (hosted == null || hosted.isEmpty()) return;
        for (BoxNode box : in.inlines(hosted.keySet())) {
            List<OofRoute> routes = hosted.remove(box);
            SceneInlineBuilder.Draft d = routes != null ? in.of(box) : null;
            if (d == null) continue;
            OofOrder oofs = new OofOrder(SceneNodes.flowOrder(box, latest.of(box)), routes.size(), true);
            for (OofRoute r : routes) {
                if (r.isPlaced()) continue;
                r.markPlaced();
                float x = r.x - ox, y = r.y - oy;
                oofs.add(r.next != null ? r.next.box : null, build(r.placed, x, y, kidsIdx, false, false, r.base), x, y);
            }
            oofs.into(d.children, router);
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
        return new SceneLayer(placed.x, placed.y, placed.w, placed.h,
                placed.transform, placed.clip, placed.corners, placed.effects, sticky,
                placed.ops(), placed.children, placed.box, placed.frag, placed.node, placed.style, placed.display,
                placed.bT, placed.bR, placed.bB, placed.bL, placed.pT, placed.pR, placed.pB, placed.pL,
                nmT, nmR, nmB, nmL, placed.collapsedBorders, placed.tableBorders, placed.scrollWidth, placed.scrollHeight, placed.lineHeight, placed.reach,
                null, follow, placed.stackingKind, placed.zIndex,
                placed.flags, placed.propagatedLayers, placed.routes, null);
    }
}
