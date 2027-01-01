package io.github.bulixengine.web.clipboard_and_drag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.KeyMods;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.View;
import io.github.bulixengine.platform.window.Clipboard;
import io.github.bulixengine.web.ClipboardEvent;
import io.github.bulixengine.web.ClipboardEventInit;
import io.github.bulixengine.web.DataTransfer;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.DragEvent;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.EventListener;
import io.github.bulixengine.web.HTMLElement;
import io.github.bulixengine.web.HTMLInputElement;
import io.github.bulixengine.web.InputEvent;
import io.github.bulixengine.web.Window;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** クリップボードのキーとイベント（{@link ClipboardEvent}）の、公開 API の契約（BX-376）。Chrome の結果との突き合わせは {@code ClipboardEventsChromeParityTest}。 */
class ClipboardContractTest {
    /** 頁 1 枚と、ホストの差し込んだクリップボード。 */
    private static final class Page implements AutoCloseable {
        String held = "held";
        final View view;
        final Document d;

        Page(String body) {
            view = BulixEngine.html("<!DOCTYPE html><body>" + body).size(400, 300).manualTime().build();
            d = view.window().getDocument();
            view.input().setClipboard(new Clipboard() {
                @Override public String get() { return held; }
                @Override public void set(String text) { held = text; }
            });
            view.frame(0, true);
        }

        HTMLElement el(String id) { return (HTMLElement) d.getElementById(id); }

        HTMLInputElement field(String id, int from, int to) {
            HTMLInputElement f = (HTMLInputElement) el(id);
            f.focus();
            f.setSelectionRange(from, to);
            return f;
        }

        /** キーを押して離す。ビューが使ったか。 */
        boolean key(String key, int mods) {
            String code = "Key" + key.toUpperCase(java.util.Locale.ROOT);
            boolean used = view.input().dispatch(HostInput.keyDown(key, code, mods)).toCompletableFuture().join().consumed();
            view.input().dispatch(HostInput.keyUp(key, code, mods));
            return used;
        }

        @Override public void close() { view.close(); }
    }

    @Test
    void aPasswordIsNeverCopied() {
        try (Page p = new Page("<input id=pw type=password value=secret>")) {
            HTMLInputElement pw = p.field("pw", 0, 6);
            p.key("c", KeyMods.CONTROL);
            assertEquals("held", p.held);
            p.key("x", KeyMods.CONTROL);
            assertEquals("held secret", p.held + " " + pw.getValue());
        }
    }

    @Test
    void cuttingFromAFieldThatCannotBeWrittenCopiesNothing() {
        try (Page p = new Page("<input id=ro readonly value=locked>")) {
            p.field("ro", 0, 6);
            p.key("x", KeyMods.CONTROL);
            assertEquals("held", p.held);
            p.key("c", KeyMods.CONTROL);
            assertEquals("locked", p.held);
        }
    }

    /** AltGr は Ctrl+Alt として届く: 文字を打つためのキーで、編集の命令ではない。 */
    @Test
    void altGrTypesInsteadOfRunningACommand() {
        for (String key : new String[] {"a", "c", "x", "v", "z", "y"}) {
            for (String html : new String[] {"<input id=e value=abcdef>", "<div id=e contenteditable>abcdef</div>"}) {
                try (Page p = new Page(html)) {
                    p.el("e").focus();
                    p.view.input().dispatch(HostInput.keyDown("Home", "Home", 0));
                    p.view.input().dispatch(HostInput.text("1"));
                    p.key(key, KeyMods.CONTROL | KeyMods.ALT);
                    p.view.input().dispatch(HostInput.text("2"));
                    String now = p.el("e") instanceof HTMLInputElement f ? f.getValue() : p.el("e").getTextContent();
                    assertEquals("12abcdef held", now + " " + p.held, key + " " + html);
                }
            }
        }
    }

    /** 頁の形式で写し、別の所へ貼る: ホストのクリップボードには文字だけが渡り、ほかの形式はビューの中で届く。 */
    @Test
    void aFormatOfThePageReachesAPasteInTheSameView() {
        try (Page p = new Page("<div id=block tabindex=0>block</div><div id=to tabindex=0>to</div>")) {
            p.d.addEventListener("copy", e -> {
                DataTransfer data = ((ClipboardEvent) e).getClipboardData();
                data.setData("text/plain", "line 1\nline 2");
                data.setData("application/x-block", "{\"id\":7}");
                e.preventDefault();
            });
            List<String> pasted = new ArrayList<>();
            p.d.addEventListener("paste", e -> {
                DataTransfer data = ((ClipboardEvent) e).getClipboardData();
                pasted.add(data.getTypes() + " " + data.getData("text/plain") + " " + data.getData("application/x-block"));
                e.preventDefault();
            });
            p.el("block").focus();
            assertTrue(p.key("c", KeyMods.CONTROL));
            assertEquals("line 1\nline 2", p.held, "ホストへは文字だけ");
            p.el("to").focus();
            assertTrue(p.key("v", KeyMods.CONTROL));
            p.held = "line 1\r\nline 2"; // OS が改行を直して返しても、同じ中身
            p.key("v", KeyMods.CONTROL);
            p.held = "line 1\nline 2";
            p.key("v", KeyMods.CONTROL | KeyMods.SHIFT); // 文字だけの貼り付け
            p.held = "elsewhere";
            p.key("v", KeyMods.CONTROL);
            p.held = "line 1\nline 2"; // ほかの所で写された後は、同じ文字でも戻らない
            p.key("v", KeyMods.CONTROL);
            assertEquals(List.of("[text/plain, application/x-block] line 1\nline 2 {\"id\":7}", "[text/plain, application/x-block] line 1\nline 2 {\"id\":7}",
                    "[text/plain] line 1\nline 2 ", "[text/plain] elsewhere ", "[text/plain] line 1\nline 2 "), pasted);
        }
    }

