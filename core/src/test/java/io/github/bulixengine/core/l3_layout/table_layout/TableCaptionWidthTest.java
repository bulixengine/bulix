package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l1_base.text.text_types.FallbackFontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import io.github.bulixengine.core.l3_layout.inline_layout.InlineTextTest;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 表の幅はキャプションの最小内容幅の寄与（CAPMIN）を下回らない（CSS Tables 3 §3.9.3。固定の表も）。以前は内在サイズだけがキャプションを数え、
 * 表を組むときの幅は列だけから決めたので、中身の無い表のキャプションは幅 0 に詰まって文字がはみ出した（BX-345 ⑦。WPT CSS2 の
 * unicode-bidi-applies-to-015・padding-right-applies-to-015 ほか）。
 */
class TableCaptionWidthTest {

    private static float adv(String s) {
        return FallbackFontFace.INSTANCE.advance(s, FontStyle.DEFAULT.withSize(16));
    }

    private static float width(String tableStyle, String id) {
        SpikeView v = new SpikeView("<html><head><style>body{margin:0;font-size:16px}</style></head><body>"
                + "<div id=tb style=\"display:table;" + tableStyle + "\"><div id=cap style=\"display:table-caption\">SSAP&nbsp;SSAP</div>"
                + "<div style=\"display:table-row\"><div style=\"display:table-cell\"></div></div></div></body></html>", 800, 600);
        LayoutFragment f = InlineTextTest.frag(v.frame(), id);
        assertNotNull(f, id);
        return f.width;
    }

    @Test
    void anEmptyTableIsAsWideAsItsCaption() {
        float text = adv("SSAP SSAP");
        assertTrue(width("", "tb") >= text - 0.5f, "表の幅 " + width("", "tb") + " はキャプションの最小幅 " + text + " 以上");
        assertTrue(width("", "cap") >= text - 0.5f, "キャプションは文字を収める");
    }

    @Test
    void aFixedTableNarrowerThanItsCaptionGrowsToIt() {
        float text = adv("SSAP SSAP");
        assertTrue(width("table-layout:fixed;width:10px", "tb") >= text - 0.5f);
    }

    @Test
    void aWiderTableKeepsItsWidth() {
        assertTrue(Math.abs(width("width:300px", "tb") - 300f) < 0.5f);
    }
}
