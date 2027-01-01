package io.github.bulixengine.architecture_guards.state_and_lifetime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.ClassRefs;
import io.github.bulixengine.architecture_guards.MethodRefs;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * クラスの初期化が輪になり、2 つのスレッドが輪の別々の型から入れる形を断る（BX-407B。窓とビューを別々のスレッドで用意するので、起動のときに起こりうる）。
 *
 * <p>何が起きるか: 型 A の初期化が B を、B の初期化が A を要るとき、片方のスレッドが A から、もう片方が B から入ると、互いの終わりを待って 2 度と進まない。
 * 実例は {@code FontFace.FALLBACK}（書体の型の定数に、その型を実装する書体を置いていた）。輪があっても、外から入れる型が 1 つなら待ち合わない
 * （例: {@code Clock.SYSTEM} の無名クラスは、{@code Clock} の初期化の中でだけ作る）。</p>
 */
class ClassInitCycleGuardTest {
    /** 型 1 つ: 初期化で初期化させる型と、どこかの命令が初期化させる型。 */
    private record Node(Set<String> byInit, Set<String> byAny) { }

    @Test
    void noInitialisationCycleCanBeEnteredFromTwoSides() throws IOException {
        List<Class<?>> types = ClassRefs.types("io/github/bulixengine");
        assertTrue(types.size() > 1000, "走査した型が少なすぎる: " + types.size());
        assertEquals(List.of(), entrances(types), "初期化の輪に、外から入れる型が 2 つ以上ある。片方の定数を、輪の外の型へ移す");
    }

    interface Shape {
        Shape DEFAULT = new Square();

        default int corners() { return 4; }
    }

    static final class Square implements Shape { }

    interface Quiet {
        Quiet NONE = new Quiet() { };

        default int corners() { return 0; }
    }

    static int uses() {
        return new Square().corners() + Shape.DEFAULT.corners() + Quiet.NONE.corners();
    }

    @Test
    void theGuardSeesAConstantOfItsOwnImplementation() throws IOException {
        List<Class<?>> sample = new ArrayList<>(List.of(getClass(), Shape.class, Square.class, Quiet.class, Quiet.NONE.getClass()));
        assertEquals(1, entrances(sample).size(), "名前のある実装は外からも作れる: " + entrances(sample));
        assertTrue(entrances(sample).get(0).contains("Square"));
        sample.remove(Square.class);
        assertEquals(List.of(), entrances(sample), "無名クラスは、持ち主の初期化の中でしか作れない");
        assertEquals(8, uses());
    }

    /** 外から入れる型が 2 つ以上ある輪（型の名前を並べた行）。 */
    private static List<String> entrances(List<Class<?>> types) throws IOException {
        Map<String, Class<?>> byName = new LinkedHashMap<>();
        for (Class<?> c : types) byName.put(name(c), c);
        Map<String, Map<String, List<MethodRefs.Site>>> code = new LinkedHashMap<>();
        Map<String, Set<String>> statics = new LinkedHashMap<>();
        for (Class<?> c : types) {
            try (InputStream in = c.getResourceAsStream("/" + name(c) + ".class")) {
                code.put(name(c), MethodRefs.read(in));
            }
            Set<String> own = new TreeSet<>();
            for (var m : c.getDeclaredMethods()) if (Modifier.isStatic(m.getModifiers())) own.add(m.getName());
            for (var f : c.getDeclaredFields()) if (Modifier.isStatic(f.getModifiers())) own.add(f.getName());
            statics.put(name(c), own);
        }
        Map<String, Node> graph = new TreeMap<>();
        for (Class<?> c : types) {
            Set<String> byInit = new TreeSet<>(), byAny = new TreeSet<>();
            supers(c, byInit, byName);
            byAny.addAll(byInit);
            Deque<String> work = new ArrayDeque<>(List.of(name(c) + " <clinit>"));
            Set<String> seen = new LinkedHashSet<>();
            while (!work.isEmpty()) { // 初期化が呼ぶ静的なメソッドと作り方の中も、初期化の一部
                String at = work.pop();
                if (!seen.add(at)) continue;
                String[] method = at.split(" ");
                for (MethodRefs.Site s : code.get(method[0]).getOrDefault(method[1], List.of())) {
                    if (!initialises(s, statics)) continue;
                    byInit.add(s.owner());
                    if (s.kind() == MethodRefs.Kind.CALL) work.push(s.owner() + " " + s.name());
                }
            }
            code.get(name(c)).values().forEach(sites -> sites.stream().filter(s -> initialises(s, statics)).forEach(s -> byAny.add(s.owner())));
            byInit.remove(name(c));
            graph.put(name(c), new Node(byInit, byAny));
        }
        List<String> bad = new ArrayList<>();
        Set<String> done = new TreeSet<>();
        for (String type : graph.keySet()) {
            if (!done.add(type)) continue;
            Set<String> cycle = reachable(graph, type);
            cycle.removeIf(other -> !other.equals(type) && !reachable(graph, other).contains(type));
            if (cycle.size() < 2) continue;
            done.addAll(cycle);
            List<String> doors = cycle.stream().filter(t -> graph.entrySet().stream()
                    .anyMatch(from -> !cycle.contains(from.getKey()) && from.getValue().byAny().contains(t))).toList();
            if (doors.size() > 1) bad.add(String.join(" ↔ ", doors));
        }
        return bad;
    }

    private static boolean initialises(MethodRefs.Site s, Map<String, Set<String>> statics) {
        Set<String> own = statics.get(s.owner());
        if (own == null) return false; // 調べる型の外（JDK）
        return s.kind() == MethodRefs.Kind.NEW || s.name().equals("<init>") || own.contains(s.name()) && s.kind() != MethodRefs.Kind.REF;
    }

    /** クラスの初期化の前に初期化される型: 親のクラスと、既定のメソッドを持つ親のインターフェース（JLS §12.4.1）。インターフェースは親を初期化しない。 */
    private static void supers(Class<?> c, Set<String> out, Map<String, Class<?>> known) {
        if (c.isInterface()) return;
        for (Class<?> s = c; s != null; s = s.getSuperclass()) {
            if (s != c && known.containsKey(name(s))) out.add(name(s));
            for (Class<?> i : s.getInterfaces()) interfaces(i, out, known);
        }
    }

    private static void interfaces(Class<?> i, Set<String> out, Map<String, Class<?>> known) {
        boolean defaults = java.util.Arrays.stream(i.getDeclaredMethods()).anyMatch(java.lang.reflect.Method::isDefault);
        if (defaults && known.containsKey(name(i))) out.add(name(i));
        for (Class<?> above : i.getInterfaces()) interfaces(above, out, known);
    }

    private static Set<String> reachable(Map<String, Node> graph, String from) {
        Set<String> seen = new TreeSet<>();
        Deque<String> work = new ArrayDeque<>(List.of(from));
        while (!work.isEmpty()) {
            String at = work.pop();
            if (seen.add(at)) work.addAll(graph.get(at).byInit());
        }
        return seen;
    }

    private static String name(Class<?> c) {
        return c.getName().replace('.', '/');
    }
}
