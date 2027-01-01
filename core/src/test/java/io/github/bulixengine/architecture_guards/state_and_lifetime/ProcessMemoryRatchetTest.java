package io.github.bulixengine.architecture_guards.state_and_lifetime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.ClassRefs;
import io.github.bulixengine.architecture_guards.RatchetSupport;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * BX-330 ①（計画書 §1.5 ⑥）: static の表から引く実例が持つ記憶（プロセスで共有する、ビューを閉じても残る表）の番人。
 *
 * <p>{@code StaticStateRatchetTest} は static の欄を分類するが、static の表から引いた実例の欄は見ない。BX-308 ③ の
 * {@code OtShaper.FaceLayout#lookups}（上限の無い表・鍵に作者の {@code font-feature-settings}）と直前の 1 件の {@code volatile} の層は、
 * プロセスで共有する {@code LoadedFace#OPEN} から引かれ、どの表にも載らなかった。この番人は本体の全クラスを反射で読み（初期化はしない）、
 * 記憶の欄（{@code volatile}・{@code Map}・{@code java.util.concurrent} の型）を持つ static の欄から、記憶の欄の型（型引数を含む）を辿って
 * 届く実例の記憶の欄を集める。辿った型の下位の型と、実装が 1 つだけの本体の interface の実装も辿り、節に置く値（{@code NodeSlot} の定数の型引数）は節から届くとみなす。どれも {@code process-reachable-memory.txt} に分類と理由が要る（無ければ失敗・表にあって無くなっても失敗）。</p>
 *
 * <p>分類: {@code RESOURCE}（プロセスに 1 つの資源の一部。開いた書体の字の表ほか）・{@code READ_ONLY}（作るときに埋めて後は読むだけ）・
 * {@code MEMO}（計画書 §2.3 の記憶の表に鍵と上限を載せた記憶）・{@code FROZEN}（§3.2 の凍結した例外の行。消す段まで）。</p>
 */
class ProcessMemoryRatchetTest {
    static final String TABLE = "process-reachable-memory.txt";
    static final List<String> CATEGORIES = List.of("RESOURCE", "READ_ONLY", "MEMO", "FROZEN");
    /** §3.2 の凍結した例外の表のうち、実例の記憶の行の数の上限（増やさない。BX-330 ③ で 0）。 */
    static final int MAX_FROZEN = 0;
    private static final String PKG = "io.github.bulixengine.";

    /**
     * 本体の鍵つきの表のうち {@code Map} を実装しないもの（BX-365G で fastutil の表から替えた。替えても記憶の欄として見張る）。
     */
    static final Set<String> OWN_TABLE_TYPES = Set.of(PKG + "core.l1_base.text.font.LongKeyedCache", PKG + "core.l2_document.css.css_syntax.IntKeyedTable");

    /** 記憶の欄: {@code volatile}・{@code Map}・{@code java.util.concurrent}（{@code atomic} を含む）・本体の表（{@link #OWN_TABLE_TYPES}）の型。 */
    static boolean memory(Field f) {
        Class<?> t = f.getType();
        return Modifier.isVolatile(f.getModifiers()) || Map.class.isAssignableFrom(t) || t.getName().startsWith("java.util.concurrent")
                || OWN_TABLE_TYPES.contains(t.getName());
    }

    /** 届く実例の記憶の欄（{@code パッケージからの名前$入れ子#欄} → 最初に届いた static の欄）。 */
    static Map<String, String> scan(List<Class<?>> classes) {
        Map<String, String> out = new TreeMap<>();
        Map<Class<?>, List<Class<?>>> below = below(classes);
        List<Class<?>> onNodes = nodeValues(classes);
        for (Class<?> c : classes) {
            for (Field f : declaredFields(c)) {
                if (!Modifier.isStatic(f.getModifiers()) || f.isSynthetic() || f.getType().isPrimitive() || !memory(f)) continue;
                String root = name(c) + "#" + f.getName();
                Set<Class<?>> seen = new LinkedHashSet<>();
                Deque<Class<?>> queue = new ArrayDeque<>();
                for (Class<?> t : ownTypes(f.getGenericType())) if (seen.add(t)) queue.add(t);
                while (!queue.isEmpty()) {
                    Class<?> at = queue.poll();
                    for (Class<?> t : below.getOrDefault(at, List.of())) if (seen.add(t)) queue.add(t);
                    if (at.getName().equals(NODE_SLOT_ENTRY)) for (Class<?> t : onNodes) if (seen.add(t)) queue.add(t);
                    for (Class<?> k = at; k != null && k.getName().startsWith(PKG); k = k.getSuperclass()) {
                        for (Field g : declaredFields(k)) {
                            if (Modifier.isStatic(g.getModifiers()) || g.isSynthetic()) continue;
                            if (memory(g)) out.putIfAbsent(name(k) + "#" + g.getName(), root);
                            for (Class<?> t : ownTypes(g.getGenericType())) if (seen.add(t)) queue.add(t);
                        }
                    }
                }
            }
        }
        return out;
    }

    private static final String NODE_SLOT = PKG + "core.l2_document.dom.node_tree.NodeSlot", NODE_SLOT_ENTRY = NODE_SLOT + "$Entry";

    /** 欄の型 → 欄に入りうる本体の型: クラスは直接の下位の型、実装の側（{@code core}）の interface は、実装するクラスが 1 つだけならそのクラス。 */
    private static Map<Class<?>, List<Class<?>>> below(List<Class<?>> classes) {
        Map<Class<?>, List<Class<?>>> out = new java.util.HashMap<>(), implementations = new java.util.HashMap<>();
        for (Class<?> c : classes) {
            if (c.isInterface()) continue;
            if (c.getSuperclass() != null && c.getSuperclass().getName().startsWith(PKG)) out.computeIfAbsent(c.getSuperclass(), x -> new ArrayList<>()).add(c);
            Set<Class<?>> above = new LinkedHashSet<>();
            for (Class<?> k = c; k != null; k = k.getSuperclass()) collectInterfaces(k, above);
            for (Class<?> i : above) implementations.computeIfAbsent(i, x -> new ArrayList<>()).add(c);
        }
        implementations.forEach((i, by) -> { if (by.size() == 1 && i.getName().startsWith(PKG + "core.")) out.put(i, by); });
        return out;
    }

    private static void collectInterfaces(Class<?> c, Set<Class<?>> out) {
        for (Class<?> i : c.getInterfaces()) if (out.add(i)) collectInterfaces(i, out);
    }

    /** 部品が節に置く値の型（{@code NodeSlot} の定数の型引数）。 */
    private static List<Class<?>> nodeValues(List<Class<?>> classes) {
        List<Class<?>> out = new ArrayList<>();
        for (Class<?> c : classes) {
            for (Field f : declaredFields(c)) {
                if (Modifier.isStatic(f.getModifiers()) && f.getType().getName().equals(NODE_SLOT) && f.getGenericType() instanceof ParameterizedType p) {
                    for (Type a : p.getActualTypeArguments()) out.addAll(ownTypes(a));
                }
            }
        }
        return out;
    }

    private static Field[] declaredFields(Class<?> c) {
        try {
            return c.getDeclaredFields();
        } catch (LinkageError e) {
            return new Field[0]; // 任意の依存（MOD の型ほか）を引くクラスは読めない。本体の記憶はそこに無い
        }
    }

    private static String name(Class<?> c) {
        return c.getName().substring(PKG.length());
    }

    /** 型（型引数・配列の要素・境界を含む）のうち本体のクラス。 */
    static List<Class<?>> ownTypes(Type t) {
        List<Class<?>> out = new ArrayList<>();
        if (t instanceof Class<?> c) {
            while (c.isArray()) c = c.getComponentType();
            if (c.getName().startsWith(PKG)) out.add(c);
        } else if (t instanceof ParameterizedType p) {
            // 関数の型（java.util.function）の型引数は受け渡す値で、持つ状態ではない（innerHTML の解析器の口ほか）
            if (p.getRawType() instanceof Class<?> raw && raw.getPackageName().equals("java.util.function")) return out;
            out.addAll(ownTypes(p.getRawType()));
            for (Type a : p.getActualTypeArguments()) out.addAll(ownTypes(a));
        } else if (t instanceof GenericArrayType g) {
            out.addAll(ownTypes(g.getGenericComponentType()));
        } else if (t instanceof WildcardType w) {
            for (Type b : w.getUpperBounds()) out.addAll(ownTypes(b));
        }
        return out;
    }

    /** 本体の jar（またはクラスの根）の全クラス（初期化しない）。 */
    static List<Class<?>> mainClasses() throws IOException {
        Path root = ClassRefs.mainClasses();
        if (Files.isRegularFile(root)) {
            try (FileSystem jar = FileSystems.newFileSystem(root)) {
                return load(jar.getPath("/"));
            }
        }
        return load(root);
    }

    private static List<Class<?>> load(Path root) throws IOException {
        List<Class<?>> out = new ArrayList<>();
        Path base = root.resolve("io/github/bulixengine");
        try (Stream<Path> s = Files.walk(base)) {
            for (Path p : s.filter(x -> x.toString().endsWith(".class")).sorted().toList()) {
                String n = root.relativize(p).toString().replace('\\', '/').replace('/', '.');
                n = n.substring(0, n.length() - ".class".length());
                try {
                    out.add(Class.forName(n, false, ProcessMemoryRatchetTest.class.getClassLoader()));
                } catch (ClassNotFoundException | LinkageError e) {
                    // 任意の依存を引くクラスは読めない（本体の記憶の表はそこに無い）
                }
            }
        }
        return out;
    }

    @Test
    void everyReachableMemoryIsClassified() throws IOException {
        Map<String, String> found = scan(mainClasses());
        Path table = RatchetSupport.table(TABLE);
        if (RatchetSupport.UPDATE) {
            Map<String, String[]> old = Files.exists(table) ? RatchetSupport.read(table, 3) : Map.of();
            List<String> rows = new ArrayList<>();
            for (var e : found.entrySet()) {
                String[] o = old.get(e.getKey());
                rows.add(e.getKey() + " | " + (o != null ? o[0] + " | " + o[1] : "PENDING | " + e.getValue() + " から届く"));
            }
            RatchetSupport.write(table, "# static の表から引く実例が持つ記憶（ProcessMemoryRatchetTest。計画書 §1.5 ⑥・BX-330 ①）\n"
                    + "# 鍵 | 分類 | 理由。鍵はパッケージ io.github.bulixengine. からの型の名前#欄。分類: RESOURCE / READ_ONLY / MEMO / FROZEN", rows);
            return;
        }
        Map<String, String[]> rows = RatchetSupport.read(table, 3);
        List<String> bad = new ArrayList<>();
        int frozen = 0;
        for (var e : found.entrySet()) {
            String[] r = rows.get(e.getKey());
            if (r == null) bad.add("表に無い記憶: " + e.getKey() + "（" + e.getValue() + " から届く。分類と理由を足すか、ビューの欄にする）");
        }
        for (var e : rows.entrySet()) {
            if (!found.containsKey(e.getKey())) bad.add("表にあるが無くなった記憶（表から消す）: " + e.getKey());
            if (!CATEGORIES.contains(e.getValue()[0])) bad.add("分類が不正: " + e.getKey() + " → " + e.getValue()[0]);
            if (e.getValue()[1].isBlank()) bad.add("理由が空: " + e.getKey());
            if (e.getValue()[0].equals("FROZEN")) frozen++;
        }
        assertEquals(List.of(), bad, "static の表から引く実例の記憶の分類（" + TABLE + "。-Dratchet.update=true で今の欄を書き出す）");
        assertTrue(frozen <= MAX_FROZEN, "凍結した例外の実例の記憶が増えた: " + frozen + " > " + MAX_FROZEN + "（§3.2 の表の行を増やさない）");
    }

    /**
     * 検査器自身の検証: 記憶の static の欄の値の型から、記憶の欄の先（{@code Face#layout} → {@code Layout}）も記憶でない欄の先
     * （{@code Face#plain} → {@code Plain}）も辿り、記憶の欄だけを数える。記憶でない static の欄（{@code Registry#PLAIN}）は根にせず、
     * 関数の型の型引数（{@code Registry#PARSER}）は持つ状態として辿らない。
     */
    @Test
    void scannerFollowsMemoryEdgesFromStaticTables() {
        String root = "architecture_guards.state_and_lifetime.ProcessMemoryRatchetTest$Registry#OPEN";
        assertEquals(Map.of("architecture_guards.state_and_lifetime.ProcessMemoryRatchetTest$Face#layout", root, "architecture_guards.state_and_lifetime.ProcessMemoryRatchetTest$Layout#lookups", root,
                        "architecture_guards.state_and_lifetime.ProcessMemoryRatchetTest$Layout#recent", root, "architecture_guards.state_and_lifetime.ProcessMemoryRatchetTest$Plain#cache", root),
                scan(List.of(Registry.class, Face.class, Layout.class, Plain.class, Other.class)));
    }

    @SuppressWarnings("unused")
    private static final class Registry {
        static final Map<String, Face> OPEN = new java.util.concurrent.ConcurrentHashMap<>();
        static final Other PLAIN = new Other();
        static volatile java.util.function.Function<String, Other> PARSER;
    }

    @SuppressWarnings("unused")
    private static final class Face {
        volatile Layout layout;
        final Plain plain = new Plain();
        static Map<String, String> ignoredStatic;
    }

    @SuppressWarnings("unused")
    private static final class Layout {
        final Map<String, int[][]> lookups = new java.util.HashMap<>();
        volatile Object recent;
    }

    @SuppressWarnings("unused")
    private static final class Plain {
        final Map<String, String> cache = new java.util.HashMap<>();
    }

    @SuppressWarnings("unused")
    private static final class Other {
        final Map<String, String> unreached = new java.util.HashMap<>();
    }
}
