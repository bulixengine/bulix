package io.github.bulixengine.wpt;

import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 機能拡張の P7c: WPT の {@code css/*}{@code /parsing/*.html} から抜き出した構文と算出値のテスト（{@code cases.tsv}。
 * {@code scripts/web-platform-tests/ExtractWptParsing.java} の生成物）を、JS なしでエンジンにかける。合格の一覧は {@code parsing-passing.txt} に
 * ラチェットで固定する（落ちたら回帰、増えたら {@code -Dwpt.parsing.update=true} で締める）。
 *
 * <p>判定は WPT の {@code computed-testcommon.js}・{@code parsing-testcommon.js} が外から見る形に合わせ、エンジンの外から見える
 * 値（{@code getComputedStyle}）だけで決める。宣言はどれも {@code #target} の {@code style} 属性に書く（WPT の {@code target.style}）。</p>
 * <ul>
 *   <li>{@code computed}: 算出値の文字列が期待値（どれか）に一致し、書いた値と違うなら算出値を書き直しても同じ算出値になる</li>
 *   <li>{@code valid}: 受理される（別の値 S の後に書くと S に勝つ）・直列化の候補が書いた値と同じ算出値になる</li>
 *   <li>{@code invalid}: 捨てられる（S の後に書いても S のまま。CSS の宣言は解析のときに捨てるので前の宣言が残る）</li>
 *   <li>{@code selector-valid}・{@code selector-forgiving}（BX-312A）: {@code querySelector} が投げず、規則 1 つになり、その {@code selectorText}
 *   が期待値（どれか）に一致し、読み戻しても同じ文字列になる。{@code @supports selector(…)} は {@code selector-valid} だけ真（寛容なリストで
 *   捨てた引数があれば偽）。{@code selectorText} を読む公開の CSSOM が無いので、シートの規則の直列化（{@code StyleRule#selector}）を読む</li>
 *   <li>{@code selector-invalid}: {@code querySelector} が {@code SyntaxError} を投げ、規則が捨てられる</li>
 * </ul>
 * S は同じプロパティの表の中の値から、算出値が違うものを選ぶ。選べないとき（どの値も同じ算出値・プロパティが無い）は
 * {@code UNJUDGED} で、合格に数えない。ショートハンドの受理・棄却はロングハンドの算出値の並びで見る。
 * 書体のファイルを読まず（簡易書体）、OS に依らないので、どの OS でも一覧を判定する。
 */
class WptParsingRatchetTest {
    static final Path DIR = Path.of("core/src/test/resources/wpt/parsing");
    private static final Path CASES = DIR.resolve("cases.tsv");
    private static final Path FIXTURES = DIR.resolve("fixtures.tsv");
    private static final Path PASSING = DIR.resolve("parsing-passing.txt");
    private static final String DEFAULT_FIXTURE = "<!DOCTYPE html><html><body><div id=\"target\"></div></body></html>";

    enum Verdict { PASS, FAIL, UNJUDGED, ERROR }

    /** 表の 1 行。{@code id} はファイルと、ファイルの中の行の番号。 */
    record Case(String id, String tier, String file, String kind, String property, String value, List<String> expected) {
        String spec() {
            return file.split("/")[1];
        }
    }

    static List<Case> cases() throws IOException {
        List<Case> out = new ArrayList<>();
        Map<String, Integer> ordinal = new HashMap<>();
        for (String line : Files.readAllLines(CASES, StandardCharsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\t", -1);
            List<String> cols = new ArrayList<>();
            for (String s : f) cols.add(unescape(s));
            int n = ordinal.merge(cols.get(1), 1, Integer::sum) - 1;
            out.add(new Case(cols.get(1) + "#" + n, cols.get(0), cols.get(1), cols.get(2), cols.get(3), cols.get(4),
                    List.copyOf(cols.subList(5, cols.size()))));
        }
        return out;
    }

    static Map<String, String> fixtures() throws IOException {
        Map<String, String> out = new HashMap<>();
        for (String line : Files.readAllLines(FIXTURES, StandardCharsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            int tab = line.indexOf('\t');
            out.put(unescape(line.substring(0, tab)), unescape(line.substring(tab + 1)));
        }
        return out;
    }

    static String unescape(String s) {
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

    /** 1 つの文書の {@code #target} に宣言を書いて算出値を読む。同じ宣言の答えは覚えておく（判定のたびに同じ値を何度も解く）。 */
    static final class Probe implements AutoCloseable {
        private final View surface;
        private final Element target;
        private final String base;
        private final Map<String, String> memo = new HashMap<>();

        Probe(String html) {
            surface = BulixEngine.html(html).size(800, 600).systemFonts(false).build();
            surface.frame(0, true);
            target = surface.window().getDocument().getElementById("target");
            if (target == null) throw new IllegalStateException("#target が無い");
            String b = target.getAttribute("style");
            base = b == null || b.isBlank() ? "" : b.strip() + (b.strip().endsWith(";") ? " " : "; ");
        }

        /** {@code property} の算出値（ショートハンドを書いて読むときも、WPT と同じくショートハンドの名前で読む）。 */
        String computed(String property, String declarations) {
            return memo.computeIfAbsent(property + "\u0000" + declarations, k -> {
                target.setAttribute("style", base + declarations);
                surface.frame(0, false);
                String v = surface.window().getComputedStyle(target).getPropertyValue(property);
                return v == null ? "" : v;
            });
        }

        /** 受理・棄却を見るための算出値の並び（ショートハンドはロングハンドの算出値を並べる）。 */
        String signature(String property, String declarations) {
            PropertyRegistry.Property p = PropertyRegistry.get(property);
            if (p == null || !p.isShorthand()) return computed(property, declarations);
            StringBuilder sb = new StringBuilder();
            for (String sub : new TreeSet<>(PropertyRegistry.subproperties(property))) {
                String v = computed(sub, declarations);
                sb.append(sub).append('=').append(v).append(';');
            }
            return sb.toString();
        }

        /** DOM の {@code querySelector} が {@code SyntaxError} を投げるか（投げなければ false）。 */
        boolean selectorThrows(String selector) {
            try {
                surface.window().getDocument().querySelector(selector);
                return false;
            } catch (DOMException e) {
                return "SyntaxError".equals(e.getName());
            }
        }

        boolean empty(String property, String signature) {
            PropertyRegistry.Property p = PropertyRegistry.get(property);
            if (p == null || !p.isShorthand()) return signature.isEmpty();
            return signature.replaceAll("[^=;]+=;", "").isEmpty();
        }

        @Override
        public void close() {
            surface.close();
        }
    }

    static String decl(String property, String value) {
        return property + ": " + value;
    }

    /** 同じプロパティについて表に現れる値（受理・棄却の判定で先に書く値 S の候補）。 */
    static Map<String, Set<String>> sentinels(List<Case> cases) {
        Map<String, Set<String>> out = new HashMap<>();
        for (Case c : cases) {
            if (c.kind.equals("invalid") || c.kind.startsWith("selector")) continue;
            Set<String> s = out.computeIfAbsent(c.property, k -> new LinkedHashSet<>());
            s.add(c.value);
            s.addAll(c.expected);
        }
        return out;
    }

    static Verdict judge(Case c, Probe probe, Set<String> candidates) {
        try {
            return switch (c.kind) {
                case "computed" -> computed(c, probe);
                case "valid" -> valid(c, probe, candidates);
                case "invalid" -> invalid(c, probe, candidates);
                case "selector-valid", "selector-forgiving", "selector-invalid" -> selector(c, probe);
                default -> Verdict.ERROR;
            };
        } catch (RuntimeException e) {
            return Verdict.ERROR;
        }
    }

    private static Verdict computed(Case c, Probe probe) {
        String read = probe.computed(c.property, decl(c.property, c.value));
        List<String> want = c.expected.isEmpty() ? List.of(c.value) : c.expected;
        if (!want.contains(read)) return Verdict.FAIL;
        if (!read.equals(c.value) && !read.equals(probe.computed(c.property, decl(c.property, read)))) return Verdict.FAIL;
        return Verdict.PASS;
    }

    private static Verdict valid(Case c, Probe probe, Set<String> candidates) {
        String v = probe.signature(c.property, decl(c.property, c.value));
        if (probe.empty(c.property, v)) return Verdict.FAIL;
        if (!c.expected.isEmpty() && !c.expected.contains(c.value)) {
            boolean same = false;
            for (String alt : c.expected) same |= v.equals(probe.signature(c.property, decl(c.property, alt)));
            if (!same) return Verdict.FAIL;
        }
        String s = sentinel(c.property, probe, candidates, v);
        if (s == null) return Verdict.UNJUDGED;
        return v.equals(probe.signature(c.property, decl(c.property, s) + "; " + decl(c.property, c.value)))
                ? Verdict.PASS : Verdict.FAIL;
    }

    private static Verdict invalid(Case c, Probe probe, Set<String> candidates) {
        String i = probe.signature(c.property, decl(c.property, c.value));
        String s = sentinel(c.property, probe, candidates, i);
        if (s == null) return Verdict.UNJUDGED;
        String kept = probe.signature(c.property, decl(c.property, s));
        return kept.equals(probe.signature(c.property, decl(c.property, s) + "; " + decl(c.property, c.value)))
                ? Verdict.PASS : Verdict.FAIL;
    }

    private static Verdict selector(Case c, Probe probe) {
        boolean threw = probe.selectorThrows(c.value);
        List<StyleSheet.StyleRule> rules = rules(c.value + "{color:red}");
        if (c.kind.equals("selector-invalid")) return threw && rules.isEmpty() ? Verdict.PASS : Verdict.FAIL;
        if (threw || rules.size() != 1) return Verdict.FAIL;
        String read = rules.getFirst().selector;
        List<String> want = c.expected.isEmpty() ? List.of(c.value) : c.expected;
        if (!want.contains(read)) return Verdict.FAIL;
        List<StyleSheet.StyleRule> again = rules(read + "{color:red}");
        if (again.size() != 1 || !again.getFirst().selector.equals(read)) return Verdict.FAIL;
        boolean supported = rules("@supports selector(" + c.value + ") { a { color: red } }").size() == 1;
        return supported == c.kind.equals("selector-valid") ? Verdict.PASS : Verdict.FAIL;
    }

    private static List<StyleSheet.StyleRule> rules(String css) {
        return CssParser.parse(css, 800, CascadeOrigin.AUTHOR).rules().list();
    }

    /** 算出値が {@code other} と違い、空でない候補の値。 */
    private static String sentinel(String property, Probe probe, Set<String> candidates, String other) {
        for (String s : candidates) {
            if (s.contains(";")) continue;
            String sig = probe.signature(property, decl(property, s));
            if (!probe.empty(property, sig) && !sig.equals(other)) return s;
        }
        return null;
    }

    /** 全件を判定する。文書（{@code computed} は WPT の文書、ほかは {@code #target} だけの文書）ごとに 1 つの面を使い回す。 */
    static Map<Case, Verdict> runAll() throws IOException {
        List<Case> cases = cases();
        Map<String, String> fixtures = fixtures();
        Map<String, Set<String>> sentinels = sentinels(cases);
        Map<String, List<Case>> byDocument = new LinkedHashMap<>();
        for (Case c : cases) {
            String doc = c.kind.equals("computed") && fixtures.containsKey(c.file) ? c.file : "";
            byDocument.computeIfAbsent(doc, k -> new ArrayList<>()).add(c);
        }
        Map<Case, Verdict> out = new LinkedHashMap<>();
        for (var e : byDocument.entrySet()) {
            String html = e.getKey().isEmpty() ? DEFAULT_FIXTURE : fixtures.get(e.getKey());
            Probe probe;
            try {
                probe = new Probe(html);
            } catch (RuntimeException ex) {
                for (Case c : e.getValue()) out.put(c, Verdict.ERROR);
                continue;
            }
            String diag = System.getProperty("wpt.parsing.diag");
            try (probe) {
                for (Case c : e.getValue()) {
                    Verdict v = judge(c, probe, sentinels.getOrDefault(c.property, Set.of()));
                    out.put(c, v);
                    // 調べる用: -Dwpt.parsing.diag=<id の一部> で、落ちた算出値の件の読んだ値を出す
                    if (diag != null && v != Verdict.PASS && c.id.contains(diag)) {
                        System.out.println("WPT-PARSING-DIAG " + v + " " + c.id + " " + c.kind + " " + c.property + ": " + c.value
                                + " 期待 " + c.expected + " 読んだ値 " + probe.computed(c.property, decl(c.property, c.value)));
                    }
                }
            }
        }
        return out;
    }

    @Test
    void passingListDoesNotRegress() throws IOException {
        Map<Case, Verdict> verdicts = runAll();
        TreeSet<String> passing = new TreeSet<>();
        Map<String, int[]> byKind = new TreeMap<>();
        Map<String, int[]> byTier = new TreeMap<>();
        Map<String, int[]> bySpec = new TreeMap<>();
        Map<Verdict, Integer> tally = new TreeMap<>();
        for (var e : verdicts.entrySet()) {
            Case c = e.getKey();
            boolean pass = e.getValue() == Verdict.PASS;
            if (pass) passing.add(c.id);
            tally.merge(e.getValue(), 1, Integer::sum);
            for (int[] t : List.of(byKind.computeIfAbsent(c.kind, k -> new int[2]),
                    byTier.computeIfAbsent("段" + c.tier, k -> new int[2]), bySpec.computeIfAbsent(c.spec(), k -> new int[2]))) {
                t[1]++;
                if (pass) t[0]++;
            }
        }
        System.out.println("WPT-PARSING " + passing.size() + "/" + verdicts.size() + " " + tally + " " + format(byTier)
                + " " + format(byKind));
        System.out.println("WPT-PARSING 仕様ごと（合格/全体）" + format(bySpec));

        if (Boolean.getBoolean("wpt.parsing.update")) {
            List<String> out = new ArrayList<>();
            out.add("# 合格している構文と算出値のテスト（cases.tsv の id。WptParsingRatchetTest が固定。-Dwpt.parsing.update=true で更新）");
            out.addAll(passing);
            Files.write(PASSING, out, StandardCharsets.UTF_8);
            System.out.println("WPT-PARSING 一覧を更新: " + passing.size());
            return;
        }
        TreeSet<String> locked = WptReftestRatchetTest.readList(PASSING);
        assertTrue(locked.size() >= 1, "一覧が空（-Dwpt.parsing.update=true で作る）");
        TreeSet<String> regressed = new TreeSet<>(locked);
        regressed.removeAll(passing);
        TreeSet<String> gained = new TreeSet<>(passing);
        gained.removeAll(locked);
        assertEquals(new TreeSet<String>(), regressed, "合格していた構文・算出値のテストが落ちた（回帰）");
        assertEquals(new TreeSet<String>(), gained, "新しく通ったテストが一覧に無い（-Dwpt.parsing.update=true で一覧を締める）");
    }

    private static String format(Map<String, int[]> m) {
        StringBuilder sb = new StringBuilder();
        for (var e : m.entrySet()) sb.append(' ').append(e.getKey()).append(' ').append(e.getValue()[0]).append('/').append(e.getValue()[1]);
        return sb.toString().strip();
    }

    /** 表を読み違えていないこと（生成物を手で直していない・段の外の仕様が入っていない）。 */
    @Test
    void tableIsTheGeneratedSubsetOfTheTiers() throws IOException {
        List<Case> cases = cases();
        assertTrue(cases.size() > 5_000, "表が小さすぎる: " + cases.size());
        Set<String> kinds = new TreeSet<>();
        for (Case c : cases) {
            kinds.add(c.kind);
            assertTrue(c.tier.equals("1") || c.tier.equals("2"), c.id);
            assertTrue(c.file.startsWith("css/") && c.file.contains("/parsing/") && !c.file.contains("grid-lanes"), c.id);
            assertTrue(!c.property.isEmpty(), c.id);
        }
        assertEquals(Set.of("computed", "invalid", "valid", "selector-valid", "selector-invalid", "selector-forgiving"), kinds);
        Map<String, String> fixtures = fixtures();
        for (String html : fixtures.values()) assertTrue(!html.toLowerCase().contains("<script"), "文書にスクリプトが残っている");
    }

    /** 判定が外から見える違いを拾うこと: 捨てるべき値を後勝ちで受けると棄却のテストは落ち、受理のテストは通る。 */
    @Test
    void judgeSeesDroppedAndAcceptedDeclarations() {
        try (Probe probe = new Probe(DEFAULT_FIXTURE)) {
            Set<String> colors = new LinkedHashSet<>(List.of("red", "rgb(0, 0, 255)"));
            Case ok = new Case("x#0", "1", "css/css-color/parsing/x.html", "valid", "color", "lime", List.of());
            Case eq = new Case("x#1", "1", "css/css-color/parsing/x.html", "valid", "color", "#00FF00", List.of("rgb(0, 255, 0)"));
            Case notEq = new Case("x#2", "1", "css/css-color/parsing/x.html", "valid", "color", "#00FF00", List.of("rgb(0, 0, 255)"));
            Case comp = new Case("x#3", "1", "css/css-color/parsing/x.html", "computed", "color", "#00FF00", List.of("rgb(0, 255, 0)"));
            Case compBad = new Case("x#4", "1", "css/css-color/parsing/x.html", "computed", "color", "#00FF00", List.of("lime"));
            Case unknown = new Case("x#5", "1", "css/css-x/parsing/x.html", "valid", "no-such-property", "1px", List.of());
            assertEquals(Verdict.PASS, judge(ok, probe, colors));
            assertEquals(Verdict.PASS, judge(eq, probe, colors));
            assertEquals(Verdict.FAIL, judge(notEq, probe, colors));
            assertEquals(Verdict.PASS, judge(comp, probe, colors));
            assertEquals(Verdict.FAIL, judge(compBad, probe, colors));
            assertEquals(Verdict.FAIL, judge(unknown, probe, colors));
            // 先に書く値の候補が無い（どの値も同じ算出値）なら、受理も棄却も判定できない
            Case lone = new Case("x#6", "1", "css/css-color/parsing/x.html", "invalid", "color", "red red", List.of());
            assertEquals(Verdict.UNJUDGED, judge(lone, probe, Set.of()));
            assertEquals(Verdict.UNJUDGED, judge(ok, probe, Set.of("lime")));
            // セレクタ: 正準の直列化・読み戻し・@supports・SyntaxError を見る
            String f = "css/selectors/parsing/x.html";
            assertEquals(Verdict.PASS, judge(new Case("s#0", "1", f, "selector-valid", "selector", "div>p", List.of("div > p")), probe, Set.of()));
            assertEquals(Verdict.FAIL, judge(new Case("s#1", "1", f, "selector-valid", "selector", "div>p", List.of()), probe, Set.of()));
            assertEquals(Verdict.PASS, judge(new Case("s#2", "1", f, "selector-invalid", "selector", "div:made-up", List.of()), probe, Set.of()));
            assertEquals(Verdict.FAIL, judge(new Case("s#3", "1", f, "selector-invalid", "selector", "div", List.of()), probe, Set.of()));
            assertEquals(Verdict.PASS, judge(new Case("s#4", "1", f, "selector-forgiving", "selector", ":is(:made-up)", List.of()), probe, Set.of()));
            assertEquals(Verdict.FAIL, judge(new Case("s#5", "1", f, "selector-valid", "selector", ":is(:made-up)", List.of()), probe, Set.of()));
        }
    }
}
