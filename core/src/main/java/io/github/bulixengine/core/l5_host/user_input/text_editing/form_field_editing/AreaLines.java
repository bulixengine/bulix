package io.github.bulixengine.core.l5_host.user_input.text_editing.form_field_editing;

import io.github.bulixengine.core.l5_host.user_input.text_editing.contenteditable.HostEditor;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditLines;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditOverlay;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditReader;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.LineSearch;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditLines.Spot;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.IntoView;
import io.github.bulixengine.core.l5_host.live_view.PanelSpace;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.form_controls.ShownText;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControlSelection;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControls;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.platform.window.KeyCodes;
import org.jetbrains.annotations.Nullable;

/**
 * {@code <textarea>} の、値の位置と組んだ行の上の場所の対応（BX-345 ⑳）。中身は文書の文字と同じ流れに組むので、点の当たり・
 * 上下の移動・行の端・選択とキャレットの矩形は、編集の根と同じ部品（{@link LineSearch}・{@link EditLines}・{@link EditOverlay}）が、折り返しもタブも揃えも、
 * 描いたとおりに答える。値の書き換えと選択は {@link FieldEditor} が持つ。
 */
final class AreaLines {
    private final EngineView view;
    private final EditReader reader;

    /** 1 回の問いで読んだもの: 平文、見えている文字、組んだ行。平文の境界点は、欄の節と、見えている文字の中の位置。 */
    private record Now(EditText text, ShownText shown, EditLines lines) {
        /** 見えている文字の位置 {@code at} の、平文の位置。 */
        int offset(int at) {
            return text.offsetOf(point(at));
        }

        DomPoint point(int at) {
            return new DomPoint(text.host(), at);
        }

        /** 平文の場所の、値の位置。 */
        int index(Spot s) {
            return shown.index(text.caretAt(s.at()).offset());
        }

        boolean composing() {
            return !shown.composed().isEmpty();
        }
    }

    AreaLines(EngineView view, EditReader reader) {
        this.view = view;
        this.reader = reader;
    }

    @Nullable
    private Now now(@Nullable EditText text) {
        return text == null ? null : new Now(text, TextControls.shown(text.host()), new EditLines(view, text));
    }

    /** 選択の動く端の、キャレットの場所。 */
    private Spot caretSpot(Now now, HtmlNode area) {
        return reader.spot(now.text, now.point(now.shown.shown(TextControls.selection(area).caret())));
    }

    // ---- 点とキー ----

    /** 画面の点に最も近い値の位置（描かれていなければ -1）。{@code place} なら、そこへ置くキャレットの立つ行を覚える。 */
    int hit(HtmlNode area, double x, double y, boolean place) {
        Now now = now(reader.read(area));
        double[] p = now == null ? null : PanelSpace.toLayout(view, area, x, y);
        Spot s = p == null ? null : LineSearch.hit(now.lines, (float) p[0], (float) p[1]);
        return s == null ? -1 : place ? keep(now, s) : now.index(s);
    }

    private int keep(Now now, Spot s) {
        int index = now.index(s);
        reader.keep(now.point(now.shown.shown(index)), s);
        return index;
    }

    /** 行をまたぐ移動と行の端のキー {@code key} の、行き先の値の位置（この欄の行では決まらないキーなら -1）。 */
    int move(HtmlNode area, int key) {
        boolean edge = key == KeyCodes.HOME || key == KeyCodes.END;
        if (!edge && !arrow(key)) return -1;
        Now now = now(reader.read(area));
        if (now == null) return -1;
        Spot from = caretSpot(now, area);
        if (edge) return keep(now, now.lines.lineEdge(from, key == KeyCodes.END));
        int step = HostEditor.arrow(now.text, from.at(), key);
        return Math.abs(step) == 2 ? keep(now, LineSearch.move(now.lines, from, step / 2)) : -1;
    }

    /** 矢印のキー {@code key} の、値の中の向き: 行の中を前へなら {@code LEFT}、後ろへなら {@code RIGHT}（ほかのキーはそのまま）。 */
    int logical(HtmlNode area, int key) {
        EditText text = arrow(key) ? reader.shown(area) : null;
        if (text == null) return key;
        int step = HostEditor.arrow(text, 0, key);
        return Math.abs(step) == 2 ? key : step < 0 ? KeyCodes.LEFT : KeyCodes.RIGHT;
    }

    private static boolean arrow(int key) {
        return key == KeyCodes.LEFT || key == KeyCodes.RIGHT || key == KeyCodes.UP || key == KeyCodes.DOWN;
    }

    // ---- 重ね描き ----

    /** 選択・変換中の文字（中の {@code cursor} の所にキャレット）・キャレット（{@code caret} なら）を重ね描きに足す。 */
    void overlay(OverlayOps out, HtmlNode area, int cursor, boolean caret) {
        Now now = now(reader.peek(area));
        if (now == null) return;
        ShownText shown = now.shown;
        TextControlSelection sel = TextControls.selection(area);
        boolean composing = now.composing(), hidden = replaced(now, area);
        EditOverlay.paint(out, now.lines, hidden ? 0 : now.offset(shown.shown(sel.start())), hidden ? 0 : now.offset(shown.shown(sel.end())),
                composing ? now.offset(shown.from()) : 0, composing ? now.offset(shown.composedEnd()) : 0, caret ? standing(now, area, cursor) : null);
    }

    /** 選択が、変換中の文字に替わった所そのものか（頁か利用者が変換の途中で選択を移していれば、選択とキャレットはその所に出す。編集の根と同じ）。 */
    private static boolean replaced(Now now, HtmlNode area) {
        TextControlSelection sel = TextControls.selection(area);
        return now.composing() && sel.start() == now.shown.from() && sel.end() == now.shown.to();
    }

    /** 描くキャレットの場所（変換中の文字の所なら、その文字の中の {@code cursor}）。 */
    private Spot standing(Now now, HtmlNode area, int cursor) {
        return replaced(now, area) ? new Spot(now.offset(Math.min(now.shown.from() + cursor, now.shown.composedEnd()))) : caretSpot(now, area);
    }

    /** キャレットの矩形（{@code area} のある面の座標。描かれていなければ null）。 */
    float @Nullable [] caret(HtmlNode area, int cursor) {
        Now now = now(reader.peek(area));
        return now == null ? null : now.lines.caret(standing(now, area, cursor));
    }

    /** 欄の中のスクロールを、キャレットが見える所まで動かす（見えていれば動かさない）。 */
    void reveal(HtmlNode area, int cursor) {
        Now now = now(reader.read(area));
        float[] c = now == null ? null : now.lines.caret(standing(now, area, cursor));
        SceneLocation box = c == null ? null : view.locate(area);
        if (box == null || !box.isScrollContainer()) return;
        ScrollState state = view.scrollState();
        float x = state.getScrollX(area), y = state.getScrollY(area);
        float toX = Math.clamp(x + IntoView.NEAREST.shift(c[0], c[2], box.x() + box.bL(), box.w() - box.bL() - box.bR()), 0, Math.max(0, box.scrollWidth() - box.w()));
        float toY = Math.clamp(y + IntoView.NEAREST.shift(c[1], c[3], box.y() + box.bT(), box.h() - box.bT() - box.bB()), 0, Math.max(0, box.scrollHeight() - box.h()));
        if (toX == x && toY == y) return;
        view.smoothScrolls().cancel(area);
        state.setScroll(area, toX, toY);
        view.requestScrollReposition();
    }
}
