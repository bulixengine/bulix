package io.github.bulixengine.wptjs;

import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.event.EventListener;
import java.lang.reflect.Array;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.graalvm.polyglot.PolyglotException;
import org.graalvm.polyglot.Value;

/**
 * JS の値と公開 Java API の値の変換（Web IDL §3.2 の型の変換）と、多重定義の選び方（§3.6 の overload resolution を引数の数と型の合い方で
 * 簡単にしたもの）。ラッパーは Java の同じオブジェクトに同じ JS のオブジェクトを返し（{@link JsRealm#wrappers}）、関数は同じ JS の関数に同じ
 * Java のコールバックを返す（{@code removeEventListener} が同じリスナーを見つける）。
 */
final class JsValues {

    /** 引数を IDL の型へ直せない（JS の TypeError にする）。 */
    static final class ConversionError extends RuntimeException {
        ConversionError(String message) {
            super(message);
        }
    }

    private final JsRealm realm;
    private final IdlTable idl;
    private Value makeWrapper, unwrap, isWrapper, newArray, enqueueJob, callListener, toNumber, toStringValue, toBoolean, isCallable;
    private Value global;
    private final Map<Class<?>, String> interfaceOf = new HashMap<>();
    private final Map<Class<?>, Map<Value, Object>> callbacks = new HashMap<>();

    JsValues(JsRealm realm, IdlTable idl) {
        this.realm = realm;
        this.idl = idl;
    }

    void hooks(Value h) {
        makeWrapper = h.getMember("makeWrapper");
        unwrap = h.getMember("unwrap");
        isWrapper = h.getMember("isWrapper");
        newArray = h.getMember("newArray");
        enqueueJob = h.getMember("enqueueJob");
        callListener = h.getMember("callListener");
        toNumber = h.getMember("toNumber");
        toStringValue = h.getMember("toStringValue");
        toBoolean = h.getMember("toBoolean");
        isCallable = h.getMember("isCallable");
        global = h.getMember("global");
    }

    // ---- 表の引き ----

    IdlTable.Attr attr(String iface, String name) {
        IdlTable.Iface i = idl.byName.get(iface);
        return i == null ? null : i.attrs.get(name);
    }

    List<Method> ops(String iface, String name) {
        IdlTable.Iface i = idl.byName.get(iface);
        return i == null ? List.of() : i.ops.getOrDefault(name, List.of());
    }

    List<Executable> constructors(String iface) {
        IdlTable.Iface i = idl.byName.get(iface);
        return i == null ? List.of() : i.constructors;
    }

    List<Value> list(Value args) {
        List<Value> out = new ArrayList<>();
        for (long k = 0; k < args.getArraySize(); k++) out.add(args.getArrayElement(k));
        while (!out.isEmpty() && out.getLast().isNull() && isUndefined(out.getLast())) out.removeLast(); // 後ろの undefined は省いた引数
        return out;
    }

    private static boolean isUndefined(Value v) {
        return v.isNull() && "undefined".equals(v.toString());
    }

    Value newArray() {
        return newArray.execute();
    }

    void enqueueJob(Runnable task) {
        enqueueJob.execute(task);
    }

    // ---- 多重定義 ----

    /** 引数の数が合う多重定義のうち、型がいちばん合うもの。数が合わなければ引数の少ないもの（余りは捨てる）。 */
    Executable select(List<? extends Executable> overloads, List<Value> args) {
        Executable best = null;
        int bestScore = -1;
        for (Executable e : overloads) {
            int n = e.getParameterCount();
            boolean fitsCount = e.isVarArgs() ? args.size() >= n - 1 : args.size() == n;
            if (!fitsCount) continue;
            int score = score(e, args);
            if (score > bestScore) {
                best = e;
                bestScore = score;
            }
        }
        if (best != null) return best;
        for (Executable e : overloads) { // 引数が多い: 取れるだけ取る多重定義
            if (e.getParameterCount() < args.size() && (best == null || e.getParameterCount() > best.getParameterCount())) best = e;
        }
        return best;
    }

    private int score(Executable e, List<Value> args) {
        Class<?>[] p = e.getParameterTypes();
        int total = 0;
        for (int k = 0; k < args.size() && k < p.length; k++) {
            Class<?> type = e.isVarArgs() && k >= p.length - 1 ? p[p.length - 1].getComponentType() : p[k];
            int s = fits(type, args.get(k));
            if (s == 0) return -1;
            total += s;
        }
        return total;
    }

    private int fits(Class<?> p, Value v) {
        if (p == boolean.class || p == Boolean.class) return v.isBoolean() ? 3 : 1;
        if (p.isPrimitive() || Number.class.isAssignableFrom(p)) return v.isNumber() ? 3 : 1;
        if (p == String.class) return v.isString() ? 3 : 1;
        if (isCallback(p)) return isCallable.execute(v).asBoolean() ? 3 : v.isNull() ? 1 : 0;
        if (idl.dictionaries.contains(p)) return v.isNull() || (v.hasMembers() && !wrapper(v)) ? 2 : 0;
        if (idl.byJava.containsKey(p)) {
            if (v.isNull()) return 1;
            return wrapper(v) && p.isInstance(unwrapHost(v)) ? 3 : 0;
        }
        if (List.class.isAssignableFrom(p) || p.isArray()) return v.hasArrayElements() ? 2 : 0;
        return 1;
    }

