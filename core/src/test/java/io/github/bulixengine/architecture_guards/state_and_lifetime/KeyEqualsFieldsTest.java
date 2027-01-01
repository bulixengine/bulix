package io.github.bulixengine.architecture_guards.state_and_lifetime;

import io.github.bulixengine.architecture_guards.ClassRefs;
import io.github.bulixengine.architecture_guards.MethodRefs;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.ref.WeakReference;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code equals} を手で書いた型（制約・内在サイズの文脈・スタイルの群など、記憶の鍵と、鍵の中の値）が、全ての欄を比べること（BX-399D）。欄を足して比べ忘れると、
 * 違う値が同じ鍵になって古い結果が残る。
 *
 * <p>型はクラスファイルから、欄は反射で集めるので、型か欄を足せば自動で対象になる（record の自動の {@code equals} は全ての欄を比べるので見ない）。
 * 確かめること: 全ての欄が同じ 2 つは等しくハッシュも同じ・1 つの欄だけ違えば等しくない・小数の欄は {@code NaN} どうしが等しく {@code 0} と {@code -0} が違う
 * （{@code Float.compare} と同じ。{@code ==} で比べると、{@code NaN} の鍵は 2 度と当たらず、ハッシュの違う 2 つが等しくなる）。比べない欄（控え・ほかの欄から
 * 決まる値）は理由と一緒に {@code key-uncompared-fields.txt} に載せる。</p>
 */
class KeyEqualsFieldsTest {
    private static final String CORE = "io/github/bulixengine/core";
    /** コンストラクタが長さを確かめる配列の欄（ほかは 1 つ）。 */
    private static final Map<String, Integer> LENGTHS = Map.of("l2_document.css.keyword_types.AnimationSpec.TransformTrack#pcts", 4, "l2_document.css.keyword_types.AnimationSpec.TransformTrack#values", 4,
            "l2_document.css.keyword_types.AnimationSpec.TransformTrack#easings", 4, "l4_paint.paint_item.gradient_paint.ShaderGradient#positions", 2, "l4_paint.paint_item.gradient_paint.ShaderGradient#colors", 2);

    private final List<Class<?>> all;
    private final Path root = ClassRefs.mainClasses();
    /** 比べない欄（{@code 型#欄}）と、1 つの欄だけで比べる型（{@code 型} → その欄）。 */
    private final Set<String> uncompared = new TreeSet<>();
    private final Map<String, String> byOneField = new TreeMap<>();
    private final Set<String> seen = new TreeSet<>();
    private final Map<String, Object> made = new HashMap<>();
    private final Set<String> making = new TreeSet<>();
    private int cycles;

    KeyEqualsFieldsTest() throws IOException {
        all = ClassRefs.types(CORE);
        try (var in = new BufferedReader(new InputStreamReader(getClass().getResourceAsStream("/architecture_guards/key-uncompared-fields.txt"), StandardCharsets.UTF_8))) {
            for (String l; (l = in.readLine()) != null; ) {
                if (l.isBlank() || l.startsWith("#")) continue;
                String[] p = l.split("\\|", 2);
                if (p.length < 2 || p[1].isBlank()) throw new IOException("理由が無い: " + l);
                String[] only = p[0].split("=", 2);
                if (only.length == 2) byOneField.put(only[0].trim(), only[1].trim());
                else uncompared.add(p[0].trim());
            }
        }
    }

    @Test
    void handWrittenEqualsComparesEveryField() throws Exception {
        List<String> wrong = new ArrayList<>();
        int types = 0;
        for (Class<?> t : all) {
            if (Modifier.isAbstract(t.getModifiers()) || t.isInterface() || t.isEnum() || t.isAnonymousClass() || !handWritten(t)) continue;
            types++;
            try {
                check(t, wrong);
            } catch (InvocationTargetException | RuntimeException | StackOverflowError e) {
                Throwable c = e instanceof InvocationTargetException i ? i.getCause() : e;
                wrong.add(name(t) + ": 確かめられない " + c + Arrays.stream(c.getStackTrace()).limit(3).toList());
            }
        }
        assertTrue(types > 60, "型を集められていない: " + types);
        Set<String> stale = new TreeSet<>(uncompared);
        stale.addAll(byOneField.keySet());
        stale.removeAll(seen);
        assertAll(() -> assertEquals("", String.join("\n", wrong), "比べていない欄か、比べ方の違う欄（控えなどは key-uncompared-fields.txt に理由を書く）"),
                () -> assertEquals(Set.of(), stale, "key-uncompared-fields.txt の、もう無いか比べるようになった欄"));
    }

