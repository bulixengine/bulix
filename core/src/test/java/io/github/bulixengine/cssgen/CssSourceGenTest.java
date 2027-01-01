package io.github.bulixengine.cssgen;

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
 * BX-316（計画書 §1.3 決定 CQ）: CSS プロパティの知識の生成器（{@code core/src/main/generators/css_properties}）。プロパティを 1 つ足すときに手で直すのが宣言の表
 * だけで済むこと（登録表・名前と添字の定数・型付きスタイル群・名前で引く表・差分・公開の型付き API がすべて宣言から出ること）と、
 * 生成したソースのコンパイルでは分からない宣言の食い違いを生成で止めることを確かめる。
 */
class CssSourceGenTest {

    private static final Path MODEL = Path.of("core/src/main/java/io/github/bulixengine/core/l2_document/css/keyword_types");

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

    /** 長さの関数の許容値は宣言の文法から決まる（割合が無い・{@code [0,∞]} なら確かめる。BX-364B）。 */
    @Test
    void lengthFunctionsCheckTheRangeOfTheDeclaredGrammar() {
        List<PropertySpec> specs = PropertySpecs.all();
        specs.add(lengthProperty("x-probe-width").syntax("<length [0,∞]>"));
        specs.add(lengthProperty("x-probe-offset").syntax("<length-percentage>"));
        String css = generate(specs).get("Css");
        assertTrue(css.contains("return d(\"x-probe-width\", CssValues.length(\"x-probe-width\", v, false, true)); }"), "割合も負も断る");
        assertTrue(css.contains("public static Declaration xProbeOffset(Value<Length> v) { return d(\"x-probe-offset\", v); }"), "どちらも受ける");
    }

    @Test
    void addingAPropertyToTheSpecTableGeneratesEveryPieceOfPlumbing() {
        List<PropertySpec> specs = PropertySpecs.all();
        int id = specs.size();
        specs.add(lengthProperty("x-probe-gap"));
        Map<String, String> out = generate(specs);

        String part = "PropertyTablePart" + (id / RegistryGen.TABLE_PART_SIZE);
        assertTrue(out.get(part).contains("p.add(new Property(\"x-probe-gap\", \"0\", false, ValueType.LENGTH, true, Invalidation.LAYOUT,"),
                "登録表の中身（登録の順の部品）");
        assertTrue(out.get("PropertyTable").contains("        " + part + ".addTo(p);\n        return p;"), "部品を順に足す");
        assertTrue(out.get("CssProperty").contains("public static final String X_PROBE_GAP = \"x-probe-gap\";"), "名前の定数");
        assertTrue(out.get("CssPropertyIndex").contains("public static final int X_PROBE_GAP = " + id + ";"), "添字の定数（登録の順）");
        assertTrue(out.get("CssPropertyIndex").contains("public static final int COUNT = " + (id + 1) + ";"), "添字の数");
        String rare = out.get("RareStyle");
        assertFalse(rare.contains("ID_xProbeGap"), "群は添字の定数を写さない（CssPropertyIndex をそのまま使う）");
        assertTrue(rare.contains("public final long xProbeGap;"), "群の型付きの値（長さは詰めた long）");
        assertTrue(rare.contains("this.xProbeGap = StyleReader.length(cs, CssPropertyIndex.X_PROBE_GAP, ex);"), "群の構築で 1 回だけ解く");
        assertTrue(rare.contains("case CssPropertyIndex.X_PROBE_GAP -> CssLength.toCssString(this.xProbeGap, this.exprs);"), "名前で引く文字列表現");
        assertTrue(rare.contains("v.changed(CssProperty.X_PROBE_GAP, false, false);"), "型付きの差分（描画だけでない・継承しない）");
        String props = out.get("StyleProperties");
        assertTrue(props.contains("\"x-probe-gap\""), "getComputedStyle の列挙");
        assertTrue(props.contains("b[CssPropertyIndex.X_PROBE_GAP] = 32;"), "群のビット（RareStyle）");
        assertTrue(out.get("Css").contains("public static Declaration xProbeGap(Value<Length> v) { return d(\"x-probe-gap\", v); }"),
                "公開の型付き API（文法の無いものは長さを確かめない）");
        assertFalse(out.containsKey("OtherProperties"), "型付き CSS は継承の群に分けない（BX-364B）");
        for (String other : List.of("InheritedStyle", "BoxGeomStyle", "VisualStyle", "FlexGridStyle", "TableStyle", "InheritedPaintStyle")) {
            assertFalse(out.get(other).contains("xProbeGap"), other + " に入らない");
        }
    }

    /** 描画だけの色のプロパティ（宣言の表に足したのと同じ形）。 */
    private static PropertySpec colorProperty(String name, String initial) {
        PropertySpec s = lengthProperty(name);
        s.type = PropertySpec.ValueType.COLOR;
        s.initial = initial;
        s.invalidation = PropertySpec.Invalidation.PAINT;
        return s;
    }

