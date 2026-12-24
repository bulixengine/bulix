package io.github.bulixengine.common.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.Reachable;
import io.github.bulixengine.extension.ElementBehavior;
import io.github.bulixengine.extension.HostDrawing;
import io.github.bulixengine.extension.SurfaceImage;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.OfficialExtensions;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.HTMLCanvasElement;
import io.github.bulixengine.web.HTMLDialogElement;
import io.github.bulixengine.web.HTMLElement;
import io.github.bulixengine.web.HTMLInputElement;
import io.github.bulixengine.web.IntersectionObserver;
import io.github.bulixengine.web.IntersectionObserverInit;
import io.github.bulixengine.web.MutationObserver;
import io.github.bulixengine.web.MutationObserverInit;
import io.github.bulixengine.web.Range;
import io.github.bulixengine.web.ResizeObserver;
import io.github.bulixengine.web.Window;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 文書から外した要素を、文書とビューが忘れること（M6a-11）: 触ってから外した要素は残らず、外している間に変えたことと食い違う状態も残らない。
 */
class RemovedElementsTest {
    private static final int EACH = 5;
    private static final String BOX = "<div id=e class=row title=tip style='width:80px;height:20px'><b>text</b> more</div>";
    private static final String SCROLLER = "<div id=e style='height:20px;overflow:auto'><p>1<p>2<p>3<p>4</div>";

    /** 1 つのビューと、その中で触る口。 */
    private static final class Page implements AutoCloseable {
        final View v;
        final Document d;
        final Element host;
        final MutationObserver changes;
        final ResizeObserver sizes;
        final IntersectionObserver sights;
        double t;

        Page() {
            v = BulixEngine.html("<style>.row:hover{color:red}.fade{transition:opacity 1s}.fade.on{opacity:.2}@keyframes spin{to{transform:rotate(1turn)}}</style>"
                            + "<p id=keep>{{x}} keep</p><div id=host></div>")
                    .size(200, 200).manualTime().extension(OfficialExtensions.scene3d()).extension(ctx -> {
                        ctx.elements().define("x-host").renderer(slot -> HostDrawing.pixels(SurfaceImage.of(20, 20, new int[400]))).register();
                        ctx.elements().define("x-b").behavior(el -> new ElementBehavior() { }).register();
                    }).build();
            frame();
            Window w = v.window();
            d = w.getDocument();
            host = d.getElementById("host");
            changes = w.newMutationObserver((r, o) -> { });
            sizes = w.newResizeObserver((r, o) -> { });
            sights = w.newIntersectionObserver((r, o) -> { });
        }

        void frame() { v.frame(t += 60, true); }

        void move(Element el, double dx) {
            var r = el.getBoundingClientRect();
            v.input().dispatch(HostInput.pointerMove((float) (r.getX() + r.getWidth() / 2 + dx), (float) (r.getY() + r.getHeight() / 2)));
        }

