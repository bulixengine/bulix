package io.github.bulixengine.core.dom;

import io.github.bulixengine.common.Document;
import io.github.bulixengine.common.FrameRender;
import io.github.bulixengine.common.ScrollState;
import io.github.bulixengine.common.TestItem;
import io.github.bulixengine.common.TestItems;
import io.github.bulixengine.common.UiDocumentCompiler;
import io.github.bulixengine.core.EngineContext;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlElement;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.NodeBuild;
import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.web.MutationObserver;
import io.github.bulixengine.web.MutationObserverInit;
import io.github.bulixengine.web.MutationRecord;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link Bindings#applyI18nAttributes} の MutationObserver 通知と、{@link ReactiveDomBinder} の
 * 数値スタイルバインディング（{@code BindingPatchTable} / {@code inlineOverlay}）。
 * （M6f-7T で MOD の ReactiveStateStoreTest から :core へ移設）
 */
public class BindingsMutationAndPatchTableTest {

    @Test
    public void testApplyI18nAttributesFiresMutationObserver() {
        Function<String, String> saved = EngineContext.global().host().i18nResolver();
        EngineContext.global().updateHost(h -> h.withI18nResolver(key -> "tr:" + key));
        try {
            HtmlNode input = HtmlElement.create("input");
            NodeBuild.bindDocument(input, new HtmlDocument());
            input.setAttribute("data-i18n-placeholder", "ui.name");
            List<MutationRecord> received = new ArrayList<>();
            MutationObserver observer = input.getOwnerDocument().getDefaultView()
                    .newMutationObserver((records, obs) -> received.addAll(records));
            observer.observe(input, MutationObserverInit.builder()
                    .attributes(true).attributeOldValue(true).subtree(true).build());

            assertTrue(Bindings.applyI18nAttributes(input));
            received.addAll(observer.takeRecords());

            assertEquals("tr:ui.name", input.getAttribute("placeholder"));
            assertTrue(received.stream().anyMatch(r -> "attributes".equals(r.getType()) && "placeholder".equals(r.getAttributeName())),
                    "placeholder の変更が MutationObserver に届くこと");
        } finally {
            EngineContext.global().updateHost(h -> h.withI18nResolver(saved));
        }
    }

    @Test
    public void testNumericStyleBindingsUsePatchTable() {
        String html = "<style>#bar{position:absolute;left:0;top:0;height:10px;background:red}"
                + "#pct{position:absolute;left:0;top:20px;height:10px;background:blue}</style>"
                + "<div id='bar' style='width: {{w}}px'></div>"
                + "<div id='pct' style='width: {{p}}%'></div>";
        UiDocumentCompiler compiler = new UiDocumentCompiler();
        Document doc = compiler.parseDocument(html, "", 200, 200);
        ReactiveDomBinder binder = new ReactiveDomBinder();

        binder.sync(doc.root, Map.of("w", "30", "p", "25"), Map.of(), Set.of(TemplateDeps.ALWAYS));
        assertEquals(30, itemById(doc, "bar").width(), "初回の値が反映される");
        assertEquals(50, itemById(doc, "pct").width(), "% も反映される（200 の 25%）");
        HtmlNode bar = doc.root.getElementById("bar");
        assertTrue(bar.getAttribute("style").isBlank(), "属性には書き戻さない: " + bar.getAttribute("style"));
        assertNotNull(bar.inlineOverlay());

        for (int w = 31; w <= 60; w += 7) {
            binder.sync(doc.root, Map.of("w", String.valueOf(w), "p", "25"), Map.of(), Set.of("w"));
            assertEquals(w, itemById(doc, "bar").width(), "更新ごとに追随する w=" + w);
        }
        binder.sync(doc.root, Map.of("w", "59", "p", "50"), Map.of(), Set.of("p"));
        assertEquals(100, itemById(doc, "pct").width());
        assertEquals(59, itemById(doc, "bar").width(), "無関係のキーの更新で他の値は変わらない");

        binder.sync(doc.root, Map.of("w", "80", "p", "50"), Map.of(), Set.of("w"));
        assertEquals(80, itemById(doc, "bar").width());
    }

    private static TestItem itemById(Document doc, String id) {
        var frame = FrameRender.document(doc, 200, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, new InteractionState());
        return TestItems.absolute(TestItems.of(frame)).stream()
                .filter(i -> id.equals(i.id()))
                .findFirst()
                .orElse(null);
    }
}