    /**
     * BX-328 ①: 宣言が 500 件（今の 301 件に 200 件を足す。群・型を散らす）に増えても、どの生成物も 1 ファイル 1,000 行に届かない。
     * 登録表は 100 件ずつの部品に分かれる（以前は 1 つのクラスで、301 件で 956 行だった）。
     */
    @Test
    void fiveHundredPropertiesStillFitTheLineLimitOfEveryGeneratedFile() {
        List<PropertySpec> specs = PropertySpecs.all();
        PropertySpec.Group[] layout = {PropertySpec.Group.RARE, PropertySpec.Group.BOX_GEOM, PropertySpec.Group.FLEX_GRID,
                PropertySpec.Group.TABLE};
        for (int i = 0; i < 200; i++) {
            // 色は 10 件に 1 件（CSS の色のプロパティは全部で 20 ほど。群の色の印は int の 32 ビットまでで、超えれば生成で止まる）
            PropertySpec p = i % 10 == 0 ? colorProperty("x-scale-color-" + i, i % 20 == 0 ? "currentcolor" : "transparent") : switch (i % 5) {
                case 1 -> lengthProperty("x-scale-inherited-" + i).inherited();
                case 2 -> {
                    PropertySpec q = lengthProperty("x-scale-paint-" + i);
                    q.invalidation = PropertySpec.Invalidation.PAINT;
                    yield i % 2 == 0 ? q.inherited() : q;
                }
                default -> {
                    PropertySpec q = lengthProperty("x-scale-layout-" + i);
                    q.layoutGroup = layout[i % layout.length];
                    yield q;
                }
            };
            p.syntax = p.type == PropertySpec.ValueType.COLOR ? "<color>" : "<length>";
            specs.add(p);
        }
        assertTrue(specs.size() >= 500, "宣言 " + specs.size() + " 件");
        Map<String, String> out = generate(specs);
        assertDoesNotThrow(() -> CssSourceGen.checkLines(out));
        long parts = out.keySet().stream().filter(k -> k.startsWith("PropertyTablePart")).count();
        assertEquals((specs.size() + RegistryGen.TABLE_PART_SIZE - 1) / RegistryGen.TABLE_PART_SIZE, parts, "100 件ずつの部品");
        long oneFile = out.entrySet().stream().filter(e -> e.getKey().startsWith("PropertyTable")).mapToLong(e -> e.getValue().lines().count()).sum();
        assertTrue(oneFile > CssSourceGen.MAX_LINES, "1 つのクラスに並べれば " + oneFile + " 行で上限を超えていた");
        for (var e : out.entrySet()) {
            assertTrue(e.getValue().lines().count() <= CssSourceGen.MAX_LINES, e.getKey());
        }
    }

    /**
     * BX-328 ②: 色のプロパティを足すのは宣言の表だけ（生成器に名前の特例を書かない）。{@code currentcolor} の初期値・色の語・宣言の印・
     * 色空間の差分・CSSOM の形が宣言から出る。
     */
    @Test
    void aColorPropertyNeedsOnlyTheSpecTable() {
        List<PropertySpec> specs = PropertySpecs.all();
        specs.add(colorProperty("x-probe-color", "currentcolor").colorKeyword("auto"));
        Map<String, String> out = generate(specs);
        String visual = out.get("VisualStyle");
        assertTrue(visual.contains("static final int CS_xProbeColor = "), "色空間の表の位置");
        assertTrue(visual.contains("case CssPropertyIndex.X_PROBE_COLOR -> (this.declaredColors & (1 << CS_xProbeColor)) == 0 ? null"
                + " : (this.keywordColors & (1 << CS_xProbeColor)) != 0 ? \"auto\""
                + " : (this.currentColors & (1 << CS_xProbeColor)) != 0 ? \"currentcolor\" : StyleProperties.col(this.xProbeColor);"),
                "算出値: 宣言が無ければ null・語・currentcolor・色");
        assertTrue(visual.contains("m = StyleReader.colorMark(cs, CssPropertyIndex.X_PROBE_COLOR, \"auto\", true, -1);"),
                "色の語と初期値 currentcolor（継承しない群は親の印を写さない）");
        assertTrue(visual.contains("dc |= (m & 1) << CS_xProbeColor; cc |= (m >> 1 & 1) << CS_xProbeColor; kc |= (m >> 2) << CS_xProbeColor;"),
                "印を 3 つの表へ");
        assertTrue(out.get("InheritedPaintStyle").contains("m = StyleReader.colorMark(cs, CssPropertyIndex.COLOR, null, false, p == null ? -1 : p.colorMark(CS_color));"),
                "継承する群は宣言の無い色の印を親から写す");
        assertTrue(visual.contains("StyleReader.colorSpaceAt(x.colorSpaces, CS_xProbeColor)"), "差分は色空間の値も比べる");
        assertTrue(visual.contains("case CS_xProbeColor -> \"auto\";"), "CSSOM の色の語");
        assertTrue(out.get("StyleProperties").contains("case CssPropertyIndex.X_PROBE_COLOR -> s.visual.cssomColor(s, VisualStyle.CS_xProbeColor);"),
                "getComputedStyle の色");
        PropertySpec bad = lengthProperty("x-probe-keyword").colorKeyword("auto");
        List<PropertySpec> wrong = PropertySpecs.all();
        wrong.add(bad);
        assertThrows(IllegalStateException.class, () -> generate(wrong), "色の語は色の値だけ");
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