    /** 形式はビューの物なので文書が替わっても続き、別のビューとホストの差し替えたクリップボードへは続かない。 */
    @Test
    void theFormatsBelongToTheView() {
        try (Page p = new Page("<p>x"); Page other = new Page("<p>x")) {
            p.d.addEventListener("copy", e -> {
                ((ClipboardEvent) e).getClipboardData().setData("application/x-own", "OWN");
                e.preventDefault();
            });
            p.key("c", KeyMods.CONTROL);
            assertEquals("", p.held, "文字の無いコピーは、前の文字を残さない");
            p.view.load("<!DOCTYPE html><p>next");
            p.view.frame(16, true);
            List<String> seen = new ArrayList<>();
            EventListener look = e -> seen.add(String.join(",", ((ClipboardEvent) e).getClipboardData().getTypes()));
            p.view.window().getDocument().addEventListener("paste", look);
            other.d.addEventListener("paste", look);
            other.held = "";
            p.key("v", KeyMods.CONTROL);
            other.key("v", KeyMods.CONTROL);
            p.view.input().setClipboard(null);
            p.key("v", KeyMods.CONTROL);
            assertEquals(List.of("application/x-own", "", ""), seen);
        }
    }

    /** 編集できない文字の選択も写せる。写す物も止める受け手も無ければ、キーはホストに残る。 */
    @Test
    void theSelectionOfTheDocumentIsCopied() {
        try (Page p = new Page("<p id=a>one <b>two</b></p><p id=b>three&nbsp;four</p>")) {
            assertFalse(p.key("c", KeyMods.CONTROL), "選んでいない");
            assertFalse(p.key("v", KeyMods.CONTROL), "入れる所が無い");
            assertEquals("held", p.held);
            p.d.getSelection().setBaseAndExtent(p.el("a").getFirstChild(), 2, p.el("b").getFirstChild(), 6);
            assertFalse(p.key("x", KeyMods.CONTROL), "編集できない文字は切り取れない");
            assertEquals("held", p.held);
            assertTrue(p.key("c", KeyMods.CONTROL));
            assertEquals("e two\n\nthree ", p.held, "改行しない空白は、普通の空白になる");
            p.d.addEventListener("paste", Event::preventDefault);
            assertTrue(p.key("v", KeyMods.CONTROL), "受け手が止めれば、頁が使った");
        }
    }

    /** 中身を読み書きできるのは受け手の中だけ。{@code paste} では書けない。 */
    @Test
    void theDataIsOnlyOpenInsideTheHandler() {
        try (Page p = new Page("<input id=e value=abc>")) {
            DataTransfer[] kept = {null, null};
            p.d.addEventListener("copy", e -> (kept[0] = ((ClipboardEvent) e).getClipboardData()).setData("text/plain", "mine"));
            p.d.addEventListener("paste", e -> {
                kept[1] = ((ClipboardEvent) e).getClipboardData();
                kept[1].setData("text/plain", "changed");
                kept[1].clearData();
                assertEquals("abc", kept[1].getData("text"));
            });
            p.field("e", 0, 3);
            p.key("c", KeyMods.CONTROL);
            assertEquals("abc", p.held, "止めなければ、選んだ文字が写る");
            p.key("v", KeyMods.CONTROL);
            assertEquals("abc", ((HTMLInputElement) p.el("e")).getValue());
            for (DataTransfer t : kept) {
                t.setData("text/plain", "late");
                assertEquals("[] ", t.getTypes() + " " + t.getData("text/plain"));
            }
            p.key("v", KeyMods.CONTROL);
            assertEquals("abcabc", ((HTMLInputElement) p.el("e")).getValue());
        }
    }

