import java.io.IOException;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 2.0.0-rc.12 までの公開のパッケージ（{@code web}・{@code host} ほか）を使うコードを、BX-421 の {@code api}・{@code spi} の名前へ書き換える。
 * 型の対応は隣の {@code moved-types.tsv}。
 *
 * <pre>
 * java scripts/release/renamed-packages/RewriteImports.java --dry-run D:/my-app/src   # 変わるファイルの一覧だけ
 * java scripts/release/renamed-packages/RewriteImports.java D:/my-app/src
 * </pre>
 *
 * <p>直すのは import（{@code static} を含む）・完全な名前（区切りは {@code .} と {@code /}）・{@code META-INF/services} のファイルの名前。{@code import …web.*;} は、
 * そのファイルで使う型の置き場へ分ける。何度掛けても結果は同じ。文字列に書いたパッケージの名前だけの所は直せないので、終わりに一覧を出す。</p>
 */
public class RewriteImports {
    private static final String ROOT = "io.github.bulixengine.";
    private static final Set<String> TEXT = Set.of("java", "kt", "groovy", "gradle", "kts", "json", "toml", "properties", "md", "txt", "html");
    /** これ以上の型を 1 つのパッケージから使うときは {@code *} で読む。 */
    private static final int STAR_FROM = 4;

    private final Map<String, String> moved = new TreeMap<>();
    /** 前のパッケージ → 型の単純名 → 今の完全な名前（入れ子は除く）。 */
    private final Map<String, Map<String, String>> byPackage = new HashMap<>();
    private final Pattern name;
    private final Pattern star;
    private final List<String> packages;
    /** {@code io.github.bulixengine.web.@Nullable DOMRect} の形。 */
    private final Pattern annotated;
    /** 書き換えた後に残った、前のパッケージの名前（文字列で持つ接頭辞など）。 */
    private final Pattern left;

    RewriteImports(Path table) throws IOException {
        for (String line : Files.readAllLines(table, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] c = line.split("\t");
            moved.put(c[0], c[1]);
            int dot = c[0].lastIndexOf('.');
            if (Character.isLowerCase(c[0].charAt(c[0].lastIndexOf('.', dot - 1) + 1))) {
                byPackage.computeIfAbsent(c[0].substring(0, dot), k -> new TreeMap<>()).put(c[0].substring(dot + 1), c[1]);
            }
        }
        List<String> keys = new ArrayList<>(moved.keySet());
        keys.sort(Comparator.comparingInt(String::length).reversed()); // 入れ子の型を外側より先に読む
        String sep = "[./]";
        StringBuilder any = new StringBuilder();
        for (String k : keys) any.append(any.isEmpty() ? "" : "|").append(k.replace(".", sep));
        name = Pattern.compile("(?<![\\w$])(io" + sep + "github" + sep + "bulixengine)(" + sep + ")(" + any + ")(?![\\w])");
        packages = new ArrayList<>(byPackage.keySet());
        packages.sort(Comparator.comparingInt(String::length).reversed());
        String old = String.join("|", packages).replace(".", "[./]");
        annotated = Pattern.compile("(?<![\\w$])io\\.github\\.bulixengine\\.(" + String.join("|", packages).replace(".", "\\.") + ")\\.((?:@[\\w.]+\\s+)+)([A-Z]\\w*)");
        left = Pattern.compile("io[./]github[./]bulixengine[./](?:" + old + ")(?![\\w])");
        star = Pattern.compile("(?m)^import io\\.github\\.bulixengine\\.(" + String.join("|", packages).replace(".", "\\.") + ")\\.\\*;[^\\n]*\\n");
    }

