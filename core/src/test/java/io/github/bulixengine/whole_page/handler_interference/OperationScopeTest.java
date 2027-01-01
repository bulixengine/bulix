package io.github.bulixengine.whole_page.handler_interference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.event.EventListener;
import io.github.bulixengine.api.form.HTMLFormElement;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.html.HTMLDialogElement;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * 1 つの操作は、始まった文書の中だけで続く（BX-391）。不具合 19（公開 API から始めたクリックの既定の動作が、受け手が要素を移した先のビューで行われた）と 20
 * （{@code showModal()} の途中で dialog を移すと、移した先のビューのフォーカスを奪った）と、同じ点検で見つけた個別の不具合。Chrome と同じ所は、実機で確かめた。
 * 組み合わせの全ては {@link io.github.bulixengine.whole_page.handler_interference.ScriptedChangeMatrixTest}。
 */
class OperationScopeTest {
    private static final List<String> TYPES = List.of("click", "submit", "formdata", "reset", "invalid", "input", "change", "focusin", "focus", "focusout", "blur", "cancel", "close");

    private final List<String> errors = new ArrayList<>();
    private final List<View> views = new ArrayList<>();
    private final List<String> foreign = new ArrayList<>();
    private Document a, b;
    private double t;

    private View open(String body) {
        View v = BulixEngine.html("<!DOCTYPE html><style>*{margin:0}</style><body>" + body).size(400, 300).manualTime().onError(r -> errors.add(r.toString())).build();
        views.add(v);
        v.frame(0, true);
        return v;
    }

    /** 頁 {@code html} のビューと、書きかけの欄 {@code draft} のある form {@code z} を持つ別のビュー。 */
    private View two(String html) {
        View v = open(html);
        a = v.window().getDocument();
        b = open("<form id=z><input id=draft value=INITIAL></form>").window().getDocument();
        input(b, "draft").setValue("DRAFT");
        input(b, "draft").focus();
        for (String type : TYPES) b.addEventListener(type, e -> foreign.add(type), true);
        return v;
    }

    @AfterEach
    void close() { views.forEach(View::close); }

    private static HTMLElement id(Document d, String id) { return (HTMLElement) d.getElementById(id); }

    private static HTMLInputElement input(Document d, String id) { return (HTMLInputElement) d.getElementById(id); }

    private static HTMLDialogElement dialog(Document d, String id) { return (HTMLDialogElement) d.getElementById(id); }

    private void frames() { for (View v : views) v.frame(t += 60, true); }

    private void click(View v, Element e) {
        frames();
        DOMRect r = e.getBoundingClientRect();
        v.input().dispatch(HostInput.pointerMove(r.getX() + 3, r.getY() + 3));
        v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
        v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
    }

    private static void key(View v, String key) {
        v.input().dispatch(HostInput.keyDown(key, key, 0));
        v.input().dispatch(HostInput.keyUp(key, key, 0));
    }

    /** 要素 {@code e} で {@code type} が最初に起きたときに {@code act}。 */
    private static void once(HTMLElement e, String type, EventListener act) {
        boolean[] done = {false};
        e.addEventListener(type, ev -> {
            if (done[0]) return;
            done[0] = true;
            act.handleEvent(ev);
        });
    }

    /** 別のビューには何も起きず、書きかけの欄に続きが打てる。 */
    private void otherIsUntouched() {
        assertEquals("[] DRAFT draft []", foreign + " " + input(b, "draft").getValue() + " " + b.getActiveElement().getId() + " " + errors);
        views.get(1).input().dispatch(HostInput.text("x"));
        assertEquals("DRAFT".length() + 1, input(b, "draft").getValue().length(), input(b, "draft").getValue());
        assertTrue(input(b, "draft").getValue().contains("x"));
        foreign.clear();
    }

    // ---- 不具合 19

    private void movedByClick(String html, String id, String moved, Consumer<HTMLElement> start) {
        two(html);
        id(a, id).addEventListener("click", e -> b.getElementById("z").appendChild(id(a, moved)));
        start.accept(id(a, id));
        otherIsUntouched();
        close();
        views.clear();
    }