    private boolean wrapper(Value v) {
        return !v.isNull() && isWrapper.execute(v).asBoolean();
    }

    private Object unwrapHost(Value v) {
        Value h = unwrap.execute(v);
        return h.isNull() ? null : h.asHostObject();
    }

    private static boolean isCallback(Class<?> p) {
        return p.isInterface() && p.isAnnotationPresent(FunctionalInterface.class) || p == Runnable.class || p == EventListener.class;
    }

    // ---- JS → Java ----

    Object[] toJavaArgs(Executable m, List<Value> args) {
        Class<?>[] p = m.getParameterTypes();
        Type[] g = m.getGenericParameterTypes();
        Object[] out = new Object[p.length];
        for (int k = 0; k < p.length; k++) {
            if (m.isVarArgs() && k == p.length - 1) {
                Class<?> c = p[k].getComponentType();
                int n = Math.max(0, args.size() - k);
                Object arr = Array.newInstance(c, n);
                for (int j = 0; j < n; j++) Array.set(arr, j, toJava(c, c, args.get(k + j)));
                out[k] = arr;
            } else {
                out[k] = toJava(p[k], g[k], k < args.size() ? args.get(k) : null);
            }
        }
        return out;
    }

    Object toJava(Class<?> p, Type generic, Value v) {
        boolean missing = v == null || v.isNull();
        if (p == boolean.class || p == Boolean.class) return !missing && toBoolean.execute(v).asBoolean();
        if (p == int.class || p == Integer.class) return (int) toInt(v);
        if (p == long.class || p == Long.class) return toInt(v);
        if (p == short.class || p == Short.class) return (short) toInt(v);
        if (p == double.class || p == Double.class) return toDouble(v);
        if (p == float.class || p == Float.class) return (float) toDouble(v);
        if (p == String.class) {
            if (v == null || isUndefined(v)) return v == null ? null : "undefined";
            if (v.isNull()) return null;
            return v.isString() ? v.asString() : toStringValue.execute(v).asString();
        }
        if (isCallback(p)) return missing ? null : callback(p, v);
        if (idl.dictionaries.contains(p)) return dictionary(p, v);
        if (idl.byJava.containsKey(p)) {
            if (missing) return null;
            Object h = wrapper(v) ? unwrapHost(v) : null;
            if (!p.isInstance(h)) throw new ConversionError("parameter is not of type '" + idl.byJava.get(p).name + "'");
            return h;
        }
        if (List.class.isAssignableFrom(p)) {
            if (missing) return null;
            if (!v.hasArrayElements()) throw new ConversionError("value is not a sequence");
            Class<?> element = elementType(generic);
            List<Object> out = new ArrayList<>();
            for (long k = 0; k < v.getArraySize(); k++) out.add(toJava(element, element, v.getArrayElement(k)));
            return out;
        }
        if (p.isArray()) {
            if (missing) return null;
            Class<?> c = p.getComponentType();
            Object arr = Array.newInstance(c, (int) v.getArraySize());
            for (int k = 0; k < v.getArraySize(); k++) Array.set(arr, k, toJava(c, c, v.getArrayElement(k)));
            return arr;
        }
        return any(v);
    }

    private static Class<?> elementType(Type generic) {
        if (generic instanceof ParameterizedType pt && pt.getActualTypeArguments()[0] instanceof Class<?> c) return c;
        return Object.class;
    }

    /** IDL の {@code any}: 原始の値は Java の値、ラッパーは Java のオブジェクト、ほかは JS の値のまま（戻すと同じ値）。 */
    private Object any(Value v) {
        if (v == null || v.isNull()) return null;
        if (v.isBoolean()) return v.asBoolean();
        if (v.isString()) return v.asString();
        if (v.isNumber()) return v.fitsInInt() ? (Object) v.asInt() : (Object) v.asDouble();
        if (wrapper(v)) return unwrapHost(v);
        return v;
    }

    private double toDouble(Value v) {
        if (v == null) return Double.NaN;
        return v.isNumber() ? v.asDouble() : toNumber.execute(v).asDouble();
    }

    /** ToInt32 に近い整数化（NaN・無限は 0、小数は 0 の方へ切る）。 */
    private long toInt(Value v) {
        double d = toDouble(v);
        if (Double.isNaN(d) || Double.isInfinite(d)) return 0;
        return (long) d;
    }

