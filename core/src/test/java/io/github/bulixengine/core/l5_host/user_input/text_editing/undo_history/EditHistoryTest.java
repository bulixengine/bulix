package io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history;

import static io.github.bulixengine.whole_page.user_input.EditPage.TARGETS;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.whole_page.user_input.EditPage;
import io.github.bulixengine.host.KeyMods;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.HTMLInputElement;
import io.github.bulixengine.whole_page.user_input.EditPage;
import org.junit.jupiter.api.Test;

/**
 * 取り消しとやり直しの単位（{@link EditHistory}。BX-381）: 履歴は文書に 1 本で、1 回の操作（欄の間の移動も）は 1 つの単位。結果・選択・フォーカス・
 * イベントの順は、実機の Chrome で測ったもの（移動の途中のイベントの順だけは違う。両方へ聞いてから変える。BX-387）。頁が途中で中身を組み直すときは
 * {@code EditIntegrityTest}。
 */
class EditHistoryTest {
    /** 選んだ字を引いて落とす: 元から消えて、落とした字が選ばれ、1 回の取り消しで両方の欄と元の選択・フォーカスへ戻り、1 回でやり直せる。 */
    @Test
    void movingBetweenAnyTwoTargetsIsOneStep() {
        for (String from : TARGETS) {
            for (String to : TARGETS) {
                try (EditPage p = new EditPage()) {
                    String name = from + " → " + to, moved = from.equals(to) ? "adbc" : "abcdbc";
                    p.select(from, 1, 3);
                    p.drag(from, to, 0);
                    assertEquals(moved, p.text(to), name);
                    if (!from.equals(to)) assertEquals("ad", p.text(from), name);
                    assertEquals(to + " " + (moved.length() - 2) + "-" + moved.length(), p.selected(), name + ": 落とした字が選ばれる");
                    assertEquals("beforeinput:deleteByDrag@" + from + " beforeinput:insertFromDrop@" + to + " input:deleteByDrag@" + from + " input:insertFromDrop@" + to,
                            p.fired(), name);
                    p.key("z", KeyMods.CONTROL);
                    assertEquals("abcd", p.text(to), name + ": 取り消し");
                    assertEquals("abcd", p.text(from), name + ": 取り消し");
                    assertEquals(from + " 1-3", p.selected(), name + ": 取り消した後は、引く前の選択");
                    assertEquals(EditPage.travelled("historyUndo", from, to), p.fired(), name);
                    p.key("y", KeyMods.CONTROL);
                    assertEquals(moved, p.text(to), name + ": やり直し");
                    assertEquals(to + " " + (moved.length() - 2) + "-" + moved.length(), p.selected(), name + ": やり直し");
                    assertEquals(EditPage.travelled("historyRedo", from, to), p.fired(), name);
                }
            }
        }
    }

