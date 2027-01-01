package io.github.bulixengine.whole_page.box_layout;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l2_document.box_tree.box_types.Display;

import io.github.bulixengine.core.l2_document.dom.focus_and_activation.DefaultActionContext;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.focus_and_activation.StandardDefaultActions;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Top Layer（dialog.showModal・popover）。 */
public class TopLayerTest {

    private static final int W = 400, H = 300;
    private static final String CSS = "<style>body{margin:0;font:16px/20px monospace} #d,#p{width:100px;height:40px;padding:0;border:0}</style>";

    private static final class Ctx {
        final Document doc;

        Ctx(String html) {
            doc = DocumentLoader.parseDocument(CSS + html, "", W, H);
        }

        TestBoxes.Box layout() {
            return TestBoxes.root(FrameRender.document(doc, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK,
                    (io.github.bulixengine.core.l2_document.dom.InteractionState) ((io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument) doc.root).interactionState()).scene());
        }

        HtmlElement el(String id) {
            return (HtmlElement) doc.dom().getElementById(id);
        }
    }

    /** 描かれる箱（{@code display: none} の箱は無いものとして扱う）。 */
    private static TestBoxes.Box find(TestBoxes.Box box, String id) {
        if (box.node != null && id.equals(box.node.getAttribute("id"))) {
            return box.display() != null && box.display().outer() == Display.Outer.NONE ? null : box;
        }
        for (TestBoxes.Box c : TestBoxes.elements(box)) {
            TestBoxes.Box h = find(c, id);
            if (h != null) return h;
        }
        return null;
    }

    @Test
    public void closedDialogIsNotRendered() {
        Ctx c = new Ctx("<dialog id=d>x</dialog>");
        assertNull(find(c.layout(), "d"));
    }

    @Test
    public void showModalCentersInViewportAndCloseHides() {
        Ctx c = new Ctx("<div style='height:1000px'></div><dialog id=d>x</dialog>");
        c.el("d").showModal();
        TestBoxes.Box d = find(c.layout(), "d");
        assertNotNull(d);
        assertEquals((W - 100) / 2f, d.x(), 0.5f);
        assertEquals((H - 40) / 2f, d.y(), 0.5f);
        c.el("d").close();
        assertNull(find(c.layout(), "d"));
    }

    @Test
    public void popoverIsHiddenUntilShown() {
        Ctx c = new Ctx("<div id=p popover>hi</div>");
        assertNull(find(c.layout(), "p"));
        c.el("p").showPopover();
        TestBoxes.Box p = find(c.layout(), "p");
        assertNotNull(p);
        assertEquals((W - 100) / 2f, p.x(), 0.5f);
        assertTrue(c.el("p").togglePopover() == false);
        assertNull(find(c.layout(), "p"));
    }

