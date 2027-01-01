package io.github.bulixengine.whole_page.images_and_media;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.VideoContent;
import io.github.bulixengine.test_support.TestDocuments;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * media_test.html のレイアウトと DisplayList を固定する。
 * 動画・音声・GIF が意図した要素種別とメディア属性で出力されることを確かめる。
 */
public class MediaTestSiteTest {

    private static final Path MEDIA_TEST_PATH =
            TestDocuments.path("media_test.html");

    /**
     * ビューの高さ。見本の作業域はスクロールの flex の列で、シーンは窓と先読みの帯だけを組む（BX-271・BX-354）ので、全ての要素が窓に入る高さで描く
     * （この試験は属性の読み方を見る。窓の外の動画をホストへ渡す一覧は {@code SceneMedia#videos}）。
     */
    private static final int H = 12_000;

    private static List<TestItem> render() throws Exception {
        String html = Files.readString(MEDIA_TEST_PATH, StandardCharsets.UTF_8);
        Document doc = DocumentLoader.parseDocument(html, "", 854, H);
        assertNotNull(doc.root);

        ScrollState scrollState = new ScrollState();
        TestBoxes.Box rootBox = TestBoxes.root(FrameRender.document(doc, 854, H, Map.of(), scrollState,
                FontResolver.FALLBACK, new InteractionState()).scene());
        assertNotNull(rootBox);
        return TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, 854, H, java.util.Map.of(), scrollState, FontResolver.FALLBACK, new io.github.bulixengine.core.l2_document.dom.InteractionState()));
    }

    private static List<TestItem> videos(List<TestItem> items) {
        return items.stream().filter(i -> i.type() == ElementType.VIDEO).toList();
    }

    @Test
    @DisplayName("<audio> は音声ファイルを指す 1px の動画要素になり、loop / muted がメディア属性として渡る")
    void audioTagsBecomeSizelessMediaElements() throws Exception {
        List<TestItem> audio = videos(render()).stream()
                .filter(i -> i.text() != null && (i.text().endsWith(".mp3")
                        || i.text().endsWith(".ogg") || i.text().endsWith(".wav")))
                .toList();
        assertEquals(3, audio.size(), "mp3 / ogg / wav の 3 要素が出力される");
        for (TestItem item : audio) {
            assertEquals(1, item.width(), item.text());
            assertEquals(1, item.height(), item.text());
        }

        TestItem mp3 = audio.stream().filter(i -> i.text().endsWith(".mp3")).findFirst().orElseThrow();
        assertEquals("loop=true muted=false", spec(mp3), "mp3 は loop 指定・muted なし");

        TestItem wav = audio.stream().filter(i -> i.text().endsWith(".wav")).findFirst().orElseThrow();
        assertEquals("loop=false muted=true", spec(wav), "wav は muted 指定・loop なし");
    }

    @Test
    @DisplayName("http(s) の .gif は動画要素になり、ミュートとループが付く。PNG は静止画のまま")
    void gifImagesAreRoutedToTheVideoDecoder() throws Exception {
        List<TestItem> items = render();

        List<TestItem> gifs = videos(items).stream()
                .filter(i -> i.text() != null && i.text().endsWith(".gif")).toList();
        assertEquals(4, gifs.size(), "GIF の 4 要素（3 カード + 寸法自動）");
        for (TestItem gif : gifs) {
            assertEquals(VideoContent.LOOPING_SILENT, gif.content(), "GIF は繰り返し、音を出さず、要素の再生を持たない（URL ごとに分け合う）");
        }

        assertTrue(items.stream().anyMatch(i -> i.type() == ElementType.IMAGE
                        && i.text() != null && i.text().endsWith("PNG_transparency_demonstration_1.png")),
                "PNG は従来どおり IMAGE");
        assertTrue(items.stream().noneMatch(i -> i.type() == ElementType.IMAGE
                        && i.text() != null && i.text().endsWith(".gif")),
                ".gif が静止画経路に残っていない");
    }

    @Test
    @DisplayName("video の loop / muted 属性は HTML から読まれ、属性の無い動画には付かない")
    void videoAttributesAreReadFromHtml() throws Exception {
        List<TestItem> cdn = videos(render()).stream()
                .filter(i -> i.text() != null && i.text().endsWith("h264_aac.mp4")).toList();
        assertTrue(cdn.stream().anyMatch(i -> "loop=true muted=true".equals(spec(i))), "loop muted の動画がある");
        assertTrue(cdn.stream().anyMatch(i -> "loop=false muted=false".equals(spec(i))), "属性なしの動画がある");
        assertTrue(cdn.stream().allMatch(i -> ((VideoContent) i.content()).playback() != null), "要素の動画は要素の再生の状態を持つ（BX-367B）");
        assertEquals(cdn.size(), cdn.stream().map(i -> ((VideoContent) i.content()).playback()).distinct().count(),
                "同じ URL の要素も別々の再生の状態");
    }

    /** 動画の項目の再生の指定（要素の再生の状態は文書ごとの実体なので比べない）。 */
    private static String spec(TestItem item) {
        VideoContent v = (VideoContent) item.content();
        return "loop=" + v.loop() + " muted=" + v.muted();
    }
}
