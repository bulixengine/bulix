package io.github.bulixengine.common.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.KeyMods;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.HTMLElement;
import io.github.bulixengine.web.HTMLInputElement;
import io.github.bulixengine.web.HTMLTextAreaElement;
import io.github.bulixengine.web.InputEvent;
import io.github.bulixengine.web.Selection;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 取り消しとやり直しの単位（{@link EditHistory}。M6a-9）: 履歴は文書に 1 本で、1 回の操作（欄の間の移動も）は 1 つの単位。結果・選択・フォーカス・
 * イベントの順は、実機の Chrome で測ったもの。
 */
class EditHistoryTest {
    /** 文字を引ける相手: 編集の根・平文だけの編集の根・1 行の欄・複数行の欄。 */
    private static final String[] TARGETS = {"host", "other", "plain", "line", "area"};
    private static final String PAGE = "<!DOCTYPE html><style>*{margin:0;border:0;padding:0;font:16px sans-serif} body>*{display:block;width:200px;height:24px}</style><body>"
            + "<div id=host contenteditable>abcd</div><div id=other contenteditable>abcd</div><div id=plain contenteditable=plaintext-only>abcd</div>"
            + "<input id=line value=abcd><textarea id=area>abcd</textarea>";

    /** 選んだ字を引いて落とす: 元から消えて、落とした字が選ばれ、1 回の取り消しで両方の欄と元の選択・フォーカスへ戻り、1 回でやり直せる。 */
    @Test
    void movingBetweenAnyTwoTargetsIsOneStep() {
        for (String from : TARGETS) {
            for (String to : TARGETS) {
                try (Page p = new Page()) {
                    String name = from + " → " + to, moved = from.equals(to) ? "adbc" : "abcdbc";
                    p.select(from, 1, 3);
                    p.drag(from, to, 0);
                    assertEquals(moved, p.text(to), name);
                    if (!from.equals(to)) assertEquals("ad", p.text(from), name);
                    assertEquals(to + " " + (moved.length() - 2) + "-" + moved.length(), p.selected(), name + ": 落とした字が選ばれる");
                    assertEquals("beforeinput:deleteByDrag@" + from + " input:deleteByDrag@" + from + " beforeinput:insertFromDrop@" + to + " input:insertFromDrop@" + to,
                            p.fired(), name);
                    p.key("z", KeyMods.CONTROL);
                    assertEquals("abcd", p.text(to), name + ": 取り消し");
                    assertEquals("abcd", p.text(from), name + ": 取り消し");
                    assertEquals(from + " 1-3", p.selected(), name + ": 取り消した後は、引く前の選択");
                    assertEquals(travelled("historyUndo", from, to), p.fired(), name);
                    p.key("y", KeyMods.CONTROL);
                    assertEquals(moved, p.text(to), name + ": やり直し");
                    assertEquals(to + " " + (moved.length() - 2) + "-" + moved.length(), p.selected(), name + ": やり直し");
                    assertEquals(travelled("historyRedo", from, to), p.fired(), name);
                }
            }
        }
    }

    private static String travelled(String type, String from, String to) {
        return "beforeinput:" + type + "@" + from + " input:" + type + "@" + from + (from.equals(to) ? "" : " input:" + type + "@" + to);
    }

    /** Ctrl を押して落とすと、元を残して写す。取り消すと、写す前の選択へ戻る。 */
    @Test
    void copyingKeepsTheSource() {
        for (String from : TARGETS) {
            for (String to : TARGETS) {
                try (Page p = new Page()) {
                    String name = from + " → " + to;
                    p.select(from, 1, 3);
                    p.drag(from, to, KeyMods.CONTROL);
                    assertEquals("abcdbc", p.text(to), name);
                    if (!from.equals(to)) assertEquals("abcd", p.text(from), name);
                    assertEquals(to + " 4-6", p.selected(), name);
                    assertEquals("beforeinput:insertFromDrop@" + to + " input:insertFromDrop@" + to, p.fired(), name);
                    p.key("z", KeyMods.CONTROL);
                    assertEquals("abcd", p.text(to), name);
                    assertEquals(from + " 1-3", p.selected(), name);
                }
            }
        }
    }