    /** 1 つのファイルの中身を直す。{@code neighbours} は同じフォルダーの型の単純名（そちらが優先されるので import しない）。 */
    String rewrite(String source, boolean java, Set<String> neighbours) {
        String s = names(source);
        if (!java) return s;
        boolean crlf = s.contains("\r\n");
        s = s.replace("\r\n", "\n");
        Set<String> stars = new TreeSet<>();
        Matcher m = star.matcher(s);
        int at = -1;
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            if (at < 0) at = m.start();
            stars.add(m.group(1));
            m.appendReplacement(out, "");
        }
        m.appendTail(out);
        s = out.toString();
        Set<String> imports = new TreeSet<>();
        if (!stars.isEmpty()) {
            String body = s.replaceAll("(?m)^(import|package) [^\\n]*\\n", "");
            Set<String> words = new HashSet<>();
            for (Matcher w = Pattern.compile("(?<![\\w$.])[A-Z]\\w*").matcher(body); w.find(); ) words.add(w.group());
            Map<String, Set<String>> used = new TreeMap<>();
            for (String p : stars) {
                for (var e : byPackage.get(p).entrySet()) {
                    if (!words.contains(e.getKey()) || neighbours.contains(e.getKey()) || imported(s, e.getKey())) continue;
                    used.computeIfAbsent(e.getValue().substring(0, e.getValue().lastIndexOf('.')), k -> new TreeSet<>()).add(e.getValue());
                }
            }
            used.forEach((p, types) -> {
                if (types.size() >= STAR_FROM) imports.add(p + ".*");
                else imports.addAll(types);
            });
        }
        // 入れ子だった型は、外側の名前つきの参照（WindowEvents.Region）と、外側の型を継いだ中の裸の参照（Region）を、単純名に替えて import する
        for (var e : moved.entrySet()) {
            String[] parts = e.getKey().split("\\.");
            String outer = parts[parts.length - 2];
            if (Character.isLowerCase(outer.charAt(0))) continue;
            String simple = e.getValue().substring(e.getValue().lastIndexOf('.') + 1);
            String nested = parts[parts.length - 1];
            String t = s.replaceAll("(?<![\\w$.])" + outer + "\\." + nested + "\\b", simple);
            boolean own = imported(t, nested) || neighbours.contains(nested) || Pattern.compile("\\b(class|interface|enum|record) " + nested + "\\b").matcher(t).find();
            if (!own && Pattern.compile("\\b" + outer + "\\b").matcher(t).find()) {
                t = t.replaceAll("(?<![\\w$.#])" + nested + "(?=\\s+\\w+\\s*[(=;,)]|\\.[A-Z_]+\\b)", simple);
            }
            if (!t.equals(s) && !imported(t, simple)) imports.add(e.getValue());
            s = t;
        }
        if (!imports.isEmpty()) {
            StringBuilder lines = new StringBuilder();
            for (String i : imports) if (!s.contains("import " + ROOT + i + ";")) lines.append("import ").append(ROOT).append(i).append(";\n");
            if (at < 0) {
                Matcher first = Pattern.compile("(?m)^import ").matcher(s);
                if (first.find()) at = first.start();
                else {
                    at = s.indexOf('\n', s.indexOf("package ")) + 1;
                    lines.insert(0, "\n");
                }
            }
            s = s.substring(0, at) + lines + s.substring(at);
        }
        if (s.equals(source.replace("\r\n", "\n"))) return source; // 古い名前の無いファイルは、import の並びも触らない
        s = sortImports(s);
        return crlf ? s.replace("\n", "\r\n") : s;
    }

    private String names(String s) {
        Matcher m = name.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String to = moved.get(m.group(3).replace('/', '.'));
            m.appendReplacement(out, Matcher.quoteReplacement(m.group(1) + m.group(2) + to.replace(".", m.group(2))));
        }
        s = m.appendTail(out).toString();
        m = annotated.matcher(s);
        out = new StringBuilder();
        while (m.find()) {
            String to = byPackage.get(m.group(1)).get(m.group(3));
            if (to != null) m.appendReplacement(out, Matcher.quoteReplacement(ROOT + to.substring(0, to.lastIndexOf('.') + 1) + m.group(2) + m.group(3)));
        }
        return m.appendTail(out).toString();
    }

    private static boolean imported(String s, String simple) {
        return Pattern.compile("(?m)^import (?!static )[\\w.]+\\." + simple + ";").matcher(s).find();
    }

    /** エンジンの型を読む import の続きだけを名前の順に並べ、重なりを除く。 */
    private static String sortImports(String s) {
        Matcher m = Pattern.compile("(?m)(?:^import io\\.github\\.bulixengine\\.[\\w.*]+;\\n)+").matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            List<String> lines = new ArrayList<>(new TreeSet<>(Arrays.asList(m.group().split("\n"))));
            lines.sort(Comparator.comparing(l -> l.replace(";", "")));
            m.appendReplacement(out, Matcher.quoteReplacement(String.join("\n", lines) + "\n"));
        }
        return m.appendTail(out).toString();
    }

    public static void main(String[] args) throws IOException {
        List<String> a = new ArrayList<>(List.of(args));
        boolean dry = a.remove("--dry-run");
        if (a.isEmpty()) {
            System.err.println("使い方: java RewriteImports.java [--dry-run] <ソースのフォルダー>...");
            System.exit(2);
        }
        Path self = Path.of(System.getProperty("jdk.launcher.sourcefile", "scripts/release/renamed-packages/RewriteImports.java"));
        RewriteImports r = new RewriteImports(self.resolveSibling("moved-types.tsv"));
        int changed = 0;
        List<String> byHand = new ArrayList<>();
        for (String root : a) {
            List<Path> files;
            try (Stream<Path> w = Files.walk(Path.of(root))) {
                files = w.filter(Files::isRegularFile).filter(p -> !p.toString().replace('\\', '/').matches(".*/(build|\\.gradle|\\.git|node_modules)/.*")).sorted().toList();
            }
            Map<Path, Set<String>> types = new HashMap<>();
            for (Path f : files) {
                String n = f.getFileName().toString();
                if (n.endsWith(".java")) types.computeIfAbsent(f.getParent(), k -> new HashSet<>()).add(n.substring(0, n.length() - 5));
            }
            for (Path f : files) {
                String n = f.getFileName().toString();
                boolean service = f.toString().replace('\\', '/').contains("META-INF/services/");
                if (!service && !TEXT.contains(n.substring(n.lastIndexOf('.') + 1))) continue;
                String old;
                try {
                    old = Files.readString(f);
                } catch (MalformedInputException e) {
                    continue; // UTF-8 でないファイルには触らない
                }
                String now = r.rewrite(old, n.endsWith(".java"), types.getOrDefault(f.getParent(), Collections.emptySet()));
                Path to = service ? f.resolveSibling(r.names(n)) : f;
                int line = 0;
                for (String l : now.split("\n")) {
                    line++;
                    if (r.left.matcher(l).find()) byHand.add(f + ":" + line + ": " + l.strip());
                }
                if (now.equals(old) && to.equals(f)) continue;
                changed++;
                System.out.println((to.equals(f) ? "" : f.getFileName() + " → ") + to);
                if (dry) continue;
                if (!to.equals(f)) Files.move(f, to);
                if (!now.equals(old)) Files.writeString(to, now);
            }
        }
        System.out.println((dry ? "変わるファイル " : "書き換えたファイル ") + changed);
        if (!byHand.isEmpty()) {
            System.out.println("手で直す所 " + byHand.size() + "（パッケージの名前だけを書いた所。1 つの前のパッケージが、今は幾つかの棚に分かれている）");
            byHand.forEach(l -> System.out.println("  " + l));
        }
    }
}