    /** Ctrl を押して落とすと、元を残して写す。取り消すと、写す前の選択へ戻る。 */
    @Test
    void copyingKeepsTheSource() {
        for (String from : TARGETS) {
            for (String to : TARGETS) {
                try (EditPage p = new EditPage()) {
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

    /** {@code beforeinput} で消すのを止めれば、写すだけになる。入れるのを止めれば、始めから何も変わらず、履歴にも残らない（Chrome は字を失う）。 */
    @Test
    void stoppingHalfOfAMoveLosesNothing() {
        for (String from : TARGETS) {
            for (String to : TARGETS) {
                String name = from + " → " + to;
                try (EditPage p = new EditPage()) {
                    p.stop("deleteByDrag");
                    p.select(from, 1, 3);
                    p.drag(from, to, 0);
                    assertEquals("abcdbc", p.text(to), name + ": 消すのを止めた");
                    if (!from.equals(to)) assertEquals("abcd", p.text(from), name);
                    p.key("z", KeyMods.CONTROL);
                    assertEquals("abcd", p.text(to), name);
                }
                try (EditPage p = new EditPage()) {
                    p.stop("insertFromDrop");
                    p.select(from, 1, 3);
                    p.drag(from, to, 0);
                    assertEquals("abcd", p.text(to), name + ": 入れるのを止めた");
                    assertEquals("abcd", p.text(from), name);
                    assertEquals(from + " 1-3", p.selected(), name);
                    assertEquals("beforeinput:deleteByDrag@" + from + " beforeinput:insertFromDrop@" + to, p.fired(), name + ": 変わっていないので input は送らない");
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
                try (EditPage p = new EditPage()) {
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
        try (EditPage p = new EditPage()) {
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
        try (EditPage p = new EditPage()) {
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
        try (EditPage p = new EditPage()) {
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

    /**
     * 書き込めなくなった対象の操作は飛ばし、その前の別の対象の操作へ進む（外からの監査 3 の 2。Chrome は、使い切るか、中身を変えてしまう）。スクリプトが中身を
     * 替えていても同じ。また書き込めるようになれば戻せる。
     */
    @Test
    void whatCanNoLongerBeEditedIsNotUndone() {
        for (String t : TARGETS) {
            for (String lock : EditPage.LOCKS) {
                for (boolean changed : new boolean[] {false, true}) {
                    try (EditPage p = new EditPage()) {
                        String name = t + " " + lock + (changed ? " 中身も替えた" : ""), before = t.equals("other") ? "host" : "other", now = changed ? "12345" : "aXbcd";
                        p.select(before, 4, 4);
                        p.type("O");
                        p.select(t, 1, 1);
                        p.type("X");
                        if (changed) p.replace(t, "12345");
                        p.lock(t, lock);
                        p.select(before, 0, 0);
                        p.fired();
                        p.key("z", KeyMods.CONTROL);
                        p.key("z", KeyMods.CONTROL);
                        assertEquals(now + " abcd", p.text(t) + " " + p.text(before), name);
                        assertEquals(EditPage.travelled("historyUndo", before, before), p.fired(), name + ": 書き込めない対象へは何も送らない");
                        p.free(t);
                        if (changed) { // 替わった文字を、位置だけで書き換えない（Chrome は書き換える）
                            p.key("z", KeyMods.CONTROL);
                            assertEquals("12345 abcd", p.text(t) + " " + p.text(before), name + ": 書き込めても、替わった中身は戻さない");
                            p.replace(t, "aXbcd");
                        }
                        p.key("z", KeyMods.CONTROL);
                        assertEquals("abcd abcd", p.text(t) + " " + p.text(before), name + ": また書き込めるようになれば戻せる");
                        p.lock(t, lock);
                        p.select(before, 0, 0);
                        p.key("y", KeyMods.CONTROL);
                        p.key("y", KeyMods.CONTROL);
                        assertEquals("abcd abcdO", p.text(t) + " " + p.text(before), name + ": やり直しも");
                        p.free(t);
                        p.key("y", KeyMods.CONTROL);
                        assertEquals("aXbcd abcdO", p.text(t) + " " + p.text(before), name + ": やり直し");
                    }
                }
            }
        }
    }

    /** 2 つの対象を変えた移動は、両方を戻すか、何もしない（片側に書き込めなくても、片側が文書に無くても、文字は消えず、2 重にもならない）。 */
    @Test
    void aMoveIsUndoneOnBothSidesOrNotAtAll() {
        for (String from : TARGETS) {
            for (String to : TARGETS) {
                if (from.equals(to)) continue;
                for (String side : new String[] {from, to}) {
                    for (String lock : EditPage.LOCKS) {
                        try (EditPage p = new EditPage()) {
                            String name = from + " → " + to + "、" + side + " " + lock;
                            String elsewhere = java.util.Arrays.stream(TARGETS).filter(t -> !t.equals(from) && !t.equals(to)).findFirst().orElseThrow();
                            p.select(from, 1, 3);
                            p.drag(from, to, 0);
                            p.lock(side, lock);
                            p.select(elsewhere, 0, 0);
                            p.key("z", KeyMods.CONTROL);
                            assertEquals("ad abcdbc", p.text(from) + " " + p.text(to), name);
                            p.free(side);
                            p.key("z", KeyMods.CONTROL);
                            assertEquals("abcd abcd", p.text(from) + " " + p.text(to), name + ": 取り消し");
                            p.lock(side, lock);
                            p.select(elsewhere, 0, 0);
                            p.key("y", KeyMods.CONTROL);
                            assertEquals("abcd abcd", p.text(from) + " " + p.text(to), name + ": やり直しも");
                            p.free(side);
                            p.key("y", KeyMods.CONTROL);
                            assertEquals("ad abcdbc", p.text(from) + " " + p.text(to), name + ": やり直し");
                        }
                    }
                }
            }
        }
    }

    /** 1 つの欄の中の移動の途中でスクリプトが値を替えたら、もう戻せない（前は、何も変わらないのに 1 回の取り消しを使った）。 */
    @Test
    void aMoveTheScriptOverwroteHalfwayIsNotUndone() {
        for (String t : new String[] {"line", "area"}) {
            try (EditPage p = new EditPage()) {
                p.select(t, 0, 2);
                p.document.addEventListener("input", e -> {
                    if (((io.github.bulixengine.web.InputEvent) e).getInputType().equals("deleteByDrag")) p.replace(t, "zz");
                });
                p.drag(t, t, 0);
                assertEquals("zz", p.text(t), "知らせた時には入れ終えているので、頁の書いた値が残る");
                p.fired();
                p.key("z", KeyMods.CONTROL);
                assertEquals("zz ", p.text(t) + " " + p.fired());
            }
        }
    }

    /** スクリプトが間に足した要素は、取り消しで消えない。 */
    @Test
    void elementsTheScriptAddedSurvive() {
        try (EditPage p = new EditPage()) {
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
        try (EditPage p = new EditPage()) {
            p.select("line", 4, 4);
            for (int i = 0; i < EditHistory.LIMIT + 5; i++) p.type("x");
            for (int i = 0; i < EditHistory.LIMIT + 5; i++) p.key("z", KeyMods.CONTROL);
            assertEquals("abcdxxxxx", p.text("line"));
        }
    }
}
