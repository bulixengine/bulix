package io.github.bulixengine.architecture_guards.state_and_lifetime;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 可変になりうる static 欄を源から拾う検査器と、その分類の表の読み手（{@code :core} の {@code StaticStateRatchetTest} と MOD の
 * {@code ModStaticStateRatchetTest} が共有する。計画書 §1.9 決定 AG・§3.5c の BX-274A）。
 *
 * <p>不変の定数（{@code static final} の基本型・文字列・{@code List.of} など・空配列・配列リテラルの定数表）のほかは、型で安全な欄
 * （{@code volatile}・{@code ThreadLocal}・{@code Concurrent*}・{@code Atomic*}・{@code LongAdder}・{@code CopyOnWrite*}・{@code synchronized*}）も
 * 含めて拾う。表は 1 行に「鍵 | 分類 | 理由」で、鍵は走査した根からの相対パス {@code #} 欄の名前。</p>
 */
public final class StaticFieldScan {
    private static final Pattern STATIC_FIELD = Pattern.compile("^\\s*(?:(?:private|public|protected)\\s+)?static\\s+(.*)$");
    private static final Pattern TYPE_DECL = Pattern.compile("^(final\\s+|abstract\\s+|sealed\\s+)?(class|interface|enum|record)\\b.*");
    private static final Pattern SAFE_TYPE = Pattern.compile("\\b(volatile|ThreadLocal|ConcurrentHashMap|ConcurrentLinkedQueue|ConcurrentLinkedDeque|ConcurrentMap"
            + "|AtomicInteger|AtomicLong|AtomicReference|AtomicBoolean|AtomicIntegerArray|AtomicLongArray|LongAdder|CopyOnWriteArrayList|CopyOnWriteArraySet)\\b");
    private static final Pattern SAFE_INIT = Pattern.compile("synchronizedMap|synchronizedList|synchronizedSet|ConcurrentHashMap|ConcurrentLinkedQueue|ThreadLocal|CopyOnWrite");
    private static final Pattern MUTABLE_TYPE = Pattern.compile("\\b(Map|HashMap|LinkedHashMap|TreeMap|WeakHashMap|IdentityHashMap|List|ArrayList|LinkedList|Set|HashSet|LinkedHashSet|TreeSet"
            + "|Deque|ArrayDeque|Queue|StringBuilder|ByteBuffer|BitSet|ClassValue|Object|LongAdder)\\b");
    private static final Pattern IMMUTABLE_INIT = Pattern.compile("(List|Set|Map)\\.(of|copyOf|ofEntries)\\(|unmodifiable|Arrays\\.asList|new\\s+[\\w.<>]+\\[\\s*0\\s*\\]|new Object\\(\\)"
            + "|=\\s*\\{|new\\s+[\\w.<>]+(\\[\\s*\\])+\\s*\\{");
    private static final Pattern FINAL = Pattern.compile("\\bfinal\\b");
    private static final Pattern ARRAY = Pattern.compile("\\w\\s*\\[\\]\\s+\\w");

    /** 走査の結果: 分類が要る欄（鍵 → 行）と、そのうち型で安全な欄の数。 */
    public static final class Scan {
        public final Map<String, String> needsClass = new TreeMap<>();
        public int safeByType;
    }

    private StaticFieldScan() {}

    public static Scan scan(Path root) throws IOException {
        Scan out = new Scan();
        List<Path> files;
        try (Stream<Path> s = Files.walk(root)) {
            files = s.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
        for (Path p : files) {
            String rel = root.relativize(p).toString().replace('\\', '/');
            List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                String l = lines.get(i);
                String t = l.trim();
                if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")) continue;
                Matcher m = STATIC_FIELD.matcher(l);
                if (!m.matches()) continue;
                String head = m.group(1);
                int eq = head.indexOf('=');
                String decl = (eq >= 0 ? head.substring(0, eq) : head);
                int semi = decl.indexOf(';');
                if (semi >= 0) decl = decl.substring(0, semi);
                decl = decl.trim();
                if (decl.isEmpty() || decl.startsWith("{") || decl.contains("(") || TYPE_DECL.matcher(decl).matches() || decl.startsWith("void ")) continue;
                StringBuilder init = new StringBuilder(head);
                for (int j = i; j < Math.min(lines.size() - 1, i + 6) && lines.get(j).indexOf(';') < 0; j++) init.append(' ').append(lines.get(j + 1).trim());
                boolean fin = FINAL.matcher(decl).find();
                boolean array = ARRAY.matcher(decl).find();
                String[] words = decl.split("\\s+");
                String name = words[words.length - 1];
                String key = rel + "#" + name;
                String shown = t.length() > 120 ? t.substring(0, 120) : t;
                if (SAFE_TYPE.matcher(decl).find() || SAFE_INIT.matcher(init).find()) {
                    out.safeByType++;
                    out.needsClass.put(key, shown);
                    continue;
                }
                if (fin) {
                    if (!array && !MUTABLE_TYPE.matcher(decl).find()) continue;
                    if (IMMUTABLE_INIT.matcher(init).find()) continue;
                }
                out.needsClass.put(key, shown);
            }
        }
        return out;
    }

    /**
     * 分類の表を読む（鍵 → {分類, 理由}）。{@code #} で始まる行と空行は飛ばす。3 欄に分けられない行は {@code IllegalArgumentException}。
     */
    public static Map<String, String[]> readTable(InputStream in) throws IOException {
        Map<String, String[]> table = new LinkedHashMap<>();
        for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] f = line.split("\\|", 3);
            if (f.length != 3) throw new IllegalArgumentException("「鍵 | 分類 | 理由」の 3 欄が要る: " + line);
            table.put(f[0].trim(), new String[] {f[1].trim(), f[2].trim()});
        }
        return table;
    }
}
