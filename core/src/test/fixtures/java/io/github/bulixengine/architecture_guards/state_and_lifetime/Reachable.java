package io.github.bulixengine.architecture_guards.state_and_lifetime;

import java.lang.ref.Reference;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.Buffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1 つの物から強い参照をたどって届く物（BX-382）。閉じた物の取っ手から中身へ届かないことを、GC を待たずに確かめ、届いたときは道を言う。
 *
 * <p>エンジンの型は欄を、JDK の入れ物は公開の口（{@code Map}・{@code Collection}・配列ほか）を読む。弱い参照・スレッド・クラスはたどらない
 * （static の欄は見ない）。JVM のフラグは要らない。</p>
 */
public final class Reachable {
    private static final String ENGINE = "io.github.bulixengine.";

    /** {@code owner} はエンジンの型の物ならその物、JDK の物ならそれを持つエンジンの物。 */
    private record From(Object parent, String field, Object owner) {
    }

    private final IdentityHashMap<Object, From> seen = new IdentityHashMap<>();
    private final ArrayDeque<Object> todo = new ArrayDeque<>();
    private final Set<Class<?>> edge;

    private Reachable(Object root, Set<Class<?>> edge) {
        this.edge = edge;
        visit(root, null, "");
        for (Object o; (o = todo.poll()) != null; ) if (!onEdge(o)) expand(o);
    }

    private boolean onEdge(Object o) {
        for (Class<?> c : edge) if (c.isInstance(o)) return true;
        return false;
    }

    /** {@code root} から届く物。型 {@code edge}（とその下の型）の物の先はたどらない（{@code root} がその型でも）。 */
    public static Reachable from(Object root, Class<?>... edge) {
        return new Reachable(root, Set.of(edge));
    }

    /** 届いた物の数。 */
    public int count() {
        return seen.size();
    }

    /** 物 {@code o} への道（届かなければ空）。 */
    public Optional<String> pathTo(Object o) {
        return seen.containsKey(o) ? Optional.of(path(o)) : Optional.empty();
    }

    /** 型の名前が {@code prefix} で始まる物のうち、いちばん近い 1 つへの道（無ければ空）。 */
    public Optional<String> pathToType(String prefix) {
        return seen.keySet().stream().filter(o -> o.getClass().getName().startsWith(prefix)).map(this::path).min(Comparator.comparingInt(String::length));
    }

    /**
     * 同じ手順で中身だけを増やして作った {@code larger} の方が多く届く型（数か長さ。多い順に {@code limit} 個まで、道を添えて）。空なら、届く物は
     * 中身の量に依らない。
     *
     * @param own 取っ手が持っていてよい物の型の名前の頭（{@code core.l2_document.dom} など）。その型の物と、それがじかに持つ JDK の物は数えない
     */
    public String growthIn(Reachable larger, int limit, String... own) {
        record Growth(String type, long count, long length) {
        }
        Map<String, long[]> before = sizes(own), after = larger.sizes(own);
        List<Growth> grown = new ArrayList<>();
        after.forEach((type, now) -> {
            long[] was = before.getOrDefault(type, new long[2]);
            if (now[0] > was[0] || now[1] > was[1]) grown.add(new Growth(type, now[0] - was[0], now[1] - was[1]));
        });
        grown.sort(Comparator.comparingLong(g -> -(g.count() * 16 + g.length())));
        StringBuilder out = new StringBuilder();
        for (Growth g : grown.subList(0, Math.min(limit, grown.size()))) {
            out.append("\n  ").append(g.type()).append(" +").append(g.count()).append(" 個 +").append(g.length()).append("\n    ").append(larger.path(larger.longest(g.type(), own)));
        }
        return out.toString();
    }

    /** 型ごとの、届いた物の数と、配列・文字列・ヒープの外のメモリの長さの和。 */
    private Map<String, long[]> sizes(String... own) {
        Map<String, long[]> out = new TreeMap<>();
        seen.forEach((o, from) -> {
            if (ownedBy(from, own)) return;
            long[] sum = out.computeIfAbsent(o.getClass().getTypeName(), k -> new long[2]);
            sum[0]++;
            sum[1] += length(o);
        });
        return out;
    }

    private static boolean ownedBy(From from, String... own) {
        if (from.owner() == null) return false;
        String type = from.owner().getClass().getName();
        for (String prefix : own) if (type.startsWith(ENGINE + prefix)) return true;
        return false;
    }

    private Object longest(String type, String... own) {
        Object best = null;
        long length = -1;
        for (Map.Entry<Object, From> e : seen.entrySet()) {
            Object o = e.getKey();
            if (o.getClass().getTypeName().equals(type) && length(o) > length && !ownedBy(e.getValue(), own)) {
                best = o;
                length = length(o);
            }
        }
        return best;
    }

    /** 根から {@code o} への道。 */
    private String path(Object o) {
        StringBuilder out = new StringBuilder();
        for (Object at = o; at != null; at = seen.get(at).parent()) {
            From from = seen.get(at);
            String name = at.getClass().getSimpleName();
            out.insert(0, (from.parent() == null ? "" : "." + from.field() + " → ") + (name.isEmpty() ? at.getClass().getName() : name));
        }
        return out.toString();
    }

    private void visit(Object o, Object parent, String field) {
        if (o == null || o instanceof Class || o instanceof ClassLoader || o instanceof Thread || o instanceof ThreadLocal || o instanceof Enum
                || o instanceof Reference || seen.containsKey(o)) return;
        seen.put(o, new From(parent, field, o.getClass().getName().startsWith(ENGINE) || parent == null ? o : seen.get(parent).owner()));
        todo.add(o);
    }

    private static long length(Object o) {
        if (o.getClass().isArray()) return Array.getLength(o);
        if (o instanceof CharSequence s) return s.length();
        return o instanceof Buffer b && b.isDirect() ? b.capacity() : 0;
    }

    private void expand(Object o) {
        if (o instanceof Object[] a) {
            for (int i = 0; i < a.length; i++) visit(a[i], o, "[" + i + "]");
        } else if (o instanceof Map<?, ?> m) {
            m.forEach((k, v) -> {
                if (!(o instanceof WeakHashMap)) visit(k, o, "key");
                visit(v, o, "value");
            });
        } else if (o instanceof Collection<?> c) {
            for (Object e : c) visit(e, o, "element");
        } else if (o instanceof AtomicReference<?> r) {
            visit(r.get(), o, "value");
        } else if (o instanceof Optional<?> v) {
            visit(v.orElse(null), o, "value");
        }
        for (Class<?> c = o.getClass(); c != null && !c.isArray() && !c.getName().startsWith("java.") && !c.getName().startsWith("jdk.") && !c.getName().startsWith("sun."); c = c.getSuperclass()) {
            for (Field f : FIELDS.get(c)) {
                try {
                    visit(f.get(o), o, f.getName());
                } catch (IllegalAccessException e) {
                    throw new AssertionError(e);
                }
            }
        }
    }

    /** 型ごとの、参照を持つ欄。 */
    private static final ClassValue<Field[]> FIELDS = new ClassValue<>() {
        @Override
        protected Field[] computeValue(Class<?> type) {
            return java.util.Arrays.stream(type.getDeclaredFields())
                    .filter(f -> !Modifier.isStatic(f.getModifiers()) && !f.getType().isPrimitive() && f.trySetAccessible()).toArray(Field[]::new);
        }
    };
}
