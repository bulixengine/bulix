package io.github.bulixengine.api.ui.style;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.core.css.PropertyRegistry;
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
 * 型付きスタイルの生成物（{@code Keyword}・{@code *Properties}。宣言の表 {@code PropertySpecs} からビルドが作る。M7-1）が {@code PropertyRegistry} と揃っていること。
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
        assertTrue(missing.isEmpty(), "関数の無いプロパティ（生成器 core/src/cssgen の TypedApiGen）: " + missing);
    }

    @Test
    void keywordEnumsMatchTheEngineEnums() throws ReflectiveOperationException {
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            if (p.keywords() == null || p.name().startsWith("-")) continue;
            Class<?> api = Class.forName(Keyword.class.getName() + "$" + p.keywords().getSimpleName());
            List<String> expected = new ArrayList<>();
            for (Object c : p.keywords().getEnumConstants()) {
                expected.add(io.github.bulixengine.core.css.model.CssKeywords.cssText(((Enum<?>) c).name()));
            }
            List<String> actual = new ArrayList<>();
            for (Object c : api.getEnumConstants()) actual.add(((CssValue) c).css());
            assertEquals(expected, actual, p.name() + " の列挙（生成器 core/src/cssgen の TypedApiGen）");
            Method m = Css.class.getMethod(method(p.name()), api);
            assertEquals(Declaration.class, m.getReturnType(), p.name());
        }
    }

    /** 算出値が書いた値と違って正しいもの（相対の値は親から解決される。親は既定の 400・text-align: start・ltr）。 */
    // font-weight の算出値は数（CSS Fonts 4 §2.2。bolder・lighter は親〔body の 400〕から決まる。M8-4 ③）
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
                    // 複数のプロパティが共有する列挙（揃えの Alignment）は、プロパティごとの文法の外の値も持つ（align-items: space-between。
                    // 宣言の表の文法が解析のときに捨てる。M7-2a）。列挙をプロパティごとに分けるのは公開 API の刷新（M6f）
                    if (shared(byProperty, e.getValue()) && prop != null && prop.grammar() != null
                            && !prop.grammar().matches(d.currentCss())) {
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

    private static boolean shared(Map<String, Class<?>> byProperty, Class<?> type) {
        return byProperty.values().stream().filter(t -> t == type).count() > 1;
    }

    /** 生成物（宣言の表からビルドが作る。M7-1）の行数は ArchitectureHealthTest#classLineCountsAreBounded が 1,000 行まで見る。 */
    @Test
    void cssInheritsEveryGeneratedPropertyGroup() throws java.io.IOException {
        Path dir = Path.of("core/build/generated/sources/css/java/main/io/github/bulixengine/api/ui/style");
        List<String> generated = new ArrayList<>();
        try (var files = Files.list(dir)) {
            for (Path src : files.toList()) {
                List<String> lines = Files.readAllLines(src);
                if (lines.getFirst().startsWith("// 生成物")) generated.add(src.getFileName().toString());
            }
        }
        assertTrue(generated.contains("Keyword.java") && generated.contains("BoxProperties.java"), "生成物が見つからない: " + generated);
        // 継承の鎖の末尾を Css が継承している（群を足したら Css の親も付け替える）
        Class<?> c = Css.class.getSuperclass();
        List<String> chain = new ArrayList<>();
        for (; c != Object.class; c = c.getSuperclass()) chain.add(c.getSimpleName() + ".java");
        assertEquals(generated.stream().filter(n -> n.endsWith("Properties.java")).sorted().toList(),
                chain.stream().sorted().toList(), "Css が全ての群を継承していること");
        // 今の 6 段の継承の順を型で固定する（M6f-1 の台帳の利用例。M6f-6B でプロパティごとの型の生成に替えるとき、この試験も移す）
        List<Class<?>> types = new ArrayList<>();
        for (Class<?> t = Css.class.getSuperclass(); t != Object.class; t = t.getSuperclass()) types.add(t);
        assertEquals(List.of(OtherProperties.class, TextProperties.class, FlexGridProperties.class, VisualProperties.class,
                BorderProperties.class, BoxProperties.class), types, "Css の上位の群の順");
    }
}
