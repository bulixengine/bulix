package io.github.bulixengine.core.dom;

import io.github.bulixengine.web.MutationObserverInit;
import io.github.bulixengine.web.MutationRecord;
import io.github.bulixengine.core.dom.node.MutationObserverManager;
import io.github.bulixengine.web.MutationObserver;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlElement;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** MutationObserver が Document 単位に閉じ、static 状態を持たないことの検証（生成は文書の Window の {@code newMutationObserver}。M6f-3A）。 */
public class MutationObserverScopeTest {

    private static MutationObserverInit attrs() {
        return MutationObserverInit.builder().attributes(true).subtree(true).build();
    }

    @Test
    public void observerOnlySeesItsOwnDocument() {
        HtmlDocument a = new HtmlDocument();
        HtmlDocument b = new HtmlDocument();
        HtmlElement ea = (HtmlElement) a.createElement("div");
        HtmlElement eb = (HtmlElement) b.createElement("div");
        a.appendChild(ea);
        b.appendChild(eb);

        MutationObserver obsA = a.getDefaultView().newMutationObserver((r, o) -> {});
        obsA.observe(a, attrs());

        eb.setAttribute("x", "1");
        assertTrue(obsA.takeRecords().isEmpty(), "別 Document の変異は届かないこと");
        ea.setAttribute("x", "1");
        assertEquals(1, obsA.takeRecords().size());
    }

    @Test
    public void disconnectAndClearAllReleaseDocumentRegistration() {
        HtmlDocument doc = new HtmlDocument();
        HtmlElement e = (HtmlElement) doc.createElement("div");
        doc.appendChild(e);
        List<MutationRecord> got = new ArrayList<>();
        MutationObserver obs = doc.getDefaultView().newMutationObserver((r, o) -> got.addAll(r));
        obs.observe(doc, attrs());
        assertEquals(1, doc.mutationObservers().size());

        obs.disconnect();
        assertTrue(doc.mutationObservers().isEmpty());

        MutationObserver obs2 = doc.getDefaultView().newMutationObserver((r, o) -> {});
        obs2.observe(doc, attrs());
        MutationObserverManager.clearAll(doc);
        assertTrue(doc.mutationObservers().isEmpty());
        e.setAttribute("y", "1");
        doc.window().performMicrotaskCheckpoint();
        assertTrue(got.isEmpty());
    }

    @Test
    public void unobservedObserverIsNotRegisteredAnywhere() {
        HtmlDocument doc = new HtmlDocument();
        doc.getDefaultView().newMutationObserver((r, o) -> {});
        assertTrue(doc.mutationObservers().isEmpty());
    }
}
