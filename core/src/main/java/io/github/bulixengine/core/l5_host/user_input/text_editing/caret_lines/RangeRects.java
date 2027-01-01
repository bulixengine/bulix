package io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditLines.Spot;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditBlock;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText;

import java.util.List;

/**
 * 範囲の文字の矩形（{@code Range} の {@code getClientRects}。CSSOM View §7）。編集の選択を塗るのと同じ、平文と組んだ行の対応
 * （{@link EditText}・{@link EditLines}）から求める。
 *
 * <p>LIMITATION(制約): 範囲に丸ごと入る画像ほかの箱の矩形は答えない（文字だけ）。</p>
 */
public final class RangeRects {
    private RangeRects() { }

    /** 境界点 {@code (a, ao)} から {@code (b, bo)} までの文字の矩形 {@code {x, y, w, h}}（行ごと。ビューポートの座標）。 */
    public static List<float[]> of(EngineView view, HtmlNode a, int ao, HtmlNode b, int bo) {
        if (view.queryFrame() == null) return List.of();
        BoxNode box = null;
        for (HtmlNode n = a; n != null; n = n.parent()) { // 両端を含む、いちばん内側のブロック
            BoxNode at = view.boxOf(n);
            if (at != null && at.kind == BoxKind.NONE) return List.of(); // 表示しない
            if (box == null && at != null && EditBlock.isBlock(at) && DomSelectionNav.isInside(n, b)) box = at;
        }
        if (box == null) return List.of();
        EditText text = EditText.of(box, null);
        EditLines lines = new EditLines(view, text);
        int from = text.offsetOf(new DomPoint(a, ao)), to = text.offsetOf(new DomPoint(b, bo));
        if (from < to) return EditOverlay.rects(lines, from, to, false, true);
        if (a != b || ao != bo) return List.of(); // 潰した空白・表示しない文字だけの範囲
        float[] caret = lines.caret(new Spot(from));
        return caret == null ? List.of() : List.of(new float[] {caret[0], caret[1], 0, caret[3]});
    }
}
