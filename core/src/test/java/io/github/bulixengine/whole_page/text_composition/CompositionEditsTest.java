package io.github.bulixengine.whole_page.text_composition;

import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.FIELD;
import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.HOST;
import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.TARGETS;

import io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.Page;
import io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.Wrong;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.input.Clipboard;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.form.HTMLTextAreaElement;
import io.github.bulixengine.api.dom.Text;
import io.github.bulixengine.whole_page.user_input.EditPage;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * 変換と、ほかの編集・履歴・編集できるかの変化との組（BX-393）。変換の文字は {@code mn}（確定は {@code MN}）、頁の足す文字は {@code P} で、元の文字 {@code abcdef} と混ざらないので、
 * どの手の後でも「変換の文字を除いた残り」がそのままかを見られる。1 手ごとの文字と選択は {@link CompositionModelTest}。
 */
class CompositionEditsTest {
    /** 変換の文字を除いた、頁と利用者の文字。 */
    private static String others(Page p) { return Page.text(p.a).replaceAll("[mnMN\n]", ""); }

    private static int own(Page p, String s) { return Page.text(p.a).split(s, -1).length - 1; }

    private static void press(Page p, String key) {
        p.view.input().dispatch(HostInput.keyDown(key, key, 0));
        p.view.input().dispatch(HostInput.keyUp(key, key, 0));
    }

    /** 頁が {@code a} の文字 {@code from} の所へ {@code P} を入れる。 */
    private static void insert(Page p, int from) {
        switch (p.a) {
            case HTMLInputElement i -> i.setRangeText("P", from, from, "preserve");
            case HTMLTextAreaElement t -> t.setRangeText("P", from, from, "preserve");
            default -> p.chars().insertData(from, "P");
        }
    }

    private static final Map<String, Consumer<Page>> LAST = new LinkedHashMap<>();

    static {
        LAST.put("確定", p -> p.end("MN"));
        LAST.put("取り消し", p -> p.end(""));
        LAST.put("空の更新と取り消し", p -> {
            p.update("");
            p.end("");
        });
        LAST.put("離れる", p -> {
            p.b.focus();
            p.end("MN");
            p.a.focus();
        });
    }

    // ---- 履歴 ----

    /** 頁が途中か後に足した文字は、取り消しでもやり直しでも消えず、増えない。割り込みが確定の後に無ければ、1 回の取り消しで変換の前へ戻り、1 回のやり直しで確定へ戻る。 */
    @Test
    void theHistoryNeverTakesBackWhatThePageWrote() {
        Wrong wrong = new Wrong();
        for (String target : TARGETS) {
            for (String when : List.of("無し", "始まりの後", "間", "beforeinput", "input", "終わりの後", "取り消しの後")) {
                for (int at : new int[] {0, 2, 3, 4, 6}) {
                    LAST.forEach((last, end) -> {
                        String name = target + " / " + when + " / " + at + " / " + last;
                        try (Page p = new Page(target, FIELD)) {
                            p.type("e"); // 変換の前の操作
                            boolean[] over = {false};
                            Runnable act = () -> {
                                if (!over[0]) insert(p, Math.min(at, Page.text(p.a).length()));
                            };
                            p.start();
                            if (when.equals("始まりの後")) act.run();
                            p.update("m");
                            p.update("mn");
                            if (when.equals("間")) act.run();
                            if (when.equals("beforeinput") || when.equals("input")) p.once(when, act);
                            end.accept(p);
                            p.frame();
                            String done = Page.text(p.a);
                            if (when.equals("終わりの後")) act.run();
                            over[0] = !when.equals("取り消しの後"); // 変換の間に来なかったイベントの仕掛けは、もう動かさない
                            String rest = others(p);
                            p.key("z", KeyMods.CONTROL);
                            boolean kept = last.startsWith("取り消し") || last.startsWith("空"), clean = when.equals("無し");
                            if (clean) wrong.same(name + " の取り消し", kept ? "abcdef" : "abecdef", Page.text(p.a));
                            if (clean && !kept) {
                                p.key("y", KeyMods.CONTROL);
                                wrong.same(name + " のやり直し", done, Page.text(p.a));
                                p.key("z", KeyMods.CONTROL);
                            }
                            if (when.equals("取り消しの後")) {
                                act.run();
                                rest = others(p);
                            }
                            for (int i = 0; i < 3; i++) {
                                p.key("z", KeyMods.CONTROL);
                                same(wrong, name + " の取り消し " + i, rest, others(p));
                            }
                            for (int i = 0; i < 4; i++) {
                                p.key("y", KeyMods.CONTROL);
                                same(wrong, name + " のやり直し " + i, rest, others(p));
                            }
                        }
                    });
                }
            }
        }
        wrong.done();
    }

