package io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.BorderStyle;
import io.github.bulixengine.core.l2_document.css.keyword_types.Visibility;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.table_layout.TableBorderBand;
import io.github.bulixengine.core.l3_layout.table_layout.TableBorderPaint;
import io.github.bulixengine.core.l3_layout.flow_placement.WritingModeConverter;

import java.util.Arrays;

/**
 * 枠線を重ねる表の描く形（BX-310 ④）: レイアウトの行の帯と線の位置（{@link TableBorderPaint}）に、勝った枠線を持つ箱の今のスタイルから読んだ色と
 * 線種を合わせたもの。不変。表の層が持ち（{@code SceneLayer#tableBorders}）、子のブロックの段の後に描く（{@code WalkSupport#tableBorderOps}）。
 *
 * <p>色と線種は帯ごとに詰めた配列（決定 O・P）で、前の形と同じ帯（{@link TableBorderBand} が同じ実体）の分は使い回す（BX-355）。片（辺の線の
 * 中心に沿った全幅の矩形）は描く帯の分だけを描くときに作り、物理の枠へ写す。描き直す範囲は、見た目の違う帯だけ（{@link #forEachChange}）。</p>
 */
public final class CollapsedBorders {
    /** 帯の辺ごとの色と線種（{@link BorderStyle} の序数 + 1。描かない辺は 0）。番号は {@link TableBorderBand#h}・{@link TableBorderBand#v}。 */
    private record Look(TableBorderBand band, int[] colors, byte[] styles) {
        /** 同じ画素を描くか（位置を除く）。 */
        boolean same(Look o) {
            return this == o || band.sameEdges(o.band) && Arrays.equals(styles, o.styles) && Arrays.equals(colors, o.colors);
        }
    }

    /** 片の受け手: 物理の矩形（表の border-box から）・線種・色・濃淡の向き（0 = 上・1 = 右・2 = 下・3 = 左）。 */
    public interface PieceVisitor {
        void piece(float x, float y, float w, float h, BorderStyle style, int color, int side);
    }

    /** 矩形の受け手（表の border-box からの {@code (x0, y0)}〜{@code (x1, y1)}）。 */
    public interface RectVisitor {
        void rect(float x0, float y0, float x1, float y1);
    }

    private final TableBorderPaint paint;
    private final Look[] looks;
    /** 帯 b を包む物理の矩形 {x, y, w, h}（描く辺の無い帯は幅 0）。 */
    private final float[] bounds;
    /** 表の書字方向と論理の大きさ、内容ボックスの原点。 */
    private final int wm;
    private final float inline, block, insetLeft, insetTop;

    private CollapsedBorders(TableBorderPaint paint, Look[] looks, LayoutFragment f) {
        this.paint = paint;
        this.looks = looks;
        this.wm = f.space.writingMode;
        this.inline = f.width;
        this.block = f.height;
        this.insetLeft = f.insetLeft;
        this.insetTop = f.insetTop;
        this.bounds = new float[looks.length * 4];
        for (int b = 0; b < looks.length; b++) bound(b);
    }

    /** 表の断片 {@code f} と最新の表の箱 {@code latest} の描く形（辺が無ければ null）。{@code prior} は同じ表の前の形（無ければ null）。 */
    public static CollapsedBorders of(LayoutFragment f, BoxNode latest, CollapsedBorders prior) {
        TableBorderPaint p = TableBorderPaint.of(f, latest, prior != null ? prior.paint : null);
        if (p == null) return null;
        int[] sides = physicalSides(f.space.writingMode);
        Look[] looks = new Look[p.bandCount()];
        int next = 0; // 帯はほぼ前と同じ順に並ぶ
        for (int b = 0; b < looks.length; b++) {
            TableBorderBand band = p.band(b);
            Look was = null;
            for (int k = 0, n = prior == null ? 0 : prior.looks.length; k < n && was == null; k++) {
                int i = (next + k) % n;
                if (prior.looks[i].band != band) continue;
                was = prior.looks[i];
                next = i + 1;
            }
            looks[b] = was != null && prior.wm == f.space.writingMode ? was : look(band, sides);
        }
        return new CollapsedBorders(p, looks, f);
    }

    private static Look look(TableBorderBand band, int[] sides) {
        int n = band.edges();
        int[] colors = new int[n];
        byte[] styles = new byte[n];
        for (int e = 0; e < n; e++) {
            BorderStyle bs = band.style(e);
            if (bs == null || band.width(e) <= 0) continue;
            Style owner = band.owner(e);
            if (owner.inherited.visibility != Visibility.VISIBLE) continue; // 見えない箱の枠線は描かない（幅は持つ）
            BorderStyle drawn = bs == BorderStyle.INSET ? BorderStyle.RIDGE : bs == BorderStyle.OUTSET ? BorderStyle.GROOVE : bs; // §17.6.2
            styles[e] = (byte) (drawn.ordinal() + 1);
            colors[e] = owner.borderColor(sides[band.side(e)], owner.inheritedPaint.color);
        }
        return new Look(band, colors, styles);
    }

    /** 論理の辺ごとの物理の辺（{@link WritingModeConverter#physicalEdges} と同じ写し）。 */
    private static int[] physicalSides(int wm) {
        float[] at = WritingModeConverter.physicalEdges(wm, 1, 2, 3, 4);
        int[] out = new int[4];
        for (int i = 0; i < 4; i++) out[(int) at[i] - 1] = i;
        return out;
    }