    @Test
    void aScriptedClickNeverActsInTheViewItsTargetWasMovedTo() {
        List<Consumer<HTMLElement>> starts = List.of(HTMLElement::click, e -> e.dispatchEvent(CoreEvent.click(0, 0, 0)));
        for (Consumer<HTMLElement> start : starts) {
            movedByClick("<form><button id=x>go</button></form>", "x", "x", start);
            movedByClick("<form><button id=x type=reset>go</button></form>", "x", "x", start);
            movedByClick("<form><button><b id=x>go</b></button></form>", "x", "x", start);
            movedByClick("<div id=w><details id=dt><summary id=x>s</summary>t</details></div>", "x", "w", start);
        }
        for (Consumer<HTMLElement> start : starts) {
            two("<form><input id=x type=checkbox></form>");
            HTMLInputElement x = input(a, "x");
            x.addEventListener("click", e -> b.getElementById("z").appendChild(x));
            start.accept(x);
            assertFalse(x.isChecked());
            otherIsUntouched();
            close();
            views.clear();
        }
    }

    @Test
    void aLabelNeverPassesItsClickToAnotherView() {
        String html = "<div id=w><label id=l for=x>l</label><button id=x>go</button></div>";
        movedByClick(html, "l", "w", HTMLElement::click);
        movedByClick(html, "x", "w", x -> id(a, "l").click());
    }

    /** 続きが止まっても、次の操作は元のビューでも移した先でもいつもどおり。 */
    @Test
    void theMovedElementWorksInItsNewView() {
        two("<form><button id=x>go</button></form>");
        HTMLElement x = id(a, "x");
        once(x, "click", e -> b.getElementById("z").appendChild(x));
        x.click();
        otherIsUntouched();
        x.click();
        assertEquals("[click, submit, formdata]", foreign.toString());
    }

    // ---- 不具合 20

    private void movedByShowModal(String on) {
        two("<input id=s><div id=w><dialog id=dlg><input id=af autofocus></dialog></div>");
        id(a, "s").focus();
        HTMLDialogElement dlg = dialog(a, "dlg");
        once(id(a, "s"), on, e -> b.getBody().appendChild(dlg));
        dlg.showModal();
        otherIsUntouched();
        assertEquals("", a.getActiveElement().getId(), "移した後の、元のビューのフォーカス");
        close();
        views.clear();
    }

    @Test
    void aModalDialogMovedWhileOpeningTakesNoFocusInTheOtherView() {
        movedByShowModal("focusout");
        movedByShowModal("blur");
    }

    /** フォーカスは 1 度で dialog の中へ移る（離れる側の受け手が見る行き先も、中の要素。Chrome と同じ）。 */
    @Test
    void openingAModalMovesTheFocusOnce() {
        Document d = open("<input id=s><dialog id=dlg><input id=af autofocus></dialog>").window().getDocument();
        List<String> log = new ArrayList<>();
        for (String type : List.of("focus", "blur")) {
            for (String id : List.of("s", "af")) {
                id(d, id).addEventListener(type, e -> {
                    Object to = ((io.github.bulixengine.api.event.FocusEvent) e).getRelatedTarget();
                    log.add(type + "@" + id + ">" + (to instanceof Element x ? x.getId() : "-"));
                });
            }
        }
        id(d, "s").focus();
        dialog(d, "dlg").showModal();
        assertEquals("[focus@s>-, blur@s>af, focus@af>s]", log.toString());
    }

    /** 開く途中で閉じた dialog の中へは、フォーカスを入れない。 */
    @Test
    void aDialogClosedWhileOpeningTakesNoFocus() {
        Document d = open("<input id=s><dialog id=dlg><input id=af autofocus></dialog>").window().getDocument();
        id(d, "s").focus();
        once(id(d, "s"), "blur", e -> dialog(d, "dlg").close());
        dialog(d, "dlg").showModal();
        assertFalse(d.getActiveElement() == id(d, "af"));
    }

    // ---- 同じ点検で見つけたもの

