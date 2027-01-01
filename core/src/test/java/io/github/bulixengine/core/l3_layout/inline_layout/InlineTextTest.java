package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l1_base.text.text_types.FallbackFontFace;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-181 のインライン・文字の完成（計画書 §3.4.1）: 新経路の行組み（{@link InlineLineBuilder}）と内在サイズ（{@link InlineMeasure}）が、
 * 文字の規則（タブ・節ごとの {@code white-space}・{@code pre-wrap} / {@code break-spaces}・{@code letter-spacing}・両端揃え・
 * {@code direction}・{@code text-transform}・内在サイズの語・{@code keep-all} と {@code <wbr>}・ぶら下がる空白）を守ること。
 * 期待値は同じ書体の {@code advance} から求める（書体はヘッドレスの {@link FallbackFontFace#INSTANCE}）。
 */
public class InlineTextTest {
    private static final float EPS = 0.02f;

    /** {@code id} の要素の断片（行の原子の中も探す）。 */
    public static LayoutFragment frag(LayoutFragment f, String id) {
        if (f.box != null && id.equals(f.box.node.getAttribute("id"))) return f;
        if (f.lines != null) {
            for (LineFragment l : f.lines) {
                for (PlacedFragment a : l.atoms()) {
                    LayoutFragment r = frag(a.frag(), id);
                    if (r != null) return r;
                }
            }
        }
        if (f.flow != null) {
            for (FlowChunk c : f.flow.chunks) {
                for (LayoutFragment ch : c.frags) {
                    LayoutFragment r = frag(ch, id);
                    if (r != null) return r;
                }
            }
        }
        return null;
    }

    private static LayoutFragment layout(String body, String id) {
        SpikeView v = new SpikeView("<html><head><style>body{margin:0;font-size:16px}</style></head><body>" + body + "</body></html>", 800, 600);
        LayoutFragment f = frag(v.frame(), id);
        assertNotNull(f, id);
        return f;
    }

    private static float adv(String s, Style st) {
        return FallbackFontFace.INSTANCE.advance(s, st.facts.fontStyle);
    }

    private static String lineText(LineFragment l) {
        StringBuilder sb = new StringBuilder();
        for (LinePiece p : l.pieces()) sb.append(p.string());
        return sb.toString();
    }

    private static Style textStyle(LayoutFragment f) {
        return f.lines[0].pieces()[0].text().style;
    }

    @Test
    void tabsAdvanceToTabSizeStops() {
        LayoutFragment f = layout("<div id=t style=\"white-space:pre;tab-size:4\">ab\tc\t\td</div>", "t");
        Style st = textStyle(f);
        float sp = adv(" ", st), tab = 4 * sp;
        LinePiece[] p = f.lines[0].pieces();
        assertEquals(3, p.length, "タブは文字片に含めない（片はタブで切れる）");
        float c = InlineFlow.tabStop(adv("ab", st), tab, sp);
        assertEquals(c, p[1].x(), EPS, "c は ab の後の次のタブ位置");
        float d = InlineFlow.tabStop(InlineFlow.tabStop(c + adv("c", st), tab, sp), tab, sp);
        assertEquals(d, p[2].x(), EPS, "連続するタブはそれぞれ次の位置へ");
    }

    /**
     * 保たれた空白だけの行は空の行ではない（CSS Text 3 §4.1.2・CSS 2.2 §9.4.2）。BX-353 の Chrome との表示の照合で見つけた（voidwave.html の
     * コードの空行 {@code <span class="ln"> </span>} が高さ 0 になり、下の要素が 68px 上にずれた。原因はパーサが要素の先頭の空白だけの文字を
     * 捨てていたこと）。期待の値は Chrome 159 の実測（line-height 20px）: 空白 1 つは pre・pre-wrap・break-spaces で 1 行、pre-line と normal
     * では畳まれて 0。改行 1 つは 1 行、2 つは 2 行。
     */
    @Test
    void aLineOfOnlyPreservedSpacesHasTheLineHeight() {
        String[][] cases = { // white-space, 中身, 高さ
                {"pre", " ", "20"}, {"pre-wrap", " ", "20"}, {"break-spaces", " ", "20"}, {"pre-line", " ", "0"}, {"normal", " ", "0"},
                {"pre", "\n", "20"}, {"pre-wrap", "\n", "20"}, {"pre-line", "\n", "20"}, {"pre", "\n\n", "40"}, {"pre-line", "\n\n", "40"},
                {"pre", "a\n", "20"}};
        for (String[] c : cases) {
            LayoutFragment f = layout("<div id=t style=\"line-height:20px\"><div id=a style=\"white-space:" + c[0] + "\">" + c[1] + "</div>"
                    + "<span id=b style=\"display:block;white-space:" + c[0] + "\">" + c[1] + "</span></div>", "t");
            String what = c[0] + " の " + c[1].replace("\n", "\\n").replace(" ", "空白");
            assertEquals(Float.parseFloat(c[2]), frag(f, "a").height, EPS, what + " の div");
            assertEquals(Float.parseFloat(c[2]), frag(f, "b").height, EPS, what + " の display:block の span");
        }
    }

    @Test
    void tabSizeAcceptsLengths() {
        LayoutFragment f = layout("<div id=t style=\"white-space:pre;tab-size:50px\">a\tb</div>", "t");
        assertEquals(50f, f.lines[0].pieces()[1].x(), EPS);
    }

    @Test
    void collapsedSpaceDecidesBreakByItsOwnWhiteSpace() {
        // nowrap の容器でも、normal の span の空白の後は折り返せる（CSS Text 3 §5: 機会はその空白の white-space が決める）
        String w = "width:60px";
        LayoutFragment wraps = layout("<div id=t style=\"" + w + ";white-space:nowrap\"><span style=\"white-space:normal\">"
                + "<span style=\"white-space:nowrap\">12345</span> </span>67890</div>", "t");
        assertEquals(2, wraps.lines.length);
        LayoutFragment stays = layout("<div id=t style=\"" + w + ";white-space:nowrap\">12345 67890</div>", "t");
        assertEquals(1, stays.lines.length, "nowrap の空白の後は折り返さない");
        // normal の容器の中の nowrap の span: 後ろの normal の空白で折り返す
        LayoutFragment after = layout("<div id=t style=\"" + w + "\"><span style=\"white-space:nowrap\">12345</span> 67890</div>", "t");
        assertEquals(2, after.lines.length);
    }

    @Test
    void elementBoundaryInsideAWordIsNotABreak() {
        LayoutFragment f = layout("<div id=t style=\"width:10px\">ab<span>cd</span>ef</div>", "t");
        assertEquals(1, f.lines.length, "h<span></span>ighway は 1 語");
    }

    @Test
    void preWrapWrapsAndHangsTrailingSpaces() {
        LayoutFragment probe = layout("<div id=t style=\"white-space:pre-wrap\">aaa bbb</div>", "t");
        float aaa = adv("aaa", textStyle(probe));
        LayoutFragment f = layout("<div id=t style=\"white-space:pre-wrap;width:" + aaa + "px\">aaa bbb</div>", "t");
        assertEquals(2, f.lines.length);
        assertEquals("aaa ", lineText(f.lines[0]), "後ろの空白は行末にぶら下がって行に残る");
        assertEquals("bbb", lineText(f.lines[1]));
        LayoutFragment pre = layout("<div id=t style=\"white-space:pre;width:" + aaa + "px\">aaa bbb</div>", "t");
        assertEquals(1, pre.lines.length, "pre は折り返さない");
    }

    @Test
    void breakSpacesKeepSpacesWithWidthAndBreakAfterEach() {
        LayoutFragment probe = layout("<div id=t style=\"white-space:pre-wrap\">123</div>", "t");
        float w = adv("123 ", textStyle(probe));
        LayoutFragment f = layout("<div id=t style=\"white-space:break-spaces;width:" + w + "px\">123    8</div>", "t");
        assertEquals(2, f.lines.length);
        assertEquals("123 ", lineText(f.lines[0]), "空白 1 つまで入る（幅を取る）");
        assertEquals("   8", lineText(f.lines[1]), "残りの空白は次の行の頭に残る");
    }

    @Test
    void letterSpacingIsAddedAfterEveryCharacterOfAnElement() { // Chrome・Firefox と同じ（節の割り方で幅が変わらない。BX-308 ②）
        LayoutFragment f = layout("<div id=t>a<span style=\"letter-spacing:10px\">aa</span>a</div>", "t");
        LinePiece[] p = f.lines[0].pieces();
        assertEquals(3, p.length);
        Style span = p[1].text().style;
        float aa = adv("aa", span); // 文字ごとに 10px 足した幅
        assertEquals(adv("aa", textStyle(f)) + 20f, aa, EPS, "書体の advance は文字ごとに letter-spacing を足す");
        assertEquals(aa, p[1].width(), EPS, "要素の最後の文字の後ろにも 10px を足す");
        assertEquals(p[1].x() + aa, p[2].x(), EPS);
    }

    @Test
    void letterSpacingDoesNotMakeShrinkToFitWrap() {
        // 内在サイズ（max-content）と行組みが同じ幅を使うので、縮小して合わせた inline-block の中で折り返さない
        LayoutFragment f = layout("<div><div id=t style=\"display:inline-block;white-space:pre-wrap;letter-spacing:10px\"><span>1. a</span><span>\n</span></div></div>", "t");
        assertEquals(1, f.lines.length);
    }

    @Test
    void justifySpreadsSoftWrappedLinesButNotTheLast() {
        String words = "alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu";
        LayoutFragment f = layout("<p id=t style=\"width:200px;text-align:justify\">" + words + "</p>", "t");
        assertTrue(f.lines.length >= 3);
        for (int i = 0; i < f.lines.length; i++) {
            LineFragment l = f.lines[i];
            LinePiece last = l.pieces()[l.pieces().length - 1];
            float end = l.x() + last.x() + last.width();
            if (i < f.lines.length - 1) assertEquals(200f, end, 0.5f, "折り返した行は両端まで: 行 " + i);
            else assertTrue(end < 199f, "最終行は揃えない");
        }
        LayoutFragment all = layout("<p id=t style=\"width:200px;text-align:justify;text-align-last:justify\">" + words + "</p>", "t");
        LineFragment l = all.lines[all.lines.length - 1];
        LinePiece last = l.pieces()[l.pieces().length - 1];
        assertEquals(200f, l.x() + last.x() + last.width(), 0.5f, "text-align-last: justify は最終行も揃える");
    }

    /**
     * {@code &nbsp;} は折り返しの機会ではないが両端揃えの語の区切り（CSS Text 3 §7.3.1）。以前は機会の判定だけが数えて片を割らなかったので、
     * {@code &nbsp;} だけで語を繋いだ行は揃わなかった（BX-345 ⑫。WPT css-text/text-align の {@code *-last-*}）。
     */
    @Test
    void justifySpreadsAtNoBreakSpaces() {
        for (String dir : new String[]{"ltr", "rtl"}) {
            LayoutFragment f = layout("<p id=t dir=" + dir + " style=\"width:200px;text-align-last:justify\">ab&nbsp;cd&nbsp;ef</p>", "t");
            assertEquals(1, f.lines.length);
            LineFragment l = f.lines[0];
            LinePiece[] p = l.pieces();
            assertEquals(3, p.length, dir + ": &nbsp; の後ろで割る");
            float left = Float.MAX_VALUE, right = -Float.MAX_VALUE;
            for (LinePiece q : p) {
                left = Math.min(left, l.x() + q.x());
                right = Math.max(right, l.x() + q.x() + q.width());
            }
            assertEquals(0f, left, 0.5f, dir);
            assertEquals(200f, right, 0.5f, dir + ": 両端まで伸びる");
        }
    }

    /** 行末にぶら下がる {@code pre-wrap} の空白は揃えの機会にならず、最後の語の右端が行の右端に揃う（BX-345 ⑫）。 */
    @Test
    void justifyDoesNotSpreadIntoHangingSpaces() {
        String words = "alpha  beta  gamma  delta  epsilon  zeta  eta  theta  iota  kappa  lambda  mu";
        LayoutFragment f = layout("<p id=t style=\"width:200px;white-space:pre-wrap;text-align:justify\">" + words + "</p>", "t");
        assertTrue(f.lines.length >= 3);
        for (int i = 0; i < f.lines.length - 1; i++) {
            LinePiece[] p = l(f, i);
            int n = p.length;
            assertEquals(" ", text(p[n - 1]), "行末の 2 つ目の空白は 1 字の小片: 行 " + i);
            assertTrue(text(p[n - 2]).endsWith(" ") && !text(p[n - 2]).isBlank());
            // 最後の語の片は空白を 1 つ含む。字の右端 = 片の右端 - 空白 1 字の幅
            float ink = f.lines[i].x() + p[n - 2].x() + p[n - 2].width() - p[n - 1].width();
            assertEquals(200f, ink, 0.5f, "折り返した行の最後の語は右端まで: 行 " + i);
        }
    }

    private static LinePiece[] l(LayoutFragment f, int i) {
        return f.lines[i].pieces();
    }

    private static String text(LinePiece p) {
        return p.text().text.substring(p.start(), p.end());
    }

    @Test
    void justifyUsesGapsBetweenIdeographsAndBeforeForcedBreaks() {
        LayoutFragment f = layout("<p id=t style=\"width:200px;text-align-last:justify\">東京<br>京城</p>", "t");
        assertEquals(2, f.lines.length);
        for (LineFragment l : f.lines) {
            LinePiece[] p = l.pieces();
            assertEquals(2, p.length, "字ごとに割る");
            assertEquals(0f, p[0].x(), EPS);
            assertEquals(200f, p[1].x() + p[1].width(), 0.5f, "強制改行の前の行も text-align-last で揃える");
        }
    }

    @Test
    void startAndEndFollowDirection() {
        LayoutFragment rtl = layout("<div id=t style=\"direction:rtl;width:300px\">abc</div>", "t");
        LineFragment l = rtl.lines[0];
        assertEquals(300f, l.x() + l.width(), 0.5f, "rtl の start は右");
        LayoutFragment end = layout("<div id=t style=\"width:300px;text-align:end\">abc</div>", "t");
        assertEquals(300f, end.lines[0].x() + end.lines[0].width(), 0.5f, "ltr の end は右");
    }

    @Test
    void textTransformIsAppliedOnTheInputSide() {
        LayoutFragment f = layout("<div id=t><span style=\"text-transform:uppercase\">abc</span> <span style=\"text-transform:capitalize\">hello world</span>"
                + " <span style=\"text-transform:lowercase\">XYZ</span>​</div>", "t");
        LinePiece[] p = f.lines[0].pieces();
        assertEquals(List.of("ABC", "Hello World", "xyz"), List.of(p[0].string(), p[1].string(), p[2].string()),
                "uppercase・capitalize・lowercase");
        // ゼロ幅の空白は折り返しの機会として中身に残し、幅 0 の片になる（BX-345 ⑰。以前は箱の中身から除いた）
        assertEquals(4, p.length);
        assertEquals("\u200B", p[3].string());
        assertEquals(0f, p[3].width(), 0.001f);
    }

    @Test
    void textTransformChangeRebuildsTheTextIncrementally() {
        SpikeView v = new SpikeView("<html><body><div id=t>abc <b>def</b></div></body></html>", 400, 300);
        v.frame();
        ((HtmlElement) v.byId("t")).setAttribute("style", "text-transform:uppercase");
        List<String> inc = SpikeView.dump(v.frame());
        assertEquals(SpikeView.dump(v.scratch()), inc);
        LayoutFragment f = frag(v.layout.root(), "t");
        LinePiece[] p = f.lines[0].pieces();
        assertEquals("ABC", p[0].string());
        assertEquals("DEF", p[1].string());
    }

    @Test
    void intrinsicSizeKeywordsForWidth() {
        LayoutFragment max = layout("<div id=t style=\"width:max-content;border:1px solid\">中文<span>中文</span></div>", "t");
        Style st = textStyle(max);
        assertEquals(adv("中文中文", st) + 2, max.width, EPS);
        LayoutFragment min = layout("<div id=t style=\"width:min-content;border:1px solid\">中文<span>中文</span></div>", "t");
        assertEquals(adv("中", st) + 2, min.width, EPS, "要素の境目の字の間も機会（min-content は 1 字）");
        assertEquals(4, min.lines.length);
        LayoutFragment fit = layout("<div style=\"width:30px\"><div id=t style=\"width:fit-content\">aaa bbb ccc</div></div>", "t");
        float a = adv("aaa", textStyle(fit));
        assertEquals(Math.max(a, Math.min(30f, adv("aaa bbb ccc", textStyle(fit)))), fit.width, EPS, "fit-content = min(max(min, 使える幅), max)");
    }

    @Test
    void keepAllHoldsAcrossElementsAndWbrBreaks() {
        LayoutFragment one = layout("<div id=t style=\"width:min-content;word-break:keep-all\">東京へ<span>行きましょう。</span></div>", "t");
        assertEquals(1, one.lines.length, "keep-all は要素の境目の和文の間も割らない");
        LayoutFragment two = layout("<div id=t style=\"width:min-content;word-break:keep-all\">東京へ<wbr>行きましょう。</div>", "t");
        assertEquals(2, two.lines.length, "<wbr> は機会");
        assertEquals("行きましょう。", lineText(two.lines[1]));
    }

    @Test
    void trailingOtherSpaceSeparatorsHang() {
        LayoutFragment f = layout("<div id=t style=\"width:min-content;white-space:nowrap\">abc </div>", "t");
        assertEquals(adv("abc", textStyle(f)), f.width, EPS, "行末の U+1680 は内在サイズに数えない");
    }

    @Test
    void inlineBlockAfterABlockSitsOnItsLine() {
        // 混在の流れの匿名の塊の中の原子は、その行の位置（前のブロックの下）に置かれる
        SpikeView v = new SpikeView("<html><body style=\"margin:0\"><p style=\"margin:0;height:30px\">x</p>"
                + "<div id=a style=\"display:inline-block;width:40px;height:20px\"></div></body></html>", 400, 300);
        float[] a = SpikeView.find(v.frame(), "a");
        assertNotNull(a);
        assertTrue(a[1] >= 30f, "原子は p の下: y=" + a[1]);
    }

    @Test
    void collapseThroughBlockSitsAtTheParentEdgeWhenMarginsCollapse() {
        // 中身が float だけの p（高さ 0）は、余白を親と相殺するなら親の上端に来る（CSS 2 §8.3.1）
        String doc = "<html><body style=\"margin:0\"><div id=o%s><p id=p style=\"margin:16px 0\"><span id=f style=\"float:left;width:10px;height:10px\"></span></p></div></body></html>";
        LayoutFragment collapsed = new SpikeView(String.format(doc, ""), 400, 300).frame();
        float oy = SpikeView.find(collapsed, "o")[1];
        assertEquals(16f, oy, EPS, "親は相殺した余白の分だけ下がる");
        assertEquals(oy, SpikeView.find(collapsed, "p")[1], EPS, "p は親の上端");
        assertEquals(oy, SpikeView.find(collapsed, "f")[1], EPS, "float は p の内容の上端");
        LayoutFragment padded = new SpikeView(String.format(doc, " style=\"padding-top:1px\""), 400, 300).frame();
        float py = SpikeView.find(padded, "o")[1];
        assertEquals(0f, py, EPS);
        assertEquals(1f + 16f, SpikeView.find(padded, "p")[1], EPS, "相殺しない親では、p は自分の上の余白の下");
    }

    @Test
    void measureAndLayoutAgreeOnShrinkToFit() {
        // 内在サイズで決めた幅で組むと、どの文書でも max-content の幅なら 1 行に収まる
        String[] bodies = {
                "a<span style=\"letter-spacing:3px\">bc</span> d",
                "<span style=\"white-space:pre-wrap\">x  y\tz</span>",
                "東京<span>へ</span>行き",
                "<span style=\"white-space:nowrap\">12345</span> 67890<wbr>abc",
                "one <b>two</b> three",
        };
        for (String b : bodies) {
            LayoutFragment f = layout("<div><div id=t style=\"display:inline-block;tab-size:3\">" + b + "</div></div>", "t");
            assertEquals(1, f.lines.length, b);
        }
        List<String> fails = new ArrayList<>();
        for (String b : bodies) { // min-content の幅で組むと、どの塊も 1 行に収まる（塊の途中で割れない）
            LayoutFragment f = layout("<div id=t style=\"width:min-content\">" + b + "</div>", "t");
            for (LineFragment l : f.lines) {
                for (LinePiece p : l.pieces()) {
                    String s = p.string().stripTrailing();
                    if (!s.isEmpty() && adv(s, p.text().style) > f.width + 0.5f) fails.add(b + " 片 [" + s + "] が幅 " + f.width + " を超える");
                }
            }
        }
        assertEquals(List.of(), fails);
    }

    @Test
    void textWrapBalanceKeepsTheLineCountAndEvensTheLines() {
        // 貪欲なら "aa bb cc" / "dd"。balance は行数（2）を変えずに折り返しの幅を狭め、"aa bb" / "cc dd" にする（CSS Text 4 §6.1）
        LayoutFragment probe = layout("<div id=t>x</div>", "t");
        Style st = probe.box.style;
        float w = adv("aa bb cc", st) + 2;
        for (String mode : new String[]{"text-wrap:balance", "text-wrap-style:balance"}) {
            LayoutFragment f = layout("<div id=t style=\"width:" + w + "px;" + mode + "\">aa bb cc dd</div>", "t");
            assertEquals(2, f.lines.length, mode);
            assertEquals("aa bb", lineText(f.lines[0]).stripTrailing(), mode);
            assertEquals("cc dd", lineText(f.lines[1]).stripTrailing(), mode);
        }
        LayoutFragment greedy = layout("<div id=t style=\"width:" + w + "px\">aa bb cc dd</div>", "t");
        assertEquals("aa bb cc", lineText(greedy.lines[0]).stripTrailing());
        // 揃えは元の幅のまま: 右揃えの行の右端は箱の右端
        LayoutFragment right = layout("<div id=t style=\"width:" + w + "px;text-wrap:balance;text-align:right\">aa bb cc dd</div>", "t");
        assertEquals(w, right.lines[0].x() + right.lines[0].width(), 0.05f);
    }

    @Test
    void wordSpacingWidensEachWordSeparator() {
        // word-spacing は語の区切りの空白ごとに足す（CSS Text 3 §8.1）。行の片の位置と、縮小して合わせた幅（内在サイズ）の両方
        LayoutFragment f = layout("<div><div id=t style=\"display:inline-block;word-spacing:10px\">aa bb cc</div></div>", "t");
        Style st = f.box.style;
        LineFragment l = f.lines[0];
        assertEquals(3, l.pieces().length);
        assertEquals(adv("aa ", st) + 10, l.pieces()[1].x(), EPS);
        assertEquals(adv("aa bb ", st) + 20, l.pieces()[2].x(), EPS);
        assertEquals(adv("aa bb cc", st) + 20, f.width, EPS);
        // % は自分の書体の大きさ（16px）が基準: 50% = 8px
        LayoutFragment pct = layout("<div><div id=t style=\"display:inline-block;word-spacing:50%\">aa bb</div></div>", "t");
        assertEquals(adv("aa ", st) + 8, pct.lines[0].pieces()[1].x(), EPS);
    }

    @Test
    void capitalizeDoesNotStartAWordThatContinuesAcrossAnElement() {
        // p<b>ass</b>: ass は語の続きなので大文字にしない。空白の後の語・ブロックの境目の後は大文字
        SpikeView v = new SpikeView("<html><head><style>body{margin:0} .c{text-transform:capitalize}</style></head><body>"
                + "<p id=p class=c>foo<b>bar</b> baz</p><div class=c><p>x</p><p id=q>yes</p></div></body></html>", 800, 600);
        LayoutFragment r = v.frame();
        assertEquals("FoobarBaz", lineText(frag(r, "p").lines[0]).replace(" ", "")); // 片の間の空白は片に入らない
        assertEquals("Yes", lineText(frag(r, "q").lines[0]).trim());
        // 前の節の文字が変わると続きの判定も変わる: capitalize を使う文書は全体を作り直すので最初から作った結果と同じ
        v.byId("p").children().get(0).updateTextContent("foo ");
        LayoutFragment inc = v.frame();
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
        assertTrue(lineText(frag(inc, "p").lines[0]).contains("Bar"));
    }

    /**
     * {@code text-align: match-parent} は親の算出値の start / end を親の {@code direction} で解いた left / right になり、子孫はそれを
     * 継承する（CSS Text 3 §7.1。算出値の段階で解くので、新経路の行組みは親を辿らない）。
     */
    @Test
    void matchParentResolvesStartAgainstTheParentDirection() {
        String atom = "<span id=a style='display:inline-block;width:20px;height:5px'></span>";
        SpikeView v = new SpikeView("<html><body style='margin:0'><div dir=rtl style='text-align:start;width:200px'>"
                + "<div dir=ltr style='text-align:match-parent'>" + atom + "<div id=g>" + atom.replace("id=a", "id=b") + "</div></div></div>"
                + "<div dir=ltr style='text-align:end;width:200px'><div dir=rtl style='text-align:match-parent'>"
                + atom.replace("id=a", "id=c") + "</div></div></body></html>", 800, 600);
        LayoutFragment r = v.frame();
        assertEquals(180, SpikeView.find(r, "a")[0], EPS); // 親の start は rtl で right
        assertEquals(180, SpikeView.find(r, "b")[0], EPS); // 子孫は解いた right を継承する（自分の ltr で start に戻さない）
        assertEquals(180, SpikeView.find(r, "c")[0], EPS); // 親の end は ltr で right
    }
}
