import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 機能拡張の P7c: WPT の {@code css/<仕様>/parsing/*.html} から、引数がどれも文字列の字面の
 * {@code test_valid_value}・{@code test_invalid_value}・{@code test_computed_value} の呼び出しを表に抜き出す（JS なし）。
 *
 * <p>実行（リポジトリ直下から）:</p>
 * <pre>
 *   git init &lt;wpt&gt; &amp;&amp; git -C &lt;wpt&gt; remote add origin https://github.com/web-platform-tests/wpt.git
 *   git -C &lt;wpt&gt; fetch --depth 1 --filter=blob:none origin a6f29b0bedaf3f1edba7b6739127fe8e713bfcb3   # manifest.json の pinnedRevision
 *   git -C &lt;wpt&gt; sparse-checkout set --no-cone '/css/*&#47;parsing/' &amp;&amp; git -C &lt;wpt&gt; checkout FETCH_HEAD
 *   java scripts/ExtractWptParsing.java &lt;wpt&gt; core/src/test/resources/wpt/parsing
 * </pre>
 *
 * <p>生成物（手で直さない。{@code WptParsingRatchetTest} が読む）:</p>
 * <ul>
 *   <li>{@code cases.tsv}: 1 行 1 件。{@code 段 \t ファイル \t 種類 \t プロパティ \t 値 [\t 期待値 ...]}。種類は
 *   {@code valid}（期待値は直列化の候補）・{@code invalid}・{@code computed}（期待値は算出値の候補。無ければ値そのもの）</li>
 *   <li>{@code fixtures.tsv}: {@code computed} を持つファイルの、スクリプトを除いた文書（{@code ファイル \t HTML}）</li>
 * </ul>
 * 文字列のタブ・改行・逆斜線は {@code \t}・{@code \n}・{@code \\} に書く。段は機能拡張の計画書の P7b の段 1・段 2 で、
 * どちらにも無い仕様（印刷・アニメーションほか）と grid-lanes（2026-11-18 決定）・サーバの置換を要る {@code .sub.html} は採らない。
 * 引数に変数・式・オプションの object がある呼び出しは採らない（数は標準出力に出す）。
 * WPT のライセンスは BSD 3-Clause（https://github.com/web-platform-tests/wpt/blob/master/LICENSE.md）。
 */
public final class ExtractWptParsing {
    private ExtractWptParsing() {}

    /** 段 1: UI の中核（P7b）。CSS 2.1 の箱は css-box、flexbox と grid の整列は css-align に入っている。 */
    static final List<String> TIER1 = List.of("css-box", "css-display", "css-flexbox", "css-grid", "css-align", "css-sizing",
            "css-position", "css-overflow", "css-backgrounds", "css-color", "css-values", "css-cascade", "selectors",
            "css-variables", "css-text", "css-fonts", "css-inline", "css-transforms", "css-writing-modes", "css-conditional",
            "css-images", "css-masking", "filter-effects", "compositing", "css-pseudo", "css-lists", "css-tables", "css-ui");
    /** 段 2（P7b）。 */
    static final List<String> TIER2 = List.of("css-multicol", "css-ruby", "css-text-decor", "css-anchor-position",
            "css-scroll-snap", "css-logical", "css-contain", "css-nesting", "css-scrollbars", "css-shapes");

    private static final Pattern SCRIPT = Pattern.compile("(?is)<script\\b[^>]*>(.*?)</script\\s*>");
    private static final Map<String, int[]> ARITY = Map.of(
            "test_valid_value", new int[]{2, 3},
            "test_invalid_value", new int[]{2, 2},
            "test_computed_value", new int[]{2, 4});

    public static void main(String[] args) throws IOException {
        Path wpt = Path.of(args[0]);
        Path out = Path.of(args[1]);
        Files.createDirectories(out);
        List<String> cases = new ArrayList<>();
        List<String> fixtures = new ArrayList<>();
        Map<String, int[]> tally = new TreeMap<>(); // 仕様 → {採った, 採らなかった}
        for (String spec : concat(TIER1, TIER2)) {
            String tier = TIER1.contains(spec) ? "1" : "2";
            Path dir = wpt.resolve("css").resolve(spec).resolve("parsing");
            if (!Files.isDirectory(dir)) continue;
            List<Path> files;
            try (Stream<Path> s = Files.walk(dir)) {
                files = s.filter(p -> p.toString().endsWith(".html")).sorted().toList();
            }
            for (Path f : files) {
                String rel = wpt.relativize(f).toString().replace('\\', '/');
                if (rel.contains(".sub.") || rel.contains("grid-lanes")) continue;
                String html = Files.readString(f, StandardCharsets.UTF_8);
                int[] t = tally.computeIfAbsent(spec, k -> new int[2]);
                boolean computed = false;
                Matcher m = SCRIPT.matcher(html);
                while (m.find()) {
                    for (Call c : calls(m.group(1))) {
                        if (c.args == null) {
                            t[1]++;
                            continue;
                        }
                        String kind = c.name.substring("test_".length(), c.name.length() - "_value".length());
                        List<String> row = new ArrayList<>(List.of(tier, rel, kind, c.args.get(0).get(0), c.args.get(1).get(0)));
                        if (c.args.size() >= 3) row.addAll(c.args.get(2));
                        cases.add(String.join("\t", row.stream().map(ExtractWptParsing::escape).toList()));
                        t[0]++;
                        computed |= kind.equals("computed");
                    }
                }
                if (computed) fixtures.add(escape(rel) + "\t" + escape(SCRIPT.matcher(html).replaceAll("").strip()));
            }
        }
        String head = "# 生成物（scripts/ExtractWptParsing.java。手で直さない）。WPT a6f29b0bedaf3f1edba7b6739127fe8e713bfcb3";
        Files.write(out.resolve("cases.tsv"), concat(List.of(head, "# 段\tファイル\t種類\tプロパティ\t値\t期待値..."), cases),
                StandardCharsets.UTF_8);
        Files.write(out.resolve("fixtures.tsv"), concat(List.of(head, "# ファイル\tスクリプトを除いた文書"), fixtures),
                StandardCharsets.UTF_8);
        int taken = 0, skipped = 0;
        for (var e : tally.entrySet()) {
            System.out.println(e.getKey() + " " + e.getValue()[0] + " (採らない " + e.getValue()[1] + ")");
            taken += e.getValue()[0];
            skipped += e.getValue()[1];
        }
        System.out.println("計 " + taken + " 件（採らない " + skipped + " 件）・文書 " + fixtures.size());
    }

    private static <T> List<T> concat(List<T> a, List<T> b) {
        List<T> r = new ArrayList<>(a);
        r.addAll(b);
        return r;
    }

    static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\r", "").replace("\n", "\\n");
    }

    /** 呼び出し 1 つ。{@code args} は引数ごとの文字列の候補（配列なら複数）。字面でない引数があれば {@code null}。 */
    record Call(String name, List<List<String>> args) {}

    /** スクリプトの中の対象の呼び出しを、文字列と注釈を飛ばしながら拾う。 */
    static List<Call> calls(String js) {
        List<Call> out = new ArrayList<>();
        int i = 0, n = js.length();
        while (i < n) {
            char c = js.charAt(i);
            if (c == '/' && i + 1 < n && js.charAt(i + 1) == '/') {
                i = js.indexOf('\n', i);
                if (i < 0) break;
            } else if (c == '/' && i + 1 < n && js.charAt(i + 1) == '*') {
                i = js.indexOf("*/", i + 2);
                if (i < 0) break;
                i += 2;
            } else if (c == '"' || c == '\'' || c == '`') {
                i = skipString(js, i);
            } else if (Character.isJavaIdentifierStart(c)) {
                int s = i;
                while (i < n && Character.isJavaIdentifierPart(js.charAt(i))) i++;
                String id = js.substring(s, i);
                int[] arity = ARITY.get(id);
                if (arity == null || (s > 0 && (js.charAt(s - 1) == '.' || Character.isJavaIdentifierPart(js.charAt(s - 1))))) continue;
                if (js.substring(Math.max(0, s - 9), s).contains("function")) continue; // 定義そのもの
                int p = skipSpace(js, i);
                if (p >= n || js.charAt(p) != '(') continue;
                int[] end = new int[1];
                List<List<String>> args = args(js, p + 1, end);
                i = end[0];
                if (args != null && (args.size() < arity[0] || args.size() > arity[1])) args = null;
                // 段の名前の後ろの引数（computed の 4 つ目は見出しの足し）は判定に使わない
                if (args != null && id.equals("test_computed_value") && args.size() == 4) args = args.subList(0, 3);
                if (args != null && (args.get(0).size() != 1 || args.get(1).size() != 1)) args = null;
                out.add(new Call(id, args));
                continue;
            }
            i++;
        }
        return out;
    }

    /** 引数の列を読む。字面でない引数があれば {@code null}（閉じ括弧の後ろは {@code end[0]}）。 */
    private static List<List<String>> args(String js, int i, int[] end) {
        List<List<String>> out = new ArrayList<>();
        boolean literal = true;
        int n = js.length();
        while (true) {
            i = skipSpaceAndComments(js, i);
            if (i >= n) {
                end[0] = n;
                return null;
            }
            char c = js.charAt(i);
            if (c == ')') {
                end[0] = i + 1;
                return literal ? out : null;
            }
            List<String> v = new ArrayList<>();
            int next = value(js, i, v);
            if (next < 0) {
                literal = false;
                next = skipExpression(js, i);
            } else {
                out.add(v);
            }
            i = skipSpaceAndComments(js, next);
            if (i < n && js.charAt(i) == ',') i++;
        }
    }

    /** 文字列の字面か、文字列の字面だけの配列を読む。それ以外は -1。 */
    private static int value(String js, int i, List<String> into) {
        char c = js.charAt(i);
        if (c == '"' || c == '\'' || (c == '`')) {
            StringBuilder sb = new StringBuilder();
            int e = readString(js, i, sb);
            if (e < 0) return -1;
            into.add(sb.toString());
            return e;
        }
        if (c == '[') {
            int p = i + 1;
            while (true) {
                p = skipSpaceAndComments(js, p);
                if (p >= js.length()) return -1;
                if (js.charAt(p) == ']') return into.isEmpty() ? -1 : p + 1;
                char q = js.charAt(p);
                if (q != '"' && q != '\'' && q != '`') return -1;
                StringBuilder sb = new StringBuilder();
                p = readString(js, p, sb);
                if (p < 0) return -1;
                into.add(sb.toString());
                p = skipSpaceAndComments(js, p);
                if (p < js.length() && js.charAt(p) == ',') p++;
            }
        }
        return -1;
    }

    /** JS の文字列の字面を解く。置換（{@code ${}}）を含むテンプレートは -1。 */
    private static int readString(String js, int i, StringBuilder sb) {
        char q = js.charAt(i);
        int p = i + 1, n = js.length();
        while (p < n) {
            char c = js.charAt(p);
            if (c == q) return p + 1;
            if (q == '`' && c == '$' && p + 1 < n && js.charAt(p + 1) == '{') return -1;
            if (c == '\\' && p + 1 < n) {
                char e = js.charAt(p + 1);
                switch (e) {
                    case 'n' -> sb.append('\n');
                    case 't' -> sb.append('\t');
                    case 'r' -> sb.append('\r');
                    case '0' -> sb.append('\0');
                    case 'u' -> {
                        if (p + 2 < n && js.charAt(p + 2) == '{') {
                            int close = js.indexOf('}', p + 3);
                            sb.appendCodePoint(Integer.parseInt(js.substring(p + 3, close), 16));
                            p = close + 1;
                            continue;
                        }
                        sb.append((char) Integer.parseInt(js.substring(p + 2, p + 6), 16));
                        p += 6;
                        continue;
                    }
                    case 'x' -> {
                        sb.append((char) Integer.parseInt(js.substring(p + 2, p + 4), 16));
                        p += 4;
                        continue;
                    }
                    case '\n' -> { } // 行の継続
                    default -> sb.append(e);
                }
                p += 2;
                continue;
            }
            sb.append(c);
            p++;
        }
        return -1;
    }

    private static int skipString(String js, int i) {
        char q = js.charAt(i);
        int p = i + 1;
        while (p < js.length()) {
            char c = js.charAt(p);
            if (c == '\\') p += 2;
            else if (c == q) return p + 1;
            else p++;
        }
        return js.length();
    }

    /** 字面でない引数を、括弧の深さを数えて次の {@code ,} か閉じ括弧の手前まで飛ばす。 */
    private static int skipExpression(String js, int i) {
        int depth = 0, n = js.length();
        while (i < n) {
            char c = js.charAt(i);
            if (c == '"' || c == '\'' || c == '`') {
                i = skipString(js, i);
                continue;
            }
            if (c == '(' || c == '[' || c == '{') depth++;
            else if (c == ')' || c == ']' || c == '}') {
                if (depth == 0) return i;
                depth--;
            } else if (c == ',' && depth == 0) return i;
            i++;
        }
        return n;
    }

    private static int skipSpace(String js, int i) {
        while (i < js.length() && Character.isWhitespace(js.charAt(i))) i++;
        return i;
    }

    private static int skipSpaceAndComments(String js, int i) {
        int n = js.length();
        while (i < n) {
            i = skipSpace(js, i);
            if (i + 1 < n && js.charAt(i) == '/' && js.charAt(i + 1) == '/') {
                int e = js.indexOf('\n', i);
                i = e < 0 ? n : e;
            } else if (i + 1 < n && js.charAt(i) == '/' && js.charAt(i + 1) == '*') {
                int e = js.indexOf("*/", i + 2);
                i = e < 0 ? n : e + 2;
            } else {
                return i;
            }
        }
        return i;
    }
}
