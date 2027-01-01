package io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlMarkup;
import static io.github.bulixengine.whole_page.user_input.EditPage.TARGETS;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.whole_page.user_input.EditPage;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.CharacterData;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.transfer.DragEvent;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.transfer.InputEvent;
import io.github.bulixengine.api.observer.MutationObserver;
import io.github.bulixengine.api.observer.MutationObserverInit;
import io.github.bulixengine.api.dom.Node;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * 頁が編集の途中と後に中身を組み直しても、文字は失われず、片側だけが戻ることもない（BX-387）。点検の再現（{@code DropRollback}・{@code DropShift}）を、5 種の編集の対象の全ての
 * 組へ広げたものと、取り消しの下見（{@code EditTrial}）が見る形ごとの例。乱数の割り込みは {@code DraggedTextTest}。
 */
class EditIntegrityTest {
    /** 対象の組（同じ対象どうしは除く）ごとに、頁を開いて {@code from} の {@code bc} を選ぶ。 */
    private static void everyPair(Pair test) {
        for (String from : TARGETS) {
            for (String to : TARGETS) {
                if (from.equals(to)) continue;
                try (EditPage p = new EditPage()) {
                    p.select(from, 1, 3);
                    test.run(p, from, to, from + " → " + to);
                }
            }
        }
    }

    @FunctionalInterface
    private interface Pair {
        void run(EditPage p, String from, String to, String name);
    }

    private static String texts(EditPage p, String from, String to) {
        return p.text(from) + " " + p.text(to);
    }

    // ---- 移動の途中 ----

    /** 入れるのを頁が止めたら、何も変わらない。引いた側を {@code input} で組み直す頁でも、文字は残る（点検の control・rerender・prefix）。 */
    @Test
    void aStoppedDropChangesNothingEvenIfThePageRerenders() {
        List<Consumer<Object[]>> handlers = List.of(a -> { }, a -> ((EditPage) a[0]).rerender((String) a[1]), a -> ((EditPage) a[0]).prepend((String) a[1], "7"));
        for (Consumer<Object[]> handler : handlers) {
            everyPair((p, from, to, name) -> {
                p.when("input:deleteByDrag", () -> handler.accept(new Object[] {p, from}));
                p.stop("insertFromDrop");
                p.drag(from, to, 0);
                assertEquals("abcd abcd", texts(p, from, to), name);
                assertEquals(from + " 1-3", p.selected(), name);
                p.key("z", KeyMods.CONTROL);
                assertEquals("abcd abcd", texts(p, from, to), name + ": 履歴に残らない");
            });
        }
    }

    /** 頁は、運んだ文字がどこにも無い所も、2 つある所も見ない（イベントの受け手からも {@code MutationObserver} からも）。 */
    @Test
    void thePageNeverSeesHalfOfAMove() {
        for (String from : TARGETS) {
            for (String to : TARGETS) {
                try (EditPage p = new EditPage()) {
                    p.select(from, 1, 3);
                    List<String> seen = new ArrayList<>();
                    Runnable look = () -> seen.add(from.equals(to) ? p.text(from) : texts(p, from, to));
                    for (String type : new String[] {"beforeinput", "input", "blur", "focus", "focusout", "change", "selectionchange", "dragend"}) {
                        p.document.addEventListener(type, e -> look.run(), true);
                    }
                    MutationObserver observer = p.view.window().newMutationObserver((records, o) -> look.run());
                    for (String t : TARGETS) {
                        observer.observe(p.element(t), MutationObserverInit.builder().childList(true).characterData(true).subtree(true).attributes(true).build());
                    }
                    p.drag(from, to, 0);
                    p.view.frame(32, true);
                    String before = from.equals(to) ? "abcd" : "abcd abcd", after = from.equals(to) ? "adbc" : "ad abcdbc";
                    assertEquals(List.of(before, after), seen.stream().distinct().toList(), from + " → " + to);
                }
            }
        }
    }

