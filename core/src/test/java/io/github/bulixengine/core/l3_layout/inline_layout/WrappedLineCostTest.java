package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.text.text_types.FallbackFontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 段落の行組みの費用は、行の数だけ節の全文を読み直さない。{@code line-height: normal} の書式（{@code TextRun.Metrics}）は代替書体を探して
 * 節の全文を走査するので、行ごとに作ると長い段落の編集が文字数の二乗になる（1 万語の段落の 1 文字の編集が 48 ms だった）。
 */
class WrappedLineCostTest {
    /** 既定の書体のまま、全文を走査する問い（{@link FontFace#usedFontExtents}）の数と文字数を数える。 */
    private static final class Counting implements FontFace {
        final FontFace base = FallbackFontFace.INSTANCE;
        int scans;
        long chars;

        @Override public float advance(String text, FontStyle style) { return base.advance(text, style); }
        @Override public float ascent(FontStyle style) { return base.ascent(style); }
        @Override public float descent(FontStyle style) { return base.descent(style); }
        @Override public float lineGap(FontStyle style) { return base.lineGap(style); }

        @Override
        public float[] usedFontExtents(String text, FontStyle style) {
            scans++;
            chars += text.length();
            return null;
        }
    }

    /** {@code body} を 1 度組んだときの、全文を走査した数。 */
    private static Counting layout(String body) {
        Counting face = new Counting();
        FontResolver fonts = family -> face;
        StandaloneHost v = new StandaloneHost("<style>body{margin:0;font-size:16px}p{margin:0}</style>" + body, 300, 400, fonts);
        try {
            face.scans = 0;
            face.chars = 0;
            v.document().getElementById("t").setAttribute("style", "padding-left:1px");
            v.ui().flushInvalidation();
            assertTrue(v.document().getElementById("t").getBoundingClientRect().getHeight() > 100, "折り返している");
            return face;
        } finally {
            v.close();
        }
    }

    private static String words(int n) {
        return "word ".repeat(n).trim();
    }

    @Test
    void wrappingMoreLinesDoesNotRescanTheParagraph() {
        int few = layout("<p id=t>" + words(200) + "</p>").scans;
        int many = layout("<p id=t>" + words(2000) + "</p>").scans;
        assertTrue(few > 0, "書式は節ごとに 1 度は作る");
        assertEquals(few, many, "行が 10 倍になっても、全文を走査する数は同じ");
    }

    /** 語の途中で節が替わる段落: 続きの節の全文も、行ごとには走査しない。 */
    @Test
    void wrappingAcrossNodesDoesNotRescanThem() {
        int few = layout("<p id=t>" + words(200) + "<b>" + words(200) + "</b>" + words(200) + "</p>").scans;
        int many = layout("<p id=t>" + words(2000) + "<b>" + words(2000) + "</b>" + words(2000) + "</p>").scans;
        assertEquals(few, many, "行が 10 倍になっても、全文を走査する数は同じ");
    }
}