    /** 閉じた dialog と popover の中の {@code autofocus} は、読み込んだときに効かない。 */
    @Test
    void autofocusInsideAClosedDialogIsNotUsedOnLoad() {
        assertEquals("", open("<dialog><input id=i autofocus></dialog>").window().getDocument().getActiveElement().getId());
        assertEquals("", open("<div popover><input id=i autofocus></div>").window().getDocument().getActiveElement().getId());
        assertEquals("o", open("<dialog><input id=i autofocus></dialog><input id=o autofocus>").window().getDocument().getActiveElement().getId());
    }

    /** {@code Esc} は、受け手が的を別のビューへ移しても、移した先の dialog を閉じない。外しても、元のビューの dialog は閉じる。 */
    @Test
    void escapeClosesOnlyTheDialogOfItsOwnView() {
        View v = two("<dialog id=dlg><button id=k>k</button><button id=k2>k</button></dialog>");
        Element theirs = b.createElement("dialog");
        theirs.setId("theirs");
        b.getBody().appendChild(theirs);
        dialog(b, "theirs").showModal();
        foreign.clear();
        dialog(a, "dlg").showModal();
        frames();
        id(a, "k").focus();
        id(a, "k").addEventListener("keydown", e -> b.getBody().appendChild(id(a, "k")));
        key(v, "Escape");
        assertTrue(dialog(b, "theirs").hasAttribute("open"));
        assertEquals("[]", foreign.toString());
        assertFalse(dialog(a, "dlg").hasAttribute("open"));

        dialog(a, "dlg").showModal();
        id(a, "k2").focus();
        id(a, "k2").addEventListener("keydown", e -> id(a, "k2").remove());
        key(v, "Escape");
        assertFalse(dialog(a, "dlg").hasAttribute("open"));
    }

    /** 頁の作った {@code Esc} では閉じない。{@code click()} は外側の popover を閉じない（どちらも利用者の操作だけの動作）。 */
    @Test
    void onlyTheUserDismissesTheTopLayer() {
        View v = open("<button id=o>o</button><dialog id=dlg><button id=k>k</button></dialog><div id=p popover style='left:0;top:200px'>p</div>");
        Document d = v.window().getDocument();
        dialog(d, "dlg").showModal();
        id(d, "k").dispatchEvent(CoreEvent.keyboard("keydown", "Escape", "Escape", 0, false, false, false, false, false, false));
        assertTrue(dialog(d, "dlg").hasAttribute("open"));
        dialog(d, "dlg").close();
        id(d, "p").showPopover();
        id(d, "o").click();
        assertTrue(id(d, "p").matches(":popover-open"));
        click(v, id(d, "o"));
        assertFalse(id(d, "p").matches(":popover-open"));
    }

    /** popover の中を押したかは、押した時の置き場所で決める（受け手がよそへ移しても、外を押したことにはならない。外で押して消えた要素でも閉じる）。 */
    @Test
    void whetherThePopoverWasPressedIsDecidedBeforeTheHandlers() {
        View v = open("<button id=o>o</button><div id=p popover style='position:fixed;left:0;top:100px'><button id=k>k</button></div><div id=q></div>");
        Document d = v.window().getDocument();
        id(d, "k").addEventListener("click", e -> id(d, "q").appendChild(id(d, "k")));
        id(d, "p").showPopover();
        click(v, id(d, "k"));
        assertTrue(id(d, "p").matches(":popover-open"));
        id(d, "o").addEventListener("click", e -> id(d, "o").remove());
        click(v, id(d, "o"));
        assertFalse(id(d, "p").matches(":popover-open"));
    }

    /** 離れる側の受け手が無効にした欄には、フォーカスが移らない。 */
    @Test
    void aFieldDisabledWhileTheFocusMovesTakesNoFocus() {
        Document d = open("<input id=s><input id=x>").window().getDocument();
        id(d, "s").focus();
        once(id(d, "s"), "blur", e -> id(d, "x").setAttribute("disabled", ""));
        id(d, "x").focus();
        assertFalse(d.getActiveElement() == id(d, "x"));
    }

