package io.github.bulixengine.common.input;

import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlRange;
import io.github.bulixengine.core.dom.node.HtmlSelection;
import io.github.bulixengine.core.dom.node.NodeType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * {@code contenteditable} の編集の根の中の DOM 位置・移動・選択・周辺文字列の計算（M6f-3E）。
 *
 * <p>入力欄の {@link TextEditing} と同じ語・文字の境界の規則を、DOM の木の上で使う。状態は持たない。</p>
 */
final class DomSelectionNav {
    static final int SURROUNDING_LIMIT = 256;

    private static final Set<String> BLOCK_TAGS = Set.of(
            "address", "article", "aside", "blockquote", "dd", "details", "dialog", "div", "dl", "dt",
            "fieldset", "figcaption", "figure", "footer", "form", "h1", "h2", "h3", "h4", "h5", "h6",
            "header", "hgroup", "hr", "li", "main", "nav", "ol", "p", "pre", "section", "table",
            "tbody", "td", "tfoot", "th", "thead", "tr", "ul");

    private DomSelectionNav() {}

    /** DOM の境界点（文字節なら UTF-16 の添字、要素なら子の添字）。 */
    record DomPoint(HtmlNode node, int offset) {}

    /** 編集の根の中の平文の断片と、対応する元の節。 */
    record FlatSpan(int start, int end, HtmlNode node, boolean isBr) {}

    /** 編集の根の平文と選択範囲（{@code EditState}・単語移動・切り取り／コピーが共有）。 */
    record Flattened(String text, int selStart, int selEnd, boolean backward,
                     String textBefore, String textAfter, List<FlatSpan> spans) {

        String selectedText() {
            return selEnd > selStart ? text.substring(selStart, selEnd) : "";
        }

        /** 平文の位置 {@code offset} を DOM の境界点へ戻す。 */
        DomPoint pointAt(HtmlNode host, int offset, boolean preferEndOfPrev) {
            int clamped = Math.max(0, Math.min(text.length(), offset));
            if (spans.isEmpty()) return new DomPoint(host, 0);
            for (int i = 0; i < spans.size(); i++) {
                FlatSpan sp = spans.get(i);
                if (sp.isBr()) {
                    if (clamped == sp.start()) return beforeNode(sp.node());
                    if (clamped == sp.end()) return afterNode(sp.node());
                    continue;
                }
                if (sp.node() != null && sp.node().nodeType == NodeType.TEXT) {
                    if (clamped >= sp.start() && clamped <= sp.end()) {
                        if (clamped == sp.start() && preferEndOfPrev && i > 0) {
                            FlatSpan prev = spans.get(i - 1);
                            if (prev.end() == clamped && prev.node() != null && prev.node().nodeType == NodeType.TEXT) {
                                return new DomPoint(prev.node(), ((io.github.bulixengine.core.dom.node.HtmlText) prev.node()).getLength());
                            }
                        }
                        return new DomPoint(sp.node(), Math.min(clamped - sp.start(), ((io.github.bulixengine.core.dom.node.HtmlText) sp.node()).getLength()));
                    }
                }
            }
            FlatSpan last = spans.get(spans.size() - 1);
            if (last.node() != null && last.node().nodeType == NodeType.TEXT) {
                return new DomPoint(last.node(), ((io.github.bulixengine.core.dom.node.HtmlText) last.node()).getLength());
            }
            return new DomPoint(host, host.children().size());
        }

        /** DOM の境界点 {@code pt} の平文上の位置（見つからなければ 0）。 */
        int flatOffsetOf(HtmlNode host, DomPoint pt) {
            if (pt == null) return 0;
            if (pt.node().nodeType == NodeType.TEXT) {
                for (FlatSpan sp : spans) {
                    if (sp.node() == pt.node()) {
                        return Math.min(sp.end(), sp.start() + Math.max(0, pt.offset()));
                    }
                }
            }
            // 要素の子の位置: offset 番目の子の直前の位置を返す
            if (pt.offset() < pt.node().children().size()) {
                HtmlNode child = pt.node().children().get(pt.offset());
                for (FlatSpan sp : spans) {
                    if (sp.node() == child || isAncestor(child, sp.node())) return sp.start();
                }
                return text.length();
            }
            // 要素の末尾: その要素の中の最後の断片の終端
            int best = -1;
            for (FlatSpan sp : spans) {
                if (sp.node() == pt.node() || isAncestor(pt.node(), sp.node())) best = sp.end();
            }
            return best >= 0 ? best : (pt.offset() == 0 ? 0 : text.length());
        }
    }

    static boolean isBlock(@Nullable HtmlNode node) {
        return node != null && node.nodeType == NodeType.ELEMENT && BLOCK_TAGS.contains(node.tag);
    }

    static boolean isBr(@Nullable HtmlNode node) {
        return node != null && node.nodeType == NodeType.ELEMENT && "br".equals(node.tag);
    }

