package io.github.bulixengine.core.l4_paint.paint_item;

import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.SoftwareRendering;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType.RasterRoute;
import io.github.bulixengine.core.l4_paint.paint_item.TextBlock;
import io.github.bulixengine.core.l4_paint.paint_item.TextProps;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * BX-131・BX-323C ②: 描く項目の種類（{@link ElementType}）は原始的な命令だけで、分類が網羅され、全ての部品が原始的な命令で描ける。
 * フォームの部品の種類（以前の {@code INPUT}〜{@code A} の 10 種）と部品の経路（以前の {@code TEXTAREA}・{@code RANGE}・{@code PROGRESS}・
 * {@code TOGGLE}・{@code TEXT_ALWAYS}）は持たない。
 */
class ElementTypeClassificationTest {

    /** 原始的な命令の語彙（決定 DM）。部品の種類を足すとここで落ちる（部品は矩形・文字・図形 {@code ItemFigure} を出す）。 */
    private static final Set<String> PRIMITIVES = Set.of("NODE", "RECT", "TEXT", "IMAGE", "VIDEO", "CANVAS", "SCENE", "CIRCLE_BORDER", "ROUNDED_BORDER");

    @Test
    void theItemTypesAreThePrimitiveVocabulary() {
        Set<String> names = Stream.of(ElementType.values()).map(Enum::name).collect(Collectors.toSet());
        assertEquals(PRIMITIVES, names, "描く項目の種類は原始的な命令だけ（部品の種類を戻さない）");
        assertEquals(EnumSet.of(RasterRoute.SCENE, RasterRoute.IMAGE, RasterRoute.TEXT_IF_ANY, RasterRoute.BORDER_ONLY), EnumSet.allOf(RasterRoute.class),
                "部品の経路を持たない");
    }

    @Test
    void everyTypeHasARouteAndEveryRouteIsUsed() {
        Set<RasterRoute> used = EnumSet.noneOf(RasterRoute.class);
        for (ElementType t : ElementType.values()) {
            RasterRoute r = t.rasterRoute();
            assertTrue(r != null, t.name());
            used.add(r);
        }
        assertEquals(EnumSet.allOf(RasterRoute.class), used, "使われない経路がある（分類が古い）");
    }

    @Test
    void classificationsMatchTheKnownSets() {
        Set<ElementType> external = EnumSet.of(ElementType.IMAGE, ElementType.VIDEO, ElementType.CANVAS, ElementType.SCENE);
        for (ElementType t : ElementType.values()) {
            assertEquals(external.contains(t), t.isExternallyDriven(), "isExternallyDriven " + t);
        }
        assertEquals(RasterRoute.IMAGE, ElementType.VIDEO.rasterRoute());
        assertEquals(RasterRoute.TEXT_IF_ANY, ElementType.RECT.rasterRoute());
    }

    private static final String ALL_PARTS = "<div style='margin:4px'><input value='abc' style='width:80px'></div>"
            + "<div style='margin:4px'><textarea style='width:80px;height:30px'>xyz</textarea></div>"
            + "<div style='margin:4px'><select style='width:80px'><option>one</option></select></div>"
            + "<div style='margin:4px'><input type=range style='width:80px'></div>"
            + "<div style='margin:4px'><progress value=3 max=10 style='width:80px'></progress><meter value=0.5 max=1 style='width:80px'></meter></div>"
            + "<div style='margin:4px'><input type=checkbox checked><input type=radio checked><input type=checkbox indeterminate></div>"
            + "<div style='margin:4px'><input type=color value='#ff0000'></div>"
            + "<div style='margin:4px'><button style='width:80px'>go</button> <a href='#'>link</a></div>"
            + "<div style='margin:4px'><canvas width=40 height=20 style='background:#f00'></canvas></div>"
            + "<div style='margin:4px;width:40px;height:20px;background:#00f;border-radius:6px'></div>";

    /**
     * HTML から作れる全ての部品が、原始的な命令（矩形・文字・枠・画像）と図形だけで出る: 欄の文字は矩形の項目の文字と並べ方
     * （{@link TextBlock#FIELD}）、印・溝・つまみ・値は矩形に載る図形。
     */
    @Test
    void everyPartIsBuiltFromPrimitiveItems() {
        Document doc = DocumentLoader.parseDocument("<html><body style='margin:0'>" + ALL_PARTS + "</body></html>", "", 240, 400);
        List<TestItem> items = TestItems.of(FrameRender.document(doc, 240, 400, Map.of(), new ScrollState(), FontResolver.FALLBACK, new InteractionState()));
        Set<TextBlock> blocks = EnumSet.noneOf(TextBlock.class);
        List<String> figures = new ArrayList<>();
        for (TestItem i : items) {
            assertTrue(PRIMITIVES.contains(i.type().name()), i.id() + " " + i.type());
            if (i.text() != null && !i.text().isEmpty()) blocks.add(TextProps.blockOf(i.textProps()));
            if (i.figure() != null) {
                figures.add(i.id());
                assertEquals(ElementType.RECT, i.type(), "図形は矩形の項目に載る: " + i.id());
            }
        }
        assertEquals(EnumSet.allOf(TextBlock.class), blocks, "文書の文字（複数行の欄の中身も）・1 行の欄");
        // range・progress・meter・チェック・ラジオの点・未確定の横棒
        assertEquals(6, figures.size(), "部品の図形の数: " + figures);
    }

