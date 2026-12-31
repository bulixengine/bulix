package io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneQuery;

import java.util.List;

/**
 * 重ね描きのうち、編集の欄の中身に付いて動く分（キャレット・選択・変換中の文字。BX-371 ①）。重ね描きの座標は確定した時刻の位置なので、描画の側が
 * 自分の時刻までスクロールを進めたら、欄の中身が動いた分だけ動かす。
 *
 * @param number  欄の節の番号
 * @param node    欄の節（番号を再利用した別の節と取り違えない。中身は読まない）
 * @param from    付いて動く最初の命令
 * @param to      付いて動く最後の命令の次
 * @param inPanel 3D の板の中の重ね描きか（座標は板の左上から）
 */
record OverlayCarrier(int number, HtmlNode node, int from, int to, boolean inPanel) {

    /** {@code was} の位置に組んだ重ね描き {@code ops} を、{@code now} の位置へ動かす。欄を囲む箱の見える範囲から出た命令は描かない。 */
    DrawOps moved(DrawOps ops, SceneSource was, SceneSource now) {
        SceneLocation a = field(was), b = field(now);
        if (a == null || b == null) return ops;
        float dx = b.x() - now.properties().scroll.scrollX(b.layer()) - a.x() + was.properties().scroll.scrollX(a.layer());
        float dy = b.y() - now.properties().scroll.scrollY(b.layer()) - a.y() + was.properties().scroll.scrollY(a.layer());
        if (dx == 0f && dy == 0f) return ops;
        float[] port = null; // 板の中の座標は、ポートの座標（文書）ではない
        if (!inPanel) {
            port = b.isScrollContainer() ? new float[] {b.x(), b.y(), b.w(), b.h()} : new float[] {b.portX(), b.portY(), b.portW(), b.portH()};
        }
        return ops.moved(from, to, dx, dy, port);
    }

    private SceneLocation field(SceneSource s) {
        List<SceneLocation> path = SceneQuery.pathTo(s.scene(), s.properties(), number, node);
        return path.isEmpty() ? null : path.get(path.size() - 1);
    }
}