    static boolean isAncestor(@Nullable HtmlNode ancestor, @Nullable HtmlNode node) {
        if (ancestor == null || node == null) return false;
        for (HtmlNode cur = node.parent(); cur != null; cur = cur.parent()) {
            if (cur == ancestor) return true;
        }
        return false;
    }

    static boolean isInside(HtmlNode host, @Nullable HtmlNode node) {
        return node == host || isAncestor(host, node);
    }

    /** 編集の根にフォーカスが移ったときの初期キャレット位置。 */
    static DomPoint initialPoint(HtmlNode host) {
        HtmlNode firstText = findFirstText(host);
        return firstText != null ? new DomPoint(firstText, 0) : new DomPoint(host, 0);
    }

    @Nullable
    private static HtmlNode findFirstText(HtmlNode root) {
        for (HtmlNode c : root.children()) {
            if (c.nodeType == NodeType.ELEMENT && !EditableDom.isContentEditable(c)) continue;
            if (c.nodeType == NodeType.TEXT) return c;
            HtmlNode nested = findFirstText(c);
            if (nested != null) return nested;
        }
        return null;
    }

    /** 文書の選択が {@code host} の中にあれば返す（無ければ null）。 */
    @Nullable
    static HtmlSelection selectionInside(HtmlNode host) {
        if (!(host.getOwnerDocument() instanceof HtmlDocument doc)) return null;
        HtmlSelection sel = (HtmlSelection) doc.getSelection();
        if (sel.getRangeCount() == 0) return null;
        HtmlNode a = sel.getAnchorNode() instanceof HtmlNode n ? n : null;
        HtmlNode f = sel.getFocusNode() instanceof HtmlNode n ? n : null;
        if (!isInside(host, a) || !isInside(host, f)) return null;
        return sel;
    }

    /** {@code host} の中の選択の始点・終点（向きに関わらず文書順の始点・終点）。 */
    static DomPoint anchorPoint(HtmlSelection sel) {
        return new DomPoint((HtmlNode) sel.getAnchorNode(), sel.getAnchorOffset());
    }

    static DomPoint focusPoint(HtmlSelection sel) {
        return new DomPoint((HtmlNode) sel.getFocusNode(), sel.getFocusOffset());
    }

    static DomPoint startPoint(HtmlSelection sel) {
        HtmlRange r = (HtmlRange) sel.getRangeAt(0);
        return new DomPoint((HtmlNode) r.getStartContainer(), r.getStartOffset());
    }

    static DomPoint endPoint(HtmlSelection sel) {
        HtmlRange r = (HtmlRange) sel.getRangeAt(0);
        return new DomPoint((HtmlNode) r.getEndContainer(), r.getEndOffset());
    }

    static DomPoint beforeNode(HtmlNode node) {
        HtmlNode p = node.parent();
        return p == null ? new DomPoint(node, 0) : new DomPoint(p, p.children().indexOf(node));
    }

    static DomPoint afterNode(HtmlNode node) {
        HtmlNode p = node.parent();
        return p == null ? new DomPoint(node, node.children().size()) : new DomPoint(p, p.children().indexOf(node) + 1);
    }

    /** 編集の根の中の文字・{@code <br>}・ブロック境界を平文へ展開し、選択範囲と前後文字を返す。 */
    static Flattened flatten(HtmlNode host, @Nullable HtmlSelection sel) {
        StringBuilder sb = new StringBuilder();
        List<FlatSpan> spans = new ArrayList<>();
        boolean[] needBreak = {false};
        collectFlat(host, host, sb, spans, needBreak, false);
        String text = sb.toString();
        Flattened base = new Flattened(text, 0, 0, false, "", text.substring(0, Math.min(text.length(), SURROUNDING_LIMIT)), spans);
        if (sel == null || sel.getRangeCount() == 0) return base;
        int aOff = base.flatOffsetOf(host, anchorPoint(sel));
        int fOff = base.flatOffsetOf(host, focusPoint(sel));
        int s = Math.min(aOff, fOff);
        int e = Math.max(aOff, fOff);
        boolean back = fOff < aOff;
        int beforeStart = Math.max(0, s - SURROUNDING_LIMIT);
        int afterEnd = Math.min(text.length(), e + SURROUNDING_LIMIT);
        return new Flattened(text, s, e, back, text.substring(beforeStart, s), text.substring(e, afterEnd), spans);
    }