        void button(boolean down) { v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, down)); }

        void click(Element el) {
            move(el, 0);
            button(true);
            button(false);
        }

        void type(String s) { v.input().dispatch(HostInput.text(s)); }

        @Override
        public void close() { v.close(); }
    }

    private interface Touch { void on(Page p, HTMLElement e); }

    private record Scene(String html, Touch touch) { }

    private static final Map<String, Scene> SCENES = new LinkedHashMap<>();

    private static void add(String name, String html, Touch touch) { SCENES.put(name, new Scene(html, touch)); }

    static {
        add("何もしない", BOX, (p, e) -> { });
        add("一意の id", BOX, (p, e) -> e.setId("u" + (long) p.t));
        add("ホバー", BOX, (p, e) -> p.move(e, 0));
        add("クリック", BOX, (p, e) -> p.click(e));
        add("押したまま", BOX, (p, e) -> { p.move(e, 0); p.button(true); });
        add("フォーカス", "<button id=e>go</button>", (p, e) -> e.focus());
        add("文字の選択", BOX, (p, e) -> p.d.getSelection().selectAllChildren(e));
        add("範囲", BOX, (p, e) -> { Range r = p.d.createRange(); r.selectNodeContents(e); });
        add("スクロール", SCROLLER, (p, e) -> e.setScrollTop(7));
        add("滑らかなスクロール", SCROLLER.replace("auto", "auto;scroll-behavior:smooth"), (p, e) -> e.setScrollTop(7));
        add("ホイール", SCROLLER, (p, e) -> { p.move(e, 0); p.v.input().dispatch(HostInput.wheel(0, 3)); });
        add("sticky と fixed", "<div id=e style='height:30px;overflow:auto'><i style='position:sticky;top:0'>s</i><u style='position:fixed;left:3px;top:3px'>f</u><p>1<p>2</div>",
                (p, e) -> e.setScrollTop(4));
        add("transition", "<div id=e class=fade style='width:80px;height:20px'>x</div>", (p, e) -> e.getClassList().add("on"));
        add("animation", "<div id=e style='width:80px;height:20px;animation:spin 1s infinite'>x</div>", (p, e) -> { });
        add("popover", "<div id=e popover>pop</div>", (p, e) -> e.showPopover());
        add("dialog", "<dialog id=e>modal <button>ok</button></dialog>", (p, e) -> ((HTMLDialogElement) e).showModal());
        add("select の一覧", "<select id=e><option>A<option>B</select>", (p, e) -> p.click(e));
        add("ツールチップ", BOX, (p, e) -> { p.move(e, 0); for (int i = 0; i < 12; i++) p.frame(); });
        add("ドラッグ", "<div id=e draggable=true style='width:80px;height:20px'>drag</div>", (p, e) -> {
            p.move(e, 0);
            p.button(true);
            p.move(e, 20);
            p.frame();
            p.button(false);
        });
        add("状態の値", "<div id=e title='{{x}}' style='width:{{w}}px'>v {{x}}</div>", (p, e) -> p.v.state().set("x", "" + p.t).set("w", "" + (20 + p.t % 50)));
        add("画像", "<img id=e width=20 height=20 src='data:image/svg+xml,<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"9\" height=\"9\"><rect width=\"9\" height=\"9\"/></svg>'>", (p, e) -> { });
        add("canvas", "<canvas id=e width=20 height=20></canvas>", (p, e) -> ((HTMLCanvasElement) e).getContext("2d"));
        add("svg", "<div id=e><svg width=20 height=20><circle r=5 cx=9 cy=9 /></svg></div>", (p, e) -> { });
        add("切り抜きの参照", "<div id=e style='width:20px;height:20px;clip-path:url(#cut)'><svg width=0 height=0><clipPath id=cut><rect width=9 height=9 /></clipPath></svg></div>", (p, e) -> { });
        add("style 要素", "<div id=e><style>.zz{color:red}</style></div>", (p, e) -> { });
        add("ホストの描く要素", "<x-host id=e style='width:20px;height:20px'></x-host>", (p, e) -> { });
        add("振る舞い", "<x-b id=e>b</x-b>", (p, e) -> { });
        add("リスナー", BOX, (p, e) -> { e.addEventListener("click", x -> e.getId()); p.click(e); });
        add("MutationObserver", BOX, (p, e) -> { p.changes.observe(e, MutationObserverInit.builder().attributes(true).subtree(true).build()); e.setAttribute("title", "x" + p.t); });
        add("ResizeObserver", BOX, (p, e) -> p.sizes.observe(e));
        add("IntersectionObserver", BOX, (p, e) -> p.sights.observe(e));
        add("要素を握る観測者", BOX, (p, e) -> {
            p.v.window().newMutationObserver((r, o) -> e.getId()).observe(e, MutationObserverInit.builder().childList(true).build());
            p.v.window().newResizeObserver((r, o) -> e.getId()).observe(e);
            p.v.window().newIntersectionObserver((r, o) -> e.getId()).observe(e);
        });
        add("details", "<details id=e open><summary>s</summary>body</details>", (p, e) -> p.click(e.getFirstElementChild()));
        add("checkbox", "<label id=e><input type=checkbox name=c> c</label>", (p, e) -> p.click(e.getFirstElementChild()));
        add("radio", "<form id=e><input type=radio name=r value=1><input type=radio name=r value=2></form>", (p, e) -> p.click(e.getFirstElementChild()));
        add("range", "<input id=e type=range min=0 max=9>", (p, e) -> p.click(e));
        add("viewport-3d", "<viewport-3d id=e style='width:30px;height:20px'></viewport-3d>", (p, e) -> { });
        add("ポインタの捕捉", "<button id=e>p</button>", (p, e) -> { p.click(e); e.requestPointerLock(); });
        add("算出スタイル", BOX, (p, e) -> p.v.window().getComputedStyle(e).getPropertyValue("color"));
        add("当たり判定", BOX, (p, e) -> p.v.frames().drawn().ifPresent(f -> f.hitTest(20, 60)));
    }

    /** 要素を作り、触り、外すのをくり返しても、外した要素は 1 つも残らない（文字の欄と {@code contenteditable} の編集は取り消しの履歴が持つので、ここには無い）。 */
    @Test
    void nothingKeepsAnElementThatWasTouchedAndRemoved() throws InterruptedException {
        List<Page> pages = new ArrayList<>();
        Map<String, List<WeakReference<HTMLElement>>> gone = new LinkedHashMap<>();
        try {
            for (Map.Entry<String, Scene> s : SCENES.entrySet()) {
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
            p.host.setInnerHTML(s.html);
            p.frame();
            HTMLElement e = (HTMLElement) p.host.getFirstElementChild();
            s.touch.on(p, e);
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
            assertEquals("A", ((io.github.bulixengine.web.HTMLSelectElement) e).getValue());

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
