package io.github.bulixengine.architecture_guards.state_and_lifetime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.ClassRefs;
import io.github.bulixengine.architecture_guards.MethodRefs;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 頁のコードを挟む操作が、始まった文書の中だけで続くこと（{@link io.github.bulixengine.core.l2_document.dom.node_tree.EventScope}。BX-391）を、コンパイルした命令で見張る。以前の番人は
 * 「節の {@code dispatchEvent} を直に呼ぶファイル」だけを見て、許した公開の入口（{@code click()}・{@code focus()}）をエンジンの中から呼ぶ道と、口の外で行う既定の動作を
 * 見逃した。ここで見られない漏れ（操作ごとの続けてよい条件）は {@code HandlerMatrix} の試験が見る。
 */
class EventScopeGuardTest {
    private static final String DOM = "io/github/bulixengine/core/l2_document/dom/", SCOPE = DOM + "node_tree/EventScope";
    /** 節から、今の文書を引くもの。 */
    private static final Set<String> LOOKUPS = Set.of("EventScope#of", "EventScope#over", "DocumentLink#find", "DocumentLink#connected", "DocumentLink#ownerDocument", "DocumentContext#of", "DocumentContext#connected");
    /** 呼ぶたびに今の文書から始める、公開の入口。 */
    private static final Set<String> ENTRIES = Set.of("focus", "blur", "click", "dispatchEvent", "requestSubmit", "reset", "showModal", "close", "checkValidity", "reportValidity");
    /** 頁のコードを直に呼ぶもの（リスナー・{@code on*} 属性・既定の動作・ホストの受け口）。 */
    private static final Set<String> PAGE_CODE = Set.of("EventListener#handleEvent", "EventScope.InlineRunner#runInlineAction", "EventScope.DefaultAction#run", "DefaultActionContext#checkedChanged",
            "DefaultActionContext#dispatchClickTo", "DefaultActionContext#navigateTo", "EventDispatcher#propagate", "EventScope#send", "EventScope#tell");

    /** エンジン（{@code core}）の型（内部名）→ メソッドの名前 → 命令。 */
    private static final Map<String, Map<String, List<MethodRefs.Site>>> CLASSES = new TreeMap<>();

    @BeforeAll
    static void read() throws IOException {
        try (FileSystem jar = FileSystems.newFileSystem(ClassRefs.mainClasses())) {
            for (String part : List.of("core")) {
                List<Path> files;
                try (Stream<Path> s = Files.walk(jar.getPath("/io/github/bulixengine/" + part))) {
                    files = s.filter(p -> p.toString().endsWith(".class")).toList();
                }
                for (Path f : files) {
                    try (InputStream in = Files.newInputStream(f)) {
                        String name = f.toString();
                        CLASSES.put(name.substring(1, name.length() - ".class".length()), MethodRefs.read(in));
                    }
                }
            }
        }
        assertTrue(CLASSES.size() > 1000, "読んだ型が少ない: " + CLASSES.size());
    }

    private interface Filter { boolean test(MethodRefs.Site site); }

    /** {@code which} の命令を持つメソッド（ラムダの本体は、置いたメソッドに数える）。 */
    private static TreeSet<String> callers(Filter which) {
        TreeSet<String> out = new TreeSet<>();
        CLASSES.forEach((type, methods) -> methods.forEach((method, sites) -> {
            if (sites.stream().anyMatch(which::test)) out.add(brief(type) + "#" + placed(method));
        }));
        return out;
    }

    private static boolean calls(MethodRefs.Site s) { return s.kind() == MethodRefs.Kind.CALL || s.kind() == MethodRefs.Kind.REF; }

    private static String brief(String type) { return type.substring(type.lastIndexOf('/') + 1).replace('$', '.'); }

    /** {@code lambda$名前$番号} を、置いたメソッドの名前にする。 */
    private static String placed(String method) {
        return method.startsWith("lambda$") ? method.substring(7, method.lastIndexOf('$')).replace("new", "<init>").replace("static", "<clinit>") : method;
    }

    /** イベントを配るのは範囲だけ（文書と窓の外の 2 つの的は、続きが無い）。 */
    @Test
    void onlyTheScopeDelivers() {
        assertEquals(Set.of("EventScope#deliver", "DomWindow#fire", "DomAbortSignal#signalAbort", "DomAbortSignal#dispatchEvent"), callers(s -> calls(s) && s.brief().equals("EventDispatcher#propagate")));
    }

    /** 既定の動作を行うのは範囲だけ。クリックの動作へは、範囲が渡した既定の動作からだけ入る。 */
    @Test
    void onlyTheScopeRunsDefaultActions() {
        assertEquals(Set.of("EventScope#deliver"), callers(s -> calls(s) && s.brief().equals("EventScope.DefaultAction#run")));
        assertEquals(Set.of("StandardDefaultActions#activate"), callers(s -> calls(s) && s.brief().equals("ClickActivation#run")));
        assertEquals(Set.of("StandardDefaultActions#click", "StandardDefaultActions#scripted"), callers(s -> calls(s) && s.brief().equals("StandardDefaultActions#activate")));
        assertEquals(Set.of("HtmlElement#scriptedAction", "ClickActivation#click"), callers(s -> calls(s) && s.brief().equals("StandardDefaultActions#scripted")));
    }

