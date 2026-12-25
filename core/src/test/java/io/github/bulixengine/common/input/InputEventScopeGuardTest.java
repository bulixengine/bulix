package io.github.bulixengine.common.input;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.ClassRefs;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * イベントを送る口は {@link io.github.bulixengine.core.dom.node.EventScope} だけ（M6a-15）: 続きのある操作が節の {@code dispatchEvent} を直に呼ぶと、受け手が要素を別のビューへ
 * 移したときに、続きがそのビューへ漏れる。直に送ってよい所は、続きの無いものだけを理由つきで持つ。
 */
class InputEventScopeGuardTest {
    private static final Map<String, String> ALLOWED = Map.of(
            "common/document/DocumentScripts.java", "文書と窓そのものへ送る",
            "core/dom/node/EventScope.java", "口そのもの",
            "core/dom/node/EventDispatcher.java", "配る側",
            "core/dom/node/NodeEvents.java", "公開の dispatchEvent",
            "core/dom/node/HtmlNode.java", "公開の dispatchEvent",
            "core/dom/node/HtmlElement.java", "click(): 1 つだけ送る（続きは ClickActivation が口を通す）",
            "core/dom/node/HtmlSelection.java", "文書そのものへ送る",
            "core/dom/node/PointerLock.java", "文書そのものへ送る",
            "core/dom/node/TopLayerOps.java", "close: 閉じた後に 1 つだけ送る");

    @Test
    void onlyTheScopeSendsEvents() throws IOException {
        TreeSet<String> direct = new TreeSet<>();
        for (String root : List.of("common", "core")) {
            for (var e : ClassRefs.scan(ClassRefs.mainClasses(), "io/github/bulixengine/" + root).entrySet()) {
                if (e.getValue().members().stream().anyMatch(m -> m.name().equals("dispatchEvent"))) direct.add(e.getKey());
            }
        }
        assertEquals(String.join("\n", new TreeMap<>(ALLOWED).keySet()), String.join("\n", direct));
    }
}