    /** 変換の前に打った {@code e}（利用者の文字）だけは、取り消しとやり直しで出入りしてよい。 */
    private static void same(Wrong wrong, String name, String want, String got) {
        wrong.same(name, want.replace("e", ""), got.replace("e", ""));
    }

    // ---- 途中のほかの編集 ----

    /** 変換の途中に利用者のほかの編集が入っても、変換の終わりが消すのは変換の文字だけで、確定した文字は 1 度だけ入る。 */
    @Test
    void anotherEditInTheMiddleIsKept() {
        Map<String, Consumer<Page>> edits = new LinkedHashMap<>();
        edits.put("文字", p -> p.type("QQ"));
        edits.put("貼り付け", p -> p.key("v", KeyMods.CONTROL));
        edits.put("Backspace", p -> press(p, "Backspace"));
        edits.put("Delete", p -> press(p, "Delete"));
        edits.put("Enter", p -> press(p, "Enter"));
        edits.put("左", p -> press(p, "ArrowLeft"));
        edits.put("右", p -> press(p, "ArrowRight"));
        edits.put("Home と貼り付け", p -> {
            press(p, "Home");
            p.key("v", KeyMods.CONTROL);
        });
        edits.put("End と貼り付け", p -> {
            press(p, "End");
            p.key("v", KeyMods.CONTROL);
        });
        edits.put("Home と Delete", p -> {
            press(p, "Home");
            press(p, "Delete");
        });
        edits.put("取り消し", p -> p.key("z", KeyMods.CONTROL));
        edits.put("取り消しとやり直し", p -> {
            p.key("z", KeyMods.CONTROL);
            p.key("y", KeyMods.CONTROL);
        });
        Wrong wrong = new Wrong();
        for (String target : TARGETS) {
            for (int to : new int[] {2, 4}) {
                for (int cursor : new int[] {0, 2}) {
                    edits.forEach((edit, run) -> LAST.forEach((last, end) -> {
                        String name = target + " / " + to + " / " + cursor + " / " + edit + " / " + last;
                        try (Page p = new Page(target, FIELD)) {
                            Clipboard clipboard = Clipboard.inMemory();
                            clipboard.set("Q");
                            p.view.input().setClipboard(clipboard);
                            p.range(p.a, 2, to);
                            p.start();
                            p.view.input().dispatch(HostInput.compositionUpdate("mn", cursor));
                            run.accept(p);
                            p.frame();
                            String rest = others(p);
                            end.accept(p);
                            p.frame();
                            // 欄の始めの選択は、確定するまで値に残っている
                            boolean replaced = !target.equals(HOST) && to == 4 && others(p).equals(rest.replaceFirst("cd|c$|d", ""));
                            wrong.same(name + " の残り", replaced ? others(p) : rest, others(p));
                            // 編集の根では、未確定の文字も履歴の操作: 取り消せば無くなり、やり直せばただの文字として戻る（Chrome と同じ）
                            boolean undone = target.equals(HOST) && edit.startsWith("取り消し"), again = undone && !edit.equals("取り消し");
                            boolean gone = last.startsWith("取り消し") || last.startsWith("空") || last.equals("離れる") && undone && !again;
                            wrong.same(name + " の確定の数", gone ? 0 : 1, own(p, last.equals("離れる") ? "[mn]+" : "MN") > 0 ? 1 : 0);
                            wrong.same(name + " の終わりの数", 1L, p.count("compositionend@a"));
                            if (!last.equals("離れる")) wrong.same(name + " の残った未確定", again ? 1 : 0, own(p, "[mn]+"));
                        }
                    }));
                }
            }
        }
        wrong.done();
    }

