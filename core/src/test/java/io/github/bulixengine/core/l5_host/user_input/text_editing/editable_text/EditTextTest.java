package io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/** 編集の根の平文と、その位置と DOM の境界点の対応（{@link EditText}。BX-381）。 */
class EditTextTest {
    /** 平文は、見える文字・行を割る改行・1 つの物（{@code *}）だけで、要素の分け方と描かれない空白によらない。 */
    @Test
    void readsWhatIsVisible() {
        String[][] documents = {
                {"ab", "ab"},
                {"<b>a</b><i>b</i>", "ab"},
                {"  a \n b  ", "a b"},
                {"<b>a </b> b", "a b"},
                {"<div>ab</div>\n  <div>cd</div>", "ab\ncd"},
                {"ab<div>cd</div>ef", "ab\ncd\nef"},
                {"ab<br>cd", "ab\ncd"},
                {"ab<br>", "ab"}, // 最後の <br> は行を割らない
                {"ab<br><br>", "ab\n"},
                {"<div>ab</div><div><br></div><div>cd</div>", "ab\n\ncd"},
                {"<div>ab</div><div></div><div>cd</div>", "ab\ncd"}, // 中身の無いブロックに高さは無い
                {"", ""},
                {"a<img>b", "a*b"},
                {"a<hr>b", "a\n*\nb"},
                {"a<img style='display:block'>b", "a\n*\nb"},
                {"a<img style='float:left'> b", "a* b"},
                {"a<span contenteditable=false>IS</span>b", "a*b"},
                {"a<div contenteditable=false><p>BL</p></div>b", "a\n*\nb"},
                {"<pre>a \n  b\n</pre>", "a \n  b"},
                {"<span style='white-space:pre-line'>a  \n  b</span>", "a\nb"},
                {"a<span style='display:none'>x</span>b", "ab"},
                {"a<span style='display:contents'><div>x</div></span>b", "a\nx\nb"},
                {"<table><tr><td>a<td>b<tr><td><td>c</table>", "a\nb\n\nc"},
                {"<ul><li>a<li></ul>", "a\n"},
                {"<span style='text-transform:uppercase'>stra\u00dfe</span>", "stra\u00dfe"}, // 描く字は SS でも、位置は元の字
                {"a <span style='display:inline-block'> b <br> c </span> d", "a b\nc d"},
                {"a<span style='display:inline-block'></span>b", "ab"},
                {"a<button></button>b", "a*b"},
                {"a<select><option>x</select>b", "a*b"},
        };
        for (String[] d : documents) {
            try (EditLab lab = new EditLab("true", d[0])) {
                assertEquals(d[1], lab.text.text().replace(EditParagraph.OBJECT, '*'), d[0]);
            }
        }
    }

    /** キャレットの境界点は、同じ行の前の文字の終わりを先に選ぶ（打つ文字が、前の文字と同じ書式の中に入る）。 */
    @Test
    void putsTheCaretBehindThePreviousLetter() {
        String[][] documents = {
                {"<b>a</b><i>b</i>", "0/0:0 0/0:1 1/0:1"},
                {"<div>a</div><div>b</div>", "0/0:0 0/0:1 1/0:0 1/0:1"},
                {"a<br>b", "0:0 0:1 2:0 2:1"},
                {"a<br><br>", "0:0 0:1 .:2"},
                {"<div><br></div>", "0:0"},
                {"a<img>", "0:0 0:1 .:2"},
                {"<img><img>", ".:0 .:1 .:2"},
                {"a<hr>b", "0:0 0:1 .:1 .:2 2:0 2:1"},
                {"  a   b  ", "0:2 0:3 0:4 0:7"},
        };
        for (String[] d : documents) {
            try (EditLab lab = new EditLab("true", d[0])) {
                List<String> points = new ArrayList<>();
                for (int i = 0; i <= lab.text.length(); i++) points.add(lab.path(lab.text.caretAt(i)));
                assertEquals(d[1], String.join(" ", points), d[0]);
            }
        }
    }