    /** 辞書（対応表の JS の欄 {@code { key: … }} の口で組む）。組み立て口・書き手・{@code of} の順に使う。 */
    private Object dictionary(Class<?> d, Value v) {
        List<IdlTable.DictKey> keys = idl.dictionaryKeys.getOrDefault(d, List.of());
        try {
            Method builder = staticMethod(d, "builder");
            if (builder != null) {
                Object b = builder.invoke(null);
                for (IdlTable.DictKey k : keys) {
                    if (k.owner() == d || !present(v, k.key())) continue;
                    Method m = k.method();
                    b = m.invoke(b, toJavaArgs(m, List.of(v.getMember(k.key()))));
                }
                return b.getClass().getMethod("build").invoke(b);
            }
            if (IdlTable.noArgConstructor(d) != null) {
                Object o = d.getConstructor().newInstance();
                for (IdlTable.DictKey k : keys) {
                    if (Modifier.isStatic(k.method().getModifiers()) || !present(v, k.key())) continue;
                    k.method().invoke(o, toJava(k.method().getParameterTypes()[0], k.method().getGenericParameterTypes()[0], v.getMember(k.key())));
                }
                return o;
            }
            for (IdlTable.DictKey k : keys) {
                if (!Modifier.isStatic(k.method().getModifiers())) continue;
                Value x = present(v, k.key()) ? v.getMember(k.key()) : null;
                return k.method().invoke(null, toJavaArgs(k.method(), x == null ? List.of() : List.of(x)));
            }
        } catch (ReflectiveOperationException e) {
            Throwable c = e.getCause() != null ? e.getCause() : e;
            throw new ConversionError("dictionary " + d.getSimpleName() + ": " + c);
        }
        throw new ConversionError("dictionary " + d.getSimpleName() + " を組めない");
    }

    private static boolean present(Value v, String key) {
        return v != null && !v.isNull() && v.hasMembers() && v.hasMember(key) && !isUndefined(v.getMember(key));
    }

    private static Method staticMethod(Class<?> c, String name) {
        try {
            Method m = c.getMethod(name);
            return Modifier.isStatic(m.getModifiers()) ? m : null;
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    // ---- コールバック ----

    private Object callback(Class<?> type, Value fn) {
        Map<Value, Object> byFn = callbacks.computeIfAbsent(type, k -> new HashMap<>());
        Object cached = byFn.get(fn);
        if (cached != null) return cached;
        InvocationHandler h = (proxy, m, args) -> {
            if (m.getDeclaringClass() == Object.class) {
                return switch (m.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> "JS callback " + type.getSimpleName();
                };
            }
            if (m.isDefault()) return InvocationHandler.invokeDefault(proxy, m, args);
            return invokeJs(fn, type, args == null ? new Object[0] : args);
        };
        Object proxy = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, h);
        byFn.put(fn, proxy);
        return proxy;
    }

    /** JS の関数を呼ぶ（HTML の call a user object's operation）。捕まらなかった例外は報告して、呼んだエンジンへは投げない。 */
    private Object invokeJs(Value fn, Class<?> type, Object[] args) {
        Value jsArgs = newArray();
        for (int k = 0; k < args.length; k++) jsArgs.setArrayElement(k, toJs(args[k]));
        Object self = type == EventListener.class && args.length > 0 && args[0] instanceof Event e ? toJs(e.getCurrentTarget()) : null;
        realm.enter();
        try {
            callListener.execute(fn, self, jsArgs);
        } catch (PolyglotException e) {
            if (!e.isGuestException()) throw e;
            realm.reportException(e, type.getSimpleName());
        } finally {
            realm.exit();
        }
        return null;
    }

    // ---- Java → JS ----

    Object toJs(Object o) {
        if (o == null || o instanceof String || o instanceof Boolean || o instanceof Number || o instanceof Value) return o;
        if (o instanceof Character c) return String.valueOf(c);
        if (o == realm.window) return global;
        if (o instanceof List<?> list) {
            Value arr = newArray();
            for (int k = 0; k < list.size(); k++) arr.setArrayElement(k, toJs(list.get(k)));
            return arr;
        }
        if (o.getClass().isArray()) {
            Value arr = newArray();
            for (int k = 0; k < Array.getLength(o); k++) arr.setArrayElement(k, toJs(Array.get(o, k)));
            return arr;
        }
        String iface = interfaceOf(o.getClass());
        if (iface == null) throw new ConversionError("公開 API の型でない値: " + o.getClass().getName());
        Value w = realm.wrappers.get(o);
        if (w == null) {
            w = makeWrapper.execute(o, iface);
            realm.wrappers.put(o, w);
        }
        return w;
    }

    /** Java のクラスが実装する、IDL でいちばん深いインターフェース。 */
    private String interfaceOf(Class<?> c) {
        return interfaceOf.computeIfAbsent(c, k -> {
            IdlTable.Iface best = null;
            for (IdlTable.Iface i : idl.byName.values()) {
                if (i.mixin || !i.java.isAssignableFrom(k)) continue;
                if (best == null || idl.depth(i) > idl.depth(best)) best = i;
            }
            return best == null ? null : best.name;
        });
    }
}