    public int bandCount() { return looks.length; }

    /** 帯 b を包む矩形の値 {@code i}（0 = x・1 = y・2 = w・3 = h）。 */
    public float bound(int b, int i) { return bounds[b * 4 + i]; }

    /** 帯 {@code b} の片を描く順に訪ねる（行ごとに上の横の辺、その行の縦の辺。最後の帯は下の端の横の辺まで）。 */
    public void forEachPiece(int b, PieceVisitor v) {
        TableBorderBand g = looks[b].band;
        int[] sides = physicalSides(wm);
        int rows = g.rows(), cols = g.cols(), end = b == looks.length - 1 ? rows : rows - 1;
        for (int r = 0; r <= end; r++) {
            float y = paint.row(b, r);
            for (int c = 0; c < cols; c++) { // 横の辺: 交わる縦の辺の太い方の半分まで両端を伸ばす
                int e = g.h(r, c);
                if (looks[b].styles[e] == 0) continue;
                boolean ltr = paint.column(c) <= paint.column(c + 1);
                float lo = paint.column(ltr ? c : c + 1) - joint(b, r, ltr ? c : c + 1) / 2;
                float hi = paint.column(ltr ? c + 1 : c) + joint(b, r, ltr ? c + 1 : c) / 2;
                piece(v, b, e, sides, lo, y - g.width(e) / 2, hi - lo, g.width(e));
            }
            if (r == rows) break;
            for (int c = 0; c <= cols; c++) { // 縦の辺
                int e = g.v(r, c);
                if (looks[b].styles[e] != 0) piece(v, b, e, sides, paint.column(c) - g.width(e) / 2, y, g.width(e), paint.row(b, r + 1) - y);
            }
        }
    }

    private void piece(PieceVisitor v, int b, int e, int[] sides, float x, float y, float w, float h) {
        float[] p = WritingModeConverter.rect(wm, insetLeft + x, insetTop + y, w, h, inline, block);
        v.piece(p[0], p[1], p[2], p[3], BorderStyle.values()[looks[b].styles[e] - 1], looks[b].colors[e], sides[looks[b].band.side(e)]);
    }

    /** 帯 {@code b} の行の線 {@code r} と列の線 {@code c} で交わる縦の辺の太い方の幅。 */
    private float joint(int b, int r, int c) {
        TableBorderBand g = looks[b].band;
        float w = r < g.rows() ? g.width(g.v(r, c)) : 0;
        if (r > 0) return Math.max(w, g.width(g.v(r - 1, c)));
        if (b == 0) return w;
        TableBorderBand up = looks[b - 1].band;
        return Math.max(w, up.width(up.v(up.rows() - 1, c)));
    }

    /** 帯 {@code b} を包む矩形: 線の範囲を、帯の辺の太さの最大の半分だけ広げたもの（辺の片は線の中心から半分ずつ出る）。 */
    private void bound(int b) {
        TableBorderBand g = looks[b].band;
        float pad = 0;
        for (int e = 0, n = g.edges(); e < n; e++) pad = Math.max(pad, g.width(e));
        if (b > 0) for (int c = 0; c <= g.cols(); c++) pad = Math.max(pad, joint(b, 0, c));
        if (pad == 0) return;
        float x0 = Float.POSITIVE_INFINITY, x1 = Float.NEGATIVE_INFINITY;
        for (int c = 0; c <= g.cols(); c++) {
            x0 = Math.min(x0, paint.column(c));
            x1 = Math.max(x1, paint.column(c));
        }
        float y0 = paint.row(b, 0), y1 = paint.row(b, g.rows());
        float[] p = WritingModeConverter.rect(wm, insetLeft + x0 - pad / 2, insetTop + y0 - pad / 2, x1 - x0 + pad, y1 - y0 + pad, inline, block);
        System.arraycopy(p, 0, bounds, b * 4, 4);
    }

    /**
     * 前の形 {@code a} と今の形 {@code b}（どちらも null 可。層の位置と大きさは同じ）で見た目の違う帯の矩形を訪ねる。帯の並びか列の線が
     * 違えば両方の全体。
     */
    public static void forEachChange(CollapsedBorders a, CollapsedBorders b, RectVisitor v) {
        if (a == b) return;
        if (a == null || b == null || a.looks.length != b.looks.length || a.insetLeft != b.insetLeft || a.insetTop != b.insetTop || a.wm != b.wm
                || !a.paint.sameColumns(b.paint)) {
            if (a != null) for (int i = 0; i < a.looks.length; i++) a.rect(i, v);
            if (b != null) for (int i = 0; i < b.looks.length; i++) b.rect(i, v);
            return;
        }
        boolean above = false; // 上の帯が違えば、交わる縦の辺が替わるので上の端の横の辺も違いうる
        for (int i = 0; i < b.looks.length; i++) {
            boolean differs = !a.looks[i].same(b.looks[i]) || !a.paint.sameRows(i, b.paint);
            if (differs || above) {
                a.rect(i, v);
                b.rect(i, v);
            }
            above = differs;
        }
    }

    private void rect(int b, RectVisitor v) {
        if (bounds[b * 4 + 2] > 0) v.rect(bounds[b * 4], bounds[b * 4 + 1], bounds[b * 4] + bounds[b * 4 + 2], bounds[b * 4 + 1] + bounds[b * 4 + 3]);
    }
}
