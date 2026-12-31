package io.github.bulixengine.core.l4_paint.scene_building.scene_query;

import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.flow_placement.WritingModeConverter;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollTree;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 層に並ぶ行の問い（BX-381。編集のキャレット・当たり・選択の矩形）。レイアウトが組んだ行（{@link LineFragment}）を、描画と同じ原点と座標の写し方
 * （{@code SceneInlineBuilder#lines}）で文書の座標に置いて渡す。行を数え直したり、描いた文字列から位置を推し量ったりする読み手を作らない。
 * 状態を持たない静的な問い合わせ。
 */
public final class SceneLines {
    private SceneLines() { }

    /** 1 つの箱に続けて並ぶ行: 行内の中身だけの箱の行の全部か、ブロックの間に挟まった行の塊 1 つ（文書の順）。 */
    public static final class Block {
        /** 行を持つ箱の層。 */
        public final SceneLocation box;
        public final LineFragment[] lines;
        /** 最初の行に箱の {@code ::first-line} が掛かるか。 */
        public final boolean firstLine;
        /** 行の原点（箱の論理の座標）と、箱の子の原点（文書の座標。スクロールした分ずれる）。 */
        private final float x, y, originX, originY;

        private Block(SceneLocation box, LineFragment[] lines, boolean firstLine, float x, float y, float originX, float originY) {
            this.box = box;
            this.lines = lines;
            this.firstLine = firstLine;
            this.x = x;
            this.y = y;
            this.originX = originX;
            this.originY = originY;
        }

        /** 行を並べる内容の箱の、行内方向の大きさ。 */
        public float inlineSize() {
            SceneLayer l = box.layer();
            return WritingModes.isVertical(l.source().frag.space.writingMode) ? l.h - l.bT() - l.bB() - l.pT() - l.pB() : l.w - l.bL() - l.bR() - l.pL() - l.pR();
        }

        /** 文書の座標の矩形 {@code r} が、行を切り取るスクロールの窓に見えているか。{@code from} の子と同じ窓の中なら、隠れていても数える。 */
        public boolean shows(float[] r, SceneLocation from) {
            float[] p = port(box);
            return Arrays.equals(p, port(from)) || r[0] < p[0] + p[2] && r[0] + r[2] > p[0] && r[1] < p[1] + p[3] && r[1] + r[3] > p[1];
        }

        /** 文書の座標の矩形 {@code r} のうち、行を切り取るスクロールの窓に見えている分（見えなければ null）。 */
        public float[] visible(float[] r) {
            return common(r, port(box));
        }

        private static float[] port(SceneLocation b) {
            SceneLayer l = b.layer();
            return new float[] {ScrollTree.childPortX(l, b.x(), b.portX()), ScrollTree.childPortY(l, b.y(), b.portY()),
                    ScrollTree.childPortW(l, b.portW()), ScrollTree.childPortH(l, b.portH())};
        }

        /** 行 {@code line} の左上から {@code (dx, dy)}（論理の軸）にある大きさ {@code (w, h)} の矩形 {x, y, w, h}（文書の座標）。 */
        public float[] rect(LineFragment line, float dx, float dy, float w, float h) {
            LayoutFragment f = box.layer().source().frag;
            float[] r = WritingModeConverter.rect(f.space.writingMode, x + line.x() + dx, LayoutUnit.snap(y + line.y() + dy), w, h, f.width, f.height);
            r[0] += originX;
            r[1] += originY;
            return r;
        }

        /** 文書の座標の点の、行 {@code line} の左端からの行内方向の位置（{@link #rect} の逆）。 */
        public float inline(LineFragment line, float px, float py) {
            LayoutFragment f = box.layer().source().frag;
            return WritingModeConverter.logicalX(f.space.writingMode, px - originX, py - originY, 0, 0, f.width, f.height) - x - line.x();
        }
    }

    /** 2 つの矩形 {x, y, w, h} の重なり（無ければ null）。 */
    public static float[] common(float[] a, float[] b) {
        float x = Math.max(a[0], b[0]), y = Math.max(a[1], b[1]);
        float w = Math.min(a[0] + a[2], b[0] + b[2]) - x, h = Math.min(a[1] + a[3], b[1] + b[3]) - y;
        return w > 0 && h > 0 ? new float[] {x, y, w, h} : null;
    }

    /** 層 {@code box} 自身が持つ行の並び（文書の順。行を持たなければ空）。 */
    public static List<Block> of(SceneLocation box, PropertyTrees trees) {
        SceneLayer layer = box.layer();
        LayoutFragment f = layer.source().frag;
        if (f == null || f.lines == null && f.flow == null) return List.of();
        float ox = layer.isText() ? box.x() : trees.scroll.childOriginX(layer, box.x(), box.originX());
        float oy = layer.isText() ? box.y() : trees.scroll.childOriginY(layer, box.y(), box.originY());
        List<Block> out = new ArrayList<>(1);
        if (f.lines != null) out.add(new Block(box, f.lines, layer.source().box.firstLine() != null, f.insetLeft, f.insetTop, ox, oy));
        if (f.flow != null) {
            LayoutFragment first = layer.source().box.firstLine() != null ? f.flow.firstLines() : null;
            f.flow.forEach((child, x, y) -> {
                if (child.box == null && child.lines != null && child.lines.length > 0) {
                    out.add(new Block(box, child.lines, child == first, f.insetLeft + x, f.insetTop + y, ox, oy));
                }
            });
        }
        return out;
    }

    /** {@link #visit} が訪ねる先。矩形は全て文書の座標。 */
    public interface Visitor {
        /** 矩形 {@code (x0, y0)}〜{@code (x1, y1)} に収まる部分木に、求めるものがありうるか（無ければ下りない）。 */
        boolean near(float x0, float y0, float x1, float y1);

        /** 層 {@code at} に着いた。中の行と子へ下りるか。 */
        boolean enter(SceneLocation at);

        /** 行の並び 1 つ。 */
        void block(Block b);
    }

    /**
     * 層 {@code root} の部分木の行を文書の順に訪ねる。部分木の包含矩形が {@link Visitor#near} でない所へは下りないので、費用は求める所の近くに
     * ある量で決まり、文書の大きさに比例しない（組んでいないチャンクは、下りるときだけその場で組む）。
     */
    public static void visit(SceneLocation root, PropertyTrees trees, Visitor v) {
        if (!v.enter(root)) return;
        for (Block b : of(root, trees)) v.block(b);
        for (SceneLocation c : SceneQuery.children(root, trees, v)) {
            SceneLayer l = c.layer();
            if (l.displayNone()) continue;
            if (l.hasDynamicBounds() || l.children.unbuiltBelow
                    || v.near(c.x() + l.boundsMinX, c.y() + l.boundsMinY, c.x() + l.boundsMaxX, c.y() + l.boundsMaxY)) visit(c, trees, v);
        }
    }
}
