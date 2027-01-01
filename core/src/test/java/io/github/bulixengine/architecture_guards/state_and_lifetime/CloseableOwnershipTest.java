package io.github.bulixengine.architecture_guards.state_and_lifetime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.ArchitectureSources;
import io.github.bulixengine.architecture_guards.documents_and_delivery.RegressionCatalogTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 閉じられる物の表（{@code closeable-types.txt}。BX-389）の番人: 全モジュールの本体の、閉じられる型とスレッドを始める型は、表に行を持つ
 * （持ち主・閉じる順・閉じた後の呼び出し・試験）。型を足したのに持ち主と試験を決めていない・消した型の行が残る・試験が無くなったときに落ちる。
 */
class CloseableOwnershipTest {
    private static final Path TABLE = Path.of("core/src/test/resources/architecture_guards/closeable-types.txt");
    /** 閉じられる型の根（JDK）。 */
    private static final Set<String> ROOTS = Set.of("AutoCloseable", "Closeable", "InputStream", "OutputStream", "FilterInputStream", "FilterOutputStream");
    private static final Pattern TYPE = Pattern.compile("\\b(class|interface|enum|record)\\s+([A-Z]\\w*)");
    private static final Pattern CLOSE = Pattern.compile("\\bvoid\\s+close\\s*\\(\\s*\\)");
    private static final Pattern THREAD = Pattern.compile("\\bnew\\s+(?:Thread|ForkJoinPool|ThreadPoolExecutor|Timer)\\s*\\(|\\bExecutors\\s*\\.\\s*new|\\bThread\\s*\\.\\s*of(?:Virtual|Platform)");
    private static final Pattern NAME = Pattern.compile("(?:[a-z]\\w*\\.)*[A-Z]\\w*(?:\\.[A-Z]\\w*)*");
    private static final Pattern PACKAGE = Pattern.compile("\\bpackage\\s+([\\w.]+)\\s*;");
    private static final Pattern IMPORT = Pattern.compile("\\bimport\\s+([\\w.]+)\\s*;");
    private static final Pattern TEST = Pattern.compile("(\\w+)#(\\w+)");

    /** 1 つの型: パッケージ・名前（内側の型は {@code 外.内}）・上位の型の正式な名前の候補・{@code close()} を持つか・スレッドを始めるか。 */
    private static final class Type {
        final String pkg, name;
        final Set<String> supers = new HashSet<>();
        boolean closes, startsThreads;

        Type(String pkg, String name) {
            this.pkg = pkg;
            this.name = name;
        }
    }

    /** 注釈・文字列を空白にする（位置は変えない）。 */
    private static String code(String s) {
        Matcher m = Pattern.compile("/\\*.*?\\*/|//[^\\n]*|\"\"\".*?\"\"\"|\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])+'", Pattern.DOTALL).matcher(s);
        StringBuilder out = new StringBuilder(s);
        while (m.find()) for (int i = m.start(); i < m.end(); i++) out.setCharAt(i, ' ');
        return out.toString();
    }