    /** 操作の文書を節から決めるのは、公開の API の入口と、ビューが文書を持つときだけ。 */
    @Test
    void onlyTheEntriesChooseTheDocument() {
        assertEquals(new TreeSet<>(Set.of("HtmlNode#dispatchEvent", "HtmlElement#click", "HtmlElement#checkValidity", "HtmlElement#reportValidity", "HtmlElement#submitFrom",
                "HtmlElement#reset", "HtmlElement#close", "HtmlElementKinds.Dialog#close", "GlobalAttributes#revealUntilFound")), callers(s -> calls(s) && s.brief().equals("EventScope#of")));
        assertEquals(Set.of("LiveDocument#<init>"), callers(s -> calls(s) && s.brief().equals("EventScope#over")));
        assertEquals(new TreeSet<>(Set.of("EventScope#of", "EventScope#over", "HtmlDocument#<init>", "HtmlDocument#endLifetime")),
                callers(s -> s.kind() == MethodRefs.Kind.NEW && s.owner().equals(SCOPE)));
    }

    /** 公開の入口は毎回その時の文書から始めるので、操作の続きになるエンジンの中からは呼ばない（引数に範囲を受け取る形を使う）。 */
    @Test
    void theEngineNeverStartsOverFromAPublicEntry() {
        assertEquals(Set.of(), callers(s -> calls(s) && ENTRIES.contains(s.name()) && (s.owner().startsWith(DOM) && brief(s.owner()).startsWith("Html") || io.github.bulixengine.architecture_guards.public_surface.PublicFaces.isWeb(s.owner()))
                && !s.descriptor().contains("EventScope") && !s.descriptor().contains("Selection")));
    }

    /** 頁のコードを動かした後に、節から文書を引き直さない（受け手が移した先の文書になる）。 */
    @Test
    void noMethodLooksTheDocumentUpAgainAfterPageCode() {
        Set<String> running = runningPageCode();
        assertTrue(running.containsAll(Set.of("HtmlDocument#setFocusedElement", "ClickActivation#run", "FormController#validate", "TextEditController#type")), running.toString());
        List<String> again = new ArrayList<>();
        CLASSES.forEach((type, methods) -> methods.forEach((method, sites) -> {
            String ran = null;
            for (MethodRefs.Site s : sites) {
                if (s.kind() != MethodRefs.Kind.CALL) continue;
                String called = declared(s);
                if (ran != null && (LOOKUPS.contains(called) || s.name().equals("getOwnerDocument"))) again.add(brief(type) + "#" + method + ": " + ran + " の後に " + called);
                if (running.contains(called)) ran = called;
            }
        }));
        assertEquals("", String.join("\n", again));
    }

    /** 頁のコードを動かしうるメソッド（{@code 型#名前}）: {@link #PAGE_CODE} を呼ぶものと、それを呼ぶもの。上位の型と interface の同じ名前にも広げる。 */
    private static Set<String> runningPageCode() {
        Set<String> running = new HashSet<>(PAGE_CODE);
        for (boolean grew = true; grew; ) {
            grew = false;
            for (var type : CLASSES.entrySet()) {
                for (var method : type.getValue().entrySet()) {
                    String at = brief(type.getKey()) + "#" + method.getKey();
                    if (running.contains(at) || method.getValue().stream().noneMatch(s -> s.kind() == MethodRefs.Kind.CALL && running.contains(declared(s)))) continue;
                    running.add(at);
                    for (String above : supertypes(type.getKey())) if (CLASSES.get(above).containsKey(method.getKey())) running.add(brief(above) + "#" + method.getKey());
                    grew = true;
                }
            }
        }
        return running;
    }

    /** 呼ばれるメソッド（{@code 型#名前}）。命令が名指す型が継いだだけのメソッドは、宣言した上位の型の名前にする（継いだ型を通すと見逃すため。BX-419C）。 */
    private static String declared(MethodRefs.Site s) {
        Map<String, List<MethodRefs.Site>> own = CLASSES.get(s.owner());
        if (own == null || own.containsKey(s.name())) return s.brief();
        for (String above : supertypes(s.owner())) if (CLASSES.get(above).containsKey(s.name())) return brief(above) + "#" + s.name();
        return s.brief();
    }

    private static final Map<String, Set<String>> ABOVE = new TreeMap<>();

    /** エンジンの上位の型と interface（内部名）。 */
    private static Set<String> supertypes(String type) {
        return ABOVE.computeIfAbsent(type, t -> {
            Set<String> out = new TreeSet<>();
            try {
                collect(Class.forName(t.replace('/', '.'), false, EventScopeGuardTest.class.getClassLoader()), out);
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException(e);
            }
            out.remove(t);
            return out;
        });
    }

    private static void collect(Class<?> type, Set<String> out) {
        if (type == null) return;
        String name = type.getName().replace('.', '/');
        if (CLASSES.containsKey(name)) out.add(name);
        collect(type.getSuperclass(), out);
        for (Class<?> i : type.getInterfaces()) collect(i, out);
    }
}