    /** 落とす先が、引いた文字が無くなると隠れる（{@code :placeholder-shown} ほか）なら、入れられないので何も変えない。 */
    @Test
    void aTargetTheStyleHidesKeepsTheTextWhereItWas() {
        try (Scene s = new Scene("#from:placeholder-shown + #to{display:none}", "<input id=from placeholder=p value=abcd><div id=to contenteditable>123</div>")) {
            HTMLInputElement from = (HTMLInputElement) s.element("from");
            from.focus();
            from.setSelectionRange(0, 4);
            s.drag(s.element("to"), 0);
            assertEquals("abcd 123", from.getValue() + " " + s.element("to").getTextContent());
            assertEquals("from 0-4", s.document.getActiveElement().getId() + " " + from.getSelectionStart() + "-" + from.getSelectionEnd());
            s.undo();
            assertEquals("abcd 123", from.getValue() + " " + s.element("to").getTextContent());
        }
    }

    /** 選択の中にある別の編集の対象へは落とせない（選択を消すと、落とす先も消える。Chrome も、選択の上には落とさせない）。写すのも同じ。 */
    @Test
    void theSelectionCannotBeDroppedOnATargetInsideIt() {
        for (String inner : new String[] {"<input id=to value=12>", "<span contenteditable=false>[<span id=to contenteditable>12</span>]</span>"}) {
            for (int mods : new int[] {0, KeyMods.CONTROL}) {
                try (Scene s = new Scene("", "<div id=from contenteditable>abc" + inner + "def</div>")) {
                    HTMLElement from = s.element("from");
                    String before = from.getInnerHTML();
                    from.focus();
                    s.document.getSelection().setBaseAndExtent(from.getFirstChild(), 1, from.getLastChild(), 2);
                    s.drag(s.element("to"), mods);
                    assertEquals(before, from.getInnerHTML(), inner);
                    assertEquals("none", s.dropped, inner);
                }
            }
        }
    }

    /** 同じ文字で、落とす先を覆う所を頁が選び直したら、消さずに写す（消すと、落とす先も消える）。 */
    @Test
    void aSelectionThatGrowsOverTheTargetIsNotDeleted() {
        try (Scene s = new Scene("", "<div id=from contenteditable><b>ab</b>cd<input id=to value=12><b>ab</b></div>")) {
            HTMLElement from = s.element("from"), to = s.element("to");
            from.focus();
            s.document.getSelection().setBaseAndExtent(from.getFirstChild().getFirstChild(), 0, from.getFirstChild().getFirstChild(), 2);
            s.document.addEventListener("beforeinput", e -> {
                if (((InputEvent) e).getInputType().equals("insertFromDrop")) s.document.getSelection().setBaseAndExtent(from, 2, from.getLastChild().getFirstChild(), 2);
            });
            s.drag(to, 0);
            assertEquals("copy abcdab 4", s.dropped + " " + from.getTextContent() + " " + ((HTMLInputElement) to).getValue().length());
        }
    }

    /** 入れてよいかを聞いている間に、頁が引いた側の選択を替えたら、選んでいるのは運んだ文字ではないので、消さずに写す。 */
    @Test
    void aSelectionThePageChangesWhileAskedIsCopied() {
        everyPair((p, from, to, name) -> {
            p.when("beforeinput:insertFromDrop", () -> p.range(from, 0, 1));
            p.drag(from, to, 0);
            p.fired();
            assertEquals("abcd abcdbc", texts(p, from, to), name);
        });
    }

    // ---- 移動の後の取り消し ----