    private static void collectFlat(HtmlNode host, HtmlNode node, StringBuilder sb, List<FlatSpan> spans,
                                    boolean[] needBreak, boolean inBlock) {
        for (HtmlNode child : node.children()) {
            if (child.nodeType == NodeType.ELEMENT && !EditableDom.isContentEditable(child)) continue;
            if (child.nodeType == NodeType.TEXT) {
                if (needBreak[0] && sb.length() > 0) {
                    spans.add(new FlatSpan(sb.length(), sb.length() + 1, child, false));
                    sb.append('\n');
                    needBreak[0] = false;
                }
                int start = sb.length();
                sb.append(((io.github.bulixengine.core.dom.node.HtmlText) child).getData());
                spans.add(new FlatSpan(start, sb.length(), child, false));
            } else if (isBr(child)) {
                if (needBreak[0] && sb.length() > 0) {
                    sb.append('\n');
                    needBreak[0] = false;
                }
                int start = sb.length();
                sb.append('\n');
                spans.add(new FlatSpan(start, sb.length(), child, true));
            } else if (child.nodeType == NodeType.ELEMENT) {
                boolean blk = isBlock(child);
                if (blk && sb.length() > 0) needBreak[0] = true;
                int beforeLen = sb.length();
                collectFlat(host, child, sb, spans, needBreak, inBlock || blk);
                if (blk) {
                    if (sb.length() > beforeLen) needBreak[0] = true;
                }
            }
        }
    }

    /** 1 文字分（コードポイント単位）前後へ進む。 */
    static DomPoint stepChar(HtmlNode host, @Nullable HtmlSelection sel, DomPoint from, int dir) {
        Flattened flat = flatten(host, sel);
        int cur = flat.flatOffsetOf(host, from);
        int next = TextEditing.step(flat.text(), cur, dir);
        if (next == cur) return from;
        return flat.pointAt(host, next, dir < 0);
    }

    /** 単語 1 つ分前後へ進む（{@link TextEditing#wordStart}/{@link TextEditing#wordEnd} を再利用）。 */
    static DomPoint stepWord(HtmlNode host, @Nullable HtmlSelection sel, DomPoint from, int dir) {
        Flattened flat = flatten(host, sel);
        int cur = flat.flatOffsetOf(host, from);
        int next = dir < 0 ? TextEditing.wordStart(flat.text(), cur) : TextEditing.wordEnd(flat.text(), cur);
        if (next == cur) return from;
        return flat.pointAt(host, next, dir < 0);
    }

    /** ダブルクリック用の単語範囲（{@link TextEditing#wordRange} を再利用）。 */
    static DomPoint[] wordRange(HtmlNode host, @Nullable HtmlSelection sel, DomPoint at) {
        Flattened flat = flatten(host, sel);
        int cur = flat.flatOffsetOf(host, at);
        int[] r = TextEditing.wordRange(flat.text(), cur);
        return new DomPoint[]{flat.pointAt(host, r[0], false), flat.pointAt(host, r[1], true)};
    }

    /** トリプルクリック用のブロック範囲（最も近いブロック要素、無ければ編集の根）。 */
    static DomPoint[] blockRange(HtmlNode host, DomPoint at) {
        HtmlNode block = nearestBlock(host, at.node());
        return new DomPoint[]{new DomPoint(block, 0), new DomPoint(block, block.children().size())};
    }

    /** {@code node} を含む最も近いブロック要素（無ければ {@code host} 自身）。 */
    static HtmlNode nearestBlock(HtmlNode host, @Nullable HtmlNode node) {
        for (HtmlNode cur = node; cur != null && cur != host; cur = cur.parent()) {
            if (isBlock(cur)) return cur;
        }
        return host;
    }

    /** {@code host} の先頭または末尾の境界点。 */
    static DomPoint edgePoint(HtmlNode host, boolean end) {
        Flattened flat = flatten(host, null);
        if (flat.spans().isEmpty()) return new DomPoint(host, 0);
        return end ? flat.pointAt(host, flat.text().length(), true) : flat.pointAt(host, 0, false);
    }

    /** 2 つの境界点の前後関係（DOM 順）。 */
    static int compare(DomPoint a, DomPoint b) {
        if (a.node() == b.node()) return Integer.compare(a.offset(), b.offset());
        return compareNodes(a.node(), a.offset(), b.node(), b.offset());
    }

    private static int compareNodes(HtmlNode a, int offsetA, HtmlNode b, int offsetB) {
        if (isAncestor(a, b)) {
            HtmlNode child = b;
            while (child.parent() != a) child = child.parent();
            return a.children().indexOf(child) < offsetA ? 1 : -1;
        }
        if (isAncestor(b, a)) {
            HtmlNode child = a;
            while (child.parent() != b) child = child.parent();
            return b.children().indexOf(child) < offsetB ? -1 : 1;
        }
        List<HtmlNode> pa = chain(a);
        List<HtmlNode> pb = chain(b);
        int i = 0;
        while (i < pa.size() && i < pb.size() && pa.get(i) == pb.get(i)) i++;
        if (i == 0 || i >= pa.size() || i >= pb.size()) return 0;
        HtmlNode common = pa.get(i - 1);
        return Integer.compare(common.children().indexOf(pa.get(i)), common.children().indexOf(pb.get(i)));
    }

    private static List<HtmlNode> chain(HtmlNode n) {
        List<HtmlNode> out = new ArrayList<>();
        for (HtmlNode cur = n; cur != null; cur = cur.parent()) out.add(0, cur);
        return out;
    }
}