    /**
     * どんな木でも、位置と境界点が行き来でき（同じ境界点でしか表せない 2 つの位置は、物の隣の行の端だけ）、文書の順に並ぶ。DOM を変えた後に前回の物を
     * 使い回して作ったものは、最初から作ったものと同じ。
     */
    @Test
    void everyPositionHasItsBoundaryPoint() {
        List<String> bad = new ArrayList<>();
        for (int seed = 0; seed < 4_000; seed++) {
            Random r = new Random(seed);
            String html = EditLab.document(r);
            try (EditLab lab = new EditLab("true", html)) {
                String why = violation(lab, lab.text);
                for (int k = 0; k < 4 && why == null; k++) {
                    mutate(lab.host, r);
                    EditText now = lab.read();
                    why = difference(now, EditText.of(lab.view.boxOf(lab.host), null));
                    if (why == null) why = violation(lab, now);
                }
                if (why != null) bad.add(seed + " " + EditLab.shown(html) + " → " + lab.snapshot() + "\n  " + EditLab.shown(lab.text.text()) + "\n  " + why);
            }
        }
        assertEquals(0, bad.size(), bad.size() + " 通り:\n" + String.join("\n", bad.subList(0, Math.min(20, bad.size()))));
    }

    /** 1 つの文字を変えても、その段落と祖先のブロックのほかは前回の物のまま（1 回の編集の費用は、文書の長さによらない）。 */
    @Test
    void keepsEverythingButTheChangedParagraph() {
        StringBuilder html = new StringBuilder();
        for (int i = 0; i < 30; i++) html.append("<div>").append("<p>ab <b>cd</b></p>".repeat(10)).append("</div>");
        try (EditLab lab = new EditLab("true", html.toString())) {
            Set<Object> before = parts(lab.text.root, Collections.newSetFromMap(new IdentityHashMap<>()));
            assertEquals(1 + 30 + 300 * 2, before.size());
            ((HtmlText) lab.host.children().get(12).children().get(3).children().getFirst()).replaceData(1, 0, "x");
            EditText was = lab.text, now = lab.read();
            Set<Object> fresh = parts(now.root, Collections.newSetFromMap(new IdentityHashMap<>()));
            fresh.removeAll(before);
            assertEquals(4, fresh.size(), "変わった段落と、それを囲む p・div・編集の根だけ: " + fresh);
            assertEquals(was.length() + 1, now.length());
            assertSame(now, lab.read(), "何も変わらなければ、同じ物");
        }
    }

    /** 描かれない空白だけが変わっても、位置は元の文字列の今の所を指す（箱は、描く文字が同じでも元の文字列が違えば別の物）。 */
    @Test
    void followsSpacesThatAreNotDrawn() {
        try (EditLab lab = new EditLab("true", "a b")) {
            HtmlText t = (HtmlText) lab.host.children().getFirst();
            assertEquals("0:3", lab.path(lab.text.caretAt(3)));
            t.setData("  a   b");
            EditText now = lab.read();
            assertEquals("a b", now.text());
            assertEquals("0:7", lab.path(now.caretAt(3)));
            assertEquals(2, now.offsetOf(lab.point("0:6")));
        }
    }

    /** 編集の状態の問いで組むのは、編集の根か祖先が変わったときだけ（文書のほかの所が毎フレーム変わっても、キャレットのために組み直さない）。 */
    @Test
    void readingDoesNotLayOutTheRestOfTheDocument() {
        try (EditLab lab = new EditLab("true", "ab", "<p id=clock>1</p>")) {
            HtmlNode clock = lab.view.findNode("clock");
            BoxNode was = lab.view.boxOf(clock);
            clock.setTextContent("2");
            lab.view.queryFrame(lab.host);
            assertSame(was, lab.view.boxOf(clock));
            ((HtmlText) lab.host.children().getFirst()).replaceData(0, 0, "x");
            lab.view.queryFrame(lab.host);
            assertEquals("xab", EditText.of(lab.view.boxOf(lab.host), null).text());
            assertNotSame(was, lab.view.boxOf(clock), "組むときは、溜まった変更を全部組む");
        }
    }

