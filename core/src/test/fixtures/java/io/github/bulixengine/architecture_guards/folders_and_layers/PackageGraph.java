package io.github.bulixengine.architecture_guards.folders_and_layers;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * パッケージの依存グラフと循環（SCC）。:core の {@code PackageCycleRatchetTest} と MOD の番人（{@code ModHealthRatchetTest}）が
 * それぞれ自分の木に掛ける（BX-339: :core の試験は MOD の木を走査しない）。
 */
public final class PackageGraph {
    private static final String BASE = "io.github.bulixengine.";
    private static final Pattern PACKAGE = Pattern.compile("^\\s*package\\s+([\\w.]+);", Pattern.MULTILINE);
    private static final Pattern IMPORT = Pattern.compile("^\\s*import\\s+(static\\s+)?([\\w.]+?)(\\.\\*)?;", Pattern.MULTILINE);
    private static final Pattern FQN = Pattern.compile(Pattern.quote(BASE) + "([a-z]\\w*(?:\\.[a-z]\\w*)*)(?:\\.[A-Z]\\w*)?");

    private PackageGraph() { }

    /** 1 ファイルの（自分のパッケージ, 参照先のパッケージ集合）。参照先は {@code BASE} 以下だけ（BASE を除いた形）。 */
    public static Map.Entry<String, Set<String>> packageRefs(String src) {
        Matcher pm = PACKAGE.matcher(src);
        if (!pm.find() || !pm.group(1).startsWith(BASE)) return null;
        String own = pm.group(1).substring(BASE.length());
        String body = RatchetSupport.stripCommentsAndStrings(src, true);
        Set<String> refs = new TreeSet<>();
        Matcher im = IMPORT.matcher(body);
        while (im.find()) {
            String name = im.group(2);
            if (!name.startsWith(BASE)) continue;
            String pkg = packageOf(name.substring(BASE.length()), im.group(3) != null, im.group(1) != null);
            if (!pkg.isEmpty()) refs.add(pkg);
        }
        Matcher fm = FQN.matcher(body.replaceAll("(?m)^\\s*(import|package)\\s[^;]*;", ""));
        while (fm.find()) refs.add(fm.group(1));
        refs.remove(own);
        return Map.entry(own, refs);
    }

    /** {@code core.l2_document.css.property_values.color.ColorParser} / {@code core.l2_document.css.keyword_types} などから、パッケージ部分（大文字始まりの手前まで）。 */
    public static String packageOf(String dotted, boolean wildcard, boolean isStatic) {
        StringBuilder sb = new StringBuilder();
        for (String part : dotted.split("[.]")) {
            if (Character.isUpperCase(part.charAt(0))) break;
            if (sb.length() > 0) sb.append('.');
            sb.append(part);
        }
        return sb.toString();
    }

    /** {@code root}（{@code io/github/bulixengine} の木）のパッケージの依存グラフ（パッケージ → 参照先のパッケージ。木にあるパッケージだけ）。 */
    public static Map<String, Set<String>> graph(Path root) throws IOException {
        return graph(root, Set.of());
    }

    /** {@link #graph(Path)} と同じ。{@code uncounted}（{@code root} からの道）のソースは、参照先を数えない。 */
    public static Map<String, Set<String>> graph(Path root, Set<String> uncounted) throws IOException {
        Map<String, Set<String>> g = new TreeMap<>();
        List<Path> files = RatchetSupport.javaFiles(root);
        for (Path f : files) {
            var e = packageRefs(Files.readString(f));
            if (e == null) continue;
            g.computeIfAbsent(e.getKey(), k -> new TreeSet<>()).addAll(uncounted.contains(RatchetSupport.rel(root, f)) ? Set.of() : e.getValue());
        }
        for (Set<String> refs : g.values()) refs.retainAll(g.keySet());
        return g;
    }

    /** 強連結成分（Tarjan）のうち、2 つ以上のパッケージからなるもの。各塊はパッケージ名の昇順。 */
    public static List<TreeSet<String>> cycles(Map<String, Set<String>> g) {
        Map<String, Integer> index = new HashMap<>(), low = new HashMap<>();
        Deque<String> stack = new ArrayDeque<>();
        Set<String> on = new TreeSet<>();
        List<TreeSet<String>> out = new ArrayList<>();
        int[] counter = {0};
        for (String v : g.keySet()) if (!index.containsKey(v)) strong(v, g, index, low, stack, on, counter, out);
        out.sort((a, b) -> a.first().compareTo(b.first()));
        return out;
    }

    private static void strong(String v, Map<String, Set<String>> g, Map<String, Integer> index, Map<String, Integer> low,
                               Deque<String> stack, Set<String> on, int[] counter, List<TreeSet<String>> out) {
        index.put(v, counter[0]);
        low.put(v, counter[0]++);
        stack.push(v);
        on.add(v);
        for (String w : g.getOrDefault(v, Set.of())) {
            if (!index.containsKey(w)) {
                strong(w, g, index, low, stack, on, counter, out);
                low.put(v, Math.min(low.get(v), low.get(w)));
            } else if (on.contains(w)) {
                low.put(v, Math.min(low.get(v), index.get(w)));
            }
        }
        if (low.get(v).equals(index.get(v))) {
            TreeSet<String> comp = new TreeSet<>();
            String w;
            do {
                w = stack.pop();
                on.remove(w);
                comp.add(w);
            } while (!w.equals(v));
            if (comp.size() > 1) out.add(comp);
        }
    }
}