    /** {@code beforeinput} で消すのを止めれば、写すだけになる。入れるのを止めれば、消した字は戻り、履歴にも残らない（Chrome は字を失う）。 */
    @Test
    void stoppingHalfOfAMoveLosesNothing() {
        for (String from : TARGETS) {
            for (String to : TARGETS) {
                String name = from + " → " + to;
                try (Page p = new Page()) {
                    p.stop("deleteByDrag");
                    p.select(from, 1, 3);
                    p.drag(from, to, 0);
                    assertEquals("abcdbc", p.text(to), name + ": 消すのを止めた");
                    if (!from.equals(to)) assertEquals("abcd", p.text(from), name);
                    p.key("z", KeyMods.CONTROL);
                    assertEquals("abcd", p.text(to), name);
                }
                try (Page p = new Page()) {
                    p.stop("insertFromDrop");
                    p.select(from, 1, 3);
                    p.drag(from, to, 0);
                    assertEquals("abcd", p.text(to), name + ": 入れるのを止めた");
                    assertEquals("abcd", p.text(from), name);
                    assertEquals(from + " 1-3", p.selected(), name);
                    assertTrue(p.fired().endsWith(" beforeinput:insertFromDrop@" + to + " input:historyUndo@" + from), name + ": 戻したことも input で知らせる");
                    p.key("z", KeyMods.CONTROL);
                    p.key("y", KeyMods.CONTROL);
                    assertEquals("abcd abcd ", p.text(from) + " " + p.text(to) + " " + p.fired(), name + ": 履歴に残らない");
                }
            }
        }
    }

    /** 自分の選択の中へ落としても、何も起きない（写すときも）。 */
    @Test
    void droppingIntoTheSelectionItselfDoesNothing() {
        for (String target : TARGETS) {
            for (int mods : new int[] {0, KeyMods.CONTROL}) {
                try (Page p = new Page()) {
                    p.select(target, 0, 4);
                    p.drag(target, target, mods);
                    assertEquals("abcd |" + target + " 0-4|", p.text(target) + " |" + p.selected() + "|" + p.fired());
                }
            }
        }
    }

    /** 別の欄にいても、一番新しい操作から戻る。フォーカスはその欄へ移り、{@code beforeinput} もその欄へ届く。 */
    @Test
    void undoGoesBackThroughEveryTarget() {
        try (Page p = new Page()) {
            for (String t : TARGETS) {
                p.select(t, 1, 1);
                p.type("X");
                assertEquals("aXbcd", p.text(t));
            }
            p.select("host", 0, 0);
            p.fired();
            for (int i = TARGETS.length - 1; i >= 0; i--) {
                p.key("z", KeyMods.CONTROL);
                assertEquals("abcd", p.text(TARGETS[i]));
                assertEquals(TARGETS[i] + " 1-1", p.selected());
                assertEquals("beforeinput:historyUndo@" + TARGETS[i] + " input:historyUndo@" + TARGETS[i], p.fired());
            }
            for (String t : TARGETS) {
                p.key("y", KeyMods.CONTROL);
                assertEquals("aXbcd " + t + " 2-2", p.text(t) + " " + p.selected());
            }
            p.stop("historyUndo");
            p.key("z", KeyMods.CONTROL);
            assertEquals("aXbcd", p.text("area"), "beforeinput で止めた取り消し");
        }
    }

    /** 新しい操作をすると、取り消した操作はやり直せない。 */
    @Test
    void aNewEditForgetsWhatWasUndone() {
        try (Page p = new Page()) {
            p.select("host", 4, 4);
            p.type("X");
            p.key("z", KeyMods.CONTROL);
            p.select("line", 4, 4);
            p.type("Y");
            p.key("y", KeyMods.CONTROL);
            assertEquals("abcd abcdY", p.text("host") + " " + p.text("line"));
        }
    }

    /** スクリプトが値を替えた欄の操作はもう戻せず、その前の別の欄の操作へ進む。外した欄の操作も同じ。 */
    @Test
    void editsTheScriptOverwroteAreSkipped() {
        try (Page p = new Page()) {
            for (String t : TARGETS) {
                p.select(t, 4, 4);
                p.type("X");
            }
            ((HTMLInputElement) p.element("line")).setValue("new");
            p.element("plain").remove();
            p.select("host", 0, 0);
            p.key("z", KeyMods.CONTROL);
            assertEquals("abcd", p.text("area"));
            p.key("z", KeyMods.CONTROL);
            assertEquals("new abcd abcdX", p.text("line") + " " + p.text("other") + " " + p.text("host"));
        }
    }

    /** スクリプトが間に足した要素は、取り消しで消えない。 */
    @Test
    void elementsTheScriptAddedSurvive() {
        try (Page p = new Page()) {
            p.select("host", 2, 2);
            p.key("Enter", 0);
            Element added = p.document.createElement("p");
            added.setTextContent("new");
            p.element("host").appendChild(added);
            p.key("z", KeyMods.CONTROL);
            assertEquals("abcd<p>new</p>", p.element("host").getInnerHTML());
            p.key("y", KeyMods.CONTROL);
            assertEquals("ab<div>cd</div><p>new</p>", p.element("host").getInnerHTML());
        }
    }