    /** クリックの受け手が外したチェックボックスは替わるが、{@code input} と {@code change} は起きない（HTML は、つながっているときだけ送る）。外したラベルは渡さない。 */
    @Test
    void aDetachedCheckboxChangesSilently() {
        Document d = open("<input id=x type=checkbox><label id=l><input id=y type=checkbox></label>").window().getDocument();
        HTMLInputElement x = input(d, "x"), y = input(d, "y");
        HTMLElement l = id(d, "l");
        List<String> log = new ArrayList<>();
        for (String type : List.of("click", "input", "change")) for (HTMLElement e : List.of(x, y, l)) e.addEventListener(type, ev -> log.add(type));
        once(x, "click", e -> x.remove());
        x.click();
        assertEquals("[click] true", log + " " + x.isChecked());
        x.click();
        assertEquals("[click, click] false", log + " " + x.isChecked());
        log.clear();
        l.remove();
        l.click();
        assertEquals("[click] false", log + " " + y.isChecked());
    }

    /** 送っている途中のイベントは送り直せない（DOM の {@code InvalidStateError}）。送り終えれば送れる。 */
    @Test
    void anEventInFlightCannotBeSentAgain() {
        Document d = open("<input id=x type=checkbox><button id=o type=button>o</button>").window().getDocument();
        List<String> thrown = new ArrayList<>();
        Event ev = CoreEvent.click(0, 0, 0);
        once(id(d, "x"), "click", e -> {
            try {
                id(d, "o").dispatchEvent(e);
            } catch (DOMException x) {
                thrown.add(x.getName());
            }
        });
        id(d, "x").dispatchEvent(ev);
        assertEquals("[InvalidStateError] true x", thrown + " " + input(d, "x").isChecked() + " " + ((Element) ev.getTarget()).getId());
        id(d, "o").dispatchEvent(ev);
        assertEquals("o", ((Element) ev.getTarget()).getId());
        assertEquals(List.of(), errors);
    }

    /** 頁が送り直したイベントは、利用者の操作ではない。 */
    @Test
    void anEventSentByThePageIsNotTrusted() {
        View v = open("<button id=o type=button>o</button><button id=k type=button>k</button>");
        Document d = v.window().getDocument();
        List<Boolean> trusted = new ArrayList<>();
        List<Event> seen = new ArrayList<>();
        id(d, "o").addEventListener("click", e -> { trusted.add(e.isTrusted()); seen.add(e); });
        id(d, "k").addEventListener("click", e -> trusted.add(e.isTrusted()));
        click(v, id(d, "o"));
        id(d, "k").dispatchEvent(seen.getFirst());
        assertEquals(List.of(true, false), trusted);
    }

    /** 検証は、フォーカスできる最初の部品へ移る（受け手が無効にした部品は飛ばす）。 */
    @Test
    void reportingSkipsAFieldTheHandlerDisabled() {
        Document d = open("<form id=f><input id=x required><input id=y required></form>").window().getDocument();
        id(d, "x").addEventListener("invalid", e -> id(d, "x").setAttribute("disabled", ""));
        assertFalse(((HTMLFormElement) d.getElementById("f")).reportValidity());
        assertEquals("y", d.getActiveElement().getId());
    }

    /** {@code inert} の属性を書いた受け手が属性を戻しても外しても、書き終わりは今の状態に揃う。 */
    @Test
    void aBlurCausedByInertRunsAfterTheAttributeIsWritten() {
        View v = open("<div id=w><input id=x></div>");
        Document d = v.window().getDocument();
        id(d, "x").focus();
        HTMLElement w = id(d, "w");
        once(id(d, "x"), "blur", e -> w.removeAttribute("inert"));
        w.setAttribute("inert", "");
        assertFalse(w.hasAttribute("inert"));
        id(d, "x").focus();
        assertEquals("x", d.getActiveElement().getId());
        w.appendChild(d.createElement("i"));
        once(id(d, "x"), "blur", e -> w.remove());
        w.setAttribute("inert", "");
        frames();
        assertEquals(List.of(), errors);
        w.removeAttribute("inert");
        d.getBody().appendChild(w);
        id(d, "x").focus();
        assertEquals("x", d.getActiveElement().getId());
    }

