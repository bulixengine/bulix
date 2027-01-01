package io.github.bulixengine.core.l2_document.css.computed_style;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyIds;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.property_grammar.StyleGroupCoverageTest;
import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssExprs;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.property_values.text_and_font.FontValues;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.TestDocuments;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.html_parser.MarkdownParser;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 型付き 7 群（生成物。{@code InheritedPaintStyle} を含む）の全フィールドが、自分のプロパティの宣言を値の種類ごとの読み手
 * （長さは {@link LengthResolver}、色は {@link ColorParser}、キーワードは {@code CssKeywords}、型付きの値は各型の {@code parse}、
 * 行の高さと太さは {@link StyleFacts}）で直接読んだ値と同じになること。フィールドと添字と読み手の結び付き（宣言の表からの生成）を見る。
 * 入力は合成した宣言の表と、同梱の実文書の全要素の算出スタイル。
 */
class StyleTypedParityTest {
    private static final float PCT = 321f, VW = 800f, VH = 600f;

    // 群とプロパティの対応は文書や要素に依らない。反射での探索は各群で一度にする。
    private final Map<Class<?>, Map<String, Integer>> fieldIds = new LinkedHashMap<>();

    private static List<Object> groupsOf(ComputedStyle cs) {
        StyleReader.Source src = new StyleReader.Source() {
            @Override public SpecifiedValue value(int id) { return SpecifiedValue.of(id, cs.get(id)); }
            @Override public float fontSizePx() { return cs.fontSizePx(); }
            @Override public float rootFontSizePx() { return cs.rootFontSizePx(); }
        };
        return List.of(InheritedStyle.of(src), BoxGeomStyle.of(src), VisualStyle.of(src), FlexGridStyle.of(src),
                TableStyle.of(src), RareStyle.of(src), InheritedPaintStyle.of(src));
    }

    /** 1 つの算出スタイルについて、全群・全フィールドを宣言の読み手と突き合わせる。 */
    private int checkAgainstParsers(ComputedStyle cs) throws ReflectiveOperationException {
        int checked = 0;
        for (Object g : groupsOf(cs)) {
            Class<?> type = g.getClass();
            CssExprs exprs = (CssExprs) fieldOrNull(type, "exprs", g);
            for (var entry : fieldIds.computeIfAbsent(type, StyleGroupCoverageTest::fieldIds).entrySet()) {
                int id = entry.getValue();
                String prop = PropertyIds.name(id);
                String fieldName = entry.getKey();
                Field f = type.getDeclaredField(fieldName);
                Object actual = f.get(g);
                String declared = cs.get(id);
                String raw = declared != null ? declared : PropertyIds.initial(id);
                String where = type.getSimpleName() + "." + fieldName + " (" + prop + ": " + raw + ")";
                switch (fieldName) {
                    case "fontSize" -> assertEquals(cs.fontSizePx(), (float) actual, 0f, where);
                    case "fontWeight" -> assertEquals(declared != null ? cs.facts().fontWeight : FontValues.weight("normal", 400),
                            (int) actual, where);
                    case "lineHeightValue" -> {
                        if (declared != null) {
                            assertEquals(cs.facts().lineHeightKind, (byte) fieldOrNull(type, "lineHeightKind", g), where);
                            assertEquals(cs.facts().lineHeightValue, (float) actual, 0f, where);
                        } else {
                            assertEquals(ComputedStyle.LH_NORMAL, (byte) fieldOrNull(type, "lineHeightKind", g), where);
                        }
                    }
                    default -> {
                        if (f.getType() == long.class) {
                            float expected = declared == null ? 0f
                                    : LengthResolver.compile(declared).resolve(PCT);
                            assertEquals(expected, CssLength.resolve((long) actual, exprs, PCT), 0f, where);
                        } else if (f.getType() == float.class) {
                            assertEquals(Float.floatToIntBits(parseOrNaN(raw)), Float.floatToIntBits((float) actual), where);
                        } else if (f.getType() == int.class) {
                            int expected = raw == null ? 0 : ColorParser.parseColor(raw);
                            assertEquals(expected, (int) actual, where);
                        } else if (f.getType() == String.class) {
                            assertEquals(declared, actual, where); // 文字列のまま持つ値は宣言が無ければ null
                        } else if (!f.getType().isEnum()) {
                            // 型付きの値（CssDisplay など。BX-317B）は宣言の字句を表の読み手で読んだもの。宣言が無ければ null
                            Object expected = declared == null ? null : TypedValues.parse(id, declared, null);
                            assertEquals(expected, actual, where);
                        } else {
                            @SuppressWarnings({"unchecked", "rawtypes"})
                            Class enumCls = (Class) f.getType();
                            Object parsed = io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.parse(enumCls, declared);
                            Object expected = parsed != null ? parsed : PropertyRegistry.initialKeyword(prop, enumCls);
                            assertSame(expected, actual, where);
                        }
                    }
                }
                checked++;
            }
        }
        return checked;
    }

