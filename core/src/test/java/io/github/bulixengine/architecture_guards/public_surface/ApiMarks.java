package io.github.bulixengine.architecture_guards.public_surface;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 公開の型の宣言に付けた {@code @ApiStatus} の印をソースから読む（BX-367C）。JetBrains の注釈は保持がクラスファイルまでで、実行時の
 * リフレクションでは見えないので、番人（{@link ApiSignatureTest}・{@link ApiImplementersTest}）はソースの宣言の前の注釈を読む。
 *
 * <p>コメントと文字列を空にしてから、{@code class}・{@code interface}・{@code record}・{@code enum} の宣言と直前の注釈・修飾子の並びを
 * 拾い、波括弧の深さで入れ子の型の名前（{@code Outer$Inner}）を決める。</p>
 */
final class ApiMarks {
    private ApiMarks() {}

    /** 1 つの型の宣言に付いた印。 */
    record Marks(boolean nonExtendable, boolean experimental, boolean internal, String availableSince) {
        static final Marks NONE = new Marks(false, false, false, null);
    }

    private static final Pattern DECLARATION = Pattern.compile(
            "((?:@[\\w.]+(?:\\s*\\((?:[^()]|\\([^()]*\\))*\\))?\\s*|\\b(?:public|protected|private|static|abstract|sealed|non-sealed|final|strictfp)\\s+)*)"
                    + "(?<![.\\w])(@interface|interface|class|record|enum)\\s+([A-Za-z_]\\w*)");
    private static final Pattern SINCE = Pattern.compile("@ApiStatus\\.AvailableSince\\(\\s*\"([^\"]*)\"\\s*\\)");

    /** 公開のパッケージのソース（手書きと生成物）の全ての型の印。鍵は完全名（入れ子は {@code $}）。 */
    static Map<String, Marks> all() throws IOException {
        Map<String, Marks> out = new TreeMap<>();
        for (Path root : List.of(ApiSignatureTest.SOURCE_ROOT, ApiSignatureTest.GENERATED_ROOT)) {
            for (Path dir : PublicFaces.existingPackageDirs(root)) {
                try (Stream<Path> files = Files.walk(dir)) {
                    for (Path p : files.filter(f -> f.toString().endsWith(".java")).sorted().toList()) {
                        String rel = root.relativize(p.getParent()).toString().replace('\\', '/').replace('/', '.');
                        out.putAll(of(rel, Files.readString(p, StandardCharsets.UTF_8)));
                    }
                }
            }
        }
        return out;
    }

    /** 公開のパッケージのソースに書いた {@code @ApiStatus.AvailableSince} の値（型とメンバー）。鍵は型の完全名か「型 メンバー」の位置。 */
    static Map<String, String> sinceValues() throws IOException {
        Map<String, String> out = new TreeMap<>();
        for (Path root : List.of(ApiSignatureTest.SOURCE_ROOT, ApiSignatureTest.GENERATED_ROOT)) {
            for (Path dir : PublicFaces.existingPackageDirs(root)) {
                try (Stream<Path> files = Files.walk(dir)) {
                    for (Path p : files.filter(f -> f.toString().endsWith(".java")).sorted().toList()) {
                        String text = blank(Files.readString(p, StandardCharsets.UTF_8));
                        Matcher m = SINCE.matcher(text);
                        while (m.find()) out.put(root.relativize(p).toString().replace('\\', '/') + ":" + line(text, m.start()), m.group(1));
                    }
                }
            }
        }
        return out;
    }

    /** {@code pkg} のソース {@code source} の型の印（試験から直に使う）。 */
    static Map<String, Marks> of(String pkg, String source) {
        String text = blank(source);
        Map<String, Marks> out = new TreeMap<>();
        Deque<Object[]> open = new ArrayDeque<>(); // {完全名, 本体の深さ}
        int depth = 0, pos = 0;
        Matcher m = DECLARATION.matcher(text);
        while (m.find()) {
            for (; pos < m.start(3); pos++) {
                char c = text.charAt(pos);
                if (c == '{') depth++;
                else if (c == '}') {
                    depth--;
                    while (!open.isEmpty() && (int) open.peek()[1] > depth) open.pop();
                }
            }
            String prefix = m.group(1);
            String name = open.isEmpty() ? pkg + "." + m.group(3) : open.peek()[0] + "$" + m.group(3);
            Matcher since = SINCE.matcher(prefix);
            out.put(name, new Marks(prefix.contains("@ApiStatus.NonExtendable"), prefix.contains("@ApiStatus.Experimental"),
                    prefix.contains("@ApiStatus.Internal"), since.find() ? since.group(1) : null));
            open.push(new Object[] {name, depth + 1});
        }
        return out;
    }

    private static int line(String text, int at) {
        int n = 1;
        for (int i = 0; i < at; i++) if (text.charAt(i) == '\n') n++;
        return n;
    }

    /** コメント・文字列・文字の中身を空白にする（行と位置は保つ。宣言の前の注釈の引数の文字列だけは残す）。 */
    static String blank(String s) {
        StringBuilder b = new StringBuilder(s);
        int n = s.length();
        for (int i = 0; i < n; ) {
            char c = s.charAt(i);
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                while (i < n && s.charAt(i) != '\n') b.setCharAt(i++, ' ');
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                int end = s.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                for (; i < end; i++) if (s.charAt(i) != '\n') b.setCharAt(i, ' ');
            } else if (s.startsWith("\"\"\"", i)) {
                int end = s.indexOf("\"\"\"", i + 3);
                end = end < 0 ? n : end + 3;
                for (i += 3; i < end - 3; i++) if (s.charAt(i) != '\n') b.setCharAt(i, ' ');
                i = end;
            } else if (c == '"' || c == '\'') {
                boolean keep = c == '"' && annotationArgument(s, i);
                int j = i + 1;
                while (j < n && s.charAt(j) != c) j += s.charAt(j) == '\\' ? 2 : 1;
                if (!keep) for (int k = i + 1; k < Math.min(j, n); k++) b.setCharAt(k, ' ');
                i = j + 1;
            } else {
                i++;
            }
        }
        return b.toString();
    }

    /** {@code @ApiStatus.AvailableSince("…")} の引数の文字列か（版の値を読むので消さない）。 */
    private static boolean annotationArgument(String s, int quote) {
        int open = quote - 1;
        while (open >= 0 && Character.isWhitespace(s.charAt(open))) open--;
        return open >= 0 && s.charAt(open) == '(' && s.startsWith("AvailableSince", open - "AvailableSince".length());
    }
}