    /** 小数を整数の語へ詰める所。ここだけがビットを読む。 */
    private static final Map<String, String> PACKERS = new TreeMap<>(Map.ofEntries(
            Map.entry("core/l2_document/css/computed_style/StyleReader.java", "行の高さの詰めた語"),
            Map.entry("core/l1_base/primitives/gpu_buffers/PersistentVramBuffer.java", "GPU へ写す語（写した語と同じなら書かない）"),
            Map.entry("core/l1_base/primitives/css_units/PackedCssValue.java", "CSS の値の詰めた語"),
            Map.entry("core/l3_layout/layout_fragment/Baselines.java", "ベースラインと種類を詰めた語"),
            Map.entry("core/l4_paint/scene_building/draw_ops/DrawOps.java", "描画の命令の列"),
            Map.entry("core/l4_paint/scene_building/draw_ops/DrawOpsBuilder.java", "描画の命令の列"),
            Map.entry("core/l4_paint/scene_building/draw_ops/MetaWords.java", "描画の命令の付帯情報の列"),
            Map.entry("core/l4_paint/gpu_renderer/host_lent_device/LentFrame.java", "溜めた命令の数（同じビットで読み戻す）"),
            Map.entry("core/l1_base/scene3d/draw_batches/InstancedBatcher.java", "並べ替えの鍵に詰めた奥行き"),
            Map.entry("core/l1_base/text/font/ColorGlyphs.java", "字の大きさを詰めた鍵")));

    /**
     * 小数の鍵の比べ方は {@code Float.compare(a, b) == 0}（record の自動の {@code equals} と同じ）1 つだけで、ビットの比較を混ぜない（ハッシュは
     * {@code Float.hashCode}）。{@code floatToRawIntBits} は {@code NaN} のビットの違いまで分け、2 つを混ぜると同じ値の扱いが場所で変わる。
     */
    @Test
    void floatBitsAreReadOnlyToPackThem() throws IOException {
        Set<String> users = new TreeSet<>();
        ClassRefs.scan(root, CORE).forEach((file, refs) -> {
            for (ClassRefs.Member m : refs.members()) if (m.owner().equals("java/lang/Float") && m.name().startsWith("floatTo") && m.name().endsWith("IntBits")) users.add(file);
        });
        assertEquals(PACKERS.keySet(), users, "小数のビットを読む所（比べるなら Float.compare、ハッシュなら Float.hashCode を使う）");
    }

    private void check(Class<?> t, List<String> wrong) throws Exception {
        List<Field> fields = fields(t);
        made.clear();
        Map<Field, Object> one = new LinkedHashMap<>();
        for (Field f : fields) one.put(f, value(f, 1, 0));
        Object a = build(t, one);
        if (!a.equals(build(t, one))) wrong.add(name(t) + ": 全ての欄が同じでも等しくない");
        else if (a.hashCode() != build(t, one).hashCode()) wrong.add(name(t) + ": 等しいのにハッシュが違う");
        for (Field f : fields) {
            String name = name(t) + "#" + f.getName(), only = byOneField.get(name(t));
            if (only != null && !only.equals(f.getName())) {
                seen.add(name(t));
                continue;
            }
            Object other = value(f, 2, 0);
            if (other == null || other.equals(one.get(f))) {
                wrong.add(name + ": 違う値を作れない " + f.getGenericType());
                continue;
            }
            if (a.equals(build(t, with(one, f, other)))) {
                if (uncompared.contains(name)) seen.add(name);
                else wrong.add(name + ": 違っても等しい");
                continue;
            }
            Class<?> c = f.getType();
            if (c != float.class && c != double.class) continue;
            boolean single = c == float.class;
            Object nan = single ? (Object) Float.NaN : (Object) Double.NaN, zero = single ? (Object) 0f : (Object) 0d, minus = single ? (Object) (-0f) : (Object) (-0d);
            Object x = build(t, with(one, f, nan)), y = build(t, with(one, f, nan));
            if (!x.equals(y) || x.hashCode() != y.hashCode()) wrong.add(name + ": NaN どうしが等しくない");
            if (build(t, with(one, f, zero)).equals(build(t, with(one, f, minus)))) wrong.add(name + ": 0 と -0 が等しい");
        }
    }