    /** ソース 1 つの型（無名のクラスの {@code close()} とスレッドは、それを囲む名前つきの型のもの）。 */
    private static List<Type> types(String source) {
        String s = code(source);
        Matcher p = PACKAGE.matcher(s), m = IMPORT.matcher(s);
        String pkg = p.find() ? p.group(1) : "";
        Map<String, String> imports = new TreeMap<>();
        while (m.find()) imports.put(m.group(1).substring(m.group(1).lastIndexOf('.') + 1), m.group(1));
        List<Type> out = new ArrayList<>();
        Deque<Type> open = new ArrayDeque<>();
        Deque<Integer> depths = new ArrayDeque<>();
        Matcher type = TYPE.matcher(s), close = CLOSE.matcher(s), thread = THREAD.matcher(s);
        int nextType = type.find() ? type.start() : Integer.MAX_VALUE;
        int nextClose = close.find() ? close.start() : Integer.MAX_VALUE;
        int nextThread = thread.find() ? thread.start() : Integer.MAX_VALUE;
        Type pending = null;
        for (int i = 0, depth = 0; i < s.length(); i++) {
            if (i == nextType) {
                pending = new Type(pkg, (open.isEmpty() ? "" : open.peek().name + ".") + type.group(2));
                for (String n : supers(s.substring(type.end(), s.indexOf('{', type.end())))) pending.supers.addAll(candidates(n, pending, imports));
                out.add(pending);
                i = s.indexOf('{', type.end()) - 1;
                do nextType = type.find() ? type.start() : Integer.MAX_VALUE; while (nextType < i);
                continue;
            }
            if (i == nextClose) {
                if (!open.isEmpty()) open.peek().closes = true;
                nextClose = close.find() ? close.start() : Integer.MAX_VALUE;
            }
            if (i == nextThread) {
                if (!open.isEmpty()) open.peek().startsThreads = true;
                nextThread = thread.find() ? thread.start() : Integer.MAX_VALUE;
            }
            char c = s.charAt(i);
            if (c == '{') {
                depth++;
                if (pending != null) {
                    open.push(pending);
                    depths.push(depth);
                    pending = null;
                }
            } else if (c == '}') {
                if (!depths.isEmpty() && depths.peek() == depth) {
                    open.pop();
                    depths.pop();
                }
                depth--;
            }
        }
        return out;
    }

    /** 型 {@code t} の宣言に書いた名前 {@code n} が指しうる正式な名前（import・同じパッケージ・外側の型の中。JDK の型は単純名のまま）。 */
    private static Set<String> candidates(String n, Type t, Map<String, String> imports) {
        String first = n.contains(".") ? n.substring(0, n.indexOf('.')) : n;
        if (Character.isLowerCase(first.charAt(0))) return Set.of(n.startsWith("java.") ? n.substring(n.lastIndexOf('.') + 1) : n);
        String imported = imports.get(first);
        if (imported != null) return Set.of(imported.startsWith("java.") ? n : imported + n.substring(first.length()));
        Set<String> out = new HashSet<>(Set.of(t.pkg + "." + n));
        if (first.equals("AutoCloseable")) out.add(n);
        for (String outer = t.name; outer.contains("."); ) {
            outer = outer.substring(0, outer.lastIndexOf('.'));
            out.add(t.pkg + "." + outer + "." + n);
        }
        return out;
    }

    /** 型の宣言の頭（名前の後ろから {@code {} の前まで）の {@code extends}・{@code implements} に書いた名前（型引数と record の成分は除く）。 */
    private static Set<String> supers(String head) {
        String h = head;
        for (String before = ""; !before.equals(h); ) {
            before = h;
            h = h.replaceAll("<[^<>]*>", " ").replaceAll("\\([^()]*\\)", " ");
        }
        int at = Math.min(indexOr(h, "extends"), indexOr(h, "implements"));
        Set<String> out = new HashSet<>();
        if (at == h.length()) return out;
        String list = h.substring(at).replaceAll("(?s)\\bpermits\\b.*", " ");
        Matcher m = NAME.matcher(list);
        while (m.find()) out.add(m.group());
        return out;
    }

    private static int indexOr(String s, String word) {
        int i = s.indexOf(word);
        return i < 0 ? s.length() : i;
    }

