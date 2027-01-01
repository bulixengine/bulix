package io.github.bulixengine.whole_page.form_controls;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ItemFigure;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 数を値に持つ部品（range・progress・meter）の値の位置と色の入力の値の色は、箱の組み立てが属性を HTML の規則で 1 度だけ解き、描画はその割合を読む（BX-323B ②）。
 *
 * 何が壊れていたか: 描画が描くたびに属性の文字を {@code Float.parseFloat} で読み直し、HTML の数の規則（前の空白・数の後ろの余りを許す）と違って
 * {@code "40px"} を既定の値にした。値の無い range は {@code min}・{@code max} に依らず 50 を置いて {@code max=10} で右端に描き（規則は範囲の
 * 中央）、{@code step} で値を丸めず、{@code max} が 0 以下の {@code progress}（規則は 1 に置き換える）を空で描き、{@code progress} が持たない
 * {@code min} を読んだ。
 */
public class ControlValueFractionTest {

    private static List<TestItem> render(String body) {
        Document doc = DocumentLoader.parseDocument("<html><head><style>body { margin: 0; } input { margin: 0 }</style></head><body>" + body
                + "</body></html>", "", 400, 200);
        FrameRender.document(doc, 400, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene();
        return TestItems.of(FrameRender.document(doc, 400, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK,
                new io.github.bulixengine.core.l2_document.dom.InteractionState()));
    }

    /** range のつまみの中心の割合（0〜1。中心は両端から 8px の間を動く）。 */
    private static float thumb(String attrs) {
        TestItem s = render("<input id=s type=range style='width:116px' " + attrs + ">").stream()
                .filter(i -> i.id().equals("s_input")).findFirst().orElseThrow();
        ItemFigure f = s.figure();
        int last = f.size() - 1;
        float centre = (f.len(last, 0, s.width(), s.height()) + f.len(last, 2, s.width(), s.height())) / 2f;
        return (centre - 8f) / (s.width() - 16f);
    }

    /** progress・meter の値の幅の割合（値の図形が無ければ 0）。 */
    private static float gauge(String tag) {
        return render(tag).stream().filter(i -> i.figure() != null && i.width() == 100).findFirst()
                .map(i -> i.figure().len(0, 2, i.width(), i.height()) / i.width()).orElse(0f);
    }

    @Test
    void aRangeWithoutAValueSitsInTheMiddleOfItsOwnRange() {
        assertEquals(0.5f, thumb("min=0 max=10"), 1e-4f, "既定の値は min と max の中央（以前は 50 で右端）");
        assertEquals(0.5f, thumb(""), 1e-4f);
        assertEquals(0.5f, thumb("min=-20 max=20"), 1e-4f);
    }

    @Test
    void rangeValuesFollowTheHtmlNumberRules() {
        assertEquals(0.5f, thumb("value=' 40px'"), 1e-4f, "前の空白や後ろの余りのある値は妥当な数でないので、既定（中央。Chrome の実測。BX-402）");
        assertEquals(0.25f, thumb("value='.25e2'"), 1e-4f, "小数点から始まる数と指数");
        assertEquals(0.5f, thumb("value='abc'"), 1e-4f, "読めない値は既定（中央）");
        assertEquals(1f, thumb("value=150"), 1e-4f, "範囲の外は端へ");
        assertEquals(0f, thumb("min=10 max=5 value=7"), 1e-4f, "max が min より小さければ max は min（範囲が空なら左端）");
    }

    /** 右から左の文章では、右端が最小（Chrome と同じ。BX-402。以前は、左端が最小のままだった）。 */
    @Test
    void aRightToLeftRangeGrowsLeftwards() {
        assertEquals(0.75f, thumb("dir=rtl value=25"), 1e-4f);
        assertEquals(0f, thumb("dir=rtl value=100"), 1e-4f);
        assertEquals(1f, thumb("dir=rtl value=0"), 1e-4f);
    }

    @Test
    void rangeValuesSnapToTheStep() {
        assertEquals(0.3f, thumb("min=0 step=10 value=33"), 1e-4f, "刻み 10 の最も近い値 30");
        assertEquals(0.4f, thumb("min=0 step=10 value=35"), 1e-4f, "等しく近ければ大きい方");
        assertEquals(0.33f, thumb("step=any value=33"), 1e-4f, "any は丸めない");
        assertEquals(0.33f, thumb("step=10 value=33"), 1e-4f, "min が無ければ、刻みは value 属性から数える（Chrome の実測。BX-402）");
        assertEquals(0.8f, thumb("step=40 min=0 max=100 value=95"), 1e-4f, "刻みの値が max を超えるなら下の刻み（80）");
        assertEquals(0.6f, thumb("step=2 min=1 max=11 value=6"), 1e-4f, "刻みの基点は min（1・3・5… の間の 6 は等しく近いので 7）");
    }

    @Test
    void progressAndMeterReadTheirOwnAttributes() {
        assertEquals(0.5f, gauge("<progress value=0.5 max=0 style='width:100px'></progress>"), 1e-4f, "0 以下の max は 1（以前は空）");
        assertEquals(0.25f, gauge("<progress value=1 min=3 max=4 style='width:100px'></progress>"), 1e-4f,
                "progress は min を持たない（以前は min=3 で 0）");
        assertEquals(0f, gauge("<progress style='width:100px'></progress>"), 1e-4f, "値の無い progress は不定（値の図形を描かない）");
        assertEquals(0.5f, gauge("<meter min=2 max=4 value='3 units' style='width:100px'></meter>"), 1e-4f, "数の後ろの余りは読み飛ばす");
        assertEquals(0f, gauge("<meter style='width:100px'></meter>"), 1e-4f, "meter の値の既定は 0");
    }

    /** 色の入力の見本の塗りの色（要素の項目の背景色の集まり）。 */
    private static java.util.Set<Integer> swatch(String attrs) {
        return render("<input id=c type=color " + attrs + ">").stream().filter(i -> i.id().startsWith("c_"))
                .map(TestItem::bgColor).collect(java.util.stream.Collectors.toSet());
    }

    /**
     * 色の入力の値（HTML §4.10.5.1.15）: 妥当な単純な色（{@code #} と ASCII の 16 進 6 桁）だけがその色で、ほかは {@code #000000}。以前は描画が
     * 値を CSS の色として読み（{@code red}・{@code #fff} も通した）、値の無い入力をエンジン独自の水色 {@code #89b4fa} で描いた。
     */
    @Test
    void aColorInputPaintsItsSanitizedValue() {
        assertTrue(swatch("value='#FF8000'").contains(0xFFFF8000), "大文字の 16 進も妥当な単純な色");
        assertTrue(swatch("value='#00aa11'").contains(0xFF00AA11));
        for (String v : new String[]{"", "value=''", "value='red'", "value='#fff'", "value='rgb(1,2,3)'", "value='#１２３４５６'"}) {
            java.util.Set<Integer> s = swatch(v);
            assertTrue(s.contains(0xFF000000), "妥当でない値は #000000: " + v + " → " + s);
            assertFalse(s.contains(0xFF89B4FA), "独自の既定の色で描かない: " + v);
        }
    }
}
