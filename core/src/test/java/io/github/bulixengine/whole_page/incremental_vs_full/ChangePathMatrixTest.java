package io.github.bulixengine.whole_page.incremental_vs_full;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.whole_page.incremental_vs_full.TouchedScenes.Page;
import io.github.bulixengine.whole_page.incremental_vs_full.TouchedScenes.Scene;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l5_host.view_surface.ViewInternals;
import io.github.bulixengine.core.l5_host.live_view.InvalidationLevel;
import io.github.bulixengine.architecture_guards.state_and_lifetime.Reachable;
import io.github.bulixengine.host.ElementHandle;
import io.github.bulixengine.host.FrameSnapshot;
import io.github.bulixengine.host.HitResult;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.KeyMods;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.DocumentFragment;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.HTMLElement;
import io.github.bulixengine.web.HTMLFormElement;
import io.github.bulixengine.web.HTMLInputElement;
import io.github.bulixengine.web.Node;
import io.github.bulixengine.web.Range;
import io.github.bulixengine.web.Selection;
import io.github.bulixengine.web.Text;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

/**
 * DOM を変える全ての経路と、要素の持つ全ての状態の組み合わせ（BX-390）。{@link TouchedScenes} の場面で触った要素を、下の経路の 1 つで変え、
 * どの組でも守る約束を確かめる。経路か場面を足せば、組み合わせは自動で増える。
 *
 * <ul>
 *   <li>増分で作った画面は、前回の木と記憶を捨てて組み直した画面と、画素も項目も同じ。</li>
 *   <li>描いたフレームの箱と当たり判定は、文書に居る要素だけに戻り、要素の取っ手は同じ要素に戻る。</li>
 *   <li>フォーカス・選択・捕捉は文書の中だけを指し、外れた要素には何の状態も残らない。</li>
 *   <li>触っていない別のビューの画面は変わらない。</li>
 *   <li>終わった後に、外した要素は 1 つも残らない（編集の取り消しの履歴が持つ経路を除く）。</li>
 * </ul>
 */
class ChangePathMatrixTest {
    private interface Act { void on(Page p, Page other, HTMLElement e); }

    /** 変更の経路。{@code wrap} は要素の置き場所、{@code kept} は編集の履歴が要素を持つ（残った数を数えない）。 */
    private record ChangePath(String name, UnaryOperator<String> wrap, boolean kept, Act act) { }

    private static final List<ChangePath> PATHS = new ArrayList<>();

    private static void path(String name, Act act) { PATHS.add(new ChangePath(name, h -> h + "<i>sib</i>", false, act)); }

    private static void path(String name, String before, String after, Act act) { PATHS.add(new ChangePath(name, h -> before + h + after, false, act)); }

    private static void edit(String name, Act act) { PATHS.add(new ChangePath(name, h -> "<div contenteditable id=ed>a " + h + " z</div>", true, act)); }

