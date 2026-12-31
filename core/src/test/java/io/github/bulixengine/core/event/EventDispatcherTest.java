package io.github.bulixengine.core.event;

import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.MouseEvent;
import io.github.bulixengine.core.l2_document.dom.focus_and_activation.DefaultActionContext;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentOwner;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.focus_and_activation.StandardDefaultActions;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l4_paint.*;
import io.github.bulixengine.core.l1_base.text.*;
import io.github.bulixengine.core.l1_base.text.text_types.*;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.Viewport;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.LayoutMetrics;
import io.github.bulixengine.core.l2_document.css.keyword_types.Overflow;
import io.github.bulixengine.core.l2_document.css.keyword_types.TextAlign;
import io.github.bulixengine.core.l2_document.css.keyword_types.BorderStyle;

public class EventDispatcherTest {
    private interface InlineAction { void run(HtmlNode node, Event event, String action); }

    /** {@code on*} 属性の動作を {@code inline} が受ける文書の body。 */
    private static HtmlNode owned(String html, InlineAction inline) {
        HtmlDocument doc = (HtmlDocument) DocumentLoader.parseDocument(html, "", 100, 100).root;
        doc.owner(new DocumentOwner() {
            @Override public void runInlineAction(HtmlNode node, Event event, String action) { inline.run(node, event, action); }
        });
        return (HtmlNode) doc.getBody();
    }

    @Test
    public void testEventBubblingFiresContainerOnClick() {
        // コンテナの onclick が子のクリックで発火すること（BX-005 の完了条件）
        List<String> actions = new ArrayList<>();
        HtmlNode root = owned("<div id=\"container\" onclick=\"container_clicked\"><button id=\"btn\">Click Me</button></div>", (node, event, action) -> actions.add(node.getId() + ":" + action));
        HtmlNode container = root.children().get(0);
        HtmlNode btn = container.children().get(0);

        btn.dispatchEvent(CoreEvent.click(10, 10, 0));

        // ボタン自身には onclick は無いが、バブリングによって親コンテナの onclick が呼ばれる
        assertEquals(List.of("container:container_clicked"), actions);
    }

    @Test
    public void testStopPropagationPreventsBubbling() {
        List<String> actions = new ArrayList<>();
        HtmlNode root = owned("<div id=\"parent\" onclick=\"parent_act\"><button id=\"child\" onclick=\"child_act\">Btn</button></div>",
                (node, event, action) -> actions.add(node.getId() + ":" + action));
        HtmlNode parent = root.children().get(0);
        HtmlNode child = parent.children().get(0);

        child.addEventListener("click", Event::stopPropagation);
        child.dispatchEvent(CoreEvent.click(10, 10, 0));

        // child のリスナーが stopPropagation したので、parent の動作は呼ばれない
        assertEquals(List.of("child:child_act"), actions);
    }

    @Test
    public void testSummaryTogglesDetailsOpenDefaultAction() {
        HtmlNode root = HtmlParser.parse("<details id=\"d\"><summary id=\"s\">Title</summary><p>Content</p></details>");
        HtmlNode details = root.children().get(0);
        HtmlNode summary = details.children().get(0);

        assertFalse(details.hasAttribute("open"), "初期状態は閉じている");

        MouseEvent click1 = CoreEvent.click(5, 5, 0);
        summary.dispatchEvent(click1);
        assertTrue(details.hasAttribute("open"), "1 回目のクリックで開く");

        MouseEvent click2 = CoreEvent.click(5, 5, 0);
        summary.dispatchEvent(click2);
        assertFalse(details.hasAttribute("open"), "2 回目のクリックで閉じる");
    }

    @Test
    public void testPreventDefaultCancelsDefaultAction() {
        HtmlNode root = owned("<details id=\"d\"><summary id=\"s\" onclick=\"cancel_me\">Title</summary></details>", (node, event, action) -> event.preventDefault());
        HtmlNode details = root.children().get(0);
        HtmlNode summary = details.children().get(0);

        MouseEvent click = CoreEvent.click(5, 5, 0);
        summary.dispatchEvent(click);

        assertTrue(click.isDefaultPrevented());
        assertFalse(details.hasAttribute("open"), "preventDefault されたので開かない");
    }