    private static float parseOrNaN(String raw) {
        try {
            return raw == null ? Float.NaN : Float.parseFloat(raw.trim());
        } catch (NumberFormatException e) {
            return Float.NaN;
        }
    }

    private static Object fieldOrNull(Class<?> type, String name, Object g) throws ReflectiveOperationException {
        try {
            return type.getDeclaredField(name).get(g);
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    private static ComputedStyle of(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return ComputedStyle.of(m, 18f, 16f);
    }

    @Test
    void syntheticDeclarationsMatchTheirParsers() throws ReflectiveOperationException {
        List<ComputedStyle> samples = List.of(
                of(),
                of("display", "flex", "position", "absolute", "width", "calc(100% - 20px)", "height", "auto", "min-width", "min-content",
                        "max-width", "none", "margin-top", "2em", "padding-left", "10%", "border-top-width", "thin",
                        "border-top-style", "solid", "overflow-x", "hidden", "overflow-y", "auto", "z-index", "5", "float", "left"),
                of("font-size", "20px", "font-weight", "bold", "line-height", "1.5", "color", "#336699", "text-align", "center",
                        "white-space", "pre-wrap", "letter-spacing", "2px", "font-family", "\"Fira Sans\", sans-serif",
                        "text-shadow", "1px 1px 2px red", "border-collapse", "collapse", "border-spacing", "2px", "cursor", "pointer"),
                of("line-height", "150%", "font-weight", "600", "visibility", "hidden", "direction", "rtl", "writing-mode", "vertical-rl"),
                of("line-height", "20px", "font-weight", "lighter", "pointer-events", "none"),
                of("background-color", "rgba(10,20,30,0.5)", "background-image", "linear-gradient(red, blue)", "opacity", "0.25",
                        "transform", "rotate(10deg)", "border-top-left-radius", "8px", "box-shadow", "0 0 4px #000", "filter", "blur(2px)",
                        "outline-style", "dashed", "outline-width", "3px", "mix-blend-mode", "multiply"),
                of("flex-direction", "column", "flex-wrap", "wrap", "flex-grow", "2", "flex-shrink", "0", "flex-basis", "30%",
                        "order", "-1", "justify-content", "space-between", "align-items", "center", "row-gap", "4px", "column-gap", "1em",
                        "grid-template-columns", "1fr 2fr", "grid-column", "1 / 3", "grid-auto-flow", "column"),
                of("table-layout", "fixed", "content", "\"x\"", "contain", "layout paint", "container-type", "inline-size",
                        "transition", "all 1s", "animation-name", "spin", "column-count", "3", "perspective", "100px",
                        "anchor-name", "--a", "--custom", "7", "x-unknown", "1"));
        int checked = 0;
        for (ComputedStyle cs : samples) checked += checkAgainstParsers(cs);
        assertTrue(checked > 7 * 150, "突き合わせたフィールド数: " + checked);
    }

    private static void collect(HtmlNode n, InteractionState st, List<ComputedStyle> out) {
        ComputedStyle cs = st.computedStyleOf(n);
        if (cs != null) out.add(cs);
        for (HtmlNode c : n.children()) collect(c, st, out);
    }

    @Test
    void realDocumentsMatchTheirParsersForEveryElement() throws Exception {
        Path dir = TestDocuments.DIR;
        int docs = 0, styles = 0;
        for (String name : List.of("showcase.html", "voidwave.html", "surface_test.html", "animation_test.html", "media_test.html",
                "hud_test.html", "item_block_test.html", "machine_ui.html", "guidebook.md")) {
            Path p = dir.resolve(name);
            if (!Files.exists(p)) continue;
            String text = Files.readString(p, StandardCharsets.UTF_8).replace("\r\n", "\n");
            String html = name.endsWith(".md") ? MarkdownParser.toHtml(text) : text;
            Document doc = DocumentLoader.parseDocument(html, "", 800, 600);
            InteractionState state = new InteractionState();
            FrameRender.document(doc, 800, 600, Map.of(), new ScrollState(), FontResolver.FALLBACK, state).scene();
            List<ComputedStyle> all = new ArrayList<>();
            collect(doc.root, state, all);
            for (ComputedStyle cs : all) {
                checkAgainstParsers(cs);
                styles++;
            }
            docs++;
        }
        assertTrue(docs >= 5, "読めた実文書: " + docs);
        assertTrue(styles > 500, "突き合わせた算出スタイル: " + styles);
    }

    @Test
    void keywordEnumsRoundTripThroughTheRegistryInitials() {
        Style d = Style.DEFAULT;
        assertSame(io.github.bulixengine.core.l2_document.css.keyword_types.Position.STATIC, d.box.position);
        assertSame(CssKeywords.BoxSizing.CONTENT_BOX, d.box.boxSizing);
        assertFalse(CssLength.isDeclared(d.box.width)); // 宣言の無い長さは UNDECLARED（0 px。読み手が「宣言があるか」を問える）
        assertFalse(CssLength.isDeclared(d.box.maxWidth));
        assertEquals(0xFF000000, d.inheritedPaint.color);
        assertEquals(16f, d.inherited.fontSize);
    }
}
