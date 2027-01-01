package io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlMarkup;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.user_input.text_editing.edit_commands.EditTree;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditPropertyTest.Excuse;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * でたらめな文書での、変換の約束（BX-394・BX-395）: 改行と空白を含む文字列も、平文の上の 1 つの置き換えと同じ結果になる。隣の描かれない節は、始めからあったものも
 * 途中で足されたものも残る。始めに選んでいた物へ頁が書き足した物は、文書から消えない。
 */
class CompositionPropertyTest {
    private static final String[] LINES = {"compose P \nQ", "compose P\n Q", "compose P  \n\n R S ", "insert P \nQ", "insert P\n Q", "insert P\n\nQ", "type  ", "Backspace", "Enter"};

    /** 改行を含む文字列の貼り付けと変換は、改行をそのまま入れる編集の根でも、空白をまとめる所でも、平文の 1 か所に文字列を挟んだもの。 */
    @Test
    void linesAreOneReplacementInTheText() {
        List<String> bad = new ArrayList<>();
        Map<Excuse, Integer> excused = new EnumMap<>(Excuse.class);
        for (int seed = 0; seed < 3_000; seed++) {
            Random r = new Random(seed);
            String space = new String[] {"pre-line", "pre-wrap", "normal"}[r.nextInt(3)], mode = r.nextInt(3) == 0 ? "true" : "plaintext-only";
            List<String> log = new ArrayList<>(List.of(mode + " " + space));
            try (EditLab lab = new EditLab(mode, "<div style='white-space:" + space + "'>" + EditLab.document(r) + "</div>")) {
                String why = EditPropertyTest.editAndUndo(lab, r, LINES, log, excused);
                if (why != null) bad.add(seed + " " + why + "\n    " + String.join("\n    ", log));
            }
        }
        assertEquals(0, bad.size(), bad.size() + " 通り:\n" + String.join("\n", bad.subList(0, Math.min(12, bad.size()))) + "\n" + excused);
    }

    private static HtmlNode unseen(EditLab lab, Random r) {
        HtmlDocument d = (HtmlDocument) lab.host.getOwnerDocument();
        HtmlNode n = switch (r.nextInt(4)) {
            case 0 -> (HtmlNode) d.createElement("i");
            case 1 -> (HtmlNode) d.createComment("DRAFT");
            default -> (HtmlNode) d.createElement(r.nextBoolean() ? "span" : "input");
        };
        if (n instanceof HtmlElement e && !e.tag.equals("i")) {
            e.setAttribute("hidden", "");
            e.setAttribute("style", "display:none");
        }
        return n;
    }