    @Test
    public void testCheckboxToggleDefaultAction() {
        HtmlNode root = HtmlParser.parse("<div><input type=\"checkbox\" id=\"cb\"></div>");
        HtmlNode cb = root.children().get(0).children().get(0);

        assertFalse(cb.hasAttribute("checked"));

        MouseEvent click1 = CoreEvent.click(5, 5, 0);
        cb.dispatchEvent(click1);
        assertTrue(cb.hasAttribute("checked"));

        MouseEvent click2 = CoreEvent.click(5, 5, 0);
        cb.dispatchEvent(click2);
        assertFalse(cb.hasAttribute("checked"));
    }

    @Test
    public void testRadioGroupExclusivity() {
        HtmlNode root = HtmlParser.parse("<div>" +
                "<input type=\"radio\" name=\"r\" id=\"r1\" checked=\"true\">" +
                "<input type=\"radio\" name=\"r\" id=\"r2\">" +
                "</div>");
        HtmlNode parent = root.children().get(0);
        HtmlNode r1 = parent.children().get(0);
        HtmlNode r2 = parent.children().get(1);

        assertTrue(r1.hasAttribute("checked"));
        assertFalse(r2.hasAttribute("checked"));

        MouseEvent clickR2 = CoreEvent.click(5, 5, 0);
        r2.dispatchEvent(clickR2);

        assertFalse(r1.hasAttribute("checked"), "r1 は解除される");
        assertTrue(r2.hasAttribute("checked"), "r2 がチェックされる");
    }

    @Test
    public void testLabelForDispatchesClickToTarget() {
        HtmlNode root = HtmlParser.parse("<div><label for=\"chk\">Check me</label><input type=\"checkbox\" id=\"chk\"></div>");
        HtmlNode label = root.children().get(0).children().get(0);
        HtmlNode chk = root.children().get(0).children().get(1);

        AtomicReference<HtmlNode> forwardedNode = new AtomicReference<>();
        DefaultActionContext ctx = new DefaultActionContext() {
            @Override public void checkedChanged(HtmlNode node, boolean checked) {}
            @Override public void dispatchClickTo(HtmlNode target) { forwardedNode.set(target); }
            @Override public void navigateTo(String href) {}
        };

        MouseEvent click = CoreEvent.click(5, 5, 0);
        EventScope.over(root).send(label, click, StandardDefaultActions.click(ctx));

        assertSame(chk, forwardedNode.get(), "label のクリックが対象の input へ転送される");
    }

    @Test
    public void testSubmitButtonTriggersFormOnSubmit() {
        HtmlNode root = HtmlParser.parse("<form id=\"myform\" onsubmit=\"submit_action\"><button type=\"submit\" id=\"btn\">Submit</button></form>");
        HtmlNode form = root.children().get(0);
        HtmlNode btn = form.children().get(0);

        List<Object> submitters = new ArrayList<>();
        form.addEventListener("submit", ev -> submitters.add(((io.github.bulixengine.web.SubmitEvent) ev).getSubmitter()));

        MouseEvent click = CoreEvent.click(5, 5, 0);
        btn.dispatchEvent(click);

        assertEquals(List.of(btn), submitters, "form へ submit が 1 度だけ届く（onsubmit の動作は、このイベントが運ぶ）");
    }

    /** DOM §2.9: 経路の全体を capture で、続けて bubble で呼ぶ。的でも、足した順に依らず capture のリスナーが先で、止めたらほかへ進まない。 */
    @Test
    void captureListenersOfTheTargetRunBeforeTheOthers() {
        for (boolean stop : new boolean[] {false, true}) {
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement target = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
            java.util.List<String> log = new java.util.ArrayList<>();
            target.addEventListener("ping", e -> log.add("bubble"));
            target.addEventListener("ping", e -> {
                log.add("capture " + e.getEventPhase());
                if (stop) e.stopPropagation();
            }, true);
            target.addEventListener("ping", e -> log.add("capture 2"), true);
            target.dispatchEvent(new io.github.bulixengine.core.l2_document.dom.event_objects.CoreUIEvent("ping", true, true, 0));
            assertEquals(stop ? java.util.List.of("capture 2", "capture 2") : java.util.List.of("capture 2", "capture 2", "bubble"), log);
        }
    }
}
