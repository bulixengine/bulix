package io.github.bulixengine.whole_page.text;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.V3Fresh;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-345: {@code ::first-letter}（CSS Pseudo 4 §3.2・CSS 2.2 §5.12.2）。以前は名前だけ知っていて描かず、WPT の first-letter の系統（CSS2 の
 * punctuation 303 件ほか）が全て落ちていた。最初の文字（前後の句読点を含む）だけが規則のスタイルで描かれ、残りは持ち主のスタイルのまま。
 * 期待値は描かれた文字の項目の文字列と色・位置（独立に決めた値）と、増分の結果が一から組んだ結果と一致すること。
 */
class FirstLetterTest {
    private static final int GREEN = 0xFF008000, BLACK = 0xFF000000, W = 400, H = 300;
    private static final String CSS = "<style>html,body{margin:0;font:20px/30px monospace;color:#000}"
            + ".fl::first-letter{color:rgb(0,128,0)}</style>";

    /** 文字の項目（座標は文書の絶対位置）。 */
    private static List<TestItem> texts(StandaloneHost v) {
        return TestItems.absolute(TestItems.of(v.ui())).stream().filter(i -> i.text() != null && !i.text().isBlank()).toList();
    }

    private static TestItem text(StandaloneHost v, String s) {
        return texts(v).stream().filter(i -> i.text().equals(s)).findFirst()
                .orElseThrow(() -> new AssertionError("「" + s + "」の項目が無い: " + texts(v).stream().map(TestItem::text).toList()));
    }

    private static StandaloneHost open(String body) {
        StandaloneHost v = new StandaloneHost(CSS + body, W, H, FontResolver.FALLBACK);
        v.ui().flushInvalidation();
        return v;
    }

    @Test
    void onlyTheFirstLetterAndItsPunctuationTakeTheRule() {
        try (StandaloneHost v = open("<div class=fl>(T)est here</div>")) {
            TestItem letter = text(v, "(T)"), rest = text(v, "est here");
            assertEquals(GREEN, letter.color());
            assertEquals(BLACK, rest.color());
            assertEquals(0, letter.x());
            assertTrue(rest.x() >= letter.x() + letter.width() - 1, "残りは文字の箱の後ろ: " + letter + " / " + rest);
            assertEquals(letter.y(), rest.y(), "同じ行");
        }
    }

    @Test
    void theLetterInheritsFromTheBoxThatHoldsIt() {
        // 規則が色を宣言しなければ、文字の箱は文字を持つ span から継ぐ（持ち主の div からではない。CSS Pseudo 4 §3.6）
        try (StandaloneHost v = new StandaloneHost("<style>html,body{margin:0;font:20px/30px monospace}"
                + "div::first-letter{text-decoration:underline}</style><div><span style='color:rgb(0,128,0)'>Ab</span>c</div>",
                W, H, FontResolver.FALLBACK)) {
            v.ui().flushInvalidation();
            assertEquals(GREEN, text(v, "A").color());
            assertEquals(GREEN, text(v, "b").color());
        }
    }

    @Test
    void theFirstLetterIsFoundThroughInlinesBlocksAndBefore() {
        try (StandaloneHost v = open("<div class=fl>  <span><b>xy</b>z</span></div>")) {
            assertEquals(GREEN, text(v, "x").color(), "インライン要素の中へ下りる");
            assertEquals(BLACK, text(v, "y").color());
        }
        try (StandaloneHost v = open("<div class=fl><p style='margin:0'>pq</p><p style='margin:0'>rs</p></div>")) {
            assertEquals(GREEN, text(v, "p").color(), "最初の流れの中のブロックの最初の行");
            assertEquals(BLACK, text(v, "rs").color());
        }
        try (StandaloneHost v = open("<style>.b::before{content:'ab'}</style><div class='fl b'>cd</div>")) {
            assertEquals(GREEN, text(v, "a").color(), "::before の中身も最初の文字になる");
            assertEquals(BLACK, text(v, "cd").color());
        }
    }

    @Test
    void thereIsNoFirstLetterAfterABlockABreakOrAnAtom() {
        for (String body : new String[]{
                "<div class=fl><div></div>Xy</div>", // 行の無いブロックでも最初の行は後ろへ
                "<div class=fl><br>Xy</div>",
                "<div class=fl><span style='display:inline-block'>Q</span>Xy</div>",
        }) {
            try (StandaloneHost v = open(body)) {
                for (TestItem t : texts(v)) assertEquals(BLACK, t.color(), body + ": " + t.text());
            }
        }
    }

    @Test
    void aFloatingLetterIsPlacedAsAFloat() {
        try (StandaloneHost v = open("<style>.fl::first-letter{float:left;font-size:60px;line-height:60px}</style>"
                + "<div class=fl style='width:300px'>Drop cap text</div>")) {
            TestItem letter = text(v, "D"), rest = text(v, "rop cap text");
            assertEquals(GREEN, letter.color());
            assertEquals(0, letter.x());
            assertTrue(rest.x() >= letter.x() + letter.width() - 1, "残りは float の右: " + letter + " / " + rest);
            assertTrue(rest.y() < letter.y() + letter.height(), "残りは float の横に並ぶ");
        }
    }

