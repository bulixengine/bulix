package io.github.bulixengine.whole_page.images_and_media;

import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l1_base.raster.image_decoding.RasterImageStore;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.wpt.WptReftestRatchetTest.Verdict;
import io.github.bulixengine.wpt.WptSmokeTest;
import io.github.bulixengine.wpt.WptTierRun;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * BX-324: インラインの {@code <svg>} の画素はプロセスに 1 つの置き場（{@link RasterImageStore}）に SVG の中身・大きさ・色のキーで置くが、
 * 字は文脈の書体の解決で引くのに、キーにも置き場にも書体が無かった。書体の違う面が同じ SVG を描くと、後の面が前の面の書体で描いた
 * 字の画素を使い回した（WPT のスモークの組の {@code svg-aliasing-002} が、同じ文書を OS の書体の文脈で組んだテスト
 * 〈{@code TextNodeStyleEquivalenceTest}〉の後でだけ落ちた）。置き場は描いた書体の解決を持ち主として覚え、違えば描き直す。
 */
class InlineSvgFontOwnerTest {
    private static final String TEST = "css/css-writing-modes/svg-aliasing-002.html";

    @Test
    void inlineSvgTextIsRedrawnForAnotherFontResolver() throws Exception {
        RasterImageStore.clear();
        assertEquals(Verdict.PASS, judgeWithTreeFonts(), "木の書体だけで描けば合う");
        RasterImageStore.clear();
        // 別の書体の文脈（global。OS の書体）で同じ文書を組む（SVG の画素は組むときに置き場へ描かれる）
        String html = Files.readString(WptSmokeTest.TREE.resolve(TEST), StandardCharsets.UTF_8);
        FrameRender.document(DocumentLoader.parseDocument(html, "", 800, 600), 800, 600, Map.of(), new ScrollState(), FontResolver.FALLBACK, new InteractionState()).scene();
        assertEquals(Verdict.PASS, judgeWithTreeFonts(), "前の面の書体で描いた SVG の字を使い回さない");
    }

    private static Verdict judgeWithTreeFonts() throws Exception {
        EngineContext ctx = new EngineContext();
        return EngineContext.callWith(ctx, () -> WptTierRun.judge(WptTierRun.Resources.fixed(WptSmokeTest.TREE, ctx), "reftest", TEST));
    }
}
