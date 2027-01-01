package io.github.bulixengine.api.ui.css;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 型付き CSS の生成物（{@code Keyword}・{@code Css}。宣言の表 {@code PropertySpecs} からビルドが作る。BX-316・BX-364B）が {@code PropertyRegistry} と揃っていること。
 * 生成器が関数や列挙子を落とすと、ここで落ちる（エンジンの列挙の定数はソースから読むので、読み誤りもここで分かる）。
 */
class TypedCssCoverageTest {

    /** 生成器と同じ規則（プロパティ名 → 関数名）。 */
    private static String method(String property) {
        StringBuilder sb = new StringBuilder();
        boolean up = false;
        for (char c : property.toCharArray()) {
            if (c == '-') {
                up = true;
                continue;
            }
            sb.append(up ? Character.toUpperCase(c) : c);
            up = false;
        }
        String r = sb.toString();
        return r.equals("float") ? "cssFloat" : r;
    }

    @Test
    void everyRegisteredPropertyHasATypedFunction() {
        List<String> missing = new ArrayList<>();
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            if (p.name().startsWith("-")) continue; // ベンダー接頭辞は公開しない
            boolean found = Arrays.stream(Css.class.getMethods())
                    .anyMatch(m -> m.getName().equals(method(p.name())) && Modifier.isStatic(m.getModifiers())
                            && m.getReturnType() == Declaration.class);
            if (!found) missing.add(p.name());
        }
        assertTrue(missing.isEmpty(), "関数の無いプロパティ（生成器 core/src/main/generators/css_properties の TypedApiGen）: " + missing);
    }

    @Test
    void keywordEnumsMatchTheEngineEnums() throws ReflectiveOperationException {
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            if (p.keywords() == null || p.name().startsWith("-")) continue;
            List<String> expected = new ArrayList<>();
            for (Object c : p.keywords().getEnumConstants()) {
                expected.add(io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.cssText(((Enum<?>) c).name()));
            }
            Method m = keywordFunction(p.name());
            assertEquals(Declaration.class, m.getReturnType(), p.name());
            List<String> actual = new ArrayList<>();
            for (Object c : m.getParameterTypes()[0].getEnumConstants()) actual.add(((CssValue) c).css());
            // 公開の列挙はエンジンの列挙のうち、そのプロパティの文法が受ける値ちょうど（共有する列挙をプロパティごとに絞った。BX-364B）
            assertTrue(expected.containsAll(actual), p.name() + " の列挙にエンジンに無い値: " + actual);
            for (String v : expected) {
                boolean accepted = p.grammar() == null || p.grammar().matches(v);
                assertEquals(accepted, actual.contains(v), p.name() + " の " + v + "（文法が受けるなら公開の列挙に入れ、受けないなら入れない）");
            }
        }
    }

    /** プロパティのキーワードの列挙を受ける関数（{@code Keyword} の列挙を 1 つ受けるもの。None は除く）。 */
    private static Method keywordFunction(String property) {
        for (Method m : Css.class.getMethods()) {
            if (m.getName().equals(method(property)) && m.getParameterCount() == 1 && m.getParameterTypes()[0].getEnclosingClass() == Keyword.class
                    && m.getParameterTypes()[0] != Keyword.None.class) {
                return m;
            }
        }
        throw new AssertionError("キーワードの関数が無い: " + property);
    }

    /** 算出値が書いた値と違って正しいもの（相対の値は親から解決される。親は既定の 400・text-align: start・ltr）。 */
    // font-weight の算出値は数（CSS Fonts 4 §2.2。bolder・lighter は親〔body の 400〕から決まる。BX-325 ③）
    private static final Map<String, String> RELATIVE = Map.of("font-weight:normal", "400", "font-weight:bold", "700",
            "font-weight:bolder", "700", "font-weight:lighter", "100",
            "text-align:match-parent", "left"); // match-parent は親の start を親の ltr で解いた left（CSS Text 3 §7.1）

    /** 生成した全キーワード（登録表の列挙と、生成器の表で補った {@code display} など）が、エンジンにそのまま受け入れられること（算出値が同じ）。 */
    @Test
    void tableKeywordsAreAcceptedByTheEngine() throws ReflectiveOperationException {
        Map<String, Class<?>> byProperty = new TreeMap<>();
        for (Method m : Css.class.getMethods()) {
            if (m.getReturnType() == Declaration.class && m.getParameterCount() == 1 && m.getParameterTypes()[0].getEnclosingClass() == Keyword.class
                    && m.getParameterTypes()[0] != Keyword.None.class) {
                byProperty.put(m.getName(), m.getParameterTypes()[0]);
            }
        }
        List<String> rejected = new ArrayList<>();
        try (View surface = BulixEngine.empty().size(200, 200).build()) {
            Element body = surface.window().getDocument().getBody();
            for (var e : byProperty.entrySet()) {
                for (Object c : e.getValue().getEnumConstants()) {
                    Declaration d = (Declaration) Css.class.getMethod(e.getKey(), e.getValue()).invoke(null, c);
                    if (d.property().equals("font-family")) continue; // 総称名は UA が実フォントへ解決する
                    PropertyRegistry.Property prop = PropertyRegistry.get(d.property());
                    if (prop != null && prop.isShorthand()) continue; // ショートハンドは算出スタイルに残らない（ロングハンド側で確かめる）
                    // 公開の列挙はプロパティの文法の中の値だけを持つ（揃えの列挙は BX-364B でプロパティごとに分けた）
                    if (prop != null && prop.grammar() != null && !prop.grammar().matches(d.currentCss())) {
                        rejected.add(d.property() + ": " + d.currentCss() + " は文法の外");
                        continue;
                    }
                    Element el = surface.window().getDocument().createElement("div");
                    body.appendChild(el);
                    el.getStyle().setProperty(d.property(), d.currentCss());
                    surface.frame(0, true);
                    String computed = surface.window().getComputedStyle(el).getPropertyValue(d.property());
                    String expected = RELATIVE.getOrDefault(d.property() + ":" + d.currentCss(), d.currentCss());
                    if (!expected.equals(computed)) rejected.add(d.property() + ": " + d.currentCss() + " → " + computed);
                    body.removeChild(el);
                }
            }
        }
        assertTrue(rejected.isEmpty(), "エンジンが受け付けない（算出値が違う）キーワード:\n  " + String.join("\n  ", rejected));
    }

    /** 生成物（宣言の表からビルドが作る。BX-316）は {@code Keyword} と継承の無い 1 つの {@code Css}（BX-364B で 6 段の継承をやめた）。 */
    @Test
    void cssIsOneGeneratedClassWithoutInheritance() throws java.io.IOException {
        Path dir = Path.of("core/build/generated/sources/css/java/main/io/github/bulixengine/api/ui/css");
        List<String> generated = new ArrayList<>();
        try (var files = Files.list(dir)) {
            for (Path src : files.toList()) {
                List<String> lines = Files.readAllLines(src);
                if (lines.getFirst().startsWith("// 生成物")) generated.add(src.getFileName().toString());
            }
        }
        assertEquals(List.of("Css.java", "Keyword.java"), generated.stream().sorted().toList(), "生成物");
        assertEquals(Object.class, Css.class.getSuperclass(), "Css は何も継承しない");
        assertTrue(java.lang.reflect.Modifier.isFinal(Css.class.getModifiers()));
    }
}
