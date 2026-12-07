package com.nishiyu.enderframelib.cssgen;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M7-1（計画書 §1.3 決定 CQ）: CSS プロパティの知識の生成器（{@code core/src/cssgen}）。プロパティを 1 つ足すときに手で直すのが宣言の表
 * だけで済むこと（登録表・名前と添字の定数・型付きスタイル群・名前で引く表・差分・公開の型付き API がすべて宣言から出ること）と、
 * 生成したソースのコンパイルでは分からない宣言の食い違いを生成で止めることを確かめる。
 */
class CssSourceGenTest {

    private static final Path MODEL = Path.of("core/src/main/java/com/nishiyu/enderframelib/core/css/model");

    private static Map<String, String> generate(List<PropertySpec> specs) {
        Map<String, String> out = new LinkedHashMap<>();
        RegistryGen.generate(specs, out);
        StyleGroupGen.generate(specs, out);
        TypedApiGen.generate(specs, new EnumSources(MODEL), out);
        return out;
    }

    /** 宣言の表に足したのと同じ形の、レイアウトに効く継承しない長さのプロパティ。 */
    private static PropertySpec lengthProperty(String name) {
        PropertySpec s = new PropertySpec(name, "試験");
        s.initial = "0";
        s.type = PropertySpec.ValueType.LENGTH;
        s.invalidation = PropertySpec.Invalidation.LAYOUT;
        s.layoutGroup = PropertySpec.Group.RARE;
        s.api = PropertySpec.Api.OTHER;
        return s.animatable();
    }

    @Test
    void addingAPropertyToTheSpecTableGeneratesEveryPieceOfPlumbing() {
        List<PropertySpec> specs = PropertySpecs.all();
        int id = specs.size();
        specs.add(lengthProperty("x-probe-gap"));
        Map<String, String> out = generate(specs);

        assertTrue(out.get("PropertyTable").contains("p.add(new Property(\"x-probe-gap\", \"0\", false, ValueType.LENGTH, true, Invalidation.LAYOUT,"),
                "登録表の中身");
        assertTrue(out.get("CssProperty").contains("public static final String X_PROBE_GAP = \"x-probe-gap\";"), "名前の定数");
        assertTrue(out.get("CssPropertyIndex").contains("public static final int X_PROBE_GAP = " + id + ";"), "添字の定数（登録の順）");
        assertTrue(out.get("CssPropertyIndex").contains("public static final int COUNT = " + (id + 1) + ";"), "添字の数");
        String rare = out.get("RareStyle");
        assertTrue(rare.contains("static final int ID_xProbeGap = CssPropertyIndex.X_PROBE_GAP;"), "群の添字");
        assertTrue(rare.contains("public final long xProbeGap;"), "群の型付きの値（長さは詰めた long）");
        assertTrue(rare.contains("this.xProbeGap = StyleReader.length(cs, ID_xProbeGap, ex);"), "群の構築で 1 回だけ解く");
        assertTrue(rare.contains("case ID_xProbeGap -> CssLength.toCssString(this.xProbeGap, this.exprs);"), "名前で引く文字列表現");
        assertTrue(rare.contains("v.changed(CssProperty.X_PROBE_GAP, false, false);"), "型付きの差分（描画だけでない・継承しない）");
        String props = out.get("StyleProperties");
        assertTrue(props.contains("\"x-probe-gap\""), "getComputedStyle の列挙");
        assertTrue(props.contains("b[CssPropertyIndex.X_PROBE_GAP] = 32;"), "群のビット（RareStyle）");
        assertTrue(out.get("OtherProperties").contains("public static Declaration xProbeGap(Value<Length> v) { return d(\"x-probe-gap\", v); }"),
                "公開の型付き API");
        for (String other : List.of("InheritedStyle", "BoxGeomStyle", "VisualStyle", "FlexGridStyle", "TableStyle", "InheritedPaintStyle")) {
            assertFalse(out.get(other).contains("xProbeGap"), other + " に入らない");
        }
    }