    private static Map<Field, Object> with(Map<Field, Object> values, Field f, Object x) {
        Map<Field, Object> m = new LinkedHashMap<>(values);
        m.put(f, x);
        return m;
    }

    // ---- 型と欄

    /** 効く {@code equals} が {@code core} の型の手書きの物か（record の自動の物は {@code ObjectMethods} が結ぶ 1 命令だけで、呼び出しも欄の読みも無い）。 */
    private boolean handWritten(Class<?> t) throws Exception {
        Method m = t.getMethod("equals", Object.class);
        Class<?> d = m.getDeclaringClass();
        return d.getName().startsWith(CORE.replace('/', '.')) && !(d.isRecord() && generated(d));
    }

    private boolean generated(Class<?> record) throws IOException {
        return MethodRefs.of(root, record.getName().replace('.', '/')).get("equals").stream().allMatch(s -> s.kind() == MethodRefs.Kind.REF);
    }

    private static List<Field> fields(Class<?> t) {
        List<Field> out = new ArrayList<>();
        for (Class<?> c = t; c.getName().startsWith("io.github.bulixengine"); c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers()) && !f.isSynthetic()) out.add(f);
        }
        return out;
    }

    private static String name(Class<?> t) {
        return t.getName().substring(CORE.length() + 1).replace('$', '.');
    }

    // ---- 値

    /** 欄の値が {@code values} の {@code t}。 */
    private static Object build(Class<?> t, Map<Field, Object> values) throws Exception {
        if (t.isRecord()) {
            RecordComponent[] rc = t.getRecordComponents();
            Object[] args = new Object[rc.length];
            for (Map.Entry<Field, Object> e : values.entrySet()) {
                for (int i = 0; i < rc.length; i++) if (rc[i].getName().equals(e.getKey().getName())) args[i] = e.getValue();
            }
            Constructor<?> make = t.getDeclaredConstructor(Arrays.stream(rc).map(RecordComponent::getType).toArray(Class<?>[]::new));
            make.setAccessible(true);
            return make.newInstance(args);
        }
        Object o = blank(t);
        for (Map.Entry<Field, Object> e : values.entrySet()) {
            e.getKey().setAccessible(true);
            e.getKey().set(o, e.getValue());
        }
        return o;
    }

    /** コンストラクタを通さない {@code t}（欄は全て 0 か null）。 */
    private static Object blank(Class<?> t) throws Exception {
        return sun.reflect.ReflectionFactory.getReflectionFactory().newConstructorForSerialization(t, Object.class.getDeclaredConstructor()).newInstance();
    }

    /** 欄 {@code f} の {@code seed} 番目の値。 */
    private Object value(Field f, int seed, int depth) throws Exception {
        Object v = value(f.getGenericType(), seed, depth);
        int n = LENGTHS.getOrDefault(name(f.getDeclaringClass()) + "#" + f.getName(), 1);
        if (n == 1) return v;
        Object a = Array.newInstance(f.getType().getComponentType(), n);
        for (int i = 0; i < n; i++) Array.set(a, i, Array.get(v, 0));
        return a;
    }

    /** 型 {@code type} の {@code seed} 番目の値（番号が違えば等しくない値。同じ番号は同じ物）。{@code depth} は同じ物かで比べる型の入れ子の深さ。 */
    private Object value(Type type, int seed, int depth) throws Exception {
        String key = type.getTypeName() + "/" + seed;
        Object v = made.get(key);
        if (v != null) return v;
        if (!making.add(key)) {
            cycles++;
            throw new Cycle();
        }
        int before = cycles;
        try {
            v = create(type, seed, depth);
        } finally {
            making.remove(key);
        }
        if (cycles == before) made.put(key, v); // 途中で切った値は、ほかの所では使わない
        return v;
    }

    /** 自分を含む型（セレクタの中のセレクタなど）を作りかけている。並びは空に、欄は null にして切る。 */
    private static final class Cycle extends RuntimeException { }

    private Object create(Type type, int seed, int depth) throws Exception {
        Class<?> c = type instanceof ParameterizedType p ? (Class<?>) p.getRawType() : type instanceof Class<?> k ? k : Object.class;
        Type[] args = type instanceof ParameterizedType p ? p.getActualTypeArguments() : new Type[]{Object.class, Object.class};
        if (c == boolean.class || c == Boolean.class) return seed % 2 == 1;
        if (c == int.class || c == Integer.class) return seed;
        if (c == long.class || c == Long.class) return (long) seed;
        if (c == byte.class || c == Byte.class) return (byte) seed;
        if (c == short.class || c == Short.class) return (short) seed;
        if (c == char.class || c == Character.class) return (char) ('a' + seed);
        if (c == float.class || c == Float.class) return (float) seed;
        if (c == double.class || c == Double.class) return (double) seed;
        if (c == String.class || c == Object.class || c == CharSequence.class) return "s" + seed;
        if (c == WeakReference.class) return new WeakReference<>(value(args[0], seed, depth)); // 指す物は made が持つ
        if (c == BitSet.class) return BitSet.valueOf(new long[]{seed});
        if (c == io.github.bulixengine.extension.SurfaceImage.class) { // 画素の数を大きさにそろえる
            return io.github.bulixengine.extension.SurfaceImage.of(seed + 1, 1, new int[seed + 1]);
        }
        if (c.isEnum()) return c.getEnumConstants()[seed % c.getEnumConstants().length];
        if (c.isArray()) {
            Object a = Array.newInstance(c.getComponentType(), 1);
            Array.set(a, 0, value(c.getComponentType(), seed, depth));
            return a;
        }
        if (c == List.class || c == Collection.class) {
            try {
                return List.of(value(args[0], seed, depth));
            } catch (Cycle e) {
                return List.of();
            }
        }
        if (c == Set.class) return Set.of(value(args[0], seed, depth));
        if (c == Map.class) return Map.of(value(args[0], seed, depth), value(args[1], seed, depth));
        if (c.isInterface() || Modifier.isAbstract(c.getModifiers())) {
            for (Class<?> k : all) {
                if (c != k && c.isAssignableFrom(k) && !k.isInterface() && !Modifier.isAbstract(k.getModifiers()) && !k.isAnonymousClass()) return value(k, seed, depth);
            }
            if (c.isInterface()) {
                return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{c}, (o, m, a) -> switch (m.getName()) {
                    case "equals" -> o == a[0];
                    case "hashCode" -> seed;
                    default -> c.getSimpleName() + seed;
                });
            }
        }
        if (!c.getName().startsWith("io.github.bulixengine")) throw new IllegalStateException("値の作り方を決めていない型 " + type);
        boolean identity = c.getMethod("equals", Object.class).getDeclaringClass() == Object.class; // 同じ物かで比べる型は、作れる欄だけ埋める
        if (identity && depth >= 2) return blank(c);
        Map<Field, Object> values = new LinkedHashMap<>();
        for (Field f : fields(c)) {
            try {
                values.put(f, value(f, seed, identity ? depth + 1 : depth));
            } catch (Cycle e) {
                // null のまま
            } catch (IllegalStateException e) {
                if (!identity) throw e;
            }
        }
        return build(c, values);
    }
}
