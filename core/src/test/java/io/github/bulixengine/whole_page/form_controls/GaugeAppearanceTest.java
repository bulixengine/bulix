package io.github.bulixengine.whole_page.form_controls;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * {@code progress}・{@code meter} の値の幅（部品 {@code GAUGE}）。部品は原始的な矩形に、値の幅を箱に相対の図形（{@link ItemFigure}）で載せる（BX-323C ②）。
 *
 * 何が壊れていたか: UA シートが {@code meter} を {@code inline-block} にしておらず（Chrome は inline-block）、作者のスタイルの無い
 * {@code meter} は inline の箱で UA の幅 80px・高さ 16px が効かず、値の幅が描かれなかった。あわせて値の割合の {@code max} の既定が
 * {@code range} と同じ 100 で（HTML の {@code progress}・{@code meter} は 1）、{@code max} を書かない {@code value=0.25} は 0.25% の幅になり描かれなかった。
 */
public class GaugeAppearanceTest {

    private static List<TestItem> render(String body) {
        Document doc = DocumentLoader.parseDocument("<html><head><style>body { margin: 0; }</style></head><body>" + body + "</body></html>",
                "", 300, 100);
        FrameRender.document(doc, 300, 100, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene();
        return TestItems.of(FrameRender.document(doc, 300, 100, Map.of(), new ScrollState(), FontResolver.FALLBACK,
                new io.github.bulixengine.core.l2_document.dom.InteractionState()));
    }

    private static TestItem gauge(List<TestItem> items) {
        return items.stream().filter(i -> i.figure() != null).findFirst().orElseThrow(() -> new AssertionError("値の幅が無い: " + items));
    }

    @Test
    void aMeterWithoutAuthorStylesHasItsUaSizeAndDrawsItsValue() {
        TestItem m = gauge(render("<meter value=0.25></meter>"));
        assertEquals(ElementType.RECT, m.type());
        assertEquals(80, m.width(), "UA の幅（meter は inline-block）");
        assertEquals(16, m.height());
        ItemFigure f = m.figure();
        assertEquals(1, f.size());
        assertEquals(20f, f.len(0, 2, m.width(), m.height()), 1e-3f, "値の幅は 25%");
        assertEquals(16f, f.len(0, 3, m.width(), m.height()), 1e-3f);
        assertEquals(0xFF107C10, f.color(0, m.color()), "UA の meter の色");
    }

    @Test
    void aProgressWithoutMaxTakesItsValueAsAFractionOfOne() {
        TestItem p = gauge(render("<progress value=0.5 style='width:100px'></progress>"));
        assertEquals(50f, p.figure().len(0, 2, p.width(), p.height()), 1e-3f, "max の既定は 1");
    }

    @Test
    void theValueWidthFollowsTheBoxAndRoundsTheRightEndOnlyWhenFull() {
        TestItem half = gauge(render("<progress value=50 max=100 style='width:120px'></progress>"));
        ItemFigure f = half.figure();
        assertEquals(60f, f.len(0, 2, half.width(), half.height()), 1e-3f);
        assertEquals(ItemFigure.LEFT_CORNERS, f.corners(0), "途中の値は左の角だけ丸める");
        assertEquals(ItemFigure.ITEM, f.rounding(0), "角の丸みは項目のもの");
        TestItem full = gauge(render("<progress value=100 max=100 style='width:120px'></progress>"));
        assertEquals(ItemFigure.ALL_CORNERS, full.figure().corners(0), "満ちたら右の角も丸める");
    }

    @Test
    void aZeroValueDrawsNoValueShape() {
        List<TestItem> items = render("<progress id=p value=0 max=100 style='width:120px'></progress>");
        TestItem p = items.stream().filter(i -> i.id().startsWith("p")).filter(i -> i.width() == 120).findFirst().orElseThrow();
        assertNotNull(p);
        assertNull(p.figure(), "値が 0 なら値の図形を作らない");
    }
}