    /** 変換の途中に文字を引いて落としても同じ。未確定の文字ごと引いて動かせば、それはもうただの文字。 */
    @Test
    void aDragInTheMiddleIsKept() {
        Wrong wrong = new Wrong();
        for (String target : EditPage.TARGETS) {
            boolean host = !target.equals("line") && !target.equals("area");
            for (String last : List.of("MN", "", "離れる")) {
                String s = last.equals("離れる") ? "mn" : last, name = target + " / " + last + " / ";
                drag(wrong, name + "cd を先頭へ", target, 2, 4, 1, 0, last, "cda" + s + "b");
                drag(wrong, name + "cd の写しを先頭へ", target, 2, 4, 1, KeyMods.CONTROL, last, "cda" + s + "bcd");
                if (host) drag(wrong, name + "未確定の文字を含めて末尾へ", target, 0, 2, 180, 0, last, "cdamnb" + (last.equals("MN") ? "MN" : ""));
            }
        }
        wrong.done();
    }

    /** {@code abcd} の {@code a} の後ろで変換を始め、元の文字の {@code from}〜{@code to} を {@code x} の所へ引く。 */
    private static void drag(Wrong wrong, String name, String target, int from, int to, double x, int mods, String last, String want) {
        try (EditPage p = new EditPage()) {
            p.select(target, 1, 1);
            p.view.input().dispatch(HostInput.compositionStart());
            p.view.input().dispatch(HostInput.compositionUpdate("mn", 2));
            p.view.frame(16, true);
            int shown = target.equals("line") || target.equals("area") ? 0 : 2; // 編集の根では、未確定の文字も文書の中
            p.range(target, from == 0 ? 0 : from + shown, to + shown);
            p.view.frame(32, true);
            p.drag(target, target, x, mods, () -> { });
            if (last.equals("離れる")) p.element(target.equals("other") ? "host" : "other").focus();
            p.view.input().dispatch(HostInput.compositionEnd(last.equals("離れる") ? "" : last));
            wrong.same(name, want, p.text(target));
        }
    }

    // ---- 編集できなくなる ----

    /** 途中で編集できなくなった対象へは、確定も入らない。頁の文字は残り、終わりは 1 度だけ知らされ、編集できるように戻せば、次の変換は始めから行える。 */
    @Test
    void aTargetThatStopsBeingEditableIsLeftAlone() {
        Wrong wrong = new Wrong();
        for (String target : TARGETS) {
            List<String> names = target.equals(HOST) ? List.of("contenteditable=false", "inert", "hidden") : List.of("readonly", "disabled", "inert", "hidden");
            for (String how : names) {
                for (String when : List.of("始まりの受け手", "始まりの後", "compositionupdate", "beforeinput", "間", "間とフレーム", "compositionend")) {
                    LAST.forEach((last, end) -> {
                        String name = target + " / " + how + " / " + when + " / " + last;
                        try (Page p = new Page(target, FIELD)) {
                            String attribute = how.replaceFirst("=.*", ""), before = p.a.getAttribute(attribute);
                            boolean[] over = {false};
                            Runnable act = () -> {
                                if (!over[0]) p.a.setAttribute(attribute, how.contains("=") ? "false" : "");
                            };
                            if (when.equals("始まりの受け手")) p.once("compositionstart", act);
                            p.start();
                            if (when.equals("始まりの後")) act.run();
                            if (when.equals("compositionupdate") || when.equals("beforeinput")) p.once(when, act);
                            p.update("mn");
                            if (when.startsWith("間")) act.run();
                            if (when.equals("間とフレーム")) p.frame();
                            String then = Page.text(p.a);
                            boolean stopped = !when.equals("compositionend") && p.a.hasAttribute(attribute) && !how.equals("hidden") && !how.equals("inert")
                                    && !(when.equals("beforeinput") && p.count("beforeinput") == 0);
                            if (when.equals("compositionend")) p.once(when, act);
                            end.accept(p);
                            p.frame();
                            over[0] = true;
                            wrong.same(name + " の元の文字", "abcdef", others(p));
                            if (stopped) wrong.same(name, then, Page.text(p.a));
                            wrong.same(name + " のよそ", "DRAFT", Page.text(p.b).replace("M", ""));
                            if (before == null) p.a.removeAttribute(attribute);
                            else p.a.setAttribute(attribute, before);
                            p.frame();
                            p.end("");
                            p.b.focus();
                            wrong.same(name + " の終わりの数", 1L, p.count("compositionend@a"));
                            p.a.focus();
                            String now = Page.text(p.a);
                            p.start();
                            p.update("ni");
                            p.end("Z");
                            wrong.same(name + " の次の変換", now.length() + 1, Page.text(p.a).length());
                        }
                    });
                }
            }
        }
        wrong.done();
    }