    /** 移した後に片側を組み直した頁では、取り消しは何も変えない（点検の undo・undoTarget。前は、文字が消えるか 2 つになった）。 */
    @Test
    void aMoveWithOneSideRerenderedIsNotUndoneHalfway() {
        for (boolean source : new boolean[] {true, false}) {
            for (String when : new String[] {"input:deleteByDrag", "input:insertFromDrop", "after"}) {
                everyPair((p, from, to, name) -> {
                    String side = source ? from : to, at = name + "、" + side + " " + when;
                    if (!when.equals("after")) p.when(when, () -> p.rerender(side));
                    p.drag(from, to, 0);
                    if (when.equals("after")) p.rerender(side);
                    assertEquals("ad abcdbc", texts(p, from, to), at);
                    p.fired();
                    p.key("z", KeyMods.CONTROL);
                    boolean field = p.element(side) instanceof HTMLInputElement || side.equals("area"); // 欄に同じ値を入れ直しても、替わらない
                    assertEquals(field ? "abcd abcd" : "ad abcdbc", texts(p, from, to), at + ": 取り消し");
                    if (!field) assertEquals("", p.fired(), at + ": 戻せない取り消しは、頁に何も知らせない");
                    p.key("y", KeyMods.CONTROL);
                    assertEquals("ad abcdbc", texts(p, from, to), at + ": やり直し");
                });
            }
        }
    }

    /** 移した後に頁が同じ文字の節へ文字を足したら、取り消しは別の文字を消さない（点検の {@code DropShift}。前は {@code XY987cd} が {@code XY9cd} になった）。 */
    @Test
    void aMoveIsNotUndoneOverTextThePageAdded() {
        for (String added : new String[] {"X", "XY"}) {
            for (boolean source : new boolean[] {true, false}) {
                everyPair((p, from, to, name) -> {
                    p.drag(from, to, 0);
                    p.prepend(source ? from : to, added);
                    String now = source ? added + "ad abcdbc" : "ad " + added + "abcdbc";
                    p.key("z", KeyMods.CONTROL);
                    assertEquals(now, texts(p, from, to), name + " " + added);
                    p.replace(source ? from : to, source ? "ad" : "abcdbc"); // 足した文字を頁が消せば、また戻せる
                    p.key("z", KeyMods.CONTROL);
                    assertEquals("abcd abcd", texts(p, from, to), name + " " + added + ": 元の中身に戻った後");
                    p.prepend(source ? from : to, added);
                    p.key("y", KeyMods.CONTROL);
                    assertEquals(source ? added + "abcd abcd" : "abcd " + added + "abcd", texts(p, from, to), name + " " + added + ": やり直しも");
                });
            }
        }
    }

    /** 片側の対象が文書に無い移動は、戻すまで取り消せない（文書の外の節へ書いて「戻せた」と数えない）。 */
    @Test
    void aMoveWithOneSideRemovedWaitsForItToReturn() {
        for (boolean source : new boolean[] {true, false}) {
            everyPair((p, from, to, name) -> {
                p.drag(from, to, 0);
                String side = source ? from : to;
                p.lock(side, "remove");
                p.element(source ? to : from).focus();
                p.fired();
                p.key("z", KeyMods.CONTROL);
                assertEquals("ad abcdbc ", texts(p, from, to) + " " + p.fired(), name + "、" + side);
                p.free(side);
                p.key("z", KeyMods.CONTROL);
                assertEquals("abcd abcd", texts(p, from, to), name + "、" + side + ": 文書へ戻した後");
            });
        }
    }

    /** 引いている間に、選んだ物の中の値や属性を頁が替えたら、消さずに写す。見た目を替えただけなら（引いた物に印を付ける頁）、動かす（BX-395）。 */
    @Test
    void aMoveLeavesWhatThePageWroteIntoTheSelection() {
        for (String when : new String[] {"dragstart", "dragover", "drop", "beforeinput"}) {
            for (String attribute : new String[] {"value", "data-draft", "class", "style"}) {
                try (Scene s = new Scene("", "<div id=from contenteditable>ab<input id=t type=hidden value=old>cdef</div><input id=to value=12>")) {
                    HTMLElement from = s.element("from");
                    from.focus();
                    s.document.getSelection().setBaseAndExtent(from.getFirstChild(), 1, from.getLastChild(), 1);
                    boolean looks = attribute.equals("class") || attribute.equals("style");
                    s.document.addEventListener(when, e -> s.element("t").setAttribute(attribute, "DRAFT"));
                    Element t = s.element("t");
                    s.drag(s.element("to"), 0);
                    assertEquals(looks ? "adef" : "abcdef", from.getTextContent(), when + " " + attribute);
                    assertEquals(!looks, t.isConnected(), when + " " + attribute);
                    assertEquals(looks ? "move" : "copy", s.dropped, when + " " + attribute);
                    assertEquals("12bc", ((HTMLInputElement) s.element("to")).getValue(), when + " " + attribute);
                }
            }
        }
    }