    /** 変更の後の増分のフレームが、一から組んだものと一致する（箱の位置・スタイルと、表示リストの項目）。 */
    private static void assertFresh(StandaloneHost v, String what) {
        v.ui().flushInvalidation();
        assertNull(FrameOracle.firstDifference(v), what);
        List<TestItem> inc = TestItems.of(v.ui()), fresh = V3Fresh.displayList(v.ui());
        assertEquals(fresh, inc, what);
    }

    @Test
    void incrementalChangesMatchAFreshBuild() {
        String body = "<div id=d class=fl><span id=s>  (ab</span>c <i id=i>tail</i></div><p id=p class=fl>Other</p>";
        List<Consumer<StandaloneHost>> steps = List.of(
                v -> ((HtmlText) v.root().getNodeById("s").children().get(0)).setData("xy"),
                v -> v.root().getNodeById("s").insertBefore(new HtmlText("\u201cQ"), v.root().getNodeById("s").children().get(0)),
                v -> ((HtmlText) v.root().getNodeById("s").children().get(0)).setData("   "),
                v -> ((HtmlElement) v.root().getNodeById("s")).setAttribute("style", "color:rgb(0,0,255);font-size:30px"),
                v -> ((HtmlElement) v.root().getNodeById("d")).setAttribute("class", ""),
                v -> ((HtmlElement) v.root().getNodeById("d")).setAttribute("class", "fl"),
                v -> ((HtmlText) v.root().getNodeById("i").children().get(0)).setData("changed tail"),
                v -> v.root().getNodeById("d").removeChild(v.root().getNodeById("s")),
                v -> ((HtmlElement) v.root().getNodeById("d")).setAttribute("style", "float:left"),
                v -> v.root().getNodeById("d").insertBefore(new HtmlText("New"), v.root().getNodeById("d").children().get(0)),
                v -> ((HtmlText) v.root().getNodeById("p").children().get(0)).setData("..."));
        try (StandaloneHost v = open(body)) {
            assertFresh(v, "初め");
            for (int i = 0; i < steps.size(); i++) {
                steps.get(i).accept(v);
                assertFresh(v, "手順 " + i);
            }
        }
    }

    @Test
    void theLetterRuleChangesOnlyWhatItDeclares() {
        try (StandaloneHost v = open("<style>.big::first-letter{font-size:40px}</style><div id=d class=fl>Hello world</div>")) {
            TestItem before = text(v, "ello world");
            ((HtmlElement) v.root().getNodeById("d")).setAttribute("class", "fl big");
            assertFresh(v, "font-size を足す");
            assertTrue(text(v, "ello world").x() > before.x(), "大きな文字の分だけ残りが右へ");
            ((HtmlElement) v.root().getNodeById("d")).setAttribute("class", "fl");
            assertFresh(v, "戻す");
            assertEquals(before.x(), text(v, "ello world").x());
        }
    }

    @Test
    void aChangeElsewhereInTheContainerDoesNotRelayTheLetterPath() {
        // 持ち主の中の後ろの段落の変更で、最初の段落（文字の箱の道の写し）を組み直さない。規則の無い同じ文書と同じ数だけ整形する
        StringBuilder paras = new StringBuilder();
        for (int i = 0; i < 40; i++) paras.append("<p id=p").append(i).append(" style='margin:0'>Para ").append(i).append("</p>");
        long[] laid = new long[2];
        for (int k = 0; k < 2; k++) {
            try (StandaloneHost v = open("<div class=" + (k == 0 ? "fl" : "none") + ">" + paras + "</div>")) {
                for (int round = 0; round < 3; round++) {
                    long l0 = v.ui().laidOutBoxes();
                    ((HtmlText) v.root().getNodeById("p30").children().get(0)).setData("Changed " + round);
                    v.ui().flushInvalidation();
                    laid[k] = v.ui().laidOutBoxes() - l0;
                }
                if (k == 0) {
                    assertEquals(GREEN, text(v, "P").color());
                    assertFresh(v, "40 段落");
                }
            }
        }
        assertEquals(laid[1], laid[0], "整形し直した箱の数（規則あり / なし）");
    }

    @Test
    void theLetterBoxIsHitAsItsText() {
        try (StandaloneHost v = open("<div class=fl id=d><span id=s>Hello</span></div>")) {
            TestItem h = text(v, "H");
            HtmlNode hit = v.ui().hitTest(h.x() + 2, h.y() + h.height() / 2).node();
            assertNotNull(hit);
            assertTrue(hit == v.root().getNodeById("s") || hit == v.root().getNodeById("d") || hit.parent() == v.root().getNodeById("s"),
                    "文字の箱の上は持ち主かその中の要素: " + hit);
        }
    }
}
