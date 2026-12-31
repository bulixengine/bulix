package io.github.bulixengine.core.l5_host.user_input.text_editing.contenteditable;

import io.github.bulixengine.core.l5_host.user_input.text_editing.edit_commands.EditContent;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.TargetEditor;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.HtmlRange;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.HtmlSelection;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 編集の根 {@code host} の選択から取った物（{@link HostEditor}。BX-390）。所は DOM の生きた範囲として、前に足した文字にも付いて動く。中身は、範囲に掛かる節の並びと、
 * その文字と属性（欄の値も）で覚えるので、同じ文字の別の所はもちろん、同じ所に入った別の節や、取った後に頁が書いた中身も、取った物とは見ない。
 */
final class HostTaken implements TargetEditor.Taken {
    /** 範囲に掛かる節 1 つ（文字の節なら範囲の中の文字、ほかは空）と、見た目でない属性（{@link EditContent#data}）。節は実体で比べる。 */
    private record Piece(HtmlNode node, String text, List<String> data) { }

    private final HtmlNode host;
    private final HtmlRange range;
    private final String text;
    private final List<Piece> pieces;

    HostTaken(HtmlNode host, HtmlSelection sel) {
        this.host = host;
        this.range = (HtmlRange) sel.getRangeAt(0).cloneRange();
        this.text = sel.toString().replace('\u00A0', ' ');
        this.pieces = pieces();
    }

    /** 文書 {@code document} の境界点 {@code p} の、空の範囲。 */
    HostTaken(HtmlNode host, HtmlDocument document, DomPoint p) {
        this.host = host;
        this.range = new HtmlRange(document);
        range.setStart(p.node(), p.offset());
        range.collapse(true);
        this.text = "";
        this.pieces = pieces();
    }

    @Override
    public HtmlNode owner() {
        return host;
    }

    /** 平文（改行しない空白は普通の空白にする。Chrome と同じ）。 */
    @Override
    public String text() {
        return text;
    }

    @Override
    public boolean stands() {
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        return sel != null && DomSelectionNav.startPoint(sel).equals(start()) && DomSelectionNav.endPoint(sel).equals(end()) && same(true);
    }

    DomPoint start() {
        return new DomPoint((HtmlNode) range.getStartContainer(), range.getStartOffset());
    }

    DomPoint end() {
        return new DomPoint((HtmlNode) range.getEndContainer(), range.getEndOffset());
    }

    /** 取った節と文字が、選択に依らず、今もそのまま編集の根の中にあるか（属性は見ない）。 */
    boolean intact() {
        return same(false);
    }

    private boolean same(boolean data) {
        if (!DomSelectionNav.isInside(host, start().node()) || !DomSelectionNav.isInside(host, end().node())) return false;
        List<Piece> now = pieces();
        if (now.size() != pieces.size()) return false;
        for (int i = 0; i < now.size(); i++) {
            Piece a = now.get(i), b = pieces.get(i);
            if (a.node != b.node || !a.text.equals(b.text) || data && !a.data.equals(b.data)) return false;
        }
        return true;
    }

    /** 取った物の節が、どれも編集の根の中に無いか（頁が節ごと組み直した）。 */
    boolean dropped() {
        return !pieces.isEmpty() && pieces.stream().noneMatch(p -> DomSelectionNav.isInside(host, p.node));
    }

    /** 範囲に掛かる節（文書の順）。費用は選んだ量に比例する。 */
    private List<Piece> pieces() {
        DomPoint start = start(), end = end();
        List<Piece> out = new ArrayList<>();
        HtmlNode stop = end.node() instanceof HtmlText t ? DomSelectionNav.following(t, false) : DomSelectionNav.following(end);
        for (HtmlNode n = start.node() instanceof HtmlText t ? t : DomSelectionNav.following(start); n != null && n != stop; n = DomSelectionNav.following(n, true)) {
            if (n instanceof HtmlText t) {
                String s = t.getData();
                out.add(new Piece(n, s.substring(n == start.node() ? start.offset() : 0, n == end.node() ? end.offset() : s.length()), List.of()));
            } else {
                out.add(new Piece(n, "", EditContent.data(n)));
            }
        }
        return out;
    }
}
