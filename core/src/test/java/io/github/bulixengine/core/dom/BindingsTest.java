package io.github.bulixengine.core.dom;

import io.github.bulixengine.core.dom.node.NodeBuild;
import io.github.bulixengine.core.dom.node.*;
import io.github.bulixengine.core.dom.parser.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import io.github.bulixengine.common.document.Document;
import io.github.bulixengine.core.paint.*;
import io.github.bulixengine.core.text.*;
import io.github.bulixengine.core.text.model.*;
import io.github.bulixengine.common.view.ScrollState;
import io.github.bulixengine.core.layout.model.Viewport;
import io.github.bulixengine.core.layout.model.LayoutMetrics;
import io.github.bulixengine.core.css.model.Overflow;
import io.github.bulixengine.core.css.model.TextAlign;
import io.github.bulixengine.core.css.model.BorderStyle;

/**
 * core/dom/Bindings の単体テスト。純 Java で実行可能。
 */
public class BindingsTest {

    @BeforeEach
    public void setup() {
        io.github.bulixengine.core.EngineContext.global().updateHost(h -> h.withI18nResolver(key -> "TR:" + key));
    }

    @AfterEach
    public void teardown() {
        io.github.bulixengine.core.EngineContext.global().updateHost(h -> h.withI18nResolver(key -> key));
        io.github.bulixengine.core.EngineContext.global().updateHost(h -> h.withI18nFormatter((key, args) -> key));
    }

    @Test
    public void testResolvePlaceholders() {
        Map<String, String> data = Map.of("name", "Steve", "score", "100", "i18nKey", "gui.done");
        Map<String, String> env = Map.of("@fps", "144", "@lang", "ja_jp");

        // 通常キー
        assertEquals("Hello Steve (100)", Bindings.resolve("Hello {{name}} ({{score}})", data, env));

        // @環境変数
        assertEquals("FPS: 144 on ja_jp", Bindings.resolve("FPS: {{@fps}} on {{@lang}}", data, env));

        // i18n
        assertEquals("TR:gui.yes", Bindings.resolve("{{i18n:gui.yes}}", data, env));
        assertEquals("TR:gui.no", Bindings.resolve("{{@i18n:gui.no}}", data, env));
        assertEquals("TR:gui.done", Bindings.resolve("{{i18nKey|i18n}}", data, env));
        assertEquals("TR:literal.key", Bindings.resolve("{{'literal.key'|i18n}}", data, env));

        // 引数つき: 状態のキーはその値、引用符つきは中身（カンマも可）
        io.github.bulixengine.core.EngineContext.global().updateHost(h -> h.withI18nFormatter((key, args) -> key + java.util.Arrays.toString(args)));
        assertEquals("m.hello[Steve, 100, a, b]", Bindings.resolve("{{i18n:m.hello, name, score, 'a, b'}}", data, env));
        assertEquals("TR:m.plain", Bindings.resolve("{{i18n:m.plain}}", data, env));

        // 未知のキーはそのまま残る
        assertEquals("{{unknown}}", Bindings.resolve("{{unknown}}", data, env));
        assertEquals("{{@unknown_env}}", Bindings.resolve("{{@unknown_env}}", data, env));
    }

    @Test
    public void testEvaluateCondition() {
        Map<String, String> data = Map.of(
                "ready", "true",
                "disabled", "false",
                "count", "10",
                "empty", "",
                "status", "active"
        );

        // 存在・真偽値
        assertTrue(Bindings.evaluateCondition("ready", data));
        assertFalse(Bindings.evaluateCondition("disabled", data));
        assertFalse(Bindings.evaluateCondition("empty", data));
        assertNull(Bindings.evaluateCondition("missing", data));

        // 否定
        assertFalse(Bindings.evaluateCondition("!ready", data));
        assertTrue(Bindings.evaluateCondition("!disabled", data));
        assertTrue(Bindings.evaluateCondition("!empty", data));

        // 数値比較
        assertTrue(Bindings.evaluateCondition("count == 10", data));
        assertTrue(Bindings.evaluateCondition("count >= 10", data));
        assertTrue(Bindings.evaluateCondition("count > 5", data));
        assertTrue(Bindings.evaluateCondition("count < 20", data));
        assertFalse(Bindings.evaluateCondition("count != 10", data));
        assertFalse(Bindings.evaluateCondition("count <= 5", data));

        // 文字列比較
        assertTrue(Bindings.evaluateCondition("status == 'active'", data));
        assertTrue(Bindings.evaluateCondition("status != 'inactive'", data));
    }

    @Test
    public void testApplyI18nAttributes() {
        HtmlNode node = HtmlElement.create("div");
        NodeBuild.putAttribute(node, "data-i18n", "gui.title");
        NodeBuild.putAttribute(node, "data-i18n-placeholder", "gui.search");
        NodeBuild.putAttribute(node, "data-i18n-title", "gui.tooltip");

        boolean changed = Bindings.applyI18nAttributes(node);
        assertTrue(changed);
        assertEquals("TR:gui.title", node.getTextContent());
        assertEquals("TR:gui.search", node.getAttribute("placeholder"));
        assertEquals("TR:gui.tooltip", node.getAttribute("title"));
    }
}
