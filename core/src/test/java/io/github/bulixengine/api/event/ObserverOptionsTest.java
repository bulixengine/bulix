package io.github.bulixengine.api.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.CharacterData;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.FrameRequestCallback;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.api.observer.IntersectionObserver;
import io.github.bulixengine.api.observer.IntersectionObserverCallback;
import io.github.bulixengine.api.observer.IntersectionObserverInit;
import io.github.bulixengine.api.observer.MutationCallback;
import io.github.bulixengine.api.observer.MutationObserver;
import io.github.bulixengine.api.observer.MutationObserverInit;
import io.github.bulixengine.api.observer.ResizeObserver;
import io.github.bulixengine.api.observer.ResizeObserverCallback;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 観測者の設定の辞書（{@code MutationObserverInit}・{@code IntersectionObserverInit}）と、観測をやめる口（{@code unobserve}）、
 * 呼び戻しの関数型（{@code MutationCallback}・{@code ResizeObserverCallback}・{@code IntersectionObserverCallback}・
 * {@code FrameRequestCallback}）を利用者の側から包んで使う動作（BX-361A）。
 */
class ObserverOptionsTest {

    private static final String PAGE = "<html><body style='margin:0'><div id='scroller' style='height:100px;overflow:auto'>"
            + "<div id='a' style='height:40px'>a</div><div id='b' style='height:40px'>b</div></div></body></html>";

    @Test
    void mutationObserverInitDictionaryAndBuilder() {
        MutationObserverInit init = new MutationObserverInit();
        assertFalse(init.isChildList() || init.isAttributes() || init.isCharacterData() || init.isSubtree());
        assertFalse(init.isAttributeOldValue() || init.isCharacterDataOldValue());
        assertNull(init.getAttributeFilter());
        init.setChildList(true);
        init.setAttributes(true);
        init.setCharacterData(true);
        init.setSubtree(true);
        init.setAttributeOldValue(true);
        init.setCharacterDataOldValue(true);
        init.setAttributeFilter(List.of("title", "lang"));
        assertTrue(init.isChildList() && init.isAttributes() && init.isCharacterData() && init.isSubtree());
        assertTrue(init.isAttributeOldValue() && init.isCharacterDataOldValue());
        assertEquals(List.of("title", "lang"), init.getAttributeFilter(), "IDL の sequence<DOMString>: 書いた順の List");
        assertEquals(List.of("x", "y"), MutationObserverInit.builder().attributeFilter("x", "y").build().getAttributeFilter());

        try (View s = BulixEngine.html(PAGE).size(100, 100).build()) {
            Window w = s.window();
            Element a = w.getDocument().getElementById("a");
            List<String> seen = new ArrayList<>();
            MutationCallback inner = (records, o) -> records.forEach(r -> seen.add(r.getType() + ":" + r.getOldValue()));
            MutationCallback counted = (records, o) -> inner.call(records, o);
            MutationObserver mo = w.newMutationObserver(counted);
            mo.observe(a, MutationObserverInit.builder().attributeFilter("title").characterDataOldValue(true).subtree(true).build());
            a.setAttribute("title", "t1");
            a.setAttribute("class", "ignored");
            ((CharacterData) a.getFirstChild()).setData("z");
            counted.call(mo.takeRecords(), mo);
            assertEquals(List.of("attributes:null", "characterData:a"), seen, "属性の絞り込みと文字の前の値");
        }
    }

    @Test
    void intersectionObserverInitAndUnobserve() {
        IntersectionObserverInit init = new IntersectionObserverInit();
        assertNull(init.getRoot());
        assertEquals(List.of(0.0), init.getThreshold(), "threshold の既定は [0]");
        init.setThreshold(0.5, 0.25);
        assertEquals(List.of(0.5, 0.25), init.getThreshold());
        init.setThreshold(List.of(1.0));
        assertEquals(List.of(1.0), init.getThreshold());
        assertThrows(IllegalArgumentException.class, () -> init.setThreshold(1.5), "0〜1 の外は RangeError（Java では IllegalArgumentException）");

        try (View s = BulixEngine.html(PAGE).size(100, 100).build()) {
            Window w = s.window();
            Element scroller = w.getDocument().getElementById("scroller");
            Element a = w.getDocument().getElementById("a");
            Element b = w.getDocument().getElementById("b");
            List<String> seen = new ArrayList<>();
            IntersectionObserverCallback cb = (entries, o) -> entries.forEach(e -> seen.add(e.getTarget().getId()));
            IntersectionObserver io = w.newIntersectionObserver((entries, o) -> cb.call(entries, o),
                    new IntersectionObserverInit().setRoot(scroller).setThreshold(0.0, 1.0));
            assertSame(scroller, io.getRoot());
            assertEquals(List.of(0.0, 1.0), io.getThresholds(), "並べ替えた境目");
            io.observe(a);
            io.observe(b);
            io.unobserve(b);
            s.frame(0, true);
            assertEquals(List.of("a"), seen, "unobserve した要素は知らせない");
        }
    }

    @Test
    void resizeObserverUnobserveAndEntryTarget() {
        try (View s = BulixEngine.html(PAGE).size(100, 100).build()) {
            Window w = s.window();
            Element a = w.getDocument().getElementById("a");
            Element b = w.getDocument().getElementById("b");
            List<Element> seen = new ArrayList<>();
            ResizeObserverCallback cb = (entries, o) -> entries.forEach(e -> seen.add(e.getTarget()));
            ResizeObserver ro = w.newResizeObserver((entries, o) -> cb.call(entries, o));
            ro.observe(a);
            ro.observe(b);
            ro.unobserve(a);
            s.frame(0, true);
            assertEquals(List.of(b), seen);
        }
    }

    @Test
    void frameRequestCallbackGetsTheFrameTime() {
        try (View s = BulixEngine.html(PAGE).size(100, 100).manualTime().build()) {
            List<Double> times = new ArrayList<>();
            FrameRequestCallback inner = times::add;
            s.window().requestAnimationFrame(t -> inner.call(t));
            s.frame(100, true);
            assertEquals(List.of(100.0), times);
        }
    }
}