    static {
        path("外す", (p, q, e) -> e.remove());
        path("外して同じフレームで戻す", (p, q, e) -> { e.remove(); p.host.appendChild(e); });
        path("外して次のフレームで戻す", (p, q, e) -> { e.remove(); p.frame(); p.host.insertBefore(e, p.host.getFirstChild()); });
        path("外さずに後ろへ移す", (p, q, e) -> p.host.appendChild(e));
        path("兄弟を前へ移す", (p, q, e) -> p.host.insertBefore(p.host.getLastChild(), e));
        path("入れ物ごと外して戻す", "<div id=box>", "</div>", (p, q, e) -> { Node box = e.getParentNode(); box.getParentNode().removeChild(box); p.host.appendChild(box); });
        path("入れ物を外して中を移す", "<div id=box>", "</div>", (p, q, e) -> { ((Element) e.getParentNode()).remove(); p.host.appendChild(e); });
        path("隠して出す", "<div id=box>", "</div>", (p, q, e) -> {
            HTMLElement box = (HTMLElement) e.getParentNode();
            box.setHidden(true);
            p.frame();
            box.setHidden(false);
        });
        path("隠したまま", "<div id=box>", "</div>", (p, q, e) -> ((HTMLElement) e.getParentNode()).setHidden(true));
        path("replaceChild", (p, q, e) -> p.host.replaceChild(p.d.createElement("b"), e));
        path("replaceWith で自分を包む", (p, q, e) -> { Element box = p.d.createElement("div"); e.replaceWith(box); box.appendChild(e); });
        path("replaceChildren", (p, q, e) -> p.host.replaceChildren(p.d.createTextNode("t"), e));
        path("親の innerHTML", (p, q, e) -> p.host.setInnerHTML("<i>new</i><p>x</p>"));
        path("自分の innerHTML", (p, q, e) -> e.setInnerHTML("<i>in</i>"));
        path("outerHTML", (p, q, e) -> e.setOuterHTML("<i>a</i><b>b</b>"));
        path("親の textContent", (p, q, e) -> p.host.setTextContent("plain"));
        path("自分の textContent", (p, q, e) -> e.setTextContent("plain"));
        path("splitText", (p, q, e) -> { Text t = firstText(e); if (t != null && t.getData().length() > 1) t.splitText(1); });
        path("文字の書き換え", (p, q, e) -> { Text t = firstText(e); if (t != null) t.setData("changed text"); });
        path("断片で足す", (p, q, e) -> {
            DocumentFragment f = p.d.createDocumentFragment();
            f.appendChild(p.d.createElement("u"));
            f.appendChild(e);
            p.host.insertBefore(f, p.host.getFirstChild());
        });
        path("写しを足す", (p, q, e) -> p.host.appendChild(e.cloneNode(true)));
        path("別の文書へ移す", (p, q, e) -> q.host.appendChild(e));
        path("別の文書へ移して戻す", (p, q, e) -> { q.host.appendChild(e); q.frame(); p.host.appendChild(e); });
        path("Range.deleteContents", (p, q, e) -> around(p, e).deleteContents());
        path("Range.extractContents と insertNode", (p, q, e) -> {
            DocumentFragment f = around(p, e).extractContents();
            Range r = p.d.createRange();
            r.selectNodeContents(p.host);
            r.collapse(false);
            r.insertNode(f);
        });
        path("Range.surroundContents", (p, q, e) -> around(p, e).surroundContents(p.d.createElement("section")));
        path("Selection.deleteFromDocument", (p, q, e) -> { p.d.getSelection().selectAllChildren(p.host); p.d.getSelection().deleteFromDocument(); });
        path("属性を変える", (p, q, e) -> { e.setAttribute("class", "other"); e.setAttribute("dir", "rtl"); e.removeAttribute("title"); });
        path("id を変える", (p, q, e) -> e.setId("renamed"));
        path("{{…}} の更新", "<p>{{x}}</p><div title='{{x}}' style='margin-left:{{m}}px'>", "</div>", (p, q, e) -> p.v.state().set("x", "after").set("m", 5));
        rows("data-list の行を消す", List.of(2));
        rows("data-list の行を並べ替える", List.of(3, 2, 1));
        rows("data-list の行を前に足す", List.of(0, 1, 2, 3));
        rows("data-list を空にする", List.of());
        edit("選んで消す", (p, q, e) -> { select(p, e); key(p, "Delete", 0); });
        edit("選んで打つ", (p, q, e) -> { select(p, e); p.type("t"); });
        edit("消して取り消す", (p, q, e) -> { select(p, e); key(p, "Delete", 0); p.frame(); key(p, "z", KeyMods.CONTROL); });
        edit("打って取り消してやり直す", (p, q, e) -> { select(p, e); p.type("t"); key(p, "z", KeyMods.CONTROL); p.frame(); key(p, "y", KeyMods.CONTROL); });
    }

    private static void rows(String name, List<Integer> next) {
        path(name, "<div data-list=rows><template><div id=row{{id}}>r{{id}} <b>", "</b></div></template></div>", (p, q, e) -> p.v.state().setList("rows", items(next)));
    }

    private static List<Map<String, String>> items(List<Integer> ids) {
        return ids.stream().map(i -> Map.of("id", "" + i)).toList();
    }

    private static Range around(Page p, Node e) {
        Range r = p.d.createRange();
        r.selectNode(e);
        return r;
    }

    private static void select(Page p, Element e) {
        ((HTMLElement) p.d.getElementById("ed")).focus();
        Selection s = p.d.getSelection();
        s.removeAllRanges();
        s.addRange(around(p, e));
    }

    private static void key(Page p, String key, int modifiers) { p.v.input().dispatch(HostInput.keyDown(key, key.length() == 1 ? "Key" + key.toUpperCase(java.util.Locale.ROOT) : key, modifiers)); }