    /** 文書のでたらめな所（編集できない部分の中は除く）へ、描かれない節を {@code count} 個足す。 */
    private static List<HtmlNode> scatter(EditLab lab, Random r, int count) {
        List<HtmlNode> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            List<DomPoint> points = lab.points().stream().filter(p -> DomSelectionNav.editable(lab.host, p.node()) && takes(p)).toList();
            DomPoint p = points.get(r.nextInt(points.size()));
            HtmlNode n = unseen(lab, r);
            if (p.node() instanceof HtmlText t) p = DomSelectionNav.beforeNode((HtmlNode) t.splitText(p.offset()));
            p.node().insertBefore(n, EditTree.childAt(p));
            out.add(n);
        }
        return out;
    }

    /** そこへ足した節が、箱の構造を変えないか（表の行の間などは除く。先に足した節の中へも足さない）。 */
    private static boolean takes(DomPoint p) {
        if (p.node() instanceof HtmlText t) return p.offset() > 0 && p.offset() < t.getLength() && !Character.isWhitespace(t.getData().charAt(p.offset())) && !Character.isWhitespace(t.getData().charAt(p.offset() - 1));
        return p.node() instanceof HtmlElement && switch (p.node().tag) {
            case "table", "tbody", "tr", "ul", "select", "option", "img", "br", "hr", "input", "button" -> false;
            default -> !p.node().getAttributeOr("style", "").contains("none");
        };
    }

    /** {@code now} が、{@code rest} のどこかに {@code text} を入れたものか（空になった行内の塊は 1 つの物になるので、物は 1 つ増えてよい）。 */
    private static boolean holds(String now, String rest, String text) {
        String object = String.valueOf(EditParagraph.OBJECT);
        int more = now.replaceAll("[^" + object + "]", "").length() - rest.replaceAll("[^" + object + "]", "").length();
        return EditPropertyTest.isInserted(now, rest, text) || more == 1 && EditPropertyTest.isInserted(now.replace(object, ""), rest.replace(object, ""), text);
    }

    /** 選んだ物を変換で置き換えて終えると、選んでいた物と変換の文字だけが替わる。範囲の外の描かれない節は、始めからあっても、途中で足されても残る。 */
    @Test
    void whatIsNotShownOutsideTheRangeStays() {
        List<String> bad = new ArrayList<>();
        int beside = 0;
        for (int seed = 0; seed < 6_000; seed++) {
            Random r = new Random(seed);
            try (EditLab lab = new EditLab("true", EditLab.document(r))) {
                List<HtmlNode> added = scatter(lab, r, 1 + r.nextInt(4));
                EditText was = lab.read();
                int a = r.nextInt(was.length() + 1), f = r.nextInt(3) > 0 ? a : r.nextInt(was.length() + 1);
                lab.select(was.caretAt(a), was.caretAt(f));
                DomPoint[] range = was.editRange(lab.selection());
                if (range == null) continue;
                added.removeIf(n -> DomSelectionNav.compare(range[0], DomSelectionNav.beforeNode(n)) <= 0 && DomSelectionNav.compare(DomSelectionNav.afterNode(n), range[1]) <= 0);
                String before = HtmlMarkup.getInnerHTML(lab.host), rest = EditPropertyTest.letters(was.text(0, was.offsetOf(range[0])) + was.text(was.offsetOf(range[1]), was.length()));
                String composed = r.nextBoolean() ? "k" : "k\nm", last = r.nextBoolean() ? "" : "\u4EEE\u540D";
                lab.edit.compositionStart(lab.host);
                lab.edit.compositionUpdate(lab.host, composed, composed.length());
                lab.read();
                List<HtmlNode> later = scatter(lab, r, r.nextInt(3));
                String mid = HtmlMarkup.getInnerHTML(lab.host);
                lab.edit.compositionEnd(lab.host, last);
                lab.read();
                added.addAll(later);
                beside += added.size();
                String now = EditPropertyTest.letters(lab.text.text()), why = null;
                for (HtmlNode n : added) if (!lab.host.contains(n)) why = "描かれない節が消えた: " + HtmlMarkup.getOuterHTML(n);
                // 未確定の文字の間へ節が入ったら、自分の文字と言い切れないので、変換は未確定の文字を残し、確定した文字だけを足す
                boolean ok = holds(now, rest, last) || !later.isEmpty() && composed.length() > 1 && holds(now.replaceAll("[km]", ""), rest, last);
                if (why == null && !ok) why = "文字が変わった: " + rest + " → " + now;
                if (why != null) bad.add(seed + " " + why + "\n    " + before + " @" + a + "-" + f + "\n    " + mid + "\n    " + HtmlMarkup.getInnerHTML(lab.host));
            }
        }
        assertEquals(0, bad.size(), bad.size() + " 通り:\n" + String.join("\n", bad.subList(0, Math.min(12, bad.size()))));
        assertTrue(beside > 8_000, "残る節が少ない: " + beside);
    }

    /** 頁の書く物（{@link #scatter} の置く節とは違う文字）。 */
    private static final String LATER = "LATER";

    /** 頁が文書のどこか（編集の根の中の節 {@code n}）へ書く。書いた節を返す（書けない節なら null）。 */
    private static HtmlNode write(HtmlNode n, Random r) {
        if ("br".equals(n.tag)) return null; // 空の行の置き場は、文字が入れば要らなくなる
        HtmlDocument d = (HtmlDocument) n.getOwnerDocument();
        if (n instanceof HtmlText t) {
            if (EditParagraph.blank(t)) return null;
            if (r.nextBoolean()) {
                HtmlElement e = (HtmlElement) d.createElement("span");
                e.setAttribute("data-later", LATER);
                t.parent().insertBefore(e, t);
                e.appendChild(t);
                return e;
            }
            t.appendData(LATER);
            return t;
        }
        if (n instanceof io.github.bulixengine.api.dom.Comment c) {
            c.setData(LATER);
        } else if (r.nextInt(3) > 0 || n.definition().replaced() != io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedContent.NONE) {
            ((HtmlElement) n).setAttribute(r.nextBoolean() ? "data-later" : "value", LATER);
        } else {
            HtmlNode c = r.nextBoolean() ? (HtmlNode) d.createComment(LATER) : (HtmlNode) d.createElement("input");
            if (c instanceof HtmlElement e) {
                e.setAttribute("type", "hidden");
                e.setAttribute("value", LATER);
            }
            n.insertBefore(c, n.children().isEmpty() ? null : n.children().get(r.nextInt(n.children().size())));
            return c;
        }
        return n;
    }

    private static boolean holdsDraft(HtmlNode n) {
        return n instanceof io.github.bulixengine.api.dom.CharacterData c ? c.getData().contains(LATER) : n.attributesCopy().containsValue(LATER);
    }

    /** 変換のどの時に、頁が文書のどこへ何を書いても、書いた節は、書いた物を持ったまま文書に残る。書かなければ、選んでいた物は替わる。 */
    @Test
    void whatThePageWritesAnywhereStays() {
        List<String> bad = new ArrayList<>();
        int inside = 0, replaced = 0;
        for (int seed = 0; seed < 16_000; seed++) {
            Random r = new Random(seed);
            try (EditLab lab = new EditLab("true", EditLab.document(r))) {
                if (r.nextInt(3) == 0) scatter(lab, r, 1 + r.nextInt(3));
                EditText was = lab.read();
                List<DomPoint> points = lab.points();
                DomPoint a = r.nextBoolean() ? was.caretAt(r.nextInt(was.length() + 1)) : points.get(r.nextInt(points.size()));
                DomPoint f = r.nextBoolean() ? was.caretAt(r.nextInt(was.length() + 1)) : points.get(r.nextInt(points.size()));
                lab.select(a, f);
                DomPoint[] range = was.editRange(lab.selection());
                if (range == null || was.offsetOf(range[0]) == was.offsetOf(range[1])) continue;
                boolean control = seed % 8 == 0;
                int time = r.nextInt(3); // 書く時: 始まりの後・最初の文字の後・次の文字の後
                String rest = EditPropertyTest.letters(was.text(0, was.offsetOf(range[0])) + was.text(was.offsetOf(range[1]), was.length()));
                String before = HtmlMarkup.getInnerHTML(lab.host);
                lab.edit.compositionStart(lab.host);
                for (int i = 0; i < time; i++) lab.edit.compositionUpdate(lab.host, new String[] {"k", "k\nm"}[i], 1);
                List<HtmlNode> all = new ArrayList<>();
                each(lab.host, all);
                all.removeIf(n -> r.nextInt(3) > 0 && !lab.selection().containsNode(n, true));
                HtmlNode wrote = all.isEmpty() || control ? null : write(all.get(r.nextInt(all.size())), r);
                if (wrote == null && !control) continue;
                String at = was.offsetOf(range[0]) + "-" + was.offsetOf(range[1]), mid = HtmlMarkup.getInnerHTML(lab.host), last = r.nextBoolean() ? "" : "\u4EEE\u540D";
                if (wrote != null && lab.selection().containsNode(wrote, true)) inside++;
                if (r.nextInt(3) > 0) lab.edit.compositionUpdate(lab.host, "ka", 2);
                else if (time == 0) last = "\u4EEE\u540D";
                lab.edit.compositionEnd(lab.host, last);
                lab.read();
                String why = null;
                boolean stays = wrote == null || (wrote instanceof HtmlText ? lab.host.getTextContent().contains(LATER) : lab.host.contains(wrote) && holdsDraft(wrote)); // 文字の節は、つながれば 1 つになる
                if (!stays) why = "頁の書いた物が消えた";
                if (control) {
                    replaced++;
                    if (!holds(EditPropertyTest.letters(lab.text.text()), rest, last)) why = "選んでいた物が替わらない";
                }
                if (why != null) bad.add(seed + " " + why + "\n    " + before + " @" + at + "\n    " + mid + "\n    " + HtmlMarkup.getInnerHTML(lab.host));
            }
        }
        assertEquals(0, bad.size(), bad.size() + " 通り（範囲の中 " + inside + "・対照 " + replaced + "）:\n" + String.join("\n", bad.subList(0, Math.min(12, bad.size()))));
        assertTrue(inside > 3_000 && replaced > 700, "範囲の中 " + inside + "・対照 " + replaced);
    }

    private static void each(HtmlNode n, List<HtmlNode> out) {
        for (HtmlNode c : n.children()) {
            out.add(c);
            each(c, out);
        }
    }
}
