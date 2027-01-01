package io.github.bulixengine.whole_page.dom_and_style_changes;

import static io.github.bulixengine.whole_page.incremental_vs_full.TouchedScenes.BOX;
import static io.github.bulixengine.whole_page.incremental_vs_full.TouchedScenes.SCENES;
import static io.github.bulixengine.whole_page.incremental_vs_full.TouchedScenes.SCROLLER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.whole_page.incremental_vs_full.TouchedScenes.Page;
import io.github.bulixengine.whole_page.incremental_vs_full.TouchedScenes.Scene;
import io.github.bulixengine.architecture_guards.state_and_lifetime.Reachable;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.observer.IntersectionObserverInit;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 文書から外した要素を、文書とビューが忘れること（BX-386）: 触ってから外した要素は残らず、外している間に変えたことと食い違う状態も残らない。
 */
class RemovedElementsTest {
    private static final int EACH = 5;

    /** 要素を作り、触り、外すのをくり返しても、外した要素は 1 つも残らない（文字の欄と {@code contenteditable} の編集は取り消しの履歴が持つので、ここには無い）。 */
    @Test
    void nothingKeepsAnElementThatWasTouchedAndRemoved() throws InterruptedException {
        List<Page> pages = new ArrayList<>();
        Map<String, List<WeakReference<HTMLElement>>> gone = new LinkedHashMap<>();
        try {
            for (Map.Entry<String, Scene> s : SCENES.entrySet()) {
                if (s.getValue().kept()) continue;
                Page p = new Page();
                pages.add(p);
                gone.put(s.getKey(), touchAndRemove(p, s.getValue()));
            }
            for (int i = 0; i < 40 && left(gone) > 0; i++) {
                System.gc();
                Thread.sleep(10); // 弱い参照の回収は GC の後の別のスレッド
            }
            StringBuilder report = new StringBuilder();
            int page = 0;
            for (Map.Entry<String, List<WeakReference<HTMLElement>>> g : gone.entrySet()) {
                Page p = pages.get(page++);
                List<HTMLElement> kept = g.getValue().stream().map(WeakReference::get).filter(java.util.Objects::nonNull).toList();
                if (kept.isEmpty()) continue;
                report.append(g.getKey()).append(": ").append(kept.size()).append(" / ").append(EACH).append(" 個が残る。")
                        .append(Reachable.from(p.v).pathTo(kept.getFirst()).orElse("ビューからは届かない")).append('\n');
            }
            assertEquals("", report.toString());
        } finally {
            pages.forEach(Page::close);
        }
    }

    private static long left(Map<String, List<WeakReference<HTMLElement>>> gone) {
        return gone.values().stream().flatMap(List::stream).filter(r -> r.get() != null).count();
    }

    private static List<WeakReference<HTMLElement>> touchAndRemove(Page p, Scene s) {
        List<WeakReference<HTMLElement>> out = new ArrayList<>();
        for (int i = 0; i < EACH; i++) {
            p.host.setInnerHTML(s.html());
            p.frame();
            HTMLElement e = (HTMLElement) p.host.getFirstElementChild();
            s.touch().on(p, e);
            p.frame();
            e.remove();
            out.add(new WeakReference<>(e));
            p.frame();
        }
        for (int i = 0; i < 3; i++) p.frame();
        return out;
    }

    /** 利用者が観測者を持ち続けなくても、対象がある間は知らせが届く。対象は外している間の大きさ 0 と、戻した後の大きさも知らせる。 */
    @Test
    void anObserverLivesAsLongAsItsTarget() throws InterruptedException {
        try (Page p = new Page()) {
            p.host.setInnerHTML(BOX);
            Element e = p.host.getFirstElementChild();
            List<Double> widths = new ArrayList<>();
            p.v.window().newResizeObserver((r, o) -> r.forEach(x -> widths.add(x.getContentRect().getWidth()))).observe(e);
            p.frame();
            for (int i = 0; i < 3; i++) {
                System.gc();
                Thread.sleep(5);
            }
            e.remove();
            p.frame();
            p.host.appendChild(e);
            p.frame();
            assertEquals(List.of(80.0, 0.0, 80.0), widths);
        }
    }

    /** {@code root} にした要素が捨てられた観測者は、ビューポートで測り直さず、何も知らせない。 */
    @Test
    void anIntersectionRootIsNotKeptAlive() throws InterruptedException {
        try (Page p = new Page()) {
            List<String> calls = new ArrayList<>();
            WeakReference<Element> root = observeInside(p, calls);
            for (int i = 0; i < 40 && root.get() != null; i++) {
                p.frame();
                System.gc();
                Thread.sleep(10);
            }
            assertTrue(root.get() == null, "観測者は root を生かさない");
            calls.clear();
            ((HTMLElement) p.d.getElementById("keep")).setAttribute("style", "margin-top:900px");
            p.frame();
            assertEquals(List.of(), calls);
        }
    }