    // ---- 段落と組み直し ----

    /** 真ん中の段落で変換を始める。 */
    private static void compose(Page p) {
        p.a.setInnerHTML("<p>xy</p><p>abcdef</p><p>zw</p>");
        p.frame();
        Text t = (Text) p.a.getChildren().item(1).getFirstChild();
        p.document().getSelection().setBaseAndExtent(t, 2, t, 2);
        p.start();
        p.update("mn");
    }

    /** 段落に分かれた編集の根: ほかの段落の書き替えも、強調を付けた組み直しも、変換を続けられる。変換の段落ごと別の文字に替われば、残りに触れない。 */
    @Test
    void theCompositionLivesInItsParagraph() {
        Map<String, Consumer<Page>> changes = new LinkedHashMap<>();
        changes.put("前の段落を替える", p -> ((HTMLElement) p.a.getChildren().item(0)).setTextContent("PPmnP"));
        changes.put("後ろの段落を替える", p -> ((HTMLElement) p.a.getChildren().item(2)).setTextContent("mn"));
        changes.put("前の段落を外す", p -> p.a.removeChild(p.a.getFirstChild()));
        changes.put("前へ段落を足す", p -> {
            Element added = p.document().createElement("p");
            added.setTextContent("abmncdef");
            p.a.insertBefore(added, p.a.getFirstChild());
        });
        changes.put("段落を動かす", p -> p.a.appendChild(p.a.getChildren().item(1)));
        changes.put("段落を分ける", p -> {
            Element added = p.document().createElement("p");
            Text t = (Text) p.a.getChildren().item(1).getFirstChild();
            added.appendChild(t.splitText(4));
            p.a.insertBefore(added, p.a.getChildren().item(2));
        });
        changes.put("強調を付けて組み直す", p -> {
            HTMLElement e = (HTMLElement) p.a.getChildren().item(1);
            e.setInnerHTML(e.getInnerHTML().replace("mn", "<u>mn</u>"));
        });
        changes.put("全体を同じ中身に組み直す", p -> p.a.setInnerHTML(p.a.getInnerHTML()));
        Wrong wrong = new Wrong();
        changes.forEach((how, change) -> LAST.forEach((last, end) -> {
            String name = how + " / " + last;
            try (Page p = new Page(HOST, FIELD)) {
                compose(p);
                change.accept(p);
                String want = p.a.getInnerHTML();
                p.frame();
                end.accept(p);
                p.frame();
                String s = last.equals("確定") ? "MN" : last.equals("離れる") ? "mn" : "";
                String text = want.replaceAll("</?u>", "").replaceAll("</?p>", "|");
                int at = text.indexOf("abmn", how.equals("前へ段落を足す") ? 12 : 0) + 2;
                wrong.same(name, text.substring(0, at) + s + text.substring(at + 2), p.a.getInnerHTML().replaceAll("</?u>", "").replaceAll("</?p>", "|"));
            }
        }));
        try (Page p = new Page(HOST, FIELD)) {
            compose(p);
            ((HTMLElement) p.a.getChildren().item(1)).setTextContent("PmnP");
            p.end("");
            wrong.same("段落ごと替えた後の取り消し", "<p>xy</p><p>PmnP</p><p>zw</p>", p.a.getInnerHTML());
        }
        wrong.done();
    }
}
