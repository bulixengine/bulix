package io.github.bulixengine.whole_page.dom_and_style_changes;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.RasterImage;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.whole_page.images_and_media.ImageCandidateTest;
import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-323B ②: 装置の画素比（DPR）の変化は、文書を一から組み直さない。{@code @media (resolution)} の条件が替わらなければ、候補を DPR で選ぶ
 * 画像（{@code srcset}）とルート要素だけを解き直し、描く項目（SVG の画素数・{@code image-set()} の候補）は新しい DPR で組み直す。
 * 以前はビューが全ての要素を無効にし（{@code invalidateAll}）、組み立ても解き方ごと作り直した。どの場合も、最初からその DPR で開いた面と一致する。
 */
class DprChangeTest {
    private static final String PAGE = "<style>body{margin:0;font:14px sans-serif} img{display:block}</style>"
            + "<img id='i' srcset='" + ImageCandidateTest.LO + " 1x, " + ImageCandidateTest.HI + " 2x'>"
            + "<svg id='s' width='40' height='20'><rect width='40' height='20' fill='red'/></svg>"
            + "<ul>" + "<li>item</li>".repeat(40) + "</ul>";

    private static StandaloneHost open(String page, float dpr) {
        return new StandaloneHost("<html><body>" + page + "</body></html>", 300, 200, dpr, FontResolver.FALLBACK, new LogicLoop(LogicLoop.CALLER));
    }

    private static List<String> sigs(StandaloneHost v) {
        return TestItems.of(v.ui()).stream().map(MutationScenario::sig).toList();
    }

    /** SVG の要素を描いた画素の横の画素数。 */
    private static int svgRasterWidth(StandaloneHost v) {
        TestItem svg = TestItems.of(v.ui()).stream().filter(t -> "s_svg".equals(t.id())).findFirst().orElseThrow();
        assertTrue(svg.content() instanceof RasterImage, "SVG の画素を項目が持つ: " + svg);
        return ((RasterImage) svg.content()).entry().pixmap().width();
    }

    @Test
    void aDprChangeRestylesOnlyTheImagesThatChooseByDpr() {
        try (StandaloneHost v = open(PAGE, 1f)) {
            v.requestFrame(16, true);
            assertEquals(40, svgRasterWidth(v));
            long before = v.ui().restyledNodes();
            v.resize(300, 200, 2f);
            v.requestFrame(32, true);
            long restyled = v.ui().restyledNodes() - before;
            assertTrue(restyled > 0 && restyled <= 4, "srcset の画像とルート要素だけを解き直す（文書は 90 節）: " + restyled);
            assertEquals(80, svgRasterWidth(v), "描く項目は新しい DPR で組み直す（SVG の画素数）");
            assertNull(FrameOracle.firstDifference(v));
            try (StandaloneHost fresh = open(PAGE, 2f)) {
                fresh.requestFrame(16, true);
                assertEquals(sigs(fresh), sigs(v), "最初から DPR 2 で開いた面と同じ");
            }
        }
    }

    @Test
    void aResolutionMediaQueryThatFlipsRestylesEverything() {
        String page = "<style>@media (min-resolution: 2dppx) { li { color: red; padding-left: 4px } }</style>" + PAGE;
        try (StandaloneHost v = open(page, 1f)) {
            v.requestFrame(16, true);
            long before = v.ui().restyledNodes();
            v.resize(300, 200, 2f);
            v.requestFrame(32, true);
            assertTrue(v.ui().restyledNodes() - before >= 40, "掛かる規則が替わったので全ての要素を解き直す: " + (v.ui().restyledNodes() - before));
            assertNull(FrameOracle.firstDifference(v));
            try (StandaloneHost fresh = open(page, 2f)) {
                fresh.requestFrame(16, true);
                assertEquals(sigs(fresh), sigs(v), "最初から DPR 2 で開いた面と同じ");
            }
        }
    }
}
