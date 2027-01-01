package io.github.bulixengine.whole_page.text_composition;

import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.FIELD;
import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.HOST;
import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.TARGETS;

import io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.Page;
import io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.Wrong;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.form.HTMLTextAreaElement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * 変換 1 回が消してよいのは、始めた時に利用者が選んでいた物と、自分の入れた文字だけ（BX-393。不具合 23・24）。文字列が同じでも、頁の書いた文字と頁の作った選択には触れない。
 */
class CompositionOwnershipTest {
    private static final String[] FIELDS = {TARGETS[0], TARGETS[1]};
    private static final String[] COMPOSED = {"ka", "\u304b\u306a", "kk", "\uD83C\uDF63", "\u304b\u3099"};

    /** 欄の値を {@code text} にする（編集の根なら中身を書き直す）。 */
    static void set(HTMLElement e, String text) {
        switch (e) {
            case HTMLInputElement i -> i.setValue(text);
            case HTMLTextAreaElement t -> t.setValue(text);
            default -> e.setTextContent(text);
        }
    }

    /** 欄か編集の根の中の選択。 */
    static String selection(Page p) {
        return switch (p.a) {
            case HTMLInputElement i -> i.getSelectionStart() + "-" + i.getSelectionEnd();
            case HTMLTextAreaElement t -> t.getSelectionStart() + "-" + t.getSelectionEnd();
            default -> p.selected();
        };
    }

    // ---- 不具合 23: 欄を離れるときの確定が、頁の選択を置き換えない ----

    /** 変換を始めた後の頁の変更（欄）と、その後に欄を離れたときの値と選択（{@code %s} は未確定の文字。{@code +} は、その長さだけ後ろ）。 */
    private record Change(Consumer<Page> act, String value, int from, int to, boolean shifts) { }

    private static final Map<String, Change> CHANGES = new LinkedHashMap<>();

    static {
        CHANGES.put("全部を替えて選ぶ", new Change(p -> {
            set(p.a, "DRAFT");
            p.range(p.a, 0, 5);
        }, "DRAFT", 0, 5, false));
        CHANGES.put("全部を替えて一部を選ぶ", new Change(p -> {
            set(p.a, "NEW DRAFT");
            p.range(p.a, 4, 9);
        }, "NEW DRAFT", 4, 9, false));
        CHANGES.put("全部を替える", new Change(p -> set(p.a, "DRAFT"), "DRAFT", 5, 5, false));
        CHANGES.put("空にする", new Change(p -> set(p.a, ""), "", 0, 0, false));
        CHANGES.put("全部を選ぶだけ", new Change(p -> p.range(p.a, 0, 6), "ab%scdef", 0, 6, true));
        CHANGES.put("後ろを選ぶだけ", new Change(p -> p.range(p.a, 3, 5), "ab%scdef", 3, 5, true));
        CHANGES.put("前を選ぶだけ", new Change(p -> p.range(p.a, 0, 2), "ab%scdef", 0, 2, false));
        CHANGES.put("キャレットを移すだけ", new Change(p -> p.range(p.a, 0, 0), "ab%scdef", 0, 0, false));
        CHANGES.put("同じ値と選択", new Change(p -> {
            set(p.a, "abcdef");
            p.range(p.a, 1, 4);
        }, "ab%scdef", 1, 4, true));
    }

    /** 欄を離れるときの確定は、頁の書いた値も作った選択も置き換えない。変換を始めた所が残っていれば、そこへ入る。 */
    @Test
    void leavingAFieldNeverReplacesTheSelectionOfThePage() {
        Wrong wrong = new Wrong();
        for (String field : FIELDS) {
            for (String composed : COMPOSED) {
                CHANGES.forEach((how, change) -> {
                    for (String when : new String[] {"間", "間とフレーム", "compositionend", "beforeinput"}) {
                        String name = field + " / " + composed + " / " + how + " / " + when;
                        try (Page p = new Page(field, FIELD)) {
                            p.start();
                            p.update(composed);
                            if (when.startsWith("間")) change.act.accept(p);
                            else p.once(when, () -> change.act.accept(p));
                            if (when.equals("間とフレーム")) p.frame();
                            p.b.focus();
                            p.frame();
                            int n = change.shifts ? composed.length() : 0, from = change.from >= 2 ? change.from + n : change.from;
                            wrong.same(name, change.value.formatted(composed), Page.text(p.a));
                            wrong.same(name + " の選択", from + "-" + (change.to + n), selection(p));
                            wrong.same(name + " のフォーカス", "b", p.document().getActiveElement().getId());
                            wrong.same(name + " の終わり", 1L, p.count("compositionend@a"));
                            p.end("KA");
                            wrong.same(name + " の遅れた確定", change.value.formatted(composed) + " DRAFT", Page.text(p.a) + " " + Page.text(p.b));
                        }
                    }
                });
            }
        }
        wrong.done();
    }

    // ---- 不具合 24: 取り消しが、変換の中へ頁の書いた文字を消さない ----

    /** 変換 {@code ka} の前・間・後ろへ頁が文字を足した後の取り消し: 前と後ろなら変換の文字だけが消え、間なら何も変わらない。 */
    @Test
    void aCancelTellsTheTextOfThePageFromItsOwn() {
        Wrong wrong = new Wrong();
        for (String added : new String[] {"k", "a", "ka", "Xk", "DRAFTk", "kka", "aka", "kaka", "DRAFT", "\uD83C\uDF63", "\u3099"}) {
            for (int at = 2; at <= 4; at++) {
                for (String when : new String[] {"間", "間とフレーム", "空の更新の前", "compositionupdate", "beforeinput"}) {
                    String name = added + " を " + at + " へ / " + when;
                    try (Page p = new Page(HOST, FIELD)) {
                        int to = at;
                        p.start();
                        p.update("ka");
                        Runnable act = () -> p.chars().insertData(to, added);
                        if (when.startsWith("comp") || when.startsWith("before")) p.once(when, act);
                        else act.run();
                        if (when.equals("間とフレーム")) p.frame();
                        if (when.equals("空の更新の前")) p.update("");
                        p.end("");
                        p.frame();
                        wrong.same(name, at == 3 ? "abk" + added + "acdef" : "ab" + added + "cdef", Page.text(p.a));
                        wrong.same(name + " の終わり", List.of("compositionend@a()"), p.log.stream().filter(s -> s.startsWith("compositionend")).toList());
                        String now = Page.text(p.a);
                        p.key("z", KeyMods.CONTROL);
                        wrong.same(name + " の後の Ctrl+Z", true, Page.text(p.a).contains(added));
                        wrong.same(name + " の後の Ctrl+Z の値", now, Page.text(p.a));
                    }
                }
            }
        }
        wrong.done();
    }
}
