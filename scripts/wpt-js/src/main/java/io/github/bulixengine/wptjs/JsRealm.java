package io.github.bulixengine.wptjs;

import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.Window;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.PolyglotException;
import org.graalvm.polyglot.Source;
import org.graalvm.polyglot.Value;
import org.graalvm.polyglot.io.IOAccess;

/**
 * 文書 1 つ（{@link Window} 1 つ）の JavaScript の realm: GraalJS の文脈と、公開 Java API との束縛（{@code bindings.js} と {@link Bridge}）。
 * 文書ごとに新しい文脈を作る（PUBLIC_API_DESIGN の M6f-3C の 2）。試験の JS は Java のクラス・ファイル・スレッドへ届かない（ホストの型の
 * 検索なし・入出力なし・{@link HostAccess.Export} の付いた {@link Bridge} のメソッドだけ。その橋も束縛の関数の中にしか無い）。
 *
 * <p>入れ子の深さ（{@link #depth}）は Java から JS を呼んでいる段の数で、0 に戻るときに GraalJS が Promise のジョブを流す（HTML の
 * clean up after running script）。深さが 1 以上の間に入った DOM のマイクロタスクは JS のジョブの列へ入れる（{@link JsScriptHost}）。</p>
 */
final class JsRealm implements AutoCloseable {

    final Window window;
    final Context context;
    final JsValues values;
    private final Bridge bridge;
    /** Java から JS を呼んでいる入れ子の深さ。 */
    int depth;
    /** 報告した例外（コールバックの中の捕まらなかった例外・スクリプトの例外。HTML の report the exception）。 */
    final List<String> uncaught = new ArrayList<>();
    private final Consumer<String> report;

    JsRealm(Window window, IdlTable idl, String bindingsJs, String metaJson, Consumer<String> report) {
        this.window = window;
        this.report = report;
        HostAccess access = HostAccess.newBuilder().allowAccessAnnotatedBy(HostAccess.Export.class).build();
        this.context = Context.newBuilder("js")
                .allowHostAccess(access)
                .allowHostClassLookup(name -> false)
                .allowIO(IOAccess.NONE)
                .allowCreateThread(false)
                .allowNativeAccess(false)
                .option("engine.WarnInterpreterOnly", "false")
                .build();
        this.values = new JsValues(this, idl);
        this.bridge = new Bridge();
        enter();
        try {
            context.eval(Source.create("js", bindingsJs)).execute(bridge, metaJson);
        } finally {
            exit();
        }
    }

    void enter() {
        depth++;
    }

    void exit() {
        depth--;
    }

    /** スクリプトを 1 つ動かす（例外は報告する）。 */
    void evaluate(String text, String name) {
        enter();
        try {
            context.eval(Source.newBuilder("js", text, name).buildLiteral());
        } catch (PolyglotException e) {
            reportException(e, name);
        } finally {
            exit();
        }
    }

    void reportException(PolyglotException e, String where) {
        String msg = where + ": " + e.getMessage();
        uncaught.add(msg);
        report.accept("uncaught " + msg);
    }

    @Override
    public void close() {
        context.close(true);
    }

    /**
     * JS から呼ぶ口（束縛の関数の中だけが持つ）。Java の例外は JS へ投げずに {@link #thrown} を返し、{@link #takeError} で JS の例外の値へ直す
     * （{@code DOMException} は名前つき、引数の型の誤りは TypeError）。
     */
    public final class Bridge {
        private final Object thrownMark = new Object();
        private final Object undefMark = new Object();
        private Object[] pendingError;

        @HostAccess.Export public Object thrown() { return thrownMark; }

        @HostAccess.Export public Object undef() { return undefMark; }

        @HostAccess.Export public Object window() { return window; }

        @HostAccess.Export
        public void init(Value hooks) {
            values.hooks(hooks);
        }

        @HostAccess.Export
        public Object takeError() {
            Object[] e = pendingError;
            pendingError = null;
            Value arr = values.newArray();
            for (int k = 0; k < e.length; k++) arr.setArrayElement(k, e[k]);
            return arr;
        }

        @HostAccess.Export
        public Object get(Value host, String iface, String attr) {
            IdlTable.Attr a = values.attr(iface, attr);
            if (a == null || a.getter == null) return fail("TypeError", "", "no getter " + iface + "." + attr);
            return invoke(a.getter, host, List.of());
        }

        @HostAccess.Export
        public Object set(Value host, String iface, String attr, Value v) {
            IdlTable.Attr a = values.attr(iface, attr);
            if (a == null || a.setter == null) return undefMark;
            return invoke(a.setter, host, List.of(v));
        }

        @HostAccess.Export
        public Object call(Value host, String iface, String op, Value args) {
            List<Method> overloads = values.ops(iface, op);
            List<Value> list = values.list(args);
            Executable m = values.select(overloads, list);
            if (m == null) return fail("TypeError", "", "Failed to execute '" + op + "' on '" + iface + "': " + list.size() + " arguments");
            return invoke(m, host, list);
        }

        @HostAccess.Export
        public Object construct(String iface, Value args) {
            List<Value> list = values.list(args);
            Executable m = values.select(values.constructors(iface), list);
            if (m == null) return fail("TypeError", "", "Failed to construct '" + iface + "'");
            return invoke(m, null, list);
        }

        /** JS のジョブの列から DOM のマイクロタスクを動かす。 */
        @HostAccess.Export
        public void runTask(Value task) {
            Runnable r = task.asHostObject();
            try {
                r.run();
            } catch (RuntimeException e) {
                uncaught.add("microtask: " + e);
                report.accept("uncaught microtask " + e);
            }
        }

        private Object invoke(Executable m, Value host, List<Value> args) {
            Object target = host != null ? host.asHostObject() : window; // コンストラクターは realm の Window の newX
            try {
                Object[] javaArgs = values.toJavaArgs(m, args);
                Object out = ((Method) m).invoke(target, javaArgs);
                if (((Method) m).getReturnType() == void.class) return undefMark;
                return values.toJs(out);
            } catch (JsValues.ConversionError e) {
                return fail("TypeError", "", e.getMessage());
            } catch (InvocationTargetException e) {
                return failWith(e.getCause());
            } catch (IllegalAccessException e) {
                return fail("Error", "", e.toString());
            }
        }

        private Object failWith(Throwable t) {
            if (t instanceof DOMException d) return fail("DOMException", d.getName(), String.valueOf(d.getMessage()));
            if (t instanceof PolyglotException p && p.isGuestException()) {
                pendingError = new Object[] {"Script", "", p.getMessage(), p.getGuestObject()};
                return thrownMark;
            }
            if (t instanceof IllegalArgumentException || t instanceof NullPointerException || t instanceof ClassCastException) {
                return fail("TypeError", "", String.valueOf(t.getMessage()));
            }
            if (t instanceof IndexOutOfBoundsException) return fail("RangeError", "", String.valueOf(t.getMessage()));
            return fail("Error", "", t.toString());
        }

        private Object fail(String kind, String name, String message) {
            pendingError = new Object[] {kind, name, message};
            return thrownMark;
        }
    }

    /** ホストのオブジェクトの同一性の表（同じ節に同じラッパー。文書の寿命の間だけ持つ）。 */
    final Map<Object, Value> wrappers = new IdentityHashMap<>();
}