    private static Set<Object> parts(EditPart part, Set<Object> out) {
        out.add(part);
        if (part instanceof EditBlock b) for (EditPart p : b.parts) parts(p, out);
        return out;
    }

    /** {@code t} の全ての位置と境界点の約束（破れていれば、その理由）。 */
    @Nullable
    static String violation(EditLab lab, EditText t) {
        String text = t.text();
        DomPoint prev = null;
        for (int i = 0; i <= t.length(); i++) {
            EditBlock.Place p = t.place(i);
            if (p.offset() != i) return "place " + i + " → " + p.offset();
            if (!text.startsWith(p.line().text, p.base())) return "段落の文字が平文と違う " + i;
            if (t.charAt(i) != (i < text.length() ? text.charAt(i) : '\n')) return "charAt " + i;
            DomPoint c = t.caretAt(i), s = t.pointAt(i, false);
            if (prev != null && DomSelectionNav.compare(prev, c) > 0) return "順 " + i + ": " + lab.path(prev) + " > " + lab.path(c);
            prev = c;
            if (p.line().island) continue; // 編集できない部分の行に、キャレットは止まらない
            int back = t.offsetOf(c), start = t.offsetOf(s);
            if (back != i && (!besideAnObject(t, i) || !t.caretAt(back).equals(c))) return "caretAt " + i + " " + lab.path(c) + " → " + back;
            if (start != i && !t.pointAt(start, false).equals(s) && !t.caretAt(start).equals(s)) return "pointAt " + i + " " + lab.path(s) + " → " + start;
        }
        int at = 0;
        for (DomPoint p : lab.points()) {
            int o = t.offsetOf(p);
            if (o < at) return "offsetOf が戻る " + lab.path(p) + ": " + o + " < " + at;
            at = o;
        }
        return null;
    }

    /** 物の隣の、行の端か（物の後ろと次の行の物の手前は、同じ境界点になりうる）。 */
    private static boolean besideAnObject(EditText t, int i) {
        return (t.lineStart(i) == i || t.lineEnd(i) == i) && (i > 0 && t.charAt(i - 1) == EditParagraph.OBJECT || t.charAt(i) == EditParagraph.OBJECT);
    }

    /** 2 つの平文の、文字と境界点の違い（同じなら null）。 */
    @Nullable
    static String difference(EditText a, EditText b) {
        if (!a.text().equals(b.text())) return "使い回した平文が違う: " + EditLab.shown(a.text()) + " / " + EditLab.shown(b.text());
        for (int i = 0; i <= a.length(); i++) {
            if (!a.caretAt(i).equals(b.caretAt(i)) || !a.pointAt(i, false).equals(b.pointAt(i, false))) return "使い回した平文の境界点が違う " + i;
        }
        return null;
    }

    /** 節を外す・文字を足す・節を写す・見え方を変える、のどれか。 */
    private static void mutate(HtmlNode host, Random r) {
        List<HtmlNode> all = new ArrayList<>();
        EditLab.copy(host, 0, all, new ArrayList<>());
        HtmlNode n = all.get(r.nextInt(all.size()));
        assertTrue(n.isConnected());
        switch (r.nextInt(4)) {
            case 0 -> {
                if (n != host) n.parent().removeChild(n);
            }
            case 1 -> {
                if (n instanceof HtmlText t) t.replaceData(r.nextInt(t.getLength() + 1), 0, r.nextBoolean() ? " q" : "z\n");
            }
            case 2 -> {
                if (n != host) n.parent().insertBefore(n.cloneNode(true), n);
            }
            default -> {
                if (n != host && n.nodeType == NodeType.ELEMENT) n.setAttribute("style", r.nextBoolean() ? "display:block" : "white-space:pre-wrap");
            }
        }
    }
}
