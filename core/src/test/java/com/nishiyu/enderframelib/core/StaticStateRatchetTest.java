package com.nishiyu.enderframelib.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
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
import org.junit.jupiter.api.Test;

/**
 * {@code :core} の本体（{@code core.*}・{@code common.*}・{@code api.*}）の、可変になりうる static 欄の振り分け（計画書 §1.9 決定 AG・§3.6 M4-2b）。
 *
 * <p>不変の定数（{@code static final} の基本型・文字列・{@code List.of} など・空配列・配列リテラルの定数表）のほかは、型で安全な欄
 * （{@code volatile}・{@code ThreadLocal}・{@code Concurrent*}・{@code Atomic*}・{@code LongAdder}・{@code CopyOnWrite*}・{@code synchronized*}）も含めて
 * 全件を {@code static-state-classification.txt} に「誰のための状態か」の分類と理由つきで載せる。載っていない欄が増えたら失敗、載っているのに
 * 無くなった欄があっても失敗（表を現状に保つ）。表の行数は {@link #MAX_CLASSIFIED} を超えず、減ったら下げる（減らす向きだけ）。</p>
 *
 * <p>分類（M6 の「グローバルな可変の static 0」はこの表で判定する）:</p>
 * <ul>
 *   <li>{@code IMMUTABLE_TABLE}: 静的初期化（または 1 回だけの遅延初期化）で埋めた後は読むだけの表・定数</li>
 *   <li>{@code PURE_MEMO}: 鍵だけで決まる値（解析の結果など）のプロセス共有の記憶。読み手は取り出した値を変えない。上限の有無を理由に書く</li>
 *   <li>{@code PROCESS_RESOURCE}: プロセスに 1 つの資源（書体の目録・開いた書体・スレッドの池・動画の配信・外部のプログラム）とその鍵</li>
 *   <li>{@code HOST_CONFIG}: ホスト（MOD・アプリ）が起動のときに決める設定と差し込み口。エンジンの本体は読むだけ</li>
 *   <li>{@code CONTEXT_SEAM}: {@code EngineContext} が 1 回だけ結ぶ、このスレッドの文脈の値を引く口（値は文脈が持つ）</li>
 *   <li>{@code THREAD_SCOPE}: スレッドごとの作業域・文脈（{@code ThreadLocal}）</li>
 *   <li>{@code LOCKED}: ロック越しにだけ触る、上のどれにも当たらない共有の状態</li>
 *   <li>{@code DIAGNOSTIC}: 計測だけに使う数え。エンジンの判断は読まない</li>
 *   <li>{@code PENDING}: 要対処（0 でなければならない）。ビューに閉じるべき状態はここに置かず、M4-2b のうちに直す</li>
 * </ul>
 *
 * <p>1 スロットの記憶をプロセスで共有する分類 {@code RACY_CACHE} は M3f-3 で 5 つとも消して分類ごと外した（ワーカーがビューごとに
 * 並ぶと取り合う。計画書 §1.16 の外れ 5・決定 BV）。戻すと分類の名前が読めずに失敗する。</p>
 */
class StaticStateRatchetTest {

    /** 表の行数の上限（M4-2b の実測。減ったら下げる。増やすなら、本当にプロセス共有の状態が要るかを先に考える）。 */
    static final int MAX_CLASSIFIED = 116;

    private static final Pattern STATIC_FIELD = Pattern.compile("^\\s*(?:(?:private|public|protected)\\s+)?static\\s+(.*)$");
    private static final Pattern TYPE_DECL = Pattern.compile("^(final\\s+|abstract\\s+|sealed\\s+)?(class|interface|enum|record)\\b.*");
    private static final Pattern SAFE_TYPE = Pattern.compile("\\b(volatile|ThreadLocal|ConcurrentHashMap|ConcurrentLinkedQueue|ConcurrentLinkedDeque|ConcurrentMap"
            + "|AtomicInteger|AtomicLong|AtomicReference|AtomicBoolean|AtomicIntegerArray|AtomicLongArray|LongAdder|CopyOnWriteArrayList|CopyOnWriteArraySet)\\b");
    private static final Pattern SAFE_INIT = Pattern.compile("synchronizedMap|synchronizedList|synchronizedSet|ConcurrentHashMap|ConcurrentLinkedQueue|ThreadLocal|CopyOnWrite");
    private static final Pattern MUTABLE_TYPE = Pattern.compile("\\b(Map|HashMap|LinkedHashMap|TreeMap|WeakHashMap|IdentityHashMap|List|ArrayList|LinkedList|Set|HashSet|LinkedHashSet|TreeSet"
            + "|Deque|ArrayDeque|Queue|StringBuilder|ByteBuffer|BitSet|ClassValue|Object|LongAdder)\\b");
    private static final Pattern IMMUTABLE_INIT = Pattern.compile("(List|Set|Map)\\.(of|copyOf|ofEntries)\\(|unmodifiable|Arrays\\.asList|new\\s+[\\w.<>]+\\[\\s*0\\s*\\]|new Object\\(\\)"
            + "|=\\s*\\{|new\\s+[\\w.<>]+(\\[\\s*\\])+\\s*\\{");
    static final List<String> CATEGORIES = List.of("IMMUTABLE_TABLE", "PURE_MEMO", "PROCESS_RESOURCE", "HOST_CONFIG",
            "CONTEXT_SEAM", "THREAD_SCOPE", "LOCKED", "DIAGNOSTIC", "PENDING");

