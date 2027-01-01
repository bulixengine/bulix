package io.github.bulixengine.architecture_guards;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 構造のラチェット（ENGINE_REARCHITECTURE_PLAN BX-132）が共有する部品: ソース木の場所、「鍵 | 値 | …」の表の読み書き、更新モード、
 * 行と識別子の走査。:core の番人と MOD の番人（{@code ModHealthRatchetTest}）が共に使う（BX-339 で testFixtures へ移した）。
 *
 * <p>表は {@code core/src/test/resources} の文字列ファイル。{@code #} で始まる行は注釈で、書き直しても残る。
 * {@code ./gradlew :core:test --tests "*RatchetTest" -Dratchet.update=true} で、各表を現在の実測値へ書き直す
 * （差分を目で確かめてからコミットする。上限を上げる書き直しは、理由をコミットの説明に書く）。</p>
 */
public final class RatchetSupport {
    private RatchetSupport() {}

    /**
     * ソースのコードの行数: コメント（{@code //}・{@code /* *}{@code /}・Javadoc）を除いた後に空白でない文字の残る行の数（空行も数えない。
     * 文字列とテキストブロックの中身はコードとして数える）。クラスの行数の上限（神クラスの抑制。{@code ArchitectureHealthTest}）はこの数で見る。
     */
    public static int codeLines(Path file) throws IOException {
        String code = stripCommentsAndStrings(Files.readString(file, StandardCharsets.UTF_8), true);
        int n = 0;
        for (String line : code.split("\\R", -1)) if (!line.isBlank()) n++;
        return n;
    }

    /**
     * ビルドが宣言の表から生成する本体のソース（BX-316。{@code :core:generateCssSources}）。リポジトリには置かないが、本体の一部として
     * 本体のソースと同じ番人に掛ける（テストは {@code compileJava} の後に走るので、生成済み）。
     */
    public static final String GENERATED_CSS_ROOT = "core/build/generated/sources/css/java/main";

    /** 表を現在値で書き直すモード。 */
    public static final boolean UPDATE = Boolean.getBoolean("ratchet.update");

    /** {@code core/src/main/java/io/github/bulixengine}（作業ディレクトリがルートでも {@code core} でもよい）。 */
    public static Path mainRoot() {
        Path p = Path.of("core/src/main/java/io/github/bulixengine");
        return Files.isDirectory(p) ? p : Path.of("src/main/java/io/github/bulixengine");
    }

    /**
     * {@code :core} の本体の型 {@code name} のソース。番人はフォルダーの道でなく型の名前で引く（葉のフォルダーへ移しても番人を直さない。BX-419B）。
     * 無いか、同じ名前の型が 2 つあれば落ちる（番人が何も見ないまま通らない）。
     */
    public static Path source(String name) throws IOException {
        List<Path> found = new ArrayList<>();
        for (Path p : javaFiles(mainRoot())) if (p.getFileName().toString().equals(name + ".java")) found.add(p);
        if (found.size() != 1) throw new AssertionError("番人が見ている型のソースが 1 つに決まらない（一覧を直す）: " + name + " " + found);
        return found.get(0);
    }

    /** {@link #source} の、本体のクラスの内部名（{@code io/github/bulixengine/…}）。 */
    public static String internalName(String name) throws IOException {
        return "io/github/bulixengine/" + rel(mainRoot(), source(name)).replaceAll("\\.java$", "");
    }

    /**
     * モジュール（空ならルート）のビルドの設定の全文: 配布用の枝にも入る {@code build.gradle} と、開発だけの {@code dev.gradle}（BX-251 で分けた）・
     * {@code gradle/<module>-*.gradle}（関心事ごと。BX-419F）。ビルドの設定を文字で読む番人は、どこへ書いても見えるようにこれを読む。
     */
    public static String buildScript(Path root, String module) throws IOException {
        Path dir = root.resolve(module);
        List<Path> files = new ArrayList<>(List.of(dir.resolve("build.gradle"), dir.resolve("dev.gradle")));
        try (Stream<Path> in = Files.list(root.resolve("gradle"))) {
            in.filter(f -> f.getFileName().toString().matches(module + "-[a-z-]+\\.gradle")).sorted().forEach(files::add);
        }
        StringBuilder all = new StringBuilder();
        for (Path f : files) if (Files.exists(f)) all.append(Files.readString(f, StandardCharsets.UTF_8)).append('\n');
        return all.toString();
    }

    /** 表のファイルの場所（{@code core/src/test/resources/<name>}）。 */
    public static Path table(String name) {
        Path p = Path.of("core/src/test/resources", name);
        return Files.isDirectory(Path.of("core/src/test/resources")) ? p : Path.of("src/test/resources", name);
    }

    /** {@code root} の下の {@code .java} を、{@code root} からの相対パス（区切りは {@code /}）の順で返す。 */
    public static List<Path> javaFiles(Path root) throws IOException {
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
    }

    /**
     * 生成物（先頭の注釈に「生成物」と「手で直さない」を書いたファイル。{@code scripts/Gen*.java} が作る）か。BX-314（決定 CY）: 生成物は
     * 600 行の上限から外す（1,000 行超は数える）。
     */
    public static boolean isGenerated(Path file) throws IOException {
        String head;
        try (java.io.Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            char[] buf = new char[2000];
            int n = r.read(buf);
            head = n <= 0 ? "" : new String(buf, 0, n);
        }
        return head.contains("生成物") && head.contains("手で直さない");
    }

    public static String rel(Path root, Path p) {
        return root.relativize(p).toString().replace('\\', '/');
    }

    /** 表を読む: 鍵 → 残りの欄（前後の空白は除く）。欄の数が {@code columns} でない行は失敗。 */
    public static Map<String, String[]> read(Path file, int columns) throws IOException {
        Map<String, String[]> out = new LinkedHashMap<>();
        if (!Files.exists(file)) return out;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] f = line.split("\\|", columns);
            if (f.length != columns) throw new IllegalStateException(file + ": 「" + columns + " 欄」でない行: " + line);
            String[] rest = new String[columns - 1];
            for (int i = 1; i < columns; i++) rest[i - 1] = f[i].trim();
            if (out.put(f[0].trim(), rest) != null) throw new IllegalStateException(file + ": 鍵が重複: " + f[0].trim());
        }
        return out;
    }

    /** 表を書き直す。既存の先頭の注釈（{@code #} の行）は残し、行は渡した順で書く。 */
    public static void write(Path file, String defaultHeader, List<String> rows) throws IOException {
        List<String> header = new ArrayList<>();
        if (Files.exists(file)) {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.startsWith("#")) header.add(line);
                else if (!line.isBlank()) break;
            }
        }
        if (header.isEmpty()) header.addAll(List.of(defaultHeader.split("\n")));
        StringBuilder sb = new StringBuilder();
        for (String h : header) sb.append(h).append('\n');
        for (String r : rows) sb.append(r).append('\n');
        Files.createDirectories(file.getParent());
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
    }

    /** 文字列リテラルとコメントを空白に置き換えた本文（行の位置は保つ）。検査器が注釈や文字列の中を拾わないように。 */
    public static String stripCommentsAndStrings(String src, boolean keepStrings) {
        StringBuilder out = new StringBuilder(src.length());
        int n = src.length();
        for (int i = 0; i < n; ) {
            char c = src.charAt(i);
            if (c == '/' && i + 1 < n && src.charAt(i + 1) == '/') {
                while (i < n && src.charAt(i) != '\n') { out.append(' '); i++; }
            } else if (c == '/' && i + 1 < n && src.charAt(i + 1) == '*') {
                out.append("  ");
                i += 2;
                while (i < n && !(src.charAt(i) == '*' && i + 1 < n && src.charAt(i + 1) == '/')) { out.append(src.charAt(i) == '\n' ? '\n' : ' '); i++; }
                if (i < n) { out.append("  "); i += 2; }
            } else if (c == '"' && i + 2 < n && src.charAt(i + 1) == '"' && src.charAt(i + 2) == '"') {
                // テキストブロック
                out.append("\"\"\"");
                i += 3;
                while (i < n && !(src.startsWith("\"\"\"", i))) { char d = src.charAt(i); out.append(keepStrings || d == '\n' ? d : ' '); i++; }
                if (i < n) { out.append("\"\"\""); i += 3; }
            } else if (c == '"' || c == '\'') {
                out.append(c);
                i++;
                while (i < n && src.charAt(i) != c && src.charAt(i) != '\n') {
                    if (src.charAt(i) == '\\' && i + 1 < n) { out.append(keepStrings ? src.substring(i, i + 2) : "  "); i += 2; continue; }
                    out.append(keepStrings ? src.charAt(i) : ' ');
                    i++;
                }
                if (i < n && src.charAt(i) == c) { out.append(c); i++; }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** {@code path}（ディレクトリなら配下の .java 全て、ファイルならそれ 1 つ）のコメントでない行のうち {@code p} に当たる行（{@code 相対パス:行: 本文}）。 */
    public static List<String> codeLineHits(Path path, Pattern p) throws IOException {
        List<String> bad = new ArrayList<>();
        if (!Files.exists(path)) return bad;
        Path base = Files.isDirectory(path) ? path : path.getParent();
        try (Stream<Path> files = Files.walk(path)) {
            for (Path f : files.filter(x -> x.toString().endsWith(".java")).sorted().toList()) {
                List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i).trim();
                    if (line.startsWith("*") || line.startsWith("//") || line.startsWith("/*")) continue;
                    if (p.matcher(line).find()) bad.add(base.relativize(f) + ":" + (i + 1) + ": " + line);
                }
            }
        }
        return bad;
    }

    /** {@code base} の下の .java のうち、{@code names} のどれかが識別子として現れるもの（注釈と文字列は数えない。{@code 相対パス: 名前}）。 */
    public static List<String> typeNameHits(Path base, List<String> names) throws IOException {
        Pattern p = Pattern.compile("\\b(" + String.join("|", names) + ")\\b");
        List<String> bad = new ArrayList<>();
        if (!Files.isDirectory(base)) return bad;
        for (Path f : javaFiles(base)) {
            Matcher m = p.matcher(stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false));
            if (m.find()) bad.add(base.relativize(f).toString().replace('\\', '/') + ": " + m.group(1));
        }
        return bad;
    }

    private static final Pattern ABSTRACT_CLASS = Pattern.compile("\\babstract\\s+(?:static\\s+)?(?:sealed\\s+|non-sealed\\s+)?class\\s+(\\w+)");
    private static final Pattern EXTENDS_TYPE = Pattern.compile("\\bextends\\s+((?:\\w+\\.)*\\w+)");
    private static final Pattern ANONYMOUS_SUBCLASS = Pattern.compile("\\bnew\\s+(\\w+)\\s*(?:<[^>]*>)?\\s*\\([^;{]*?\\)\\s*\\{");

    /** 抽象の上位クラスのうち、継ぐ型（名前のある子と匿名の子）がちょうど 1 つのもの（{@code 型名 ← 子}）。源は注釈と文字列を除いた本文。 */
    public static List<String> singleChildSuperclasses(Map<String, String> codeByFile) {
        Map<String, String> abstracts = new TreeMap<>();
        for (var e : codeByFile.entrySet()) {
            Matcher m = ABSTRACT_CLASS.matcher(e.getValue());
            while (m.find()) abstracts.put(m.group(1), e.getKey());
        }
        Map<String, List<String>> children = new TreeMap<>();
        for (var e : codeByFile.entrySet()) {
            String file = e.getKey().substring(e.getKey().lastIndexOf('/') + 1);
            for (Pattern p : List.of(EXTENDS_TYPE, ANONYMOUS_SUBCLASS)) {
                Matcher m = p.matcher(e.getValue());
                while (m.find()) {
                    String name = m.group(1).substring(m.group(1).lastIndexOf('.') + 1);
                    if (abstracts.containsKey(name)) children.computeIfAbsent(name, k -> new ArrayList<>()).add(file);
                }
            }
        }
        List<String> out = new ArrayList<>();
        for (var e : children.entrySet()) if (e.getValue().size() == 1) out.add(e.getKey() + " ← " + e.getValue().get(0));
        return out;
    }

    /** 合成のソースを置く使い捨てのディレクトリを作り、{@code body} の後で消す。 */
    public static void withTempSources(Map<String, String> files, IoConsumer<Path> body) throws IOException {
        Path dir = Files.createTempDirectory("ratchet");
        try {
            for (var e : files.entrySet()) {
                Path f = dir.resolve(e.getKey());
                Files.createDirectories(f.getParent());
                Files.writeString(f, e.getValue(), StandardCharsets.UTF_8);
            }
            body.accept(dir);
        } finally {
            try (Stream<Path> w = Files.walk(dir)) {
                w.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    @FunctionalInterface
    public interface IoConsumer<T> {
        void accept(T t) throws IOException;
    }
}