    private static WeakReference<Element> observeInside(Page p, List<String> calls) {
        p.host.setInnerHTML(SCROLLER);
        p.frame();
        Element root = p.host.getFirstElementChild();
        IntersectionObserverInit init = new IntersectionObserverInit().setRoot(root);
        p.v.window().newIntersectionObserver((r, o) -> calls.add("call"), init).observe(p.d.getElementById("keep"));
        p.frame();
        root.remove();
        return new WeakReference<>(root);
    }

    /** 外している間に消した属性の状態は、戻した後に残らない（不具合 7: 対話の状態に写しを二重に持っていた）。 */
    @Test
    void attributeStatesChangedWhileDetachedAreNotRemembered() {
        for (String attr : List.of("checked", "disabled", "open", "indeterminate")) {
            String tag = attr.equals("open") ? "<details id=c></details>" : "<input type=checkbox id=c>";
            try (View v = BulixEngine.html("<style>:" + attr + "{color:rgb(1,2,3)}</style><div id=h>" + tag + "</div>").size(100, 60).manualTime().build()) {
                v.frame(0, true);
                Document d = v.window().getDocument();
                Element c = d.getElementById("c"), h = d.getElementById("h");
                c.setAttribute(attr, "");
                v.frame(16, true);
                assertTrue(c.matches(":" + attr), attr);
                c.remove();
                c.removeAttribute(attr);
                assertFalse(c.matches(":" + attr), attr);
                h.appendChild(c);
                v.frame(32, true);
                assertFalse(c.matches(":" + attr), attr);
                assertFalse(v.window().getComputedStyle(c).getPropertyValue("color").contains("1, 2, 3"), attr);
            }
        }
    }

    /** 外した要素のスクロール量は 0 に戻る（Chrome と同じ）。滑らかなスクロールの途中なら、そこで止まる。 */
    @Test
    void aReturnedScrollerStartsFromTheTop() {
        try (Page p = new Page()) {
            for (String how : List.of("auto", "smooth")) {
                p.host.setInnerHTML(SCROLLER.replace("auto", "auto;scroll-behavior:" + how));
                p.frame();
                Element e = p.host.getFirstElementChild();
                int[] events = {0};
                e.addEventListener("scroll", x -> events[0]++);
                e.setScrollTop(30);
                e.remove();
                p.host.appendChild(e);
                for (int i = 0; i < 20; i++) p.frame();
                assertEquals(0, e.getScrollTop(), 0.0, how);
                assertEquals(0, events[0], how + ": 外れた時の量の scroll は送らない");
            }
        }
    }

    /** 開いた {@code <select>} の一覧とツールチップは、持ち主が外れたら閉じる。戻しても開いたままにならない。 */
    @Test
    void popupsCloseWithTheirElement() {
        try (Page p = new Page()) {
            p.host.setInnerHTML("<select id=e><option>A<option>B</select>");
            p.frame();
            Element e = p.host.getFirstElementChild();
            p.click(e);
            p.frame();
            e.remove();
            p.host.appendChild(e);
            p.frame();
            p.v.input().dispatch(HostInput.keyDown("ArrowDown", "ArrowDown", 0));
            p.v.input().dispatch(HostInput.keyDown("Enter", "Enter", 0));
            assertEquals("A", ((io.github.bulixengine.api.form.HTMLSelectElement) e).getValue());

            p.host.setInnerHTML(BOX);
            p.frame();
            Element tip = p.host.getFirstElementChild();
            p.move(tip, 0);
            for (int i = 0; i < 12; i++) p.frame();
            assertTrue(p.v.input().tooltip().isPresent());
            tip.remove();
            p.frame();
            assertFalse(p.v.input().tooltip().isPresent());
        }
    }

    /** 変換の途中の欄が外れたら、変換はそこで終わる。戻しても未確定の文字は出ない。 */
    @Test
    void aCompositionEndsWithItsField() {
        try (Page p = new Page()) {
            p.host.setInnerHTML("<input id=e value=a>");
            p.frame();
            HTMLInputElement e = (HTMLInputElement) p.host.getFirstElementChild();
            e.focus();
            p.v.input().dispatch(HostInput.compositionStart());
            p.v.input().dispatch(HostInput.compositionUpdate("ka", 2));
            e.remove();
            p.host.appendChild(e);
            p.frame();
            e.focus();
            p.frame();
            p.type("b");
            assertEquals("ab", e.getValue());
        }
    }
}