    // ---- 下見が見る形 ----

    /** 操作が足した節の中へ頁が入れた文字と要素は、取り消しで消えない。 */
    @Test
    void whatThePagePutIntoAnAddedNodeIsNotLost() {
        for (boolean text : new boolean[] {true, false}) {
            try (EditPage p = new EditPage()) {
                p.select("host", 2, 2);
                p.key("Enter", 0);
                assertEquals("ab<div>cd</div>", p.element("host").getInnerHTML());
                Element half = (Element) p.element("host").getLastChild();
                Node added = text ? p.document.createTextNode("!") : p.document.createElement("hr");
                half.appendChild(added);
                String now = p.element("host").getInnerHTML();
                p.key("z", KeyMods.CONTROL);
                assertEquals(now, p.element("host").getInnerHTML());
                half.removeChild(added);
                p.key("z", KeyMods.CONTROL);
                assertEquals("abcd", p.element("host").getInnerHTML());
            }
        }
    }

    /** やり直しが外す節の中身を頁が替えていたら、やり直さない（足された文字が一緒に消える）。取り消しが戻す節も同じ。 */
    @Test
    void aRemovedNodeThePageChangedIsNotSwapped() {
        try (Scene s = new Scene("", "<div id=host contenteditable>ab<b>cd</b>ef</div>")) {
            HTMLElement host = s.element("host");
            CharacterData bold = (CharacterData) host.querySelector("b").getFirstChild();
            host.focus();
            s.document.getSelection().setBaseAndExtent(host.getFirstChild(), 1, host.getLastChild(), 1);
            s.key("Delete", 0);
            assertEquals("af", host.getTextContent());
            bold.setData("xy"); // 外れている節を替えた
            s.undo();
            assertEquals("af", host.getTextContent(), "替わった節を、消した文字の代わりに戻さない");
            bold.setData("cd");
            s.undo();
            assertEquals("ab<b>cd</b>ef", host.getInnerHTML());
            bold.appendData("!");
            s.key("y", KeyMods.CONTROL);
            assertEquals("ab<b>cd!</b>ef", host.getInnerHTML(), "やり直しで、足された文字を消さない");
            bold.setData("cd");
            s.key("y", KeyMods.CONTROL);
            assertEquals("af", host.getTextContent());
        }
    }

    /** 外した節の隣が両方とも無くなっていたら、戻す場所が分からないので戻さない（前は、終わりへ戻した）。 */
    @Test
    void aRemovedNodeIsNotPutBackWhereItsNeighboursAreGone() {
        try (Scene s = new Scene("", "<div id=host contenteditable><b>ab</b><img width=9 height=9><b>cd</b></div>")) {
            HTMLElement host = s.element("host");
            host.focus();
            s.document.getSelection().collapse(host.getLastChild().getFirstChild(), 0);
            s.key("Backspace", 0);
            assertEquals("<b>ab</b><b>cd</b>", host.getInnerHTML());
            host.setInnerHTML("<i>ab</i><i>cd</i>");
            s.undo();
            assertEquals("<i>ab</i><i>cd</i>", host.getInnerHTML());
        }
    }

