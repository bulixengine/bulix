package io.github.bulixengine.core.l5_host.live_view.scroll_state;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.TestDocuments;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradientEmulator;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.LayoutMetrics;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.TextProps;
import io.github.bulixengine.core.l4_paint.paint_item.TextBlock;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.UniformFontFace;
import io.github.bulixengine.test_support.UniformFontFace;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * showcase.html を Web ブラウザ（Chrome）とマイクラ内で同じ見た目に描けることの検証。
 *
 * ゲーム内のビューポートはブラウザと同じく「実ピクセル ÷ デバイスピクセル比」で決まる
 * （{@code EnderScreenDelegate.WebViewport}）。ここでは最も狭い場合の 854×480 を Chrome の同じ大きさと比べる。
 * 字幅に依存しない幾何（グリッドの列・商品カード）は Chrome の実測値と一致すること、字幅に依存する部分
 * （ヘッダー・バッジ）は重なり・はみ出し・折り返しが起きないことを、字幅の狭い書体（{@link UniformFontFace}、
 * {@code minecraft:uniform}）と 1.5 倍ほど広い {@link FontResolver#FALLBACK} の両方で確かめる。
 * ゲーム内の実際の書体（システムの書体）で Chrome と同じ位置に並ぶことは {@code ShowcaseChromeParityTest} が確かめる。
 *
 * Chrome の実測値は、showcase.html を 854×480 の iframe に読み込んで {@code getBoundingClientRect} で採った
 * （Chrome headless、Windows）。
 */
public class ShowcaseWebComparisonTest {

    private static final int W = 854, H = 480;
    private static final float EPS = 0.5f;

    private static String showcaseHtml;

    @BeforeAll
    static void setUp() throws Exception {
        Path path = TestDocuments.path("showcase.html");
        showcaseHtml = Files.readString(path, StandardCharsets.UTF_8);
    }

    private static RenderResult renderAt(int width, int height, FontResolver fonts) {
        Document doc = DocumentLoader.parseDocument(showcaseHtml, "", width, height);
        var frame = io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, width, height, Map.of(), new ScrollState(), fonts, new InteractionState());
        return new RenderResult(TestBoxes.root(frame), TestItems.of(frame));
    }

    private static RenderResult inGame() {
        return renderAt(W, H, UniformFontFace.RESOLVER);
    }

    /** ゲーム内の書体と、それより 1.5 倍ほど広い見積もり。 */
    private static final Map<String, FontResolver> FONTS = Map.of(
            "uniform", UniformFontFace.RESOLVER,
            "fallback", FontResolver.FALLBACK);

    record RenderResult(TestBoxes.Box rootBox, List<TestItem> items) {
        List<TestBoxes.Box> byClass(String cls) {
            List<TestBoxes.Box> out = new ArrayList<>();
            collect(rootBox, b -> b.node != null && hasClass(b, cls), out);
            return out;
        }

        TestBoxes.Box one(String cls) {
            List<TestBoxes.Box> found = byClass(cls);
            assertFalse(found.isEmpty(), "." + cls + " が存在すること");
            return found.get(0);
        }

        TestBoxes.Box byId(String id) {
            List<TestBoxes.Box> out = new ArrayList<>();
            collect(rootBox, b -> b.node != null && id.equals(b.node.getAttribute("id")), out);
            assertFalse(out.isEmpty(), "#" + id + " が存在すること");
            return out.get(0);
        }

        List<TestItem> texts() {
            return items.stream().filter(i -> i.type() == ElementType.TEXT && i.text() != null).toList();
        }

        private static boolean hasClass(TestBoxes.Box b, String cls) {
            String attr = b.node.getAttribute("class");
            if (attr == null) return false;
            for (String c : attr.trim().split("\\s+")) if (c.equals(cls)) return true;
            return false;
        }

        private static void collect(TestBoxes.Box b, java.util.function.Predicate<TestBoxes.Box> p, List<TestBoxes.Box> out) {
            if (p.test(b)) out.add(b);
            for (TestBoxes.Box c : b.paintChildren()) collect(c, p, out);
        }
    }

    private static boolean overlaps(TestBoxes.Box a, TestBoxes.Box b) {
        return a.x() < b.x() + b.w() - EPS && b.x() < a.x() + a.w() - EPS && a.y() < b.y() + b.h() - EPS && b.y() < a.y() + a.h() - EPS;
    }

    private static void assertInside(TestBoxes.Box inner, TestBoxes.Box outer, String what) {
        assertTrue(inner.x() >= outer.x() - EPS && inner.x() + inner.w() <= outer.x() + outer.w() + EPS
                        && inner.y() >= outer.y() - EPS && inner.y() + inner.h() <= outer.y() + outer.h() + EPS,
                () -> String.format("%s: [%.1f,%.1f %.1fx%.1f] が [%.1f,%.1f %.1fx%.1f] の内側にあること",
                        what, inner.x(), inner.y(), inner.w(), inner.h(), outer.x(), outer.y(), outer.w(), outer.h()));
    }

    /** 箱の中のテキストが 1 行に収まっている（断片がすべて同じ行にある）。 */
    private static void assertSingleLine(TestBoxes.Box box, String what) {
        List<Float> lineTops = new ArrayList<>();
        collectFragmentTops(box, lineTops);
        assertFalse(lineTops.isEmpty(), what + " にテキストがあること");
        float first = lineTops.get(0);
        for (float y : lineTops) {
            assertEquals(first, y, 1.0f, what + " のテキストが折り返さず 1 行に収まること");
        }
    }

    private static void collectFragmentTops(TestBoxes.Box b, List<Float> out) {
        for (var f : b.runs()) if (f.isText() && !f.text().isBlank()) out.add(f.y());
        for (TestBoxes.Box c : b.paintChildren()) collectFragmentTops(c, out);
    }

    @Nested
    @DisplayName("1. ヘッダー: 検索バーとアクションが重ならない")
    class HeaderTest {

        @Test
        @DisplayName("検索バーの中身は検索バーの枠内に収まり、ヘッダーの項目どうしは重ならない")
        void searchBarDoesNotCollide() {
            FONTS.forEach(this::searchBarDoesNotCollideWith);
        }

        private void searchBarDoesNotCollideWith(String name, FontResolver fonts) {
            RenderResult r = renderAt(W, H, fonts);
            TestBoxes.Box header = r.byId("header_panel");
            TestBoxes.Box brand = r.one("brand-logo");
            TestBoxes.Box search = r.one("search-wrapper");
            TestBoxes.Box actions = r.one("header-actions");

            for (TestBoxes.Box child : io.github.bulixengine.test_support.page_samples.TestBoxes.elementBoxes(search)) {
                assertInside(child, search, name + ": 検索バーの子 <" + child.node.tag + ">");
            }
            assertFalse(overlaps(brand, search), name + ": ロゴと検索バーが重ならない");
            assertFalse(overlaps(search, actions), name + ": 検索バーとアクションが重ならない");
            assertFalse(overlaps(brand, actions), name + ": ロゴとアクションが重ならない");
            for (TestBoxes.Box item : List.of(brand, search, actions)) {
                assertInside(item, header, name + ": ヘッダーの項目");
            }
            for (TestBoxes.Box badge : r.byClass("badge-pill")) {
                assertInside(badge, actions, name + ": バッジ");
            }
            // 検索入力は内容（padding と border）より細く潰れない
            TestBoxes.Box input = r.byId("test_input");
            assertTrue(input.w() >= (input.bL() + input.bR() + input.pL() + input.pR()) - EPS, name + ": 検索入力の幅 " + input.w());
        }

        @Test
        @DisplayName("ゲーム内の書体ではブラウザと同じく 1 行に並び、検索入力が十分な幅を持つ")
        void headerIsSingleRowInGame() {
            RenderResult r = inGame();
            TestBoxes.Box brand = r.one("brand-logo");
            TestBoxes.Box search = r.one("search-wrapper");
            TestBoxes.Box actions = r.one("header-actions");

            // 左から ロゴ → 検索バー → アクション の順に 1 行（Chrome の実測と同じ並び）
            assertTrue(brand.x() + brand.w() <= search.x() + EPS);
            assertTrue(search.x() + search.w() <= actions.x() + EPS);
            float searchMid = search.y() + search.h() / 2;
            assertTrue(searchMid > actions.y() && searchMid < actions.y() + actions.h(), "検索バーとアクションが同じ行にある");
            // アクションはヘッダーの右端に揃う（justify-content: space-between）
            TestBoxes.Box header = r.byId("header_panel");
            assertEquals(header.x() + header.w() - header.bR() - header.pR(), actions.x() + actions.w(), 1.0f);

            TestBoxes.Box select = r.byId("mode_select");
            assertEquals(128f, select.w(), EPS, "select は指定幅 128px のまま縮まない（Chrome 実測 128）");
            TestBoxes.Box input = r.byId("test_input");
            assertTrue(input.w() >= 60, "検索入力は 60px 以上（Chrome 実測 114.9px）: " + input.w());
        }
    }

    @Nested
    @DisplayName("2. バッジのテキストが折り返さない")
    class BadgeWrappingTest {

        @Test
        @DisplayName("Wishlist / Cart / Account と商品バッジは 1 行に収まる")
        void badgesStayOnOneLine() {
            FONTS.forEach(this::badgesStayOnOneLineWith);
        }

        private void badgesStayOnOneLineWith(String name, FontResolver fonts) {
            RenderResult r = renderAt(W, H, fonts);
            List<TestBoxes.Box> pills = r.byClass("badge-pill");
            assertEquals(3, pills.size());
            for (TestBoxes.Box pill : pills) assertSingleLine(pill, name + ": ヘッダーのバッジ");
            List<TestBoxes.Box> productBadges = r.byClass("product-badge");
            assertEquals(4, productBadges.size());
            for (TestBoxes.Box badge : productBadges) assertSingleLine(badge, name + ": 商品バッジ");

            // 「(4)」「$419.97」がバッジの先頭行と同じ行に描かれる
            TestItem wishlist = r.texts().stream().filter(i -> i.text().contains("Wishlist")).findFirst().orElseThrow();
            TestItem count = r.texts().stream().filter(i -> i.text().contains("(4)")).findFirst().orElseThrow();
            assertEquals(wishlist.y(), count.y(), 1, name + ": (4) が Wishlist と同じ行");
            TestItem price = r.texts().stream().filter(i -> i.text().contains("$419.97") && i.y() < 80).findFirst().orElseThrow();
            TestItem cart = r.texts().stream().filter(i -> i.text().contains("Cart") && i.y() < 80).findFirst().orElseThrow();
            assertEquals(cart.y(), price.y(), 1, name + ": $419.97 が Cart と同じ行");
        }
    }

    @Nested
    @DisplayName("3. 3 カラムグリッドと商品カードの幅")
    class GridTest {

        @Test
        @DisplayName("列と商品カードの幅が Chrome の実測（190 / 396 / 220、カード 180）と一致する")
        void columnsMatchChrome() {
            FONTS.forEach(this::columnsMatchChromeWith);
        }

        private void columnsMatchChromeWith(String name, FontResolver fonts) {
            RenderResult r = renderAt(W, H, fonts);
            TestBoxes.Box grid = r.one("web-grid");
            List<TestBoxes.Box> cols = io.github.bulixengine.test_support.page_samples.TestBoxes.elementBoxes(grid);
            assertEquals(3, cols.size());
            float[][] chrome = {{12, 190}, {214, 396}, {622, 220}};
            for (int i = 0; i < 3; i++) {
                assertEquals(chrome[i][0], cols.get(i).x(), EPS, name + ": 列 " + i + " の x");
                assertEquals(chrome[i][1], cols.get(i).w(), EPS, name + ": 列 " + i + " の幅");
            }
            assertTrue(cols.get(2).x() + cols.get(2).w() <= W - 12 + EPS, name + ": 右列が画面からはみ出さない");

            List<TestBoxes.Box> cards = r.byClass("product-card");
            assertEquals(4, cards.size());
            float[] chromeCardX = {227, 417, 227, 417};
            for (int i = 0; i < 4; i++) {
                assertEquals(180f, cards.get(i).w(), EPS, name + ": カード " + i + " の幅（Chrome 実測 180）");
                assertEquals(chromeCardX[i], cards.get(i).x(), EPS, name + ": カード " + i + " の x");
            }
        }

        @Test
        @DisplayName("ゲーム内の書体では商品カードの上段（バッジとタグ）が 1 行に並ぶ")
        void cardMetaRowFits() {
            RenderResult r = inGame();
            for (TestBoxes.Box meta : r.byClass("card-meta")) {
                List<TestBoxes.Box> kids = io.github.bulixengine.test_support.page_samples.TestBoxes.elementBoxes(meta);
                assertEquals(2, kids.size());
                assertFalse(overlaps(kids.get(0), kids.get(1)), "バッジとタグが重ならない");
                for (TestBoxes.Box k : kids) assertInside(k, meta, "カード上段の項目");
                assertSingleLine(kids.get(1), "カードのタグ");
            }
        }
    }

    @Nested
    @DisplayName("4. 記号がブラウザとマイクラの両方でテキストとして描ける")
    class SymbolTest {

        @Test
        @DisplayName("表示テキストにサロゲートペア（カラー絵文字になる面 1 の文字）が無く、使う記号は BMP のテキスト記号")
        void noSupplementaryPlaneEmoji() {
            RenderResult r = inGame();
            for (TestItem item : r.items()) {
                if (item.text() == null) continue;
                item.text().codePoints().forEach(cp -> assertTrue(Character.isBmpCodePoint(cp),
                        () -> String.format("'%s' に U+%X（ブラウザではカラー絵文字、マイクラでは単色）が含まれない", item.text(), cp)));
            }
            String all = String.join("\n", r.texts().stream().map(TestItem::text).toList());
            for (String symbol : List.of("♥", "☺", "⚿", "✓", "→", "★", "☆")) {
                assertTrue(all.contains(symbol), "記号 " + symbol + " が描画される");
            }
        }
    }

    @Nested
    @DisplayName("5. フォームコントロール")
    class FormControlsTest {

        @Test
        @DisplayName("select / input / range / checkbox / radio / button が部品（原始的な矩形・欄の文字・図形）として生成される")
        void formControlsGeneration() {
            RenderResult r = inGame();
            for (String part : List.of("_select", "_input")) {
                assertTrue(r.items().stream().anyMatch(i -> i.isPart(part)), part + " の部品が生成されること");
            }
            assertTrue(r.items().stream().anyMatch(i -> i.isPart("_select") && TextProps.blockOf(i.textProps()) == TextBlock.FIELD), "select の欄の文字");
            assertTrue(r.items().stream().anyMatch(i -> i.isPart("_input") && i.figure() != null), "range の溝とつまみ・チェックの印の図形");
            assertTrue(r.items().stream().noneMatch(i -> i.type() != ElementType.NODE && i.type() != ElementType.RECT && i.type() != ElementType.TEXT
                    && i.type() != ElementType.ROUNDED_BORDER && i.type() != ElementType.CIRCLE_BORDER && i.type() != ElementType.IMAGE
                    && i.type() != ElementType.VIDEO && i.type() != ElementType.CANVAS && i.type() != ElementType.SCENE), "原始的な命令だけ");
        }

        @Test
        @DisplayName("select の表示ラベル（選択肢 ▾）が箱の内側に収まり、ブラウザのように欠けない")
        void selectLabelFits() {
            RenderResult r = inGame();
            TestItem select = r.items().stream().filter(i -> i.isPart("_select")).findFirst().orElseThrow();
            assertEquals("All Departments ▾", select.text());
            TestBoxes.Box box = r.byId("mode_select");
            FontStyle font = new FontStyle(box.style().fontSizePx(), LayoutMetrics.isBold(box.style()), false, 0);
            float label = UniformFontFace.FACE.advance(select.text(), font);
            assertTrue(label <= box.w() - (box.bL() + box.bR() + box.pL() + box.pR()) + EPS,
                    "ラベル幅 " + label + " が select の内容幅 " + (box.w() - (box.bL() + box.bR() + box.pL() + box.pR())) + " に収まる");
        }
    }

    @Nested
    @DisplayName("6. CSS グラデーション")
    class GradientTest {

        @Test
        @DisplayName("斜めの 2 色グラデーションは内容を 1 枚の矩形で塗り、隅の色が CSS の値と一致する")
        void diagonalGradientIsOneExactQuad() {
            RenderResult r = inGame();
            // header: linear-gradient(135deg, #1e293b, #0f172a)。135deg は左上が始点、右下が終点ちょうど
            TestBoxes.Box header = r.byId("header_panel");
            float pw = header.w() - header.bL() - header.bR(), ph = header.h() - header.bT() - header.bB();
            List<TestItem> tiles = r.items().stream()
                    .filter(i -> i.id() != null && i.id().startsWith("header_panel_bgl0_"))
                    .toList();
            // 層は 1 項目（BX-323B ②）: background-repeat で枠線の下（1px）へ並ぶタイルも同じ命令で、シェーダーが位置を最初のタイル（パディングボックス）
            // へ畳む。枠線が上に重なるので並んだタイルは見えない（ブラウザと同じ）
            assertEquals(1, tiles.size(), "背景の層は 1 項目");
            // 2 色の線形グラデーションは、シェーダーが画素ごとに計算する記述（t = dx*x + dy*y + offset）で 1 枚に描く
            var shader = tiles.get(0).shaderGradient();
            assertNotNull(shader);
            assertEquals(io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient.LINEAR, shader.kind());
            var tiling = shader.tiling();
            assertTrue(tiling.tiles(), "枠線の下へ並ぶ");
            // タイルはパディングボックスの大きさで、格子はパディングボックスの左上を通る（最初のタイルは描画領域に掛かる左上の 1 枚）
            assertEquals(pw, tiling.w(), 0.01f);
            assertEquals(ph, tiling.h(), 0.01f);
            assertEquals(pw, tiling.stepX(), 0.01f);
            assertEquals(ph, tiling.stepY(), 0.01f);
            // 項目の座標は箱の枠線の左上が原点（項目の矩形は描画領域 = 枠線の箱）。パディングボックスの左上はそこから枠線の幅だけ内
            float lx = tiles.get(0).x() + header.bL(), ly = tiles.get(0).y() + header.bT();
            assertEquals(tiling.x(), ShaderGradientEmulator.wrapX(tiling, lx + 0.001f), 0.01f, "パディングボックスの左上は最初のタイルの左上へ畳む");
            assertEquals(tiling.y(), ShaderGradientEmulator.wrapY(tiling, ly + 0.001f), 0.01f);
            assertEquals(0f, (lx - tiling.x()) % pw, 0.01f, "横の格子はパディングボックスの左端を通る");
            assertEquals(0f, (ly - tiling.y()) % ph, 0.01f, "縦の格子はパディングボックスの上端を通る");
            float dx = shader.g0(), dy = shader.g1(), off = shader.g2();
            assertEquals(0xFF1E293B, shader.colors()[0], "始点の色 #1e293b");
            assertEquals(0xFF0F172A, shader.colors()[shader.stopCount() - 1], "終点の色 #0f172a");
            // 135deg はタイルの左上が始点（t = 0）、右下が終点（t = 1）ちょうど
            float tx = tiling.x(), ty = tiling.y();
            assertEquals(0f, dx * tx + dy * ty + off, 0.02f);
            assertEquals(1f, dx * (tx + pw) + dy * (ty + ph) + off, 0.02f);
        }
    }

    @Nested
    @DisplayName("7. タイポグラフィ")
    class TypographyTest {

        private boolean boldWeight(String weight) {
            return io.github.bulixengine.core.l4_paint.paint_item.TextProps.font(io.github.bulixengine.core.l2_document.css.property_values.text_and_font.FontValues.weight(weight, 400), false, 0f, null, 100f).bold();
        }

        @Test
        @DisplayName("font-weight: 600 は太字として測り、描く（単一面の書体では合成太字。CSS Fonts 4 §5.2）")
        void semiboldIsSynthesizedBold() {
            assertTrue(boldWeight("600"));
            assertTrue(boldWeight("bold"));
            assertFalse(boldWeight("500"));
            assertFalse(boldWeight("normal"));

            RenderResult r = inGame();
            TestBoxes.Box titleBox = r.one("product-title");
            assertTrue(LayoutMetrics.isBold(titleBox.style()), "商品名（600）は太字で測る");
            String textId = titleBox.paintChildren().get(0).node.key();
            List<TestItem> words = r.texts().stream().filter(i -> i.id().startsWith(textId)).toList();
            assertFalse(words.isEmpty());
            for (TestItem word : words) {
                assertTrue(word.textProps() != null && word.textProps().bold(), "'" + word.text() + "' は太字で描かれる");
            }
        }
    }
}