    /** 表示中の popover は、祖先のスタッキングコンテキストの外の、あとから来る z-index の高い兄弟より前面に描かれる。 */
    @Test
    public void popoverPaintsAboveLaterHigherZIndexSiblings() {
        Ctx c = new Ctx("<div style='position:relative;z-index:1'><div id=p popover style='background:#f00'>hi</div></div>"
                + "<div id=s style='position:absolute;left:0;top:0;width:50px;height:50px;z-index:5;background:#00f'></div>");
        c.el("p").showPopover();
        TestBoxes.Box root = c.layout();
        var items = TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(c.doc, W, H, java.util.Map.of(), new io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState(), io.github.bulixengine.core.l1_base.text.text_types.FontResolver.FALLBACK, (io.github.bulixengine.core.l2_document.dom.InteractionState) ((io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument) c.doc.root).interactionState()));
        int ip = -1, is = -1;
        for (int i = 0; i < items.size(); i++) {
            String id = items.get(i).id();
            if (id.equals("p") || id.startsWith("p_")) ip = i;
            if (id.equals("s") || id.startsWith("s_")) is = i;
        }
        assertTrue(is >= 0 && ip >= 0, "items found");
        assertTrue(ip > is, "popover must paint after the z-index:5 sibling (ip=" + ip + ", is=" + is + ")");
    }

    private java.util.List<io.github.bulixengine.test_support.page_samples.TestItem> render(Ctx c) {
        TestBoxes.Box root = c.layout();
        return TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(c.doc, W, H, java.util.Map.of(), new ScrollState(), io.github.bulixengine.core.l1_base.text.text_types.FontResolver.FALLBACK, (io.github.bulixengine.core.l2_document.dom.InteractionState) ((io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument) c.doc.root).interactionState()));
    }

    private static io.github.bulixengine.test_support.page_samples.TestItem item(
            java.util.List<io.github.bulixengine.test_support.page_samples.TestItem> items, String id) {
        return items.stream().filter(i -> i.id().equals(id)).findFirst().orElse(null);
    }

    /** モーダルの dialog は ::backdrop をビューポート全面に、dialog の直前に描く。閉じたら消える。 */
    @Test
    public void modalDialogPaintsBackdropBehindItself() {
        Ctx c = new Ctx("<style>dialog::backdrop{background:rgba(255,0,0,0.5)}</style><dialog id=d>x</dialog>");
        c.el("d").showModal();
        var items = render(c);
        var bd = item(items, "d_backdrop");
        assertNotNull(bd, "backdrop item");
        var absBd = io.github.bulixengine.test_support.page_samples.TestItems.absolute(items, bd);
        assertEquals(0, absBd.x());
        assertEquals(0, absBd.y());
        assertEquals(W, absBd.width());
        assertEquals(H, absBd.height());
        assertEquals(0x80FF0000, bd.bgColor() & 0xFFFFFFFF, 0);
        int ib = items.indexOf(bd), id = -1;
        for (int i = 0; i < items.size(); i++) if (items.get(i).id().equals("d") || items.get(i).id().startsWith("d_") && !items.get(i).id().equals("d_backdrop")) { id = i; break; }
        assertTrue(ib < id, "backdrop before dialog");
        c.el("d").close();
        assertNull(item(render(c), "d_backdrop"));
    }

    /** show()（モードレス）は backdrop を持たない。 */
    @Test
    public void nonModalDialogHasNoBackdrop() {
        Ctx c = new Ctx("<dialog id=d>x</dialog>");
        c.el("d").show();
        assertNull(item(render(c), "d_backdrop"));
    }

    /** 利用者のクリック（ビューの入力と同じ既定の動作）。 */
    private static void click(HtmlElement el) {
        scope(el).send(el, new io.github.bulixengine.core.l2_document.dom.event_objects.CoreUIEvent("click", true, true, 0), StandardDefaultActions.click(new DefaultActionContext() {
            @Override public void checkedChanged(HtmlNode node, boolean checked) { }
            @Override public void dispatchClickTo(HtmlNode target) { }
            @Override public void navigateTo(String href) { }
        }));
    }

    /** 利用者の {@code Esc}。 */
    private static void escape(HtmlElement el) { StandardDefaultActions.dismissTopmost(scope(el)); }

    private static EventScope scope(HtmlElement el) { return EventScope.over((HtmlNode) el.getOwnerDocument()); }

    @Test
    public void popovertargetButtonTogglesShowsAndHides() {
        Ctx c = new Ctx("<button id=b popovertarget=p>t</button><button id=bs popovertarget=p popovertargetaction=show>s</button>"
                + "<button id=bh popovertarget=p popovertargetaction=hide>h</button><div id=p popover>x</div><div id=out>o</div>");
        HtmlElement p = c.el("p");
        click(c.el("b"));
        assertTrue(p.isPopoverOpen());
        click(c.el("b"));
        assertFalse(p.isPopoverOpen());
        click(c.el("bs"));
        click(c.el("bs"));
        assertTrue(p.isPopoverOpen());
        click(c.el("bh"));
        assertFalse(p.isPopoverOpen());
    }

    @Test
    public void autoPopoverClosesOnOutsideClickButNotInsideOrManual() {
        Ctx c = new Ctx("<div id=p popover><span id=in>x</span></div><div id=m popover=manual>y</div><div id=out>o</div>");
        c.el("p").showPopover();
        c.el("m").showPopover();
        click(c.el("in"));
        assertTrue(c.el("p").isPopoverOpen(), "click inside keeps it open");
        click(c.el("out"));
        assertFalse(c.el("p").isPopoverOpen(), "light dismiss");
        assertTrue(c.el("m").isPopoverOpen(), "manual is not dismissed");
    }

    @Test
    public void escapeClosesTopmostPopoverThenModalDialogWithCancelAndClose() {
        Ctx c = new Ctx("<dialog id=d>x</dialog><div id=p popover>y</div>");
        java.util.List<String> events = new java.util.ArrayList<>();
        HtmlElement d = c.el("d");
        d.addEventListener("cancel", e -> events.add("cancel"));
        d.addEventListener("close", e -> events.add("close"));
        d.showModal();
        c.el("p").showPopover();
        escape(c.el("d"));
        assertFalse(c.el("p").isPopoverOpen(), "popover (topmost) closes first");
        assertTrue(d.isModalOpen());
        escape(c.el("d"));
        assertFalse(d.isModalOpen());
        assertFalse(d.hasAttribute("open"));
        assertEquals(java.util.List.of("cancel", "close"), events);
    }

    @Test
    public void preventedCancelKeepsModalDialogOpen() {
        Ctx c = new Ctx("<dialog id=d>x</dialog>");
        HtmlElement d = c.el("d");
        d.addEventListener("cancel", e -> e.preventDefault());
        d.showModal();
        escape(d);
        assertTrue(d.isModalOpen());
    }
}