    /** HTML から作れる全種類の部品を 1 枚に置き、ソフトウェアが例外なく描き、描いた部品が画素に出る。 */
    @Test
    void softwareBackendDrawsEveryHtmlProducibleType() {
        SoftwareRenderBackend b = SoftwareRendering.renderHtml("<html><body style='margin:0'>" + ALL_PARTS + "</body></html>", 240, 360, 10_000L);
        long ink = 0;
        for (int y = 0; y < 360; y++) for (int x = 0; x < 240; x++) ink += b.pixmap().get(x, y) >>> 24;
        assertTrue(ink > 0, "何も描かれていない");
        boolean blue = false;
        for (int y = 0; y < 360 && !blue; y++) {
            for (int x = 0; x < 240; x++) {
                int p = b.pixmap().getStraight(x, y);
                if (p == 0xFF0000FF) blue = true;
            }
        }
        assertTrue(blue, "背景の箱が描かれていない");
    }

    /** 部品を知ってよいのは部品の関数（{@code core.l4_paint} の組み立て）まで。描画器・描画命令の型・GPU の描画器は要素の定義の型を読まない。 */
    static final List<String> RENDERER_ROOTS = List.of("core/src/main/java/io/github/bulixengine/core/l4_paint/software_renderer",
            "core/src/main/java/io/github/bulixengine/core/l4_paint/gpu_renderer", "core/src/main/java/io/github/bulixengine/core/l4_paint/shape_emission",
            "core/src/main/java/io/github/bulixengine/core/l4_paint/renderer_ports", "core/src/main/java/io/github/bulixengine/core/l4_paint/paint_item",
            "core-gl/src/main/java", "core-vulkan/src/main/java");

    /** 要素の定義・部品の種類の型（{@code core.l2_document.dom.element_definitions}）の名前。 */
    static final java.util.regex.Pattern PART_KNOWLEDGE = java.util.regex.Pattern.compile(
            "core\\.l2_document\\.dom\\.element_definitions|\\b(?:ElementPart|ControlKind|ElementRole|ElementDefinition|ReplacedContent)\\b");

    /** BX-323C ②: 描画器（CPU・GL・Vulkan）と描画命令の型は部品の種類も要素の定義も読まない（部品は原始的な命令と図形で届く）。 */
    @Test
    void renderersDoNotKnowParts() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (String r : RENDERER_ROOTS) {
            Path root = Path.of(r);
            assertTrue(Files.isDirectory(root), r);
            try (Stream<Path> s = Files.walk(root)) {
                for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".java"))::iterator) {
                    List<String> lines = Files.readAllLines(p);
                    for (int i = 0; i < lines.size(); i++) if (PART_KNOWLEDGE.matcher(lines.get(i)).find()) offenders.add(p + ":" + (i + 1));
                }
            }
        }
        assertEquals(List.of(), offenders, "描画器が部品・要素の定義を読んでいる（部品の関数が矩形・文字・図形 ItemFigure を出す）");
    }

    /**
     * 種類ごとの分岐を {@code ElementType} の網羅形の分類へ寄せたので、{@code core} の他の場所が種類の定数で
     * {@code case} を書き直さない（書くと種類の追加で直し漏れが出る）。
     */
    @Test
    void noElementTypeCaseLabelsOutsideTheEnum() throws IOException {
        Path root = Path.of("core/src/main/java");
        if (!Files.isDirectory(root)) root = Path.of("src/main/java");
        List<Path> roots = new ArrayList<>(List.of(root)); // MOD の側は MOD の ModHealthRatchetTest が同じ種類の名前で見る（BX-339）
        List<String> offenders = new ArrayList<>();
        List<String> labels = List.of("CANVAS", "VIDEO", "CIRCLE_BORDER", "ROUNDED_BORDER");
        for (Path r : roots) try (Stream<Path> s = Files.walk(r)) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".java"))::iterator) {
                if (p.getFileName().toString().equals("ElementType.java")) continue;
                List<String> lines = Files.readAllLines(p);
                for (int i = 0; i < lines.size(); i++) {
                    String l = lines.get(i).trim();
                    if (!l.startsWith("case ")) continue;
                    for (String t : labels) {
                        if (l.startsWith("case " + t + " ") || l.startsWith("case " + t + ",") || l.contains(", " + t + ",") || l.contains(", " + t + " ->")) {
                            offenders.add(p + ":" + (i + 1));
                            break;
                        }
                    }
                }
            }
        }
        assertEquals(List.of(), offenders, "種類の分岐は ElementType の分類メソッドを使う");
    }
}