    /** 操作が動かした節を頁がほかの所へ移したら、そこから取り戻さない。 */
    @Test
    void aNodeThePageMovedElsewhereStaysThere() {
        try (EditPage p = new EditPage()) {
            p.select("host", 2, 2);
            p.key("Enter", 0);
            Node half = p.element("host").getLastChild();
            p.element("other").appendChild(half);
            p.key("z", KeyMods.CONTROL);
            assertEquals("ab abcd<div>cd</div>", p.element("host").getInnerHTML() + " " + p.element("other").getInnerHTML());
            p.element("host").appendChild(half);
            p.key("z", KeyMods.CONTROL);
            assertEquals("abcd abcd", p.element("host").getInnerHTML() + " " + p.element("other").getInnerHTML());
        }
    }

    /** 変換の途中に頁が中身を組み直しても、空にした変換の未確定の文字は残らない。 */
    @Test
    void anEmptiedCompositionLeavesNothingAfterARerender() {
        try (EditLab lab = new EditLab("true", "abcd")) {
            lab.select(new DomSelectionNav.DomPoint(lab.host.children().getFirst(), 2), new DomSelectionNav.DomPoint(lab.host.children().getFirst(), 2));
            lab.edit.compositionStart(lab.host);
            lab.edit.compositionUpdate(lab.host, "k", 1);
            assertEquals("abkcd", lab.host.getTextContent());
            HtmlMarkup.replaceInner(lab.host, HtmlMarkup.getInnerHTML(lab.host));
            lab.select(new DomSelectionNav.DomPoint(lab.host.children().getFirst(), 3), new DomSelectionNav.DomPoint(lab.host.children().getFirst(), 3));
            lab.edit.compositionUpdate(lab.host, "", 0);
            assertEquals("abcd", lab.host.getTextContent());
            lab.edit.compositionEnd(lab.host, "");
            assertEquals("abcd", lab.host.getTextContent());
        }
    }

    /** 中身を自分で書いた頁 1 枚と、公開の入力。 */
    private static final class Scene implements AutoCloseable {
        private final View view;
        final Document document;
        private double time;
        /** 最後のドラッグの {@code dragend} が伝えた効果。 */
        String dropped = "";

        Scene(String css, String body) {
            view = BulixEngine.html("<!DOCTYPE html><style>*{margin:0;border:0;padding:0;font:16px sans-serif} body>*{display:block;width:300px;height:24px}" + css + "</style><body>" + body)
                    .size(400, 300).manualTime().build();
            document = view.window().getDocument();
            document.addEventListener("dragend", e -> dropped = ((DragEvent) e).getDataTransfer().getDropEffect());
            view.frame(0, true);
        }

        HTMLElement element(String id) {
            return (HTMLElement) document.getElementById(id);
        }

        void key(String key, int mods) {
            String code = key.length() == 1 ? "Key" + key.toUpperCase(java.util.Locale.ROOT) : key;
            view.input().dispatch(HostInput.keyDown(key, code, mods));
            view.input().dispatch(HostInput.keyUp(key, code, mods));
        }

        void undo() {
            key("z", KeyMods.CONTROL);
        }

        /** 選択の終わりの文字の上を押して、{@code to} の中ほどへ落とす。 */
        void drag(Element to, int mods) {
            view.frame(time += 16, true);
            DOMRect caret = view.input().edit().orElseThrow().caret();
            double x = caret.getX() - 4, y = caret.getY() + caret.getHeight() / 2;
            DOMRect end = to.getBoundingClientRect();
            view.input().dispatch(HostInput.pointerMove(x, y));
            view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            if (mods != 0) view.input().dispatch(HostInput.keyDown("Control", "ControlLeft", mods));
            view.input().dispatch(HostInput.pointerMove(x + 6, y));
            double toX = end.getX() + Math.min(end.getWidth() / 2, 20), toY = end.getY() + end.getHeight() / 2;
            for (int i = 0; i < 2; i++) view.input().dispatch(HostInput.pointerMove(toX, toY));
            view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            view.frame(time += 16, true);
        }

        @Override
        public void close() {
            view.close();
        }
    }
}