    private static Text firstText(Node n) {
        if (n instanceof Text t) return t;
        for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) {
            Text t = firstText(c);
            if (t != null) return t;
        }
        return null;
    }

    @Test
    void everyPathKeepsEveryState() throws InterruptedException {
        Map<String, List<WeakReference<HTMLElement>>> gone = new java.util.concurrent.ConcurrentHashMap<>();
        Map<String, Page> pages = new java.util.concurrent.ConcurrentHashMap<>();
        List<String> bad = java.util.Collections.synchronizedList(new ArrayList<>());
        try {
            TouchedScenes.SCENES.entrySet().parallelStream().forEach(s -> {
                Page p = new Page();
                pages.put(s.getKey(), p);
                try (Page q = new Page()) {
                    q.host.setInnerHTML("<b>other</b>");
                    q.frame();
                    for (ChangePath c : PATHS) {
                        String at = s.getKey() + " × " + c.name + ": ";
                        try {
                            WeakReference<HTMLElement> e = run(p, q, s.getValue(), c, at, bad);
                            if (!c.kept && !s.getValue().kept()) gone.computeIfAbsent(s.getKey(), k -> new ArrayList<>()).add(e);
                        } catch (RuntimeException | AssertionError x) {
                            bad.add(at + x + " " + Arrays.stream(x.getStackTrace()).limit(4).toList());
                        }
                    }
                }
                p.host.replaceChildren();
                p.v.load("<p>end</p>"); // 編集の履歴も終える
                p.frame();
                p.frame();
            });
            for (int i = 0; i < 40 && gone.values().stream().flatMap(List::stream).anyMatch(r -> r.get() != null); i++) {
                System.gc();
                Thread.sleep(10); // 弱い参照の回収は GC の後の別のスレッド
            }
            gone.forEach((name, refs) -> {
                for (int i = 0; i < refs.size(); i++) {
                    HTMLElement e = refs.get(i).get();
                    if (e != null) bad.add(name + ": " + i + " 番目の経路で変えた要素が残る: " + Reachable.from(pages.get(name).v).pathTo(e).orElse("ビューからは届かない"));
                }
            });
        } finally {
            pages.values().forEach(Page::close);
        }
        assertTrue(bad.isEmpty(), bad.size() + " 件 / " + PATHS.size() * TouchedScenes.SCENES.size() + " 組\n" + String.join("\n", bad.stream().sorted().limit(40).toList()));
    }

    /**
     * 経路を続けて重ねる: 触った要素のある頁で、乱数で選んだ要素に乱数で選んだ経路を {@code matrix.steps} 手（既定 8）掛け、外した要素も後で
     * 戻す。どの手の後でも上の約束を守る（種の数は {@code -Dmatrix.seeds}。既定は場面ごとに 6）。
     */
    @Test
    void pathsAppliedOneAfterAnotherKeepEveryState() {
        int seeds = Integer.getInteger("matrix.seeds", 6), steps = Integer.getInteger("matrix.steps", 8);
        List<String> bad = java.util.Collections.synchronizedList(new ArrayList<>());
        List<Map.Entry<String, Scene>> scenes = List.copyOf(TouchedScenes.SCENES.entrySet());
        java.util.stream.IntStream.range(0, scenes.size() * seeds).parallel().forEach(k -> {
            Map.Entry<String, Scene> s = scenes.get(k % scenes.size());
            StringBuilder log = new StringBuilder(s.getKey() + " 種 " + k / scenes.size());
            try (Page p = new Page(); Page q = new Page()) {
                sequence(p, q, s.getValue(), new Random(k * 31L + 7), steps, log, bad);
            } catch (RuntimeException | AssertionError x) {
                bad.add(log + ": " + x + " " + Arrays.stream(x.getStackTrace()).limit(6).toList());
            }
        });
        assertTrue(bad.isEmpty(), bad.size() + " 件\n" + String.join("\n", bad.stream().sorted().limit(20).toList()));
    }

    private static void sequence(Page p, Page q, Scene s, Random rnd, int steps, StringBuilder log, List<String> bad) {
        place(p, PATHS.get(rnd.nextInt(PATHS.size())).wrap.apply(s.html()));
        Element row = p.d.getElementById("e_k_2"), e = row != null ? row : p.d.getElementById("e");
        s.touch().on(p, (HTMLElement) e);
        p.frame();
        List<HTMLElement> away = new ArrayList<>();
        int before = bad.size();
        for (int step = 0; step < steps && bad.size() == before; step++) {
            List<HTMLElement> here = new ArrayList<>();
            for (Node n : p.host.querySelectorAll("*")) if (n instanceof HTMLElement h && h.closest("template") == null) here.add(h);
            HTMLElement at = here.isEmpty() ? null : here.get(rnd.nextInt(here.size()));
            ChangePath c = PATHS.get(rnd.nextInt(PATHS.size()));
            if (at == null || !away.isEmpty() && rnd.nextInt(4) == 0) {
                if (away.isEmpty()) return;
                log.append(" → 戻す");
                p.host.appendChild(away.remove(rnd.nextInt(away.size())));
            } else if (fits(p, c, at)) {
                if (c.kept && p.d.getElementById("ed") == null) continue;
                log.append(" → ").append(name(at)).append(" を ").append(c.name);
                try {
                    c.act.on(p, q, at);
                } catch (DOMException x) {
                    log.append("（断られた）"); // 入れ子にできない所へ移すなど
                }
                if (!at.isConnected()) away.add(at);
            }
            if (rnd.nextInt(3) == 0) continue; // 1 フレームに続けて掛ける
            p.frame();
            q.frame();
            consistent(p, log + ": ", bad);
            consistent(q, log + ": ", bad);
            sameAsRebuilt(p, log + ": ", bad);
        }
    }

    /** 経路 {@code c} が、頁の中の要素 {@code at} に掛けられるか（直下の子に掛ける経路と、入れ物ごと動かす経路）。 */
    private static boolean fits(Page p, ChangePath c, HTMLElement at) {
        boolean top = at.getParentNode() == p.host;
        if (c.name.startsWith("兄弟") || c.name.equals("replaceChild")) return top;
        return !top || !c.name.startsWith("入れ物") && !c.name.startsWith("隠");
    }

    private static WeakReference<HTMLElement> run(Page p, Page q, Scene s, ChangePath c, String at, List<String> bad) {
        place(p, c.wrap.apply(s.html()));
        Element row = p.d.getElementById("e_k_2"); // data-list の行の中の id には行の鍵が付く
        HTMLElement e = (HTMLElement) (row != null ? row : p.d.getElementById("e"));
        s.touch().on(p, e);
        p.frame();
        int[] other = q.v.pixels().clone();
        c.act.on(p, q, e);
        p.frame();
        q.frame();
        if (!c.name.startsWith("別の文書") && !Arrays.equals(other, q.v.pixels())) bad.add(at + "別のビューの画面が変わった");
        for (Page x : List.of(p, q)) {
            consistent(x, at, bad);
            sameAsRebuilt(x, at, bad);
        }
        if (!e.isConnected()) forgotten(e, at, bad);
        observed(p, e, at, bad);
        p.button(false);
        p.d.exitPointerLock();
        for (int i = 0; i < 2; i++) p.frame();
        sameAsRebuilt(p, at + "落ち着いた後: ", bad);
        q.host.setInnerHTML("<b>other</b>");
        q.frame();
        return new WeakReference<>(e);
    }

    private static void place(Page p, String html) {
        p.v.state().set("x", "before").set("m", 0).setList("rows", items(List.of(1, 2, 3)));
        p.sizes.disconnect();
        p.sights.disconnect();
        p.width = null;
        p.visible = null;
        p.host.setInnerHTML(html);
        p.frame();
    }

    /** 増分で作った画面と、同じ時刻のまま前回の木と記憶を捨てて組み直した画面。 */
    private static void sameAsRebuilt(Page p, String at, List<String> bad) {
        var ui = ViewInternals.engine(p.v);
        int[] live = p.v.pixels().clone();
        List<String> items = TestItems.of(ui).stream().map(MutationScenario::sig).toList();
        ui.markInvalidation(InvalidationLevel.RELAYOUT);
        p.v.frame(p.t, true);
        List<String> fresh = TestItems.of(ui).stream().map(MutationScenario::sig).toList();
        for (int i = 0; i < Math.max(items.size(), fresh.size()); i++) {
            String a = i < items.size() ? items.get(i) : "無し", b = i < fresh.size() ? fresh.get(i) : "無し";
            if (a.equals(b)) continue;
            bad.add(at + "項目 " + i + " が組み直しと違う: " + a + " | " + b);
            return;
        }
        if (!Arrays.equals(live, p.v.pixels())) bad.add(at + "画素が組み直しと違う");
    }

    /** 描いたフレーム・取っ手・フォーカス・選択・捕捉が、今の文書の要素だけを指す。 */
    private static void consistent(Page p, String at, List<String> bad) {
        numbers(p, at, bad);
        FrameSnapshot f = p.v.frames().drawn().orElseThrow();
        for (Element el : elements(p)) {
            if (el instanceof HTMLInputElement in) owner(p, in, at, bad);
            ElementHandle h = p.v.elements().handle(el);
            if (p.v.elements().resolve(h).orElse(null) != el) bad.add(at + "取っ手が別の要素に戻る: " + name(el));
            DOMRect box = f.bounds(h).orElse(null);
            if (box == null || box.getWidth() <= 0 || box.getHeight() <= 0) continue;
            double x = box.getX() + box.getWidth() / 2, y = box.getY() + box.getHeight() / 2;
            HitResult hit = f.hitTest(x, y).orElse(null);
            if (hit == null) continue;
            Element at2 = p.v.elements().resolve(hit.element()).orElse(null);
            if (at2 == null || !at2.isConnected() || at2.getOwnerDocument() != p.d) bad.add(at + name(el) + " の真ん中の当たりが文書の要素に戻らない: " + at2);
        }
        Element active = p.d.getActiveElement(), locked = p.d.getPointerLockElement();
        if (active != null && !active.isConnected()) bad.add(at + "フォーカスが外れた要素にある");
        if (locked != null && !locked.isConnected()) bad.add(at + "ポインタのロックが外れた要素にある");
        p.v.input().focus().ifPresent(i -> { if (p.v.elements().resolve(i.element()).isEmpty()) bad.add(at + "フォーカスの取っ手が戻らない"); });
        p.v.input().pointerCapture().ifPresent(h -> { if (p.v.elements().resolve(h).isEmpty()) bad.add(at + "捕捉の取っ手が戻らない"); });
        Selection sel = p.d.getSelection();
        for (Node n : new Node[]{sel.getAnchorNode(), sel.getFocusNode()}) if (n != null && !n.isConnected()) bad.add(at + "選択が外れた節にある");
    }

    /** 観測者が最後に知らせた値は、今の値と同じ（この文書の要素だけ）。 */
    private static void observed(Page p, HTMLElement e, String at, List<String> bad) {
        if (e.getOwnerDocument() != p.d) return;
        DOMRect r = e.getBoundingClientRect();
        if (p.width != null && p.width != r.getWidth()) bad.add(at + "ResizeObserver の幅 " + p.width + " ≠ 今の幅 " + r.getWidth());
        boolean visible = r.getWidth() > 0 && r.getX() < p.v.width() && r.getY() < p.v.height();
        if (p.visible != null && p.visible != visible) bad.add(at + "IntersectionObserver の答え " + p.visible + " ≠ " + visible);
    }

    /** 欄の持ち主は、{@code form} 属性の指す form か、一番近い祖先の form。 */
    private static void owner(Page p, HTMLInputElement in, String at, List<String> bad) {
        String id = in.getAttribute("form");
        Element want = id == null ? in.closest("form") : p.d.getElementById(id) instanceof HTMLFormElement f ? f : null;
        if (in.getForm() != want) bad.add(at + "欄の持ち主が " + in.getForm() + "（正しくは " + want + "）");
    }

    /** 層の番号は節の今の番号で、2 つの節が 1 つの番号を持たない。 */
    private static void numbers(Page p, String at, List<String> bad) {
        Map<Integer, Object> owners = new java.util.HashMap<>();
        for (var l : ViewInternals.engine(p.v).scene().nodeLayers()) {
            if (l.node() == null || !l.node().hasNodeId()) continue;
            if (l.nodeId() != l.node().nodeId()) bad.add(at + "層の番号 " + l.nodeId() + " ≠ 節の番号 " + l.node().nodeId());
            Object other = owners.put(l.nodeId(), l.node());
            if (other != null && other != l.node()) bad.add(at + "番号 " + l.nodeId() + " を 2 つの節が持つ");
        }
    }

    private static List<Element> elements(Page p) {
        List<Element> out = new ArrayList<>();
        for (Node n : p.d.getBody().querySelectorAll("*")) out.add((Element) n);
        return out;
    }

    /** 外れた要素に、文書の中でだけ成り立つ状態が残っていない。 */
    private static void forgotten(HTMLElement e, String at, List<String> bad) {
        for (String state : List.of(":hover", ":active", ":focus", ":focus-within", ":focus-visible", ":modal", ":popover-open")) {
            if (e.matches(state) || e.querySelector(state) != null) bad.add(at + "外れた要素が " + state + " のまま");
        }
        if (e.getScrollTop() != 0) bad.add(at + "外れた要素のスクロール量が " + e.getScrollTop());
        DOMRect r = e.getBoundingClientRect();
        if (r.getWidth() != 0 || r.getHeight() != 0) bad.add(at + "外れた要素に箱がある: " + r.getWidth() + "x" + r.getHeight());
    }

    private static String name(Element e) { return e.getLocalName() + (e.getId().isEmpty() ? "" : "#" + e.getId()); }
}
