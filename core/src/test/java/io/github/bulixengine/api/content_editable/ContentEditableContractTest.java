package io.github.bulixengine.api.content_editable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.frame.FrameSnapshot;
import io.github.bulixengine.api.frame.HitResult;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.Clipboard;
import io.github.bulixengine.api.input.EditState;
import io.github.bulixengine.api.input.FocusInfo;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.selection.AbstractRange;
import io.github.bulixengine.api.selection.Range;
import io.github.bulixengine.api.selection.Selection;
import io.github.bulixengine.api.selection.StaticRange;
import io.github.bulixengine.api.transfer.InputEvent;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * {@code contenteditable}・{@link AbstractRange}・{@link StaticRange}・{@link InputEvent#getTargetRanges()} の
 * 公開 API 契約の試験（BX-361E）。公開 API だけを使う。
 */
class ContentEditableContractTest {

    private static View view(String body) {
        View v = BulixEngine.html("<html><body style='margin:0;font:16px sans-serif'>" + body + "</body></html>")
                .size(400, 200).manualTime().build();
        v.frame(0, true);
        return v;
    }

    private static HTMLElement el(View v, String id) {
        return (HTMLElement) v.window().getDocument().getElementById(id);
    }

    @Test
    void contentEditablePropertyReflectsInheritsAndValidates() {
        try (View v = view("<div id=outer contenteditable='true'>a"
                + "<div id=innerTrue contenteditable='true'>b</div>"
                + "<div id=island contenteditable='false'>c"
                + "<span id=inFalse>d</span>"
                + "<span id=reenter contenteditable='true'>e</span></div>"
                + "<div id=plain contenteditable='plaintext-only'>f<span id=plainChild>g</span></div>"
                + "<div id=empty contenteditable=''>h</div>"
                + "<div id=bogus contenteditable='nope'>i</div>"
                + "</div><div id=outside>j</div>")) {
            assertEquals("true", el(v, "outer").getContentEditable());
            assertTrue(el(v, "outer").isContentEditable());
            assertTrue(el(v, "outer").matches(":read-write"));

            assertEquals("false", el(v, "island").getContentEditable());
            assertFalse(el(v, "island").isContentEditable());
            assertTrue(el(v, "island").matches(":read-only"));
            assertFalse(el(v, "inFalse").isContentEditable());
            assertTrue(el(v, "reenter").isContentEditable());

            assertEquals("plaintext-only", el(v, "plain").getContentEditable());
            assertTrue(el(v, "plain").isContentEditable());
            assertEquals("inherit", el(v, "plainChild").getContentEditable());
            assertTrue(el(v, "plainChild").isContentEditable());

            assertEquals("true", el(v, "empty").getContentEditable());
            assertEquals("inherit", el(v, "bogus").getContentEditable());
            assertTrue(el(v, "bogus").isContentEditable());

            assertEquals("inherit", el(v, "outside").getContentEditable());
            assertFalse(el(v, "outside").isContentEditable());

            HTMLElement outside = el(v, "outside");
            outside.setContentEditable("plaintext-only");
            assertEquals("plaintext-only", outside.getAttribute("contenteditable"));
            outside.setContentEditable("inherit");
            assertFalse(outside.hasAttribute("contenteditable"));
            DOMException ex = assertThrows(DOMException.class, () -> outside.setContentEditable("invalid"));
            assertEquals("SyntaxError", ex.getName());
        }
    }

    @Test
    void tabFocusesEditingHostsOnlyAndNotFalseIslands() {
        try (View v = view("<button id=b1 style='display:block;width:60px;height:24px'>1</button>"
                + "<div id=ed contenteditable='true' style='width:120px;height:24px'>edit"
                + "<span id=nested contenteditable='true'>nested</span>"
                + "<span id=island contenteditable='false'>nope</span></div>"
                + "<button id=b2 style='display:block;width:60px;height:24px'>2</button>")) {
            v.input().dispatch(HostInput.keyDown("Tab", "Tab", 0));
            assertSame(el(v, "b1"), v.window().getDocument().getActiveElement());
            v.input().dispatch(HostInput.keyDown("Tab", "Tab", 0));
            assertSame(el(v, "ed"), v.window().getDocument().getActiveElement());
            FocusInfo f = v.input().focus().orElseThrow();
            assertTrue(f.textEntry());
            assertTrue(f.focusVisible());
            v.input().dispatch(HostInput.keyDown("Tab", "Tab", 0));
            assertSame(el(v, "b2"), v.window().getDocument().getActiveElement());
        }
    }

    @Test
    void hitTestReportsEditForEditableContentAndNoneForFalseIsland() {
        try (View v = view("<div id=ed contenteditable='true' style='position:absolute;left:0;top:0;width:200px;height:40px'>hello</div>"
                + "<div id=island contenteditable='false' style='position:absolute;left:0;top:60px;width:200px;height:40px'>no</div>")) {
            FrameSnapshot snap = v.frames().drawn().orElseThrow();
            assertEquals(HitResult.Interaction.EDIT, snap.hitTest(20, 10).orElseThrow().interaction());
            assertEquals(HitResult.Interaction.NONE, snap.hitTest(20, 70).orElseThrow().interaction());
        }
    }

    @Test
    void beforeInputProvidesImmutableStaticRangeAndPreventsMutation() {
        try (View v = view("<div id=ed contenteditable='true'>hello</div>")) {
            HTMLElement ed = el(v, "ed");
            List<StaticRange> captured = new ArrayList<>();
            List<String> types = new ArrayList<>();
            ed.addEventListener("beforeinput", ev -> {
                InputEvent ie = (InputEvent) ev;
                types.add("before:" + ie.getInputType());
                List<StaticRange> ranges = ie.getTargetRanges();
                assertThrows(UnsupportedOperationException.class, ranges::clear);
                captured.addAll(ranges);
                ev.preventDefault();
            });
            ed.addEventListener("input", ev -> types.add("input"));

            ed.focus();
            v.window().getDocument().getSelection().setBaseAndExtent(ed.getFirstChild(), 1, ed.getFirstChild(), 4);
            v.input().dispatch(HostInput.text("Z"));

            assertEquals("hello", ed.getInnerHTML(), "preventDefault で DOM は変わらない");
            assertEquals(List.of("before:insertText"), types);
            assertEquals(1, captured.size());
            AbstractRange r = captured.get(0);
            assertInstanceOf(StaticRange.class, r);
            assertSame(ed.getFirstChild(), r.getStartContainer());
            assertEquals(1, r.getStartOffset());
            assertEquals(4, r.getEndOffset());
            assertFalse(r.isCollapsed());

            // Range も AbstractRange を継承する
            Range live = v.window().getDocument().createRange();
            assertInstanceOf(AbstractRange.class, live);
            assertTrue(live.isCollapsed());
        }
    }

    @Test
    void keyboardNavigationWordSelectionAndEditStateWork() {
        try (View v = view("<div id=ed contenteditable='true' style='width:300px;height:80px'>alpha beta</div>")) {
            HTMLElement ed = el(v, "ed");
            ed.focus();
            Selection sel = v.window().getDocument().getSelection();
            sel.collapse(ed.getFirstChild(), 0);
            v.frame(16, true);

            v.input().dispatch(HostInput.keyDown("ArrowRight", "ArrowRight", KeyMods.CONTROL));
            assertEquals(6, sel.getFocusOffset(), "次の単語の始め（Windows の Chrome の実測。chrome_comparison/contenteditable/chrome-navigation.txt の words）");

            v.input().dispatch(HostInput.keyDown("ArrowRight", "ArrowRight", KeyMods.SHIFT | KeyMods.CONTROL));
            assertEquals("beta", sel.toString());

            EditState es = v.input().edit().orElseThrow();
            assertEquals(6, es.selectionStart());
            assertEquals(10, es.selectionEnd());
            assertFalse(es.backward());
            assertEquals("alpha ", es.textBefore());
            assertEquals("", es.textAfter());
            assertTrue(es.caret().getHeight() > 0);

            v.input().dispatch(HostInput.keyDown("a", "KeyA", KeyMods.CONTROL));
            assertEquals("alpha beta", sel.toString());

            Clipboard clip = Clipboard.inMemory();
            v.input().setClipboard(clip);
            v.input().dispatch(HostInput.keyDown("c", "KeyC", KeyMods.CONTROL));
            assertEquals("alpha beta", clip.get());
        }
    }

    @Test
    void caretBlinkUsesManualClockAndStopsOnSelectionOrBlur() {
        try (View v = view("<div id=ed contenteditable='true' style='width:200px;height:40px'>hi</div><button id=b>b</button>")) {
            HTMLElement ed = el(v, "ed");
            ed.focus();
            v.window().getDocument().getSelection().collapse(ed.getFirstChild(), 1);
            v.frame(0, true);
            double wait = v.untilNextFrameMs();
            assertTrue(wait > 0 && wait <= 530, "点滅タイマーが予約される: " + wait);

            // 選択を広げると点滅タイマーは止まる
            v.window().getDocument().getSelection().setBaseAndExtent(ed.getFirstChild(), 0, ed.getFirstChild(), 2);
            v.frame(16, true);
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs(), "範囲選択中は点滅しない");

            // 折りたたむと再開し、blur で止まる
            v.window().getDocument().getSelection().collapse(ed.getFirstChild(), 1);
            v.frame(32, true);
            assertTrue(v.untilNextFrameMs() <= 530);
            ed.blur();
            v.frame(48, true);
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs(), "フォーカスを外すと点滅しない");
        }
    }

    @Test
    void pointerClickAndDragSelectInsideEditingHost() {
        try (View v = view("<div id=ed contenteditable='true' style='position:absolute;left:0;top:0;width:300px;height:40px'>hello world</div>")) {
            v.input().dispatch(HostInput.pointerMove(4, 10));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerMove(80, 10));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            v.frame(16, true);

            assertSame(el(v, "ed"), v.window().getDocument().getActiveElement());
            Selection sel = v.window().getDocument().getSelection();
            assertFalse(sel.isCollapsed(), "ドラッグで文字が選択される");
            assertTrue(sel.toString().length() > 0);
        }
    }

    @Test
    void imeEditStateReportsSurroundingTextAndComposition() {
        try (View v = view("<div id=ed contenteditable='true' style='width:300px;height:40px'>ab</div>")) {
            HTMLElement ed = el(v, "ed");
            ed.focus();
            v.window().getDocument().getSelection().collapse(ed.getFirstChild(), 1);
            v.frame(16, true);

            v.input().dispatch(HostInput.compositionStart());
            v.input().dispatch(HostInput.compositionUpdate("にほん", 2));
            v.frame(32, true);

            EditState es = v.input().edit().orElseThrow();
            assertTrue(es.composing());
            assertEquals("にほん", es.composition());
            assertEquals(2, es.compositionCursor());
            assertEquals("aにほ", es.textBefore());
            assertEquals("んb", es.textAfter());

            v.input().dispatch(HostInput.compositionEnd("日本"));
            v.frame(48, true);
            assertEquals("a日本b", ed.getInnerHTML());
            assertFalse(v.input().edit().orElseThrow().composing());
        }
    }
}
