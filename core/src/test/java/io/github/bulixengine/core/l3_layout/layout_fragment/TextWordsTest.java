package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l1_base.text.text_types.FontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 折り返す文字の節の、行の幅に依らない測定の使い回し（{@code TextWords}。BX-355）: 幅を変えるたび・文字とスタイルを変えるたびに、行の割り方と位置が
 * 一から組んだものと同じ。2 度目に組む節だけが覚え、覚えた後の幅の変更は語の幅を引き直さない。
 */
class TextWordsTest {
    private static final String[] TEXTS = {
            "The quick brown fox jumps over the lazy dog and keeps running through the wide field until dusk.",
            "co\u00ADop\u00ADer\u00ADa\u00ADtion with soft hy\u00ADphens in a long sen\u00ADtence that wraps",
            "\u65E5\u672C\u8A9E\u306E\u6587\u7AE0\u306F\u3001\u5B57\u306E\u9593\u3067\u6298\u308A\u8FD4\u3059\u3002\u300C\u62EC\u5F27\u300D\u3082\u542B\u3080 mixed latin \u3000 words",
            "  leading and   collapsed    spaces\n and newlines  here ", "averyveryverylongwordthatdoesnotfitanywhere short tail words",
            "\u05E9\u05DC\u05D5\u05DD mixed bidi text \u05E2\u05D5\u05DC\u05DD (1) end of the line", "one"};
    private static final String[] STYLES = {"", "letter-spacing:1px", "word-spacing:5px", "white-space:pre-line", "white-space:pre-wrap", "white-space:nowrap",
            "overflow-wrap:anywhere", "word-break:break-all", "word-break:keep-all", "line-break:anywhere", "hyphens:none", "font-size:19px", "text-indent:20px",
            "text-align:justify", "line-height:30px", "text-wrap:balance", "text-transform:uppercase", "writing-mode:vertical-rl;height:120px", "direction:rtl"};

    private static String page(int n) {
        StringBuilder sb = new StringBuilder("<html><head><style>body{margin:0;font:13px sans-serif} .f::first-line{font-size:18px;letter-spacing:2px} .i{display:inline-block;width:20px;height:9px}"
                + " .c{display:flex} .c p{flex:1;margin:0}</style></head><body><div id=w style='width:300px'>");
        for (int i = 0; i < n; i++) {
            String t = TEXTS[i % TEXTS.length];
            sb.append("<div class=c><p id=p").append(i).append(i % 5 == 0 ? " class=f" : "").append(" style='").append(STYLES[i % STYLES.length]).append("'>").append(t)
                    .append(" <b id=b").append(i).append(">").append(TEXTS[(i + 1) % TEXTS.length]).append("</b><span class=i></span> tail ").append(t);
            sb.append(i % 4 == 0 ? "<u style='display:block'>block</u> after the block " + t : "").append("</p><p>x</p></div>");
        }
        return sb.append("</div></body></html>").toString();
    }

    private static void width(SpikeView v, float w) {
        ((HtmlElement) v.byId("w")).setAttribute("style", "width:" + w + "px");
    }

    @Test
    void resizedParagraphsMatchAFreshLayout() {
        for (int seed = 1; seed <= 3; seed++) {
            Random rnd = new Random(seed);
            SpikeView v = new SpikeView(page(38), 600, 400);
            v.frame();
            StringBuilder log = new StringBuilder("seed " + seed);
            for (int step = 0; step < 60; step++) {
                float w = 40 + rnd.nextInt(2200) / 4f;
                width(v, w);
                log.append("\n  ").append(step).append(": width ").append(w);
                if (rnd.nextInt(3) == 0) {
                    int i = rnd.nextInt(38);
                    HtmlElement p = (HtmlElement) v.byId((rnd.nextBoolean() ? "p" : "b") + i);
                    if (rnd.nextBoolean()) {
                        String st = STYLES[rnd.nextInt(STYLES.length)];
                        p.setAttribute("style", st);
                        log.append(", ").append(p.getAttribute("id")).append(" ").append(st);
                    } else {
                        ((HtmlElement) v.byId("b" + i)).setTextContent(TEXTS[rnd.nextInt(TEXTS.length)]);
                        log.append(", text b").append(i);
                    }
                }
                LayoutFragment got = v.frame();
                List<String> want = SpikeView.dump(v.scratch()), have = SpikeView.dump(got);
                for (int k = 0; k < Math.min(want.size(), have.size()); k++) assertEquals(want.get(k), have.get(k), k + " 行目 " + log);
                assertEquals(want.size(), have.size(), log.toString());
            }
            assertTrue(v.layout.session().cache().keptWords() > 20, "前提: 覚えた節がある");
        }
    }

    /** 数えた回数を {@code calls[0]} へ足す書体。 */
    private static FontResolver counting(int[] calls) {
        return family -> {
            FontFace f = FontResolver.FALLBACK.resolve(family);
            return (FontFace) Proxy.newProxyInstance(FontFace.class.getClassLoader(), new Class<?>[]{FontFace.class}, (self, m, args) -> {
                if (m.getName().equals("advance")) calls[0]++;
                return m.invoke(f, args);
            });
        };
    }

    /** 箱が毎回替わる変更（文字の大きさ・文字の編集）は、使わない測定を作らない。ブロックの混ざる流れと {@code text-wrap: balance} も同じ箱の 2 度目から使う。 */
    @Test
    void changedBoxesKeepNothingAndMixedFlowsDo() {
        SpikeView v = new SpikeView("<html><body><div id=w style='width:300px'><p id=p>" + TEXTS[0] + "</p></div></body></html>", 600, 400);
        v.frame();
        LayoutCache cache = v.layout.session().cache();
        ((HtmlElement) v.byId("p")).setAttribute("style", "font-size:20px");
        v.frame();
        ((HtmlElement) v.byId("p")).setTextContent(TEXTS[0] + TEXTS[0]);
        v.frame();
        assertEquals(0, cache.keptWords());

        v = new SpikeView("<html><body><div id=w style='width:300px'>" + TEXTS[0] + "<p>block</p>" + TEXTS[0] + "</div></body></html>", 600, 400);
        v.frame();
        assertEquals(0, v.layout.session().cache().keptWords());
        width(v, 250);
        v.frame();
        assertEquals(2, v.layout.session().cache().keptWords(), "ブロックの前後の文字");
    }

    @Test
    void onlyRelaidParagraphsKeepTheirWordsAndMeasureThemOnce() {
        StringBuilder sb = new StringBuilder("<html><body><div id=w style='width:300px'>");
        for (int i = 0; i < 50; i++) sb.append("<p>").append(TEXTS[0]).append(' ').append(i).append("</p><p>one</p>");
        int[] calls = {0};
        SpikeView v = new SpikeView(sb.append("</div></body></html>").toString(), 600, 400, counting(calls));
        v.frame();
        LayoutCache cache = v.layout.session().cache();
        assertEquals(0, cache.keptWords(), "1 度しか組まない文書は覚えない");
        width(v, 260);
        v.frame();
        assertEquals(50, cache.keptWords(), "折り返す節だけが、2 度目に覚える");
        calls[0] = 0;
        width(v, 220);
        v.frame();
        int perParagraph = calls[0] / 100;
        assertTrue(perParagraph <= 2, "語の幅を引き直した: 段落ごとに " + perParagraph + " 回"); // 空白の幅と、1 行に収まる節の全体の幅
    }
}