    /** 書式を持てる編集の根では、貼った中身が {@code beforeinput} と {@code input} の {@code dataTransfer} に入り、頁が自分で入れられる。 */
    @Test
    void theInputEventCarriesWhatWasPasted() {
        try (Page p = new Page("<div id=rich contenteditable>ab</div>")) {
            p.d.addEventListener("copy", e -> {
                DataTransfer data = ((ClipboardEvent) e).getClipboardData();
                data.setData("text/plain", "H");
                data.setData("text/html", "<b>H</b>");
                e.preventDefault();
            });
            HTMLElement rich = p.el("rich");
            List<DataTransfer> seen = new ArrayList<>();
            boolean[] own = {true};
            rich.addEventListener("beforeinput", e -> {
                InputEvent in = (InputEvent) e;
                if (!in.getInputType().equals("insertFromPaste")) return;
                assertNull(in.getData());
                seen.add(in.getDataTransfer());
                if (!own[0]) return;
                e.preventDefault();
                rich.setInnerHTML(rich.getInnerHTML() + in.getDataTransfer().getData("text/html"));
            });
            rich.addEventListener("input", e -> seen.add(((InputEvent) e).getDataTransfer()));
            rich.focus();
            p.key("c", KeyMods.CONTROL);
            p.key("v", KeyMods.CONTROL);
            assertEquals("ab<b>H</b>", rich.getInnerHTML());
            own[0] = false;
            p.key("v", KeyMods.CONTROL);
            assertEquals("HabH", rich.getTextContent(), "頁が書き直した後のキャレットは先頭");
            assertEquals(3, seen.size());
            assertSame(seen.get(1), seen.get(2), "beforeinput と input は同じ中身");
            seen.get(2).setData("text/plain", "late");
            assertEquals("[text/plain, text/html] H", seen.get(2).getTypes() + " " + seen.get(2).getData("text/plain"), "読むだけで、後からも読める");
            p.view.input().dispatch(HostInput.text("x"));
            assertNull(seen.getLast(), "打った文字には無い");
        }
    }

    /** 落とした中身も同じ形で届く（{@code insertFromDrop}）。 */
    @Test
    void theInputEventCarriesWhatWasDropped() {
        try (Page p = new Page("<style>*{margin:0}#from,#to{height:30px;width:200px}</style><div id=from draggable=true>drag</div><div id=to contenteditable>ab</div>")) {
            p.el("from").addEventListener("dragstart", e -> {
                ((DragEvent) e).getDataTransfer().setData("text/plain", "T");
                ((DragEvent) e).getDataTransfer().setData("application/x-own", "OWN");
            });
            List<DataTransfer> seen = new ArrayList<>();
            for (String type : List.of("beforeinput", "input")) p.el("to").addEventListener(type, e -> {
                assertNull(((InputEvent) e).getData());
                seen.add(((InputEvent) e).getDataTransfer());
            });
            p.view.input().dispatch(HostInput.pointerMove(10, 10));
            p.view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            p.view.input().dispatch(HostInput.pointerMove(20, 20));
            p.view.input().dispatch(HostInput.pointerMove(150, 40));
            p.view.input().dispatch(HostInput.pointerMove(150, 42));
            p.view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            assertEquals("abT", p.el("to").getTextContent());
            assertEquals(2, seen.size());
            assertSame(seen.getFirst(), seen.getLast());
            assertEquals("[text/plain, application/x-own] T OWN", seen.getFirst().getTypes() + " " + seen.getFirst().getData("text") + " " + seen.getFirst().getData("application/x-own"));
        }
    }

    /** 頁が作ったイベントは、渡したデータをいつでも読み書きでき、送ってもクリップボードには触らない（Chrome と同じ）。 */
    @Test
    void anEventMadeByThePageOnlyCarriesItsData() {
        try (Page p = new Page("<input id=f value=abc>")) {
            Window w = p.view.window();
            ClipboardEvent plain = w.newClipboardEvent("paste");
            assertEquals("paste false false false", plain.getType() + " " + plain.isBubbles() + " " + plain.isCancelable() + " " + plain.isComposed());
            assertNull(plain.getClipboardData());
            DataTransfer data = w.newDataTransfer();
            data.setData("text/plain", "mine");
            ClipboardEventInit init = new ClipboardEventInit().setBubbles(true).setCancelable(true).setComposed(true).setClipboardData(data);
            assertSame(data, init.getClipboardData());
            HTMLInputElement f = p.field("f", 0, 3);
            for (String type : List.of("copy", "cut", "paste")) {
                ClipboardEvent made = w.newClipboardEvent(type, init);
                List<String> heard = new ArrayList<>();
                EventListener hear = e -> {
                    heard.add(((ClipboardEvent) e).getClipboardData().getData("text/plain") + " " + e.isTrusted());
                    e.preventDefault();
                };
                p.d.addEventListener(type, hear);
                assertFalse(f.dispatchEvent(made));
                p.d.removeEventListener(type, hear);
                assertTrue(f.dispatchEvent(w.newClipboardEvent(type, init)));
                assertEquals(List.of("mine false"), heard);
                assertSame(data, made.getClipboardData());
                assertEquals("mine", data.getData("text/plain"), "送った後も読める");
            }
            assertEquals("abc", f.getValue());
            assertEquals("held", p.held);
        }
    }
}