    /** 途中で文書の寿命が終わった操作は、前の文書にも続かない。 */
    @Test
    void anOperationEndsWithItsDocument() {
        View v = open("<form id=f><button id=x>go</button></form>");
        Document d = v.window().getDocument();
        List<String> log = new ArrayList<>();
        for (String type : TYPES) d.addEventListener(type, e -> log.add(type), true);
        HTMLElement x = id(d, "x");
        once(x, "click", e -> { v.close(); views.clear(); });
        x.click();
        assertEquals("[click]", log.toString());
        x.click();
        assertEquals("[click, click, submit, formdata]", log.toString(), "終わった文書の要素も、頁が新しく始めた操作では動く");
    }

    /** {@code accesskey} の受け手がフォーカスの途中で要素を別のビューへ移したら、押さない。 */
    @Test
    void anAccessKeyDoesNotFollowItsElementToAnotherView() {
        View v = two("<input id=s><button id=x accesskey=s>go</button>");
        id(a, "s").focus();
        once(id(a, "x"), "focus", e -> b.getElementById("z").appendChild(id(a, "x")));
        v.input().dispatch(HostInput.keyDown("s", "KeyS", io.github.bulixengine.api.input.KeyMods.ALT));
        otherIsUntouched();
    }

    // ---- 終わった後

    private interface Moving { void run(View v, HTMLElement e, Runnable move); }

    /** 操作の途中で要素を別のビューへ移し、元のビューを閉じる。元の文書への弱参照を返す。 */
    private static WeakReference<Document> movedAndClosed(String html, View other, Moving act) {
        try (View v = BulixEngine.html("<!DOCTYPE html><style>*{margin:0}</style><body>" + html).size(400, 300).manualTime().build()) {
            Document d = v.window().getDocument();
            v.frame(0, true);
            HTMLElement e = id(d, "x");
            boolean[] moved = {false};
            act.run(v, e, () -> {
                if (!moved[0]) other.window().getDocument().getBody().appendChild(e);
                moved[0] = true;
            });
            assertTrue(moved[0] && e.getOwnerDocument() == other.window().getDocument(), html);
            return new WeakReference<>(d);
        }
    }

    @Test
    void anElementThatMovedAwayDoesNotHoldTheClosedDocument() throws InterruptedException {
        View other = open("");
        List<WeakReference<Document>> closed = new ArrayList<>();
        closed.add(movedAndClosed("<input id=x type=checkbox>", other, (v, e, move) -> {
            e.addEventListener("click", ev -> move.run());
            e.click();
        }));
        closed.add(movedAndClosed("<form id=x><input required></form>", other, (v, e, move) -> {
            e.addEventListener("invalid", ev -> move.run(), true);
            ((HTMLFormElement) e).requestSubmit();
        }));
        closed.add(movedAndClosed("<input id=s><dialog id=x><input autofocus></dialog>", other, (v, e, move) -> {
            HTMLElement s = id((Document) e.getOwnerDocument(), "s");
            s.focus();
            s.addEventListener("blur", ev -> move.run());
            ((HTMLDialogElement) e).showModal();
        }));
        closed.add(movedAndClosed("<input id=x value=abc>", other, (v, e, move) -> { // 知らせが届く前に移して閉じる
            ((HTMLInputElement) e).setSelectionRange(1, 2);
            move.run();
        }));
        for (String type : List.of("mousedown", "click", "beforeinput", "input", "focusout")) {
            closed.add(movedAndClosed("<input id=x value=abc><input>", other, (v, e, move) -> {
                e.addEventListener(type, ev -> move.run());
                v.input().dispatch(HostInput.pointerMove(5, 5));
                v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
                v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
                v.input().dispatch(HostInput.text("q"));
                key(v, "Tab");
            }));
        }
        for (int i = 0; i < 100 && closed.stream().anyMatch(r -> r.get() != null); i++) {
            System.gc();
            Thread.sleep(10);
        }
        for (int i = 0; i < closed.size(); i++) assertNull(closed.get(i).get(), "閉じた文書が残る: 組 " + i);
    }
}
