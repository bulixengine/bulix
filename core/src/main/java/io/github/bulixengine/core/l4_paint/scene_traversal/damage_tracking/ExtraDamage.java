package io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.CollapsedBorders;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.CollapsedBorders.RectVisitor;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.PlacedLayer;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.ScrollBar;

/** 層の描画命令の外で描くもの（スクロールバーと、枠線を重ねる表の辺）の、描き直す範囲（{@link SceneDamage} の部品。BX-355）。 */
final class ExtraDamage {
    private ExtraDamage() { }

    /** 箱のスクロールバーの溝の帯（つまみは溝の中を動く。BX-208）。スクロールバーを持たない箱は何も足さない。 */
    static void scrollbars(PlacedLayer box, RectVisitor out) {
        if (box.layer.wantsScrollbars()) ScrollBar.tracks(box.layer, box.x, box.y, out);
    }

    /**
     * スクロールできる範囲だけが変わった箱（今のスクロール量 {@code (sx, sy)}）: 溝かつまみの見た目が変わる軸の、溝の帯。長い一覧の 1 行の増減では
     * つまみが動かないことが多く、そのときは何も足さない。
     */
    static void scrollRange(PlacedLayer a, PlacedLayer b, float sx, float sy, RectVisitor out) {
        if (!b.layer.wantsScrollbars()) return;
        change(ScrollBar.vertical(a.layer, a.x, a.y, sy), ScrollBar.vertical(b.layer, b.x, b.y, sy), sy, out);
        change(ScrollBar.horizontal(a.layer, a.x, a.y, sx), ScrollBar.horizontal(b.layer, b.x, b.y, sx), sx, out);
    }

    private static void change(ScrollBar was, ScrollBar now, float scroll, RectVisitor out) {
        if (ScrollBar.sameLook(was, now, scroll)) return;
        track(was, out);
        track(now, out);
    }

    private static void track(ScrollBar t, RectVisitor out) {
        if (t != null) out.rect(t.x(), t.y(), t.x() + t.w(), t.y() + t.h());
    }

    /** 箱 {@code at} の重ねた枠線の、見た目の違う帯（{@code was} が null なら全ての帯）。表の命令にもセルの命令にも現れない（不具合 63）。 */
    static void tableBorders(PlacedLayer at, CollapsedBorders was, CollapsedBorders now, RectVisitor out) {
        if (was != now) CollapsedBorders.forEachChange(was, now, (x0, y0, x1, y1) -> out.rect(at.x + x0, at.y + y0, at.x + x1, at.y + y1));
    }
}
