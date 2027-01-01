package io.github.bulixengine.architecture_guards.public_surface;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 公開の面（BX-421。計画書 §2.5）と、棚の間で許す依存の向き。公開 API の番人（{@link CoreApiBoundaryTest}・{@link ApiSignatureTest}・{@link PublicApiMigrationTest}・
 * {@link PublicApiLeakTest}）が同じ一覧を見る。
 *
 * <p>面は 2 つ: 呼ぶ側の {@code api} と、機能や装置を作って差し込む側の {@code spi}。その下は機能ごとの棚（パッケージ）で、読む順は無い。棚を足したら {@link #ALLOWED} に
 * 行を足し、案内（{@code package-info.java}）を書く。</p>
 */
public final class PublicFaces {
    private PublicFaces() {}

    public static final String ROOT = "io.github.bulixengine.";

    /** 公開の面の根（{@code ROOT} からの名前）。 */
    public static final List<String> PACKAGES = List.of("api", "spi");

    /**
     * 公開の型と実装をつなぐ橋（{@code EnginePlatform} と、それが受け渡す型。BX-367D）。モジュールが export しない。公開のどの棚の署名もここを名指さない。公開の型の本体からの
     * 参照は {@link PublicApiLeakTest#BRIDGE_REFERENCES} の組だけ。
     */
    static final String BRIDGE = "api_bridge";

    /** 名前と動きが Web の標準（Web IDL）と同じ棚。 */
    static final Set<String> WEB = Set.of("api.dom", "api.event", "api.transfer", "api.cssom", "api.selection", "api.canvas", "api.form", "api.html", "api.observer");

    /** 装置を作る側の棚（GPU・窓・動画と音・資源の閉じ方）。 */
    static final Set<String> DEVICES = Set.of("spi.gpu", "spi.gpu.description", "spi.window", "spi.media", "spi.lifetime");

    /** 棚ごとに名指してよい棚（自分自身は常に許す）。{@link #BRIDGE} は全てを見てよい。 */
    static final Map<String, Set<String>> ALLOWED;

    static {
        Set<String> scene = Set.of("api.scene3d", "api.scene3d.animation", "api.scene3d.camera", "api.scene3d.light", "api.scene3d.material", "api.scene3d.math");
        Set<String> extensions = Set.of("spi", "spi.element", "spi.font", "spi.image");
        Set<String> views = Set.of("api", "api.accessibility", "api.frame", "api.input");
        Map<String, Set<String>> m = new LinkedHashMap<>();
        for (String s : WEB) m.put(s, WEB);
        m.put("api.signal", Set.of());
        m.put("api.ui", union(WEB, Set.of("api.signal")));
        m.put("api.ui.css", union(WEB, Set.of("api.signal", "api.ui")));
        for (String s : scene) m.put(s, union(WEB, scene));
        for (String s : extensions) m.put(s, union(WEB, extensions));
        for (String s : DEVICES) m.put(s, union(DEVICES, Set.of("api.frame", "api.input")));
        for (String s : views) m.put(s, union(union(WEB, views), union(extensions, DEVICES)));
        m.put("api.devtools", union(WEB, views));
        Set<String> all = union(m.keySet(), Set.of("api.testing"));
        m.put("api.testing", all);
        m.put(BRIDGE, all);
        ALLOWED = java.util.Collections.unmodifiableMap(m);
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> out = new LinkedHashSet<>(a);
        out.addAll(b);
        return out;
    }

    /** 型の鍵（{@code api.dom.Element$Inner}）の棚。 */
    static String shelfOf(String key) {
        return key.substring(0, key.lastIndexOf('.'));
    }

    /** 型の名前（点か {@code /} の区切り）が Web の標準の棚の下か。{@code Subscription} は購読をやめる取っ手で、標準には無い。 */
    public static boolean isWeb(String className) {
        String n = className.replace('/', '.');
        return n.startsWith(ROOT) && WEB.contains(shelfOf(n.substring(ROOT.length()))) && !n.endsWith(".Subscription");
    }

    /** 台帳の「段」の欄に書ける値（公開範囲を固めた BX-359 の後で移す段）。 */
    static final Set<String> STAGES = Set.of("BX-360", "BX-361A", "BX-361C", "BX-362A", "BX-362B", "BX-362C", "BX-363A", "BX-363B", "BX-363C",
            "BX-364A", "BX-364B", "BX-361D", "BX-361E", "BX-361F", "BX-361G", "BX-365A", "BX-365B", "BX-365D", "BX-365E", "BX-365F", "BX-366A", "BX-366B", "BX-366C", "BX-366D", "BX-373", "BX-374", "BX-376", "BX-397", "BX-213A", "BX-213I", "BX-213J", "BX-213K", "BX-213M", "BX-213N", "BX-382", "BX-398", "BX-404", "BX-222A", "BX-421", "BX-407C");

    /**
     * 済んだ段。この段の行は型を棚のパッケージへ移し終え（鍵のパッケージが棚の名前）、移行先は「済み」で始める。済んでいない仕事は後の段の行にする
     * （段を済ませたのに旧い場所の型や残りの仕事を黙って残さない）。
     */
    static final Set<String> DONE_STAGES = Set.of("BX-360", "BX-361A", "BX-361C", "BX-362A", "BX-362B", "BX-362C", "BX-363A", "BX-363B", "BX-363C",
            "BX-364A", "BX-364B", "BX-361D", "BX-361E", "BX-361F", "BX-361G", "BX-365A", "BX-365B", "BX-365D", "BX-365E", "BX-365F", "BX-366A", "BX-366B", "BX-366C", "BX-366D", "BX-373", "BX-374", "BX-376", "BX-397", "BX-213A", "BX-213I", "BX-213J", "BX-213K", "BX-213M", "BX-213N", "BX-382", "BX-398", "BX-404", "BX-222A", "BX-421", "BX-407C");

    /** 道（{@code io/github/bulixengine/api/View.java} の形。区切りは {@code /}）が公開のパッケージの下か（構造の番人が公開の面を外す）。 */
    public static boolean isPublicPath(String path) {
        for (String p : PACKAGES) if (path.contains((ROOT + p).replace('.', '/') + "/")) return true;
        return false;
    }

    /** 型の名前（{@code a.b.C$D}）が公開のパッケージの下か。 */
    public static boolean isPublic(String className) {
        for (String p : PACKAGES) if (className.startsWith(ROOT + p + ".")) return true;
        return false;
    }

    /** 公開の型の署名に出てよい、エンジンの外の型（JDK だけ。第三者のライブラリの型は出さない）。 */
    static boolean isPlatformJdk(String className) {
        return className.startsWith("java.") || className.startsWith("javax.");
    }

    /** {@code root}（ソースの根）の下にある公開のパッケージの木（無い面は飛ばす）。 */
    static List<Path> existingPackageDirs(Path root) {
        List<Path> out = new ArrayList<>();
        for (String p : PACKAGES) {
            Path dir = root.resolve((ROOT + p).replace('.', '/'));
            if (Files.isDirectory(dir)) out.add(dir);
        }
        return out;
    }

    static boolean exposed(int modifiers) {
        return Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers);
    }

    /**
     * 1 つの型の署名の部品ごとに、名指す型（総称の引数・境界・配列の要素・上位の型・throws を辿る）。鍵は {@code ""} が型の宣言
     * （上位の型・型の引数の境界）、ほかはメンバーの名前（コンストラクタは {@code <init>}）。注釈は署名に数えない。
     */
    static Map<String, Set<Class<?>>> signatureParts(Class<?> c) {
        Map<String, Set<Class<?>>> out = new LinkedHashMap<>();
        Set<Class<?>> head = new LinkedHashSet<>();
        if (c.getGenericSuperclass() != null) walk(c.getGenericSuperclass(), head, new LinkedHashSet<>());
        for (Type t : c.getGenericInterfaces()) walk(t, head, new LinkedHashSet<>());
        for (TypeVariable<?> v : c.getTypeParameters()) walk(v, head, new LinkedHashSet<>());
        out.put("", head);
        for (Constructor<?> k : c.getDeclaredConstructors()) {
            if (exposed(k.getModifiers()) && !k.isSynthetic()) executable(k, "<init>", out);
        }
        for (Method m : c.getDeclaredMethods()) {
            if (!exposed(m.getModifiers()) || m.isSynthetic() || m.isBridge()) continue;
            Set<Class<?>> s = executable(m, m.getName(), out);
            walk(m.getGenericReturnType(), s, new LinkedHashSet<>());
        }
        for (Field f : c.getDeclaredFields()) {
            if (exposed(f.getModifiers()) && !f.isSynthetic()) walk(f.getGenericType(), out.computeIfAbsent(f.getName(), k -> new LinkedHashSet<>()), new LinkedHashSet<>());
        }
        return out;
    }

    private static Set<Class<?>> executable(Executable e, String name, Map<String, Set<Class<?>>> out) {
        Set<Class<?>> s = out.computeIfAbsent(name, k -> new LinkedHashSet<>());
        for (Type t : e.getGenericParameterTypes()) walk(t, s, new LinkedHashSet<>());
        for (Type t : e.getGenericExceptionTypes()) walk(t, s, new LinkedHashSet<>());
        for (TypeVariable<?> v : e.getTypeParameters()) walk(v, s, new LinkedHashSet<>());
        return s;
    }

    /** 型の式を辿って、名指す型（配列はその要素）を集める。型の変数は境界を 1 度だけ辿る（再帰の境界 {@code T extends C<T>}）。 */
    static void walk(Type t, Set<Class<?>> out, Set<TypeVariable<?>> seen) {
        if (t instanceof Class<?> c) {
            while (c.isArray()) c = c.getComponentType();
            if (!c.isPrimitive()) out.add(c);
        } else if (t instanceof ParameterizedType p) {
            walk(p.getRawType(), out, seen);
            if (p.getOwnerType() != null) walk(p.getOwnerType(), out, seen);
            for (Type a : p.getActualTypeArguments()) walk(a, out, seen);
        } else if (t instanceof WildcardType w) {
            for (Type b : w.getUpperBounds()) walk(b, out, seen);
            for (Type b : w.getLowerBounds()) walk(b, out, seen);
        } else if (t instanceof TypeVariable<?> v) {
            if (seen.add(v)) for (Type b : v.getBounds()) walk(b, out, seen);
        } else if (t instanceof GenericArrayType g) {
            walk(g.getGenericComponentType(), out, seen);
        }
    }

    /** 表に書く型の名前（{@code ROOT} を除いた {@code api.dom.Element$Inner}）。 */
    static String key(Class<?> c) {
        return c.getName().startsWith(ROOT) ? c.getName().substring(ROOT.length()) : c.getName();
    }
}
