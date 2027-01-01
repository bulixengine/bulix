package io.github.bulixengine.whole_page.painting;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.TestDocuments;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * voidwave.html（スクロールする長いサイト。キーフレームのアニメーションを多用する）が、画面の幅によらずパース・レイアウト・
 * 描画項目の生成まで通り、1 つのスクロール領域になっていて、アニメーションとレイヤー（背景のフィルター）の指定が描画項目に載ること。
 */
public class VoidwaveSiteTest {

    private static final Path PAGE = TestDocuments.path("voidwave.html");

    private static List<TestItem> render(String html, int width, int height) {
        Document doc = DocumentLoader.parseDocument(html, "", width, height);
        ScrollState scrollState = new ScrollState();
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, width, height, Map.of(), scrollState, FontResolver.FALLBACK, new InteractionState()).scene());
        assertNotNull(root);
        return TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, width, height, java.util.Map.of(), scrollState, FontResolver.FALLBACK, new io.github.bulixengine.core.l2_document.dom.InteractionState()));
    }

    /** 一番長いスクロールできる範囲（シーンの層の値。BX-208 から描画項目に範囲を載せない）。 */
    private static double longestScroll(String html, int width, int height) {
        Document doc = DocumentLoader.parseDocument(html, "", width, height);
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, width, height, Map.of(), new ScrollState(), FontResolver.FALLBACK,
                new InteractionState()).scene());
        return longest(root);
    }

    private static double longest(TestBoxes.Box b) {
        double m = b.scrollHeight();
        for (TestBoxes.Box c : b.paintChildren()) m = Math.max(m, longest(c));
        return m;
    }

    @Test
    @DisplayName("キーフレームが全部パースされ、スクリプトを含まない")
    void keyframesAreParsedAndThereIsNoScript() throws Exception {
        String html = Files.readString(PAGE, StandardCharsets.UTF_8);
        assertFalse(html.toLowerCase().contains("<script"), "このエンジンに JavaScript は無い");
        Document doc = DocumentLoader.parseDocument(html, "", 1600, 900);
        for (String name : List.of("float", "floatTilt", "drift1", "drift2", "spin", "spinRev", "pulse", "ring", "beacon", "shimmer", "blink",
                "marquee", "bars", "bounceDown", "fadeUp", "hue", "carousel", "sweepLine", "breathe")) {
            assertTrue(doc.sheet.keyframes.containsKey(name), name + " がパースされていること");
        }
    }

    @Test
    @DisplayName("どの幅でもレイアウト・描画項目の生成が通り、1 つの長いスクロール領域になる")
    void layoutsAtEveryWidthAsOneLongScroller() throws Exception {
        String html = Files.readString(PAGE, StandardCharsets.UTF_8);
        for (int[] size : new int[][]{{1600, 900}, {1280, 720}, {854, 480}, {640, 480}}) {
            List<TestItem> items = render(html, size[0], size[1]);
            assertTrue(items.size() > 500, size[0] + "x" + size[1] + ": 描画項目が多数あること (size=" + items.size() + ")");
            double longest = longestScroll(html, size[0], size[1]);
            assertTrue(longest > size[1] * 4,
                    size[0] + "x" + size[1] + ": 画面の数倍の長さのスクロール領域があること (scrollHeight=" + longest + ")");
        }
    }

    @Test
    @DisplayName("アニメーション（移動・回転・拡縮・不透明度・背景色）、背景のフィルター、アイテム画像が描画項目に載る")
    void animationsLayersAndItemImagesArePresent() throws Exception {
        String html = Files.readString(PAGE, StandardCharsets.UTF_8);
        List<TestItem> items = render(html, 1600, 900);
        List<TestItem> animated = items.stream().filter(i -> i.animDef() != null && !i.animDef().isEmpty()).toList();
        assertTrue(animated.size() >= 80, "アニメーション指定の項目が多数あること (count=" + animated.size() + ")");
        assertTrue(animated.stream().anyMatch(i -> i.animDef().animates(AnimationSpec.CH_TRANSFORM)), "移動・回転・拡縮");
        assertTrue(animated.stream().anyMatch(i -> i.animDef().animates(AnimationSpec.CH_OPACITY)), "不透明度");
        assertTrue(animated.stream().anyMatch(i -> i.animDef().animates(AnimationSpec.CH_BG_COLOR)), "背景色");
        assertTrue(items.stream().anyMatch(i -> i.layer() != null && i.layer().hasBackdrop()),
                "ナビゲーションの backdrop-filter がレイヤーの指定として載ること");
        long itemImages = items.stream().filter(i -> i.type() == ElementType.IMAGE && i.text() != null && i.text().startsWith("item:")).count();
        assertTrue(itemImages >= 20, "アイテム画像が多数あること (count=" + itemImages + ")");
    }

    private static TestBoxes.Box findByClass(TestBoxes.Box b, String cls) {
        if (b.node != null && (" " + b.node.getAttributeOr("class", "") + " ").contains(" " + cls + " ")) return b;
        for (TestBoxes.Box c : b.paintChildren()) {
            TestBoxes.Box r = findByClass(c, cls);
            if (r != null) return r;
        }
        return null;
    }

    /** {@code @keyframes} の {@code translateX} の絶対値の最大（動く距離）。 */
    private static float keyframeDistance(Document doc, String name) {
        float max = 0;
        for (var block : doc.sheet.keyframes.get(name).blocks()) {
            String t = block.declarations().get("transform");
            if (t == null) continue;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("translateX\\(-?([0-9.]+)px\\)").matcher(t);
            if (m.find()) max = Math.max(max, Float.parseFloat(m.group(1)));
        }
        assertTrue(max > 0, name + ": 動く距離が読めること");
        return max;
    }

    @Test
    @DisplayName("流れるループは継ぎ目が無い: 動く距離が繰り返しの 1 周期で、動き切ったとき右端に空きが出ない")
    void marqueesAndCarouselLoopSeamlessly() throws Exception {
        String html = Files.readString(PAGE, StandardCharsets.UTF_8);
        Document doc = DocumentLoader.parseDocument(html, "", 1920, 1080);
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, 1920, 1080, Map.of(), new ScrollState(), FontResolver.FALLBACK, new InteractionState()).scene());
        record Loop(String box, String keyframes, int period) {}
        // 周期は「同じ内容が現れるまでの個数」（リボンは 6 個、カルーセルは 6 枚）
        for (Loop loop : List.of(new Loop("track", "marquee", 6), new Loop("rail", "carousel", 6))) {
            TestBoxes.Box track = findByClass(root, loop.box());
            assertNotNull(track, loop.box());
            float distance = keyframeDistance(doc, loop.keyframes());
            float period = track.paintChildren().get(loop.period()).x() - track.paintChildren().get(0).x();
            assertEquals(period, distance, 0.5f, loop.keyframes() + ": 動く距離が 1 周期に等しい（ずれると、戻るときに飛ぶ）");
            TestBoxes.Box last = track.paintChildren().get(track.paintChildren().size() - 1);
            float contentRight = last.x() + last.w() - track.x();
            assertTrue(contentRight >= distance + 1920, loop.keyframes() + ": 周期 + 画面の幅 (1920) 以上の内容があること (right=" + contentRight + ")");
        }
    }

    private static java.util.Set<String> matches(String regex, String text, int group) {
        java.util.Set<String> out = new java.util.TreeSet<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex).matcher(text);
        while (m.find()) out.add(m.group(group));
        return out;
    }

    @Test
    @DisplayName("ページが散らからない: 使われていない・定義されていない class と @keyframes が無い")
    void classesAndKeyframesAreAllUsedAndDefined() throws Exception {
        String html = Files.readString(PAGE, StandardCharsets.UTF_8);
        int styleEnd = html.indexOf("</style>");
        String css = html.substring(0, styleEnd).replaceAll("(?s)/\\*.*?\\*/", "");
        String body = html.substring(styleEnd);

        java.util.Set<String> usedInHtml = new java.util.TreeSet<>();
        for (String value : matches("class=\"([^\"]*)\"", body, 1)) usedInHtml.addAll(List.of(value.trim().split("\\s+")));
        java.util.Set<String> definedInCss = matches("\\.([A-Za-z_][\\w-]*)", css.replaceAll("(?s)\\{[^{}]*\\}", "{}"), 1);

        java.util.Set<String> undefined = new java.util.TreeSet<>(usedInHtml);
        undefined.removeAll(definedInCss);
        assertTrue(undefined.isEmpty(), "HTML が使っているのに CSS に無い class: " + undefined);
        java.util.Set<String> unused = new java.util.TreeSet<>(definedInCss);
        unused.removeAll(usedInHtml);
        assertTrue(unused.isEmpty(), "CSS にあるのに HTML で使われていない class: " + unused);

        java.util.Set<String> keyframes = matches("@keyframes\\s+([\\w-]+)", css, 1);
        java.util.Set<String> referenced = matches("animation:\\s*([\\w-]+)", css, 1);
        java.util.Set<String> missing = new java.util.TreeSet<>(referenced);
        missing.removeAll(keyframes);
        assertTrue(missing.isEmpty(), "animation が参照しているのに @keyframes が無い: " + missing);
        java.util.Set<String> orphan = new java.util.TreeSet<>(keyframes);
        orphan.removeAll(referenced);
        assertTrue(orphan.isEmpty(), "@keyframes があるのにどこからも参照されていない: " + orphan);
    }
}
