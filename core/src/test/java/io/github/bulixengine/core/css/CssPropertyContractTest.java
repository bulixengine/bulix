package io.github.bulixengine.core.css;

import io.github.bulixengine.common.document.DocumentLoader;
import io.github.bulixengine.common.view.FrameRender;
import io.github.bulixengine.common.document.Document;
import io.github.bulixengine.core.dom.InteractionState;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.common.view.ScrollState;
import io.github.bulixengine.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M8-3（決定 DC。計画書 §1.4 ①⑦）: 全てのプロパティの契約テスト。文法が受理する値（WPT の {@code css/*}{@code /parsing/} から抜いた
 * 合格の {@code valid}・{@code computed} の値と、{@code initial}・{@code inherit}・{@code unset}・初期値）を要素の {@code style} に書き、
 * 解析 → 展開 → カスケード → 算出の結果（{@link Style}）が次を守るかを見る:
 * <ul>
 *   <li>{@code determinism}: 同じ文書を 2 度組んだ算出値が {@code equals}（{@code hash}: そのとき {@code hashCode} も同じ）</li>
 *   <li>{@code diff-equals}: 宣言の無い要素の算出値との {@code equals} と、{@link Style.DiffVisitor 差分}が空であることが一致する</li>
 *   <li>{@code equals-misses}・{@code diff-misses}: {@code getComputedStyle} の形（{@link Style#cssomProperty}）で値が違って見えるのに、
 *       {@code equals} が等しいと言う・差分がそのロングハンドを知らせない（型付きの欄を持つロングハンドだけ。増分の更新が変化を見落とす）</li>
 *   <li>{@code roundtrip}: {@code getComputedStyle} の値を、元の宣言を持つ要素へ {@code !important} の規則で重ねた値が同じ（算出値は
 *       ほかのプロパティに左右される: 枠線の幅は線の種類が {@code none} なら 0。元の宣言と同じ文脈で読む。同じ属性に書き足さないのは、
 *       宣言の末尾の閉じない括弧〈WPT の値にある〉が後ろの宣言を飲み込むから）</li>
 * </ul>
 * 今ある違反は {@code property-contract-exceptions.txt} に「検査|プロパティ」で持つ（M8-4 で 0 にする）。表に無い違反が出たら落ち、
 * 表の違反が直ったら表から消すよう落ちる。{@code -Dcontract.update=true} で表を今の違反へ書き直す。
 */
class CssPropertyContractTest {
    private static final Path EXCEPTIONS = Path.of("core/src/test/resources/property-contract-exceptions.txt");
    private static final Path PARSING = Path.of("core/src/test/resources/wpt/parsing");
    /** 1 つのプロパティで試す値の数の上限（文書 1 つの要素の数）。 */
    private static final int MAX_VALUES = 24;

    private static final Class<?>[] GROUPS = {InheritedStyle.class, InheritedPaintStyle.class, BoxGeomStyle.class, VisualStyle.class,
            FlexGridStyle.class, TableStyle.class, RareStyle.class};

    @Test
    void everyPropertyKeepsTheStyleContract() throws IOException {
        Map<String, Set<String>> values = acceptedValues();
        Set<String> typed = new HashSet<>();
        for (Class<?> g : GROUPS) for (int id : StyleGroupCoverageTest.fieldIds(g).values()) typed.add(ComputedStyle.CssPropertyId.name(id));
        TreeSet<String> violations = new TreeSet<>();
        int checked = 0;
        List<String[]> roundTrip = new ArrayList<>();
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            String name = p.name();
            Set<String> vals = new LinkedHashSet<>(values.getOrDefault(name, Set.of()));
            vals.addAll(List.of("initial", "inherit", "unset"));
            if (p.initial() != null && !p.initial().isBlank()) vals.add(p.initial());
            List<String> list = vals.stream().limit(MAX_VALUES).toList();
            List<String> decls = list.stream().map(v -> name + ": " + v).toList();
            Built a = build(decls), b = build(decls);
            Set<String> longhands = new LinkedHashSet<>(PropertyRegistry.subproperties(name));
            if (longhands.isEmpty()) longhands.add(name);
            for (int i = 0; i < list.size(); i++) {
                Style s = a.styles.get(i), s2 = b.styles.get(i);
                if (s == null || s2 == null) continue;
                checked++;
                if (!s.equals(s2)) violations.add("determinism|" + name);
                else if (s.hashCode() != s2.hashCode()) violations.add("hash|" + name);
                Set<String> diff = diffNames(s, a.control);
                if (diff.isEmpty() != s.equals(a.control)) violations.add("diff-equals|" + name);
                for (String l : longhands) {
                    String c = s.cssomProperty(l), c0 = a.control.cssomProperty(l);
                    if (!Objects.equals(c, c0)) {
                        if (s.equals(a.control)) violations.add("equals-misses|" + l);
                        if (typed.contains(l) && !diff.contains(l)) violations.add("diff-misses|" + l);
                    }
                    if (c != null && !c.isBlank()) roundTrip.add(new String[]{l, c, decls.get(i)});
                }
            }
        }
        checkRoundTrip(roundTrip, violations);
        assertTrue(checked > 2_000, "試した宣言の数: " + checked);
        System.out.println("PROPERTY-CONTRACT 宣言 " + checked + "・書き戻し " + roundTrip.size() + "・違反 " + violations.size());
        if (Boolean.getBoolean("contract.update")) {
            List<String> out = new ArrayList<>(List.of(
                    "# CssPropertyContractTest の今ある違反（M8-3。形式: 検査|プロパティ）。M8-4 で 0 にする。直ったら消す（増やさない）。",
                    "# 書き直し: ./gradlew :core:test --tests \"*CssPropertyContractTest\" -Dcontract.update=true"));
            out.addAll(violations);
            Files.write(EXCEPTIONS, out, StandardCharsets.UTF_8);
            return;
        }
        TreeSet<String> known = new TreeSet<>();
        for (String line : Files.readAllLines(EXCEPTIONS, StandardCharsets.UTF_8)) if (!line.isBlank() && !line.startsWith("#")) known.add(line.trim());
        TreeSet<String> added = new TreeSet<>(violations);
        added.removeAll(known);
        TreeSet<String> fixed = new TreeSet<>(known);
        fixed.removeAll(violations);
        assertEquals(new TreeSet<String>(), added, "全プロパティの契約に新しい違反（解析・展開・算出・equals・差分・getComputedStyle の食い違い）");
        assertEquals(new TreeSet<String>(), fixed, "直った違反が表に残っている（" + EXCEPTIONS.getFileName() + " から消す）");
    }

    /** {@code getComputedStyle} の値（{@code [ロングハンド, 値, 元の宣言]}）を元の宣言の後に書き足した要素で、同じ値が読めるか。 */
    private static void checkRoundTrip(List<String[]> triples, Set<String> violations) {
        Map<String, List<String[]>> byProp = new TreeMap<>();
        for (String[] t : triples) {
            List<String[]> l = byProp.computeIfAbsent(t[0], k -> new ArrayList<>());
            if (l.size() < MAX_VALUES) l.add(t);
        }
        for (var e : byProp.entrySet()) {
            List<String[]> list = e.getValue();
            StringBuilder sheet = new StringBuilder();
            for (int i = 0; i < list.size(); i++) sheet.append("#v").append(i).append('{').append(list.get(i)[0]).append(':').append(list.get(i)[1])
                    .append(" !important}\n");
            Built r = build(list.stream().map(t -> t[2]).toList(), sheet.toString());
            for (int i = 0; i < list.size(); i++) {
                Style s = r.styles.get(i);
                if (s != null && !list.get(i)[1].equals(s.cssomProperty(e.getKey()))) violations.add("roundtrip|" + e.getKey());
            }
        }
    }

    /** 2 つの算出値の差分が知らせたプロパティの名前。 */
    static Set<String> diffNames(Style a, Style b) {
        Set<String> out = new TreeSet<>();
        StyleDiff.diff(a, b, (n, paintOnly, inherited) -> out.add(n));
        return out;
    }

    /** 宣言 1 つずつを持つ兄弟の要素と、宣言の無い要素（{@code control}）を組んだ算出値。 */
    record Built(List<Style> styles, Style control) {}

    static Built build(List<String> declarations) {
        return build(declarations, "");
    }

    /** {@code sheet} は文書のスタイルシート（空なら置かない）。 */
    static Built build(List<String> declarations, String sheet) {
        StringBuilder html = new StringBuilder("<!DOCTYPE html><html><head>" + (sheet.isEmpty() ? "" : "<style>" + sheet.replace("</", "<\\/") + "</style>")
                + "</head><body><div id=\"c0\"></div>");
        for (int i = 0; i < declarations.size(); i++) {
            html.append("<div id=\"v").append(i).append("\" style=\"").append(escape(declarations.get(i))).append("\"></div>");
        }
        html.append("</body></html>");
        Document doc = DocumentLoader.parseDocument(html.toString(), "", 800, 600);
        InteractionState state = new InteractionState();
        FrameRender.document(doc, 800, 600, Map.of(), new ScrollState(), FontResolver.FALLBACK, state).scene();
        Map<String, HtmlNode> byId = new HashMap<>();
        index(doc.root, byId);
        List<Style> styles = new ArrayList<>();
        for (int i = 0; i < declarations.size(); i++) styles.add(styleOf(state, byId.get("v" + i)));
        return new Built(styles, styleOf(state, byId.get("c0")));
    }

    private static Style styleOf(InteractionState state, HtmlNode n) {
        ComputedStyle cs = n == null ? null : state.computedStyleOf(n);
        return cs == null ? null : cs.typed();
    }

    private static void index(HtmlNode n, Map<String, HtmlNode> out) {
        String id = n.getAttribute("id");
        if (id != null) out.put(id, n);
        for (HtmlNode c : n.children()) index(c, out);
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
    }

    /** プロパティごとの、WPT の構文と算出値の合格の件の値（受理されると分かっている値）。 */
    private static Map<String, Set<String>> acceptedValues() throws IOException {
        Set<String> passing = new HashSet<>();
        for (String line : Files.readAllLines(PARSING.resolve("parsing-passing.txt"), StandardCharsets.UTF_8)) {
            if (!line.isBlank() && !line.startsWith("#")) passing.add(line.trim());
        }
        Map<String, Integer> ordinal = new HashMap<>();
        Map<String, Set<String>> out = new HashMap<>();
        for (String line : Files.readAllLines(PARSING.resolve("cases.tsv"), StandardCharsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\t", -1);
            String file = unescape(f[1]);
            String id = file + "#" + (ordinal.merge(file, 1, Integer::sum) - 1);
            String kind = f[2];
            if (!(kind.equals("valid") || kind.equals("computed")) || !passing.contains(id)) continue;
            String prop = unescape(f[3]), value = unescape(f[4]);
            if (PropertyRegistry.get(prop) == null || value.contains("\n")) continue;
            out.computeIfAbsent(prop, k -> new LinkedHashSet<>()).add(value);
        }
        return out;
    }

    private static String unescape(String s) {
        if (s.indexOf('\\') < 0) return s;
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char e = s.charAt(++i);
                sb.append(e == 't' ? '\t' : e == 'n' ? '\n' : e);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
