package io.github.bulixengine.core.l4_paint.box_painting;

import io.github.bulixengine.core.l4_paint.box_painting.border_and_background.BoxDecorations;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.BoxPaint;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipRect;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.Corners;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.PaintKeys;
import io.github.bulixengine.core.l4_paint.paint_item.PaintParts;
import io.github.bulixengine.core.l4_paint.paint_item.RenderMeta;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChildren;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;

import io.github.bulixengine.core.l4_paint.box_painting.BoxDecorationPainter.BorderSpec;

import java.util.List;

import static io.github.bulixengine.core.l4_paint.box_painting.PaintSupport.addElement;

/**
 * 表の行・行グループの背景をセルの中だけに描く（BX-310 ④。CSS 2.2 §17.5.1: 行と行グループの背景は、その中のセルの箱の下に見える。
 * 分離した枠線の表のセルの間隔には描かず、{@code empty-cells: hide} の空のセル〈{@link BoxPaint#isEmptyCellHidden}〉は行・行グループの
 * 背景も透かして表の背景を見せる）。背景の画像の位置の基準は行・行グループの箱のまま、塗る範囲をセルの枠線の箱で切る（Blink・Gecko と同じ）。
 * 以前は行の箱いっぱいに塗り、間隔と隠した空のセルの下にも行の背景が出ていた（WPT CSS2/tables/table-backgrounds-bs-row-001 ほか）。
 */
final class TablePartBackground {
    private TablePartBackground() { }

    /**
     * 背景を塗るセルの矩形（箱の border-box 基準の x, y, w, h の並び）。行・行グループでなければ、またはセルが箱を隙間なく覆い隠す空のセルも
     * 無ければ null（箱いっぱいに描く。枠線を重ねる表と間隔 0 の表）。
     */
    static float[] cells(BoxPaint box) {
        // 表の中の行・行グループの箱（整形の種類。位置指定・float で block になった table-row などは普通の箱）
        BoxKind kind = box.box.kind;
        if (kind != BoxKind.TABLE_ROW && kind != BoxKind.TABLE_ROW_GROUP) return null;
        Cells c = new Cells();
        if (kind == BoxKind.TABLE_ROW) c.row(box.children, 0, 0);
        else forEach(box.children, 0, 0, (row, x, y) -> c.row(row.children, x, y));
        if (!c.hidden) {
            float area = 0;
            for (int i = 0; i < c.n; i += 4) area += c.out[i + 2] * c.out[i + 3];
            if (Math.abs(area - box.w * box.h) < 0.5f) return null; // セルが箱を隙間なく覆う
        }
        return java.util.Arrays.copyOf(c.out, c.n);
    }

    /** 見えるセルの矩形を集める作業域（隠した空のセルがあったか）。 */
    private static final class Cells {
        float[] out = new float[16];
        int n;
        boolean hidden;

        /** 行（箱の基準で {@code (ox, oy)}）の子 {@code cells} のうちのセル。 */
        void row(SceneChildren cells, float ox, float oy) {
            forEach(cells, ox, oy, (cell, x, y) -> {
                if (cell.source().box.kind != BoxKind.TABLE_CELL || cell.displayNone()) return;
                if (cell.source().isEmptyCellHidden()) {
                    hidden = true;
                    return;
                }
                if (n + 4 > out.length) out = java.util.Arrays.copyOf(out, out.length * 2);
                out[n++] = x;
                out[n++] = y;
                out[n++] = cell.w;
                out[n++] = cell.h;
            });
        }
    }

    private interface Visitor {
        void visit(SceneLayer l, float x, float y);
    }

    private static void forEach(SceneChildren kids, float ox, float oy, Visitor v) {
        for (int k = 0; k < kids.chunks.length; k++) {
            for (SceneLayer l : kids.chunks[k].layers) v.visit(l, ox + kids.chunkX[k] + l.x, oy + kids.chunkY[k] + l.y);
        }
    }

    /**
     * 行・行グループの背景をセルの矩形 {@code cells}（{@link #cells}）ごとに描く: 色はセルごとの矩形、画像は箱を基準に並べてセルで切る。箱いっぱいの
     * 背景の部品は当たり判定と状態の受け口として色を塗らずに残す。行・行グループは枠線と影を持たない（分離した表は枠線を描かない）。
     */
    static void draw(BoxDecorationPainter decor, OpList elements, BoxPaint box, String id, int color, int bgColor, ClipRect clip, Corners radii,
                     BorderSpec border, float fontHVal, float ox, float oy, ItemProps partsEvents, ItemProps passiveEvents, RenderMeta baseMeta,
                     int transDur, AnimationSpec colorBgAnim, float[] cells) {
        PaintBounds b = decor.bounds;
        float bx = b.x(box), by = b.y(box);
        addElement(elements, ElementType.RECT, bx, by, b.w(box), b.h(box), "", color, 0x00000000, partsEvents, 0, 1f, 0, 0, 1f, 1f, 0, transDur,
                colorBgAnim, baseMeta, PaintSupport.partKey(box, PaintKeys.PART_BG));
        List<BoxDecorations.BackgroundLayer> layers = BoxDecorations.layersView(box.style, decor.devicePixelRatio());
        for (int i = 0, n = cells.length / 4; i < n; i++) {
            BoxDecorations.Rect r = new BoxDecorations.Rect(bx + cells[i * 4], by + cells[i * 4 + 1], cells[i * 4 + 2], cells[i * 4 + 3]);
            ClipRect cellClip = PaintSupport.intersectClip(elements, clip, r, null, PaintSupport.partKey(box, PaintKeys.PART_NODE));
            RenderMeta meta = new RenderMeta(cellClip, null, null, fontHVal, ox, oy);
            if (bgColor != 0x00000000) {
                addElement(elements, ElementType.RECT, r.x(), r.y(), r.w(), r.h(), "", 0, bgColor, passiveEvents, 0, 1f, 0, 0, 1f, 1f, 0, transDur,
                        colorBgAnim, meta, PaintSupport.partKey(box, PaintParts.fragment(i)));
            }
            decor.layerImages.drawImageLayers(elements, box, id, layers, "_bgl", i, cellClip, radii, border, passiveEvents, fontHVal, ox, oy);
        }
    }
}