    private static Path mainRoot() {
        Path root = Path.of("core/src/main/java/com/nishiyu/enderframelib");
        if (!Files.isDirectory(root)) root = Path.of("src/main/java/com/nishiyu/enderframelib");
        return root;
    }

    /** 走査の結果: 分類が要る欄（鍵 → 行）と、そのうち型で安全な欄の数。 */
    static final class Scan {
        final Map<String, String> needsClass = new TreeMap<>();
        int safeByType;
    }

    static Scan scan(Path root) throws IOException {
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
                boolean fin = Pattern.compile("\\bfinal\\b").matcher(decl).find();
                boolean array = Pattern.compile("\\w\\s*\\[\\]\\s+\\w").matcher(decl).find();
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

    private static Map<String, String[]> readTable() throws IOException {
        Map<String, String[]> table = new LinkedHashMap<>();
        try (InputStream in = StaticStateRatchetTest.class.getResourceAsStream("/static-state-classification.txt")) {
            assertTrue(in != null, "static-state-classification.txt がテストのリソースに無い");
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] f = line.split("\\|", 3);
                assertEquals(3, f.length, "「鍵 | 分類 | 理由」の 3 欄が要る: " + line);
                table.put(f[0].trim(), new String[] {f[1].trim(), f[2].trim()});
            }
        }
        return table;
    }

    @Test
    void everyMutableLookingStaticFieldIsClassified() throws IOException {
        Scan scan = scan(mainRoot());
        Map<String, String[]> table = readTable();
        List<String> unclassified = new ArrayList<>();
        for (var e : scan.needsClass.entrySet()) if (!table.containsKey(e.getKey())) unclassified.add(e.getKey() + "    // " + e.getValue());
        List<String> stale = new ArrayList<>();
        for (String k : table.keySet()) if (!scan.needsClass.containsKey(k)) stale.add(k);
        assertTrue(unclassified.isEmpty(), "分類の無い static 欄（static-state-classification.txt に「鍵 | 分類 | 理由」を足す。"
                + "ビューの状態ならビューの欄にする）:\n  " + String.join("\n  ", unclassified));
        assertTrue(stale.isEmpty(), "表にあるが無くなった static 欄（表から消す）:\n  " + String.join("\n  ", stale));
    }

    @Test
    void classificationsAreValidAndNothingIsPending() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> pending = new ArrayList<>();
        for (var e : readTable().entrySet()) {
            String cat = e.getValue()[0];
            if (!CATEGORIES.contains(cat)) bad.add(e.getKey() + " → " + cat);
            if (cat.equals("PENDING")) pending.add(e.getKey());
            if (e.getValue()[1].isEmpty()) bad.add(e.getKey() + " → 理由が空");
        }
        assertTrue(bad.isEmpty(), "分類が不正: " + bad);
        assertTrue(pending.isEmpty(), "要対処（PENDING）が残っている: " + pending);
    }

    @Test
    void classifiedStaticFieldsOnlyShrink() throws IOException {
        int n = readTable().size();
        assertTrue(n <= MAX_CLASSIFIED, "可変になりうる static 欄が増えた: " + n + " > " + MAX_CLASSIFIED
                + "（プロセス共有の状態を足す前に、ビュー〔EngineView〕や描画器・文脈〔EngineContext〕の欄にできないかを考える）");
        assertEquals(MAX_CLASSIFIED, n, "減ったので上限を下げる: " + MAX_CLASSIFIED + " → " + n);
    }

    /** 検査器自身の検証: 取りこぼしと取りすぎを防ぐ。 */
    @Test
    void scannerClassifiesSyntheticSources() throws IOException {
        Path dir = Files.createTempDirectory("static-state");
        try {
            Files.writeString(dir.resolve("T.java"), String.join("\n",
                    "class T {",
                    "  static int counter;",                                              // 要分類
                    "  private static final java.util.Map<String,String> M = new java.util.HashMap<>();", // 要分類
                    "  static final int[] TABLE = new int[8];",                           // 要分類
                    "  static final int[] EMPTY = new int[0];",                           // 対象外
                    "  static final int K = 3;",                                          // 対象外
                    "  static final java.util.List<String> L = java.util.List.of(\"a\");", // 対象外
                    "  static volatile boolean flag;",                                    // 型で安全（要分類）
                    "  static final ThreadLocal<int[]> TL = ThreadLocal.withInitial(() -> new int[1]);", // 型で安全（要分類）
                    "  static final java.util.Map<String,String> C = java.util.Collections.synchronizedMap(new java.util.HashMap<>());", // 型で安全（要分類）
                    "  // static int commented;",
                    "  static void m() {}",
                    "  static class Inner {}",
                    "}"), StandardCharsets.UTF_8);
            Scan s = scan(dir);
            assertEquals(List.of("T.java#C", "T.java#M", "T.java#TABLE", "T.java#TL", "T.java#counter", "T.java#flag"), new ArrayList<>(s.needsClass.keySet()));
            assertEquals(3, s.safeByType);
        } finally {
            try (Stream<Path> w = Files.walk(dir)) {
                w.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }
}