    /** 全モジュールの本体の、閉じられる型とスレッドを始める型。 */
    private static Set<String> closeables() throws IOException {
        List<Type> all = new ArrayList<>();
        for (String root : ArchitectureSources.ALL_MODULE_MAIN_ROOTS) {
            Path dir = ArchitectureSources.repoRoot().resolve(root);
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> files = Files.walk(dir)) {
                for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) all.addAll(types(Files.readString(f, StandardCharsets.UTF_8)));
            }
        }
        return closeable(all);
    }

    private static Set<String> closeable(List<Type> all) {
        Set<String> known = new HashSet<>(ROOTS);
        for (boolean grew = true; grew; ) {
            grew = false;
            for (Type t : all) if (t.supers.stream().anyMatch(known::contains)) grew |= known.add(t.pkg + "." + t.name);
        }
        Set<String> out = new TreeSet<>();
        for (Type t : all) if (t.closes || t.startsThreads || known.contains(t.pkg + "." + t.name)) out.add(t.name);
        return out;
    }

    /** 表の 1 行の型（{@code ,} で並べてよい）→ 行の残りの欄。 */
    private static Map<String, String[]> table(List<String> problems) throws IOException {
        Map<String, String[]> out = new TreeMap<>();
        List<String> lines = Files.readAllLines(ArchitectureSources.repoRoot().resolve(TABLE), StandardCharsets.UTF_8);
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (l.isBlank() || l.startsWith("#")) continue;
            String[] f = l.split("\\s*\\|\\s*", -1);
            if (f.length != 5 || Stream.of(f).anyMatch(String::isBlank)) {
                problems.add("行 " + (i + 1) + ": 形式は「型 | 持ち主 | 閉じる順 | 閉じた後の呼び出し | 試験」: " + l);
                continue;
            }
            for (String t : f[0].trim().split("\\s*,\\s*")) if (out.put(t, f) != null) problems.add("行 " + (i + 1) + ": 2 度目の行: " + t);
        }
        return out;
    }

    @Test
    void everyCloseableTypeHasAnOwnerAndATest() throws IOException {
        List<String> problems = new ArrayList<>();
        Map<String, String[]> table = table(problems);
        Set<String> types = closeables();
        assertTrue(types.size() > 100, "本体の型が読めている: " + types.size());
        for (String t : types) if (!table.containsKey(t)) problems.add("表に無い（持ち主・閉じる順・閉じた後の呼び出し・試験を決めて行を足す）: " + t);
        for (String t : table.keySet()) if (!types.contains(t)) problems.add("もう無い型（行を消す）: " + t);
        Map<String, List<Path>> tests = RegressionCatalogTest.testSources();
        for (String ref : new TreeSet<>(table.values().stream().flatMap(f -> Stream.of(f[4].trim().split("\\s*,\\s*"))).toList())) {
            Matcher m = TEST.matcher(ref);
            if (!m.matches()) {
                problems.add("試験の形式（クラス#メソッド）: " + ref);
            } else if (tests.getOrDefault(m.group(1), List.of()).stream().map(RegressionCatalogTest::read).noneMatch(s -> RegressionCatalogTest.declaresTest(s, m.group(2)))) {
                problems.add("試験が無い: " + ref);
            }
        }
        assertEquals("", String.join("\n", problems));
    }

    /** 検査そのものが効くこと: 直接・間接の {@code AutoCloseable}、{@code close()} だけを持つ型、内側と無名の型、スレッドを始める型を見つける。 */
    @Test
    void theScannerSeesEveryKindOfCloseableType() {
        List<Type> all = new ArrayList<>(types("""
                package a;
                interface Door extends AutoCloseable { void close(); }
                class Oak<T extends Comparable<T>> implements java.io.Serializable, Door { // implements AutoCloseable
                    record Hinge(java.util.List<String> names) implements AutoCloseable { public void close() { if (true) { } } }
                    static class Knob { String text = "void close() {"; }
                    public void close() { }
                }
                class Porch { void close() { } }
                class Bell { Door of() { return new Door() { public void close() { } }; } }
                class Runner { void go() { new Thread(() -> { }).start(); } }
                class Wall { /* void close() */ void close(int how) { } }
                """));
        all.addAll(types("package b; import a.Oak; import java.io.InputStream; class Gate extends Oak<String> { } class Pipe extends InputStream { }"));
        all.addAll(types("package c; class Den extends Oak { } class Lid implements a.Door { }")); // 同じ単純名の別の型は数えない
        assertEquals(Set.of("Door", "Oak", "Oak.Hinge", "Porch", "Bell", "Runner", "Gate", "Pipe", "Lid"), closeable(all));
    }
}
