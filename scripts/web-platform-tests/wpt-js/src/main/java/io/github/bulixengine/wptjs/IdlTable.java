package io.github.bulixengine.wptjs;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Web IDL と公開 Java API の対応表（{@code core/src/test/resources/architecture_guards/web-idl-mapping.txt}。ビルドが資源へ写す。BX-361A の {@code WebIdlMappingTest} が署名を検査する）
 * から、JS の束縛が作るインターフェース・属性・操作・定数・コンストラクターを読む。束縛はこの表だけに従い、試験ごとの分岐を持たない。
 *
 * <p>行の形: 型の行 {@code Node | interface Node : EventTarget; Node includes …}、メンバーの行 {@code Node#appendChild(Node) | Node.appendChild()}
 * （{@code ()} で終われば操作、大文字だけなら定数、それ以外は属性で {@code set} で始まる Java のメソッドが書き手）、コンストラクターの行
 * {@code Window#newEvent(String) | new Event()}。</p>
 */
final class IdlTable {

    /** 名前と動きが Web の標準と同じ棚（エンジンの {@code PublicFaces.WEB} と同じ。表は型の単純名だけを書く）。 */
    private static final List<String> SHELVES = List.of("dom", "event", "transfer", "cssom", "selection", "canvas", "form", "html", "observer");

    /** JS のインターフェース（{@code interface X}）か mixin。 */
    static final class Iface {
        final String name;
        final Class<?> java;
        final boolean mixin;
        String parent;
        final List<String> includes = new ArrayList<>();
        final Map<String, Attr> attrs = new LinkedHashMap<>();
        final Map<String, List<Method>> ops = new LinkedHashMap<>();
        final Map<String, Object> constants = new LinkedHashMap<>();
        /** コンストラクター（realm の Window の {@code newX}）。無ければ {@code new X()} は TypeError。 */
        final List<Executable> constructors = new ArrayList<>();

        Iface(String name, Class<?> java, boolean mixin) {
            this.name = name;
            this.java = java;
            this.mixin = mixin;
        }
    }

    static final class Attr {
        Method getter;
        Method setter;
    }

    /** JS の名前（IDL のインターフェース名）→ インターフェース。 */
    final Map<String, Iface> byName = new LinkedHashMap<>();
    /** Java の型 → JS のインターフェース（mixin を含む）。 */
    final Map<Class<?>, Iface> byJava = new LinkedHashMap<>();
    /** 辞書の型（{@code dictionary X}）。 */
    final List<Class<?>> dictionaries = new ArrayList<>();

    /** 辞書の鍵 1 つを Java で書く口（{@code owner} は辞書の型・その組み立て口。{@code of} は static）。 */
    record DictKey(String key, Class<?> owner, Method method) {}

    /** 辞書の型 → JS の字句の鍵ごとの Java の口（対応表の JS の欄 {@code { key: … }} から）。 */
    final Map<Class<?>, List<DictKey>> dictionaryKeys = new LinkedHashMap<>();

    private static final java.util.regex.Pattern DICT_KEY = java.util.regex.Pattern.compile("\\{ (\\w+): [^,}]+ \\}");

    static IdlTable read(List<String> lines) {
        IdlTable t = new IdlTable();
        List<String[]> members = new ArrayList<>();
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] f = line.split(" \\| ", -1);
            if (f.length < 3) continue;
            if (f[0].contains("#")) members.add(f);
            else if (f[0].contains("$")) continue; // 辞書の組み立て口（メンバーの行だけ読む）
            else t.type(f[0].strip(), f[1].strip());
        }
        for (String[] f : members) t.member(f[0].strip(), f[1].strip(), f[2].strip());
        return t;
    }

    private void type(String javaName, String idl) {
        Class<?> cls = load(javaName);
        if (idl.startsWith("dictionary ")) {
            if (!javaName.contains("$")) dictionaries.add(cls);
            return;
        }
        boolean mixin = idl.startsWith("interface mixin ");
        if (!idl.startsWith("interface ")) return; // callback・iterable の組は型を作らない（関数・配列へ変換する）
        String head = idl.substring(mixin ? "interface mixin ".length() : "interface ".length());
        String[] parts = head.split(";");
        String[] decl = parts[0].split(":");
        Iface i = new Iface(decl[0].strip(), cls, mixin);
        if (decl.length > 1) i.parent = decl[1].strip();
        for (int k = 1; k < parts.length; k++) {
            String inc = parts[k].strip();
            int at = inc.indexOf(" includes ");
            if (at < 0) continue;
            for (String m : inc.substring(at + " includes ".length()).split(",")) i.includes.add(m.strip());
        }
        byName.put(i.name, i);
        byJava.put(cls, i);
    }

    private void member(String java, String idl, String js) {
        int hash = java.indexOf('#');
        Class<?> owner = load(java.substring(0, hash));
        String sig = java.substring(hash + 1);
        java.util.regex.Matcher key = DICT_KEY.matcher(js);
        if (key.matches() && sig.contains("(") && !sig.startsWith("<init>")) { // 辞書の字句の 1 つの鍵（{ capture: flag } など）
            Class<?> dict = owner.getEnclosingClass() != null ? owner.getEnclosingClass() : owner;
            dictionaryKeys.computeIfAbsent(dict, k -> new ArrayList<>()).add(new DictKey(key.group(1), owner, method(owner, sig)));
            return;
        }
        if (idl.startsWith("new ")) { // コンストラクター（Window の newX）。辞書・例外の Java のコンストラクターは使わない
            String target = idl.substring(4, idl.indexOf('('));
            Iface i = byName.get(target);
            if (i != null && !sig.startsWith("<init>")) i.constructors.add(method(owner, sig));
            return;
        }
        if (idl.startsWith("stringifier")) {
            Iface i = byJava.get(owner);
            if (i != null) i.ops.computeIfAbsent("toString", k -> new ArrayList<>()).add(method(owner, sig));
            return;
        }
        int dot = idl.indexOf('.');
        if (dot < 0 || idl.contains(" ")) return; // 辞書の字句・iterable
        Iface i = byName.get(idl.substring(0, dot));
        if (i == null) return;
        String name = idl.substring(dot + 1);
        if (name.endsWith("()")) {
            i.ops.computeIfAbsent(name.substring(0, name.length() - 2), k -> new ArrayList<>()).add(method(owner, sig));
        } else if (!sig.contains("(")) {
            i.constants.put(name, constant(owner, sig));
        } else {
            Method m = method(owner, sig);
            Attr a = i.attrs.computeIfAbsent(name, k -> new Attr());
            if (m.getName().startsWith("set") && m.getParameterCount() == 1) a.setter = m;
            else a.getter = m;
        }
    }

    private static Object constant(Class<?> owner, String name) {
        try {
            Field f = owner.getField(name);
            if (!Modifier.isStatic(f.getModifiers())) throw new IllegalStateException(name);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("定数が無い: " + owner.getName() + "#" + name, e);
        }
    }

    /** {@code name(T1,T2)} の公開のメソッド（引数の型は単純名か {@code A$B}）。 */
    static Method method(Class<?> owner, String sig) {
        String name = sig.substring(0, sig.indexOf('('));
        String args = sig.substring(sig.indexOf('(') + 1, sig.length() - 1);
        List<String> want = args.isEmpty() ? List.of() : Arrays.asList(args.split(","));
        for (Method m : owner.getMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != want.size()) continue;
            boolean ok = true;
            Class<?>[] p = m.getParameterTypes();
            for (int k = 0; k < p.length && ok; k++) ok = simple(p[k]).equals(want.get(k).strip());
            if (ok) return m;
        }
        throw new IllegalStateException("対応表のメソッドが無い: " + owner.getName() + "#" + sig);
    }

    static String simple(Class<?> c) {
        if (c.isArray()) return simple(c.getComponentType()) + "[]";
        String n = c.getName();
        return n.substring(n.lastIndexOf('.') + 1);
    }

    private static Class<?> load(String javaName) {
        for (String shelf : SHELVES) {
            try {
                return Class.forName("io.github.bulixengine.api." + shelf + "." + javaName);
            } catch (ClassNotFoundException e) {
                // 次の棚を見る
            }
        }
        throw new IllegalStateException("対応表の型が api の Web の棚に無い: " + javaName);
    }

    /** {@code ops} の多重定義の最少の引数の数（JS の関数の {@code length}）。 */
    static int minArgs(List<? extends Executable> overloads) {
        int min = Integer.MAX_VALUE;
        for (Executable e : overloads) min = Math.min(min, e.isVarArgs() ? e.getParameterCount() - 1 : e.getParameterCount());
        return min == Integer.MAX_VALUE ? 0 : min;
    }

    /** IDL の継承の深さ（いちばん具体的な型を選ぶ）。 */
    int depth(Iface i) {
        int d = 0;
        for (Iface p = i; p != null && p.parent != null; p = byName.get(p.parent)) d++;
        return d;
    }

    /** Java の型がコンストラクタを持つか（辞書の変換で使う）。 */
    static Constructor<?> noArgConstructor(Class<?> c) {
        try {
            return c.getConstructor();
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    /** 束縛（{@code bindings.js}）へ渡す定義（JSON）。 */
    String toJson() {
        StringBuilder sb = new StringBuilder("{\"interfaces\":[");
        boolean first = true;
        for (Iface i : byName.values()) {
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"name\":").append(q(i.name)).append(",\"mixin\":").append(i.mixin)
                    .append(",\"parent\":").append(i.parent == null ? "null" : q(i.parent))
                    .append(",\"constructible\":").append(!i.constructors.isEmpty())
                    .append(",\"ctorLength\":").append(minArgs(i.constructors))
                    .append(",\"includes\":[");
            for (int k = 0; k < i.includes.size(); k++) sb.append(k > 0 ? "," : "").append(q(i.includes.get(k)));
            sb.append("],\"attrs\":[");
            boolean f2 = true;
            for (Map.Entry<String, Attr> a : i.attrs.entrySet()) {
                if (a.getValue().getter == null) continue;
                sb.append(f2 ? "" : ",").append("{\"name\":").append(q(a.getKey())).append(",\"setter\":").append(a.getValue().setter != null).append('}');
                f2 = false;
            }
            sb.append("],\"ops\":[");
            f2 = true;
            for (Map.Entry<String, List<Method>> o : i.ops.entrySet()) {
                sb.append(f2 ? "" : ",").append("{\"name\":").append(q(o.getKey())).append(",\"length\":").append(minArgs(o.getValue())).append('}');
                f2 = false;
            }
            sb.append("],\"constants\":{");
            f2 = true;
            for (Map.Entry<String, Object> c : i.constants.entrySet()) {
                sb.append(f2 ? "" : ",").append(q(c.getKey())).append(':').append(c.getValue() instanceof Number n ? n.toString() : q(String.valueOf(c.getValue())));
                f2 = false;
            }
            sb.append("}}");
        }
        return sb.append("]}").toString();
    }

    private static String q(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