    /** 残すのは 1,000 回まで（Chrome と同じ）。 */
    @Test
    void keepsTheLastThousandEdits() {
        try (Page p = new Page()) {
            p.select("line", 4, 4);
            for (int i = 0; i < EditHistory.LIMIT + 5; i++) p.type("x");
            for (int i = 0; i < EditHistory.LIMIT + 5; i++) p.key("z", KeyMods.CONTROL);
            assertEquals("abcdxxxxx", p.text("line"));
        }
    }

    /** {@link #PAGE} と、その欄を同じ書き方で読み書きする口。 */
    private static final class Page implements AutoCloseable {
        final View view = BulixEngine.html(PAGE).size(400, 300).manualTime().build();
        final Document document = view.window().getDocument();
        private final List<String> log = new ArrayList<>();
        private String stopped = "";

        Page() {
            view.frame(0, true);
            for (String type : new String[] {"beforeinput", "input"}) {
                document.addEventListener(type, e -> {
                    log.add(type + ":" + ((InputEvent) e).getInputType() + "@" + ((Element) e.getTarget()).getId());
                    if (type.equals("beforeinput") && ((InputEvent) e).getInputType().equals(stopped)) e.preventDefault();
                });
            }
        }

        HTMLElement element(String id) {
            return (HTMLElement) document.getElementById(id);
        }

        /** これから、この種類の {@code beforeinput} を止める。 */
        void stop(String inputType) {
            stopped = inputType;
        }

        /** 前に読んでからのイベント。 */
        String fired() {
            String s = String.join(" ", log);
            log.clear();
            return s;
        }

        void select(String id, int from, int to) {
            element(id).focus();
            switch (element(id)) {
                case HTMLInputElement i -> i.setSelectionRange(from, to);
                case HTMLTextAreaElement a -> a.setSelectionRange(from, to);
                case HTMLElement e -> document.getSelection().setBaseAndExtent(e.getFirstChild(), from, e.getFirstChild(), to);
            }
        }

        String text(String id) {
            return switch (element(id)) {
                case HTMLInputElement i -> i.getValue();
                case HTMLTextAreaElement a -> a.getValue();
                case HTMLElement e -> e.getTextContent().replace('\u00A0', ' ');
            };
        }

        /** フォーカスのある欄と、その選択の範囲（文字の数）。 */
        String selected() {
            HTMLElement at = (HTMLElement) document.getActiveElement();
            return at.getId() + " " + switch (at) {
                case HTMLInputElement i -> i.getSelectionStart() + "-" + i.getSelectionEnd();
                case HTMLTextAreaElement a -> a.getSelectionStart() + "-" + a.getSelectionEnd();
                case HTMLElement e -> {
                    Selection s = document.getSelection();
                    io.github.bulixengine.web.Range before = document.createRange();
                    before.setStart(e, 0);
                    before.setEnd(s.getAnchorNode(), s.getAnchorOffset());
                    int from = before.toString().length();
                    before.setEnd(s.getFocusNode(), s.getFocusOffset());
                    yield from + "-" + before.toString().length();
                }
            };
        }

        void type(String s) {
            view.input().dispatch(HostInput.text(s));
        }

        void key(String key, int mods) {
            view.input().dispatch(HostInput.keyDown(key, key.length() == 1 ? "Key" + key.toUpperCase() : key, mods));
            view.input().dispatch(HostInput.keyUp(key, key.length() == 1 ? "Key" + key.toUpperCase() : key, mods));
        }

        /** 選択の上を押して、{@code to} の右の端へ引いて落とす。 */
        void drag(String from, String to, int mods) {
            view.frame(16, true);
            DOMRect caret = view.input().edit().orElseThrow().caret(), box = element(to).getBoundingClientRect();
            fired();
            view.input().dispatch(HostInput.pointerMove(caret.getX() - 4, caret.getY() + caret.getHeight() / 2));
            view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            if (mods != 0) view.input().dispatch(HostInput.keyDown("Control", "ControlLeft", mods));
            boolean inside = from.equals(to) && selected().endsWith(" 0-4"); // 全部を選んでいれば、選択の中へ
            for (double x = inside ? 2 : 120; x <= (inside ? 16 : 180); x += 7) view.input().dispatch(HostInput.pointerMove(box.getX() + x, box.getY() + 12));
            view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
        }

        @Override
        public void close() {
            view.close();
        }
    }
}
