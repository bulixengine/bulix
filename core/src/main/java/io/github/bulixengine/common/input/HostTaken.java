package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlRange;
import io.github.bulixengine.core.dom.node.HtmlSelection;
import io.github.bulixengine.core.dom.node.HtmlText;
import io.github.bulixengine.core.dom.node.TextControls;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 編集の根 {@code host} の選択から取った物（{@link HostEditor}。M6a-15）。所は DOM の生きた範囲として、前に足した文字にも付いて動く。中身は、範囲に掛かる節の並びと、
 * その文字（欄なら値）で覚えるので、同じ文字の別の所はもちろん、同じ所に入った別の節や、取った後に書いた欄の値も、取った物とは見ない。
 */
final class HostTaken implements TargetEditor.Taken {
    /** 範囲に掛かる節 1 つ（文字の節なら範囲の中の文字、文字の欄なら値、ほかは空）。節は実体で比べる。 */
    private record Piece(HtmlNode node, String text) {
        boolean same(Piece other) {
            return node == other.node && text.equals(other.text);
        }
    }

    private final HtmlNode host;
    private final HtmlRange range;
    private final String text;
    private final List<Piece> pieces;

    HostTaken(HtmlNode host, HtmlSelection sel) {
        this.host = host;
        this.range = (HtmlRange) sel.getRangeAt(0).cloneRange();
        this.text = sel.toString().replace('\u00A0', ' ');
        this.pieces = pieces(sel);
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
        if (sel == null || !at(DomSelectionNav.startPoint(sel), range.getStartContainer(), range.getStartOffset())
                || !at(DomSelectionNav.endPoint(sel), range.getEndContainer(), range.getEndOffset())) return false;
        List<Piece> now = pieces(sel);
        if (now.size() != pieces.size()) return false;
        for (int i = 0; i < now.size(); i++) if (!now.get(i).same(pieces.get(i))) return false;
        return true;
    }

    private static boolean at(DomPoint p, Object node, int offset) {
        return p.node() == node && p.offset() == offset;
    }

    /** 選択に掛かる節（文書の順）。費用は選んだ量に比例する。 */
    private static List<Piece> pieces(HtmlSelection sel) {
        DomPoint start = DomSelectionNav.startPoint(sel), end = DomSelectionNav.endPoint(sel);
        List<Piece> out = new ArrayList<>();
        HtmlNode stop = end.node() instanceof HtmlText t ? DomSelectionNav.following(t, false) : from(end);
        for (HtmlNode n = start.node() instanceof HtmlText t ? t : from(start); n != null && n != stop; n = DomSelectionNav.following(n, true)) {
            if (n instanceof HtmlText t) {
                String s = t.getData();
                out.add(new Piece(n, s.substring(n == start.node() ? start.offset() : 0, n == end.node() ? end.offset() : s.length())));
            } else {
                out.add(new Piece(n, n.definition().textEntry() ? TextControls.value(n) : ""));
            }
        }
        return out;
    }

    /** 要素の中の境界点の、すぐ後ろの節。 */
    @Nullable
    private static HtmlNode from(DomPoint p) {
        return p.offset() < p.node().children().size() ? p.node().children().get(p.offset()) : DomSelectionNav.following(p.node(), false);
    }
}
