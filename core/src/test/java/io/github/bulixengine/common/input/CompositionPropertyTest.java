package io.github.bulixengine.common.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.common.input.EditPropertyTest.Excuse;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlElement;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlText;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * でたらめな文書での、変換の約束（M6a-19）: 改行と空白を含む文字列も、平文の上の 1 つの置き換えと同じ結果になる。隣の描かれない節は、始めからあったものも途中で
 * 足されたものも残る。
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
                String before = lab.host.getInnerHTML(), rest = EditPropertyTest.letters(was.text(0, was.offsetOf(range[0])) + was.text(was.offsetOf(range[1]), was.length()));
                String composed = r.nextBoolean() ? "k" : "k\nm", last = r.nextBoolean() ? "" : "\u4EEE\u540D";
                lab.edit.compositionStart(lab.host);
                lab.edit.compositionUpdate(lab.host, composed, composed.length());
                lab.read();
                List<HtmlNode> later = scatter(lab, r, r.nextInt(3));
                String mid = lab.host.getInnerHTML();
                lab.edit.compositionEnd(lab.host, last);
                lab.read();
                added.addAll(later);
                beside += added.size();
                String now = EditPropertyTest.letters(lab.text.text()), why = null;
                for (HtmlNode n : added) if (!lab.host.contains(n)) why = "描かれない節が消えた: " + n.getOuterHTML();
                // 未確定の文字の間へ節が入ったら、自分の文字と言い切れないので、変換は未確定の文字を残し、確定した文字だけを足す
                boolean ok = holds(now, rest, last) || !later.isEmpty() && composed.length() > 1 && holds(now.replaceAll("[km]", ""), rest, last);
                if (why == null && !ok) why = "文字が変わった: " + rest + " → " + now;
                if (why != null) bad.add(seed + " " + why + "\n    " + before + " @" + a + "-" + f + "\n    " + mid + "\n    " + lab.host.getInnerHTML());
            }
        }
        assertEquals(0, bad.size(), bad.size() + " 通り:\n" + String.join("\n", bad.subList(0, Math.min(12, bad.size()))));
        assertTrue(beside > 8_000, "残る節が少ない: " + beside);
    }
}
