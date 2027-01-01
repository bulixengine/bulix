package io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Text;
import io.github.bulixengine.api.selection.Range;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 範囲の文字の矩形（{@code Range} の {@code getClientRects}・{@code getBoundingClientRect}）と、点の下の要素（{@code elementFromPoint}）。CSSOM View §5・§7。 */
class RangeRectsTest {
    private static final double EPS = 0.75;

    private static View view(String body) {
        View v = BulixEngine.html("<!DOCTYPE html><style>body{margin:0;font:16px/20px sans-serif}</style>" + body).size(400, 200).manualTime().build();
        v.frame(0, true);
        return v;
    }

    private static Range range(Document doc, Element of, int start, int end) {
        Text text = (Text) of.getFirstChild();
        Range r = doc.createRange();
        r.setStart(text, start);
        r.setEnd(text, end);
        return r;
    }

    /** 全ての文字の範囲は、文字を包む行内の箱と同じ所。途中で分けた 2 つは、隙間なく続く。 */
    @Test
    void theRectsOfTextFollowTheGlyphs() {
        try (View v = view("<p style='margin:30px 0 0 40px'><span id=t>Hello world</span></p>")) {
            Document doc = v.window().getDocument();
            Element t = doc.getElementById("t");
            DOMRect box = t.getBoundingClientRect(), all = range(doc, t, 0, 11).getBoundingClientRect();
            assertEquals(box.getX(), all.getX(), EPS);
            assertEquals(box.getWidth(), all.getWidth(), EPS);
            DOMRect a = range(doc, t, 0, 5).getBoundingClientRect(), b = range(doc, t, 5, 11).getBoundingClientRect();
            assertEquals(a.getRight(), b.getX(), EPS);
            assertTrue(a.getWidth() > 0 && b.getWidth() > 0);
        }
    }

    /** 折り返した文字は行ごとに 1 つ。全体の矩形は、それらを包む。 */
    @Test
    void wrappedTextHasOneRectPerLine() {
        try (View v = view("<div id=t style='width:60px'>aaaa bbbb cccc</div>")) {
            Document doc = v.window().getDocument();
            Range r = range(doc, doc.getElementById("t"), 0, 14);
            List<DOMRect> lines = r.getClientRects();
            assertTrue(lines.size() >= 2, () -> "行の数 " + lines.size());
            for (int i = 1; i < lines.size(); i++) assertTrue(lines.get(i).getY() > lines.get(i - 1).getY());
            assertEquals(lines.getLast().getBottom(), r.getBoundingClientRect().getBottom(), EPS);
        }
    }

    /** 潰した範囲は、キャレットの所の幅 0 の矩形。 */
    @Test
    void aCollapsedRangeIsACaret() {
        try (View v = view("<div id=t>Hello</div>")) {
            Document doc = v.window().getDocument();
            Element t = doc.getElementById("t");
            DOMRect caret = range(doc, t, 2, 2).getBoundingClientRect();
            assertEquals(0, caret.getWidth(), 1e-6);
            assertTrue(caret.getHeight() > 0);
            assertEquals(range(doc, t, 0, 2).getBoundingClientRect().getRight(), caret.getX(), EPS);
        }
    }

    /** 矩形はビューポートの座標（スクロールした分だけ動く）。表示しない文字には無い。 */
    @Test
    void theRectsMoveWithScrolling() {
        try (View v = view("<div id=n style='display:none'>none</div><div style='height:300px'></div><div id=t>Hello</div><div style='height:900px'></div>")) {
            Document doc = v.window().getDocument();
            Range r = range(doc, doc.getElementById("t"), 0, 5);
            double before = r.getBoundingClientRect().getY();
            v.window().scrollTo(0, 120);
            v.frame(16, true);
            assertEquals(before - 120, r.getBoundingClientRect().getY(), EPS);
            assertEquals(List.of(), range(doc, doc.getElementById("n"), 0, 4).getClientRects());
            assertEquals(List.of(), range(doc, doc.getElementById("n"), 1, 1).getClientRects());
        }
    }

    /** 手前に描かれた要素を返す。{@code pointer-events: none} は通り抜け、ビューポートの外は null。 */
    @Test
    void elementFromPointFindsTheFrontMost() {
        String box = "position:absolute;width:100px;height:100px;";
        try (View v = view("<div id=a style='" + box + "left:0;top:0;z-index:2'></div><div id=b style='" + box + "left:50px;top:50px'></div>"
                + "<div id=c style='" + box + "left:200px;top:0;pointer-events:none'></div>")) {
            Document doc = v.window().getDocument();
            assertSame(doc.getElementById("a"), doc.elementFromPoint(70, 70));
            assertSame(doc.getElementById("b"), doc.elementFromPoint(120, 120));
            assertSame(doc.getDocumentElement(), doc.elementFromPoint(220, 20));
            assertNull(doc.elementFromPoint(-1, 5));
            assertNull(doc.elementFromPoint(5, 200));
            v.frame(16, true);
            doc.getElementById("a").remove(); // 描く前でも、今の DOM で答える
            assertSame(doc.getElementById("b"), doc.elementFromPoint(70, 70));
        }
    }

    /** 画面の画素の細かさに依らず、CSS の画素で当てる。 */
    @Test
    void thePointIsInCssPixels() {
        try (View v = BulixEngine.html("<!DOCTYPE html><style>body{margin:0}div{height:50px}</style><div id=a></div><div id=b></div>")
                .size(400, 200).devicePixelRatio(2).manualTime().build()) {
            v.frame(0, true);
            Document doc = v.window().getDocument();
            assertSame(doc.getElementById("a"), doc.elementFromPoint(10, 40));
            assertSame(doc.getElementById("b"), doc.elementFromPoint(10, 90));
        }
    }
}
