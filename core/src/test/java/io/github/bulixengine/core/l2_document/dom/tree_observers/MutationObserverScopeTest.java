package io.github.bulixengine.core.l2_document.dom.tree_observers;

import io.github.bulixengine.api.observer.MutationObserverInit;
import io.github.bulixengine.api.observer.MutationRecord;
import io.github.bulixengine.api.observer.MutationObserver;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** MutationObserver が Document 単位に閉じ、static 状態を持たないことの検証（生成は文書の Window の {@code newMutationObserver}。BX-361A）。 */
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
    public void aDisconnectedObserverHearsNothingMore() {
        HtmlDocument doc = new HtmlDocument();
        HtmlElement e = (HtmlElement) doc.createElement("div");
        doc.appendChild(e);
        List<MutationRecord> got = new ArrayList<>();
        MutationObserver obs = doc.getDefaultView().newMutationObserver((r, o) -> got.addAll(r));
        obs.observe(doc, attrs());
        e.setAttribute("y", "1");
        obs.disconnect();
        e.setAttribute("y", "2");
        doc.window().performMicrotaskCheckpoint();
        assertTrue(got.isEmpty());
        assertTrue(obs.takeRecords().isEmpty());
    }

    /** 外した部分木の中の変化は、次の知らせまで届く（DOM §4.2.3 remove の transient registered observer。BX-386）。 */
    @Test
    public void changesInARemovedSubtreeAreHeardUntilTheNextNotification() {
        HtmlDocument doc = new HtmlDocument();
        HtmlElement body = (HtmlElement) doc.createElement("div"), box = (HtmlElement) doc.createElement("p"), in = (HtmlElement) doc.createElement("b");
        doc.appendChild(body);
        body.appendChild(box);
        box.appendChild(in);
        List<String> got = new ArrayList<>();
        MutationObserver obs = doc.getDefaultView().newMutationObserver((r, o) -> r.forEach(m -> got.add(m.getType() + " " + m.getAttributeName())));
        obs.observe(body, attrs());
        box.remove();
        in.setAttribute("late", "1");
        doc.window().performMicrotaskCheckpoint();
        assertEquals(List.of("attributes late"), got);
        in.setAttribute("later", "1");
        doc.window().performMicrotaskCheckpoint();
        assertEquals(1, got.size(), "知らせた後は、もう観測の外");
    }

    /** 1 つの変化は、当たる登録がいくつあっても観測者へ 1 件。どれかが前の値を頼んでいれば付ける（DOM §4.3.2）。 */
    @Test
    public void overlappingRegistrationsRecordAChangeOnce() {
        HtmlDocument doc = new HtmlDocument();
        HtmlElement body = (HtmlElement) doc.createElement("div"), box = (HtmlElement) doc.createElement("p");
        doc.appendChild(body);
        body.appendChild(box);
        MutationObserver obs = doc.getDefaultView().newMutationObserver((r, o) -> { });
        obs.observe(box, MutationObserverInit.builder().attributes(true).build());
        obs.observe(body, MutationObserverInit.builder().attributes(true).attributeOldValue(true).subtree(true).build());
        box.setAttribute("a", "1");
        box.setAttribute("a", "2");
        List<MutationRecord> got = obs.takeRecords();
        assertEquals(2, got.size());
        assertEquals("1", got.get(1).getOldValue());
    }

    /** 登録は節に付いていく: 別の文書へ移した節の変化も届く。 */
    @Test
    public void aRegistrationMovesWithItsNode() {
        HtmlDocument a = new HtmlDocument(), b = new HtmlDocument();
        HtmlElement box = (HtmlElement) a.createElement("div"), host = (HtmlElement) b.createElement("div");
        a.appendChild(box);
        b.appendChild(host);
        MutationObserver obs = a.getDefaultView().newMutationObserver((r, o) -> { });
        obs.observe(box, attrs());
        host.appendChild(box);
        obs.takeRecords();
        box.setAttribute("a", "1");
        assertEquals(1, obs.takeRecords().size());
    }

    /** 知らせる順は、変化や登録の順でなく、観測者を作った順（DOM §4.3.2 notify mutation observers）。 */
    @Test
    void observersAreCalledInTheOrderTheyWereCreated() {
        HtmlDocument doc = new HtmlDocument();
        HtmlElement a = (HtmlElement) doc.createElement("div"), b = (HtmlElement) doc.createElement("div");
        doc.appendChild(a);
        a.appendChild(b);
        List<String> calls = new ArrayList<>();
        MutationObserver first = doc.getDefaultView().newMutationObserver((r, o) -> calls.add("first"));
        MutationObserver second = doc.getDefaultView().newMutationObserver((r, o) -> calls.add("second"));
        second.observe(a, attrs());
        first.observe(b, attrs());
        a.setAttribute("x", "1");
        b.setAttribute("x", "1");
        doc.window().performMicrotaskCheckpoint();
        assertEquals(List.of("first", "second"), calls);
    }
}