    @Test
    void groupsFollowInheritanceAndPaintOnlyBeforeTheSectionDefault() {
        PropertySpec paintInherited = lengthProperty("x-paint-inherited").inherited();
        paintInherited.invalidation = PropertySpec.Invalidation.PAINT;
        PropertySpec paintReadByLayout = lengthProperty("x-paint-read").inherited().readByLayout();
        paintReadByLayout.invalidation = PropertySpec.Invalidation.PAINT;
        PropertySpec paint = lengthProperty("x-paint");
        paint.invalidation = PropertySpec.Invalidation.PAINT;
        assertEquals(PropertySpec.Group.INHERITED_PAINT, paintInherited.group());
        assertEquals(PropertySpec.Group.INHERITED, paintReadByLayout.group(), "レイアウトが読む描画だけの値はレイアウトの群");
        assertEquals(PropertySpec.Group.VISUAL, paint.group());
        assertEquals(PropertySpec.Group.INHERITED, lengthProperty("x-inherited").inherited().group());
        assertEquals(PropertySpec.Group.RARE, lengthProperty("x-layout").group(), "節で決めたレイアウトの群");
    }

    @Test
    void theRealSpecTableIsConsistent() {
        List<PropertySpec> specs = PropertySpecs.all();
        EnumSources enums = new EnumSources(MODEL);
        CssSourceGen.deriveKeywordGrammars(specs, enums);
        assertDoesNotThrow(() -> CssSourceGen.check(specs, enums));
        PropertySpec clear = specs.stream().filter(p -> p.name.equals("clear")).findFirst().orElseThrow();
        assertEquals("none | left | right | both | inline-start | inline-end", clear.syntax, "列挙だけのプロパティの文法は列挙の値の選択");
        assertNotSame(specs, PropertySpecs.all(), "呼ぶたびに新しい表（プロセスに状態を持たない）");
        assertEquals(specs.size(), PropertySpecs.all().size());
    }

    @Test
    void inconsistentDeclarationsStopTheGenerator() {
        EnumSources enums = new EnumSources(MODEL);
        List<PropertySpec> unordered = PropertySpecs.all();
        PropertySpec alias = new PropertySpec("x-alias", "試験");
        alias.type = PropertySpec.ValueType.OTHER;
        alias.invalidation = PropertySpec.Invalidation.PAINT;
        alias.longhands.add("opacity");
        alias.expander = "v -> Map.of(\"opacity\", v)";
        unordered.add(alias);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> CssSourceGen.check(unordered, enums));
        assertTrue(e.getMessage().contains("x-alias: 展開器を持つのに展開の順に無い"), e.getMessage());
        assertTrue(e.getMessage().contains("x-alias: 値の文法（.syntax）が無い"), e.getMessage());

        List<PropertySpec> badInitial = PropertySpecs.all();
        PropertySpec kw = lengthProperty("x-keyword");
        kw.type = PropertySpec.ValueType.KEYWORD;
        kw.engineEnum = "CssKeywords.Clear";
        kw.initial = "sideways";
        kw.animatable = false;
        badInitial.add(kw);
        e = assertThrows(IllegalStateException.class, () -> CssSourceGen.check(badInitial, enums));
        assertTrue(e.getMessage().contains("x-keyword: 初期値 sideways が CssKeywords.Clear に無い"), e.getMessage());
    }

    @Test
    void enumSourcesReadConstantsOfNestedAndTopLevelEnums() throws IOException {
        Path dir = Files.createTempDirectory("css-model");
        try {
            Files.writeString(dir.resolve("CssKeywords.java"), String.join("\n",
                    "public final class CssKeywords {",
                    "    /** {@code a}。 */",
                    "    public enum Side implements Keyword { NONE, /* 注釈 */ INLINE_START, // 行の注釈, X",
                    "        INLINE_END;",
                    "        public boolean start() { return this == INLINE_START; }",
                    "    }",
                    "    public enum Other implements Keyword { A }",
                    "}"), StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("Mode.java"), "public enum Mode implements CssKeywords.Keyword {\n    ONE(1), TWO_WORDS(2);\n"
                    + "    Mode(int n) {}\n}\n", StandardCharsets.UTF_8);
            EnumSources enums = new EnumSources(dir);
            assertEquals(List.of("none", "inline-start", "inline-end"), enums.cssValues("CssKeywords.Side"));
            assertEquals(List.of("a"), enums.cssValues("CssKeywords.Other"));
            assertEquals(List.of("one", "two-words"), enums.cssValues("Mode"));
            assertThrows(IllegalStateException.class, () -> enums.cssValues("CssKeywords.Missing"));
        } finally {
            try (var files = Files.walk(dir)) {
                for (Path p : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
    }
}
