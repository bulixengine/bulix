package io.github.bulixengine.wptjs;

import io.github.bulixengine.api.ScriptHost;
import io.github.bulixengine.api.dom.Window;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * GraalJS で文書の {@code <script>} を動かす {@link ScriptHost}（BX-361C。開発用の試験だけが使う）。Window ごとに 1 つの {@link JsRealm} を
 * 作る。DOM のマイクロタスクは、JS を動かしている間（深さが 1 以上）は JS のジョブの列へ入れ、Promise のジョブと入れた順に動かす。
 */
final class JsScriptHost implements ScriptHost {

    private final IdlTable idl;
    private final String bindingsJs;
    private final String metaJson;
    private final Consumer<String> log;
    private final Consumer<JsRealm> onRealm;
    private final Map<Window, JsRealm> realms = new IdentityHashMap<>();
    final List<String> ran = new ArrayList<>();

    JsScriptHost(IdlTable idl, String bindingsJs, Consumer<String> log, Consumer<JsRealm> onRealm) {
        this.idl = idl;
        this.bindingsJs = bindingsJs;
        this.metaJson = idl.toJson();
        this.log = log;
        this.onRealm = onRealm;
    }

    JsRealm realm(Window window) {
        JsRealm r = realms.get(window);
        if (r == null) {
            r = new JsRealm(window, idl, bindingsJs, metaJson, log);
            realms.put(window, r);
            onRealm.accept(r);
        }
        return r;
    }

    List<JsRealm> realms() {
        return List.copyOf(realms.values());
    }

    @Override
    public void runScript(Window window, Script script) {
        String name = script.src() != null ? script.src() : "inline-" + ran.size();
        ran.add(name);
        realm(window).evaluate(script.text(), name);
    }

    @Override
    public boolean enqueueMicrotask(Window window, Runnable microtask) {
        JsRealm r = realms.get(window);
        if (r == null || r.depth == 0) return false;
        r.values.enqueueJob(microtask);
        return true;
    }

    void close() {
        for (JsRealm r : realms.values()) r.close();
        realms.clear();
    }
}
