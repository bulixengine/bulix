package io.github.bulixengine.whole_page.text_composition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.CharacterData;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.event.CompositionEvent;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.event.EventListener;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.form.HTMLTextAreaElement;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.EditState;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.selection.Range;
import io.github.bulixengine.api.selection.Selection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * IME の変換の途中に頁が割り込んでも、変換は始めた文書の始めた対象の、自分の文字だけを変える（BX-392。不具合 21・22）。入力は公開の {@link HostInput} だけを使う。OS の IME が
 * 同じ順で知らせを送るかは、ここでは見ない。
 */
class InterruptedCompositionTest {
    static final String[] TARGETS = {"<input id=%s value=%s>", "<textarea id=%s>%s</textarea>", "<div id=%s contenteditable>%s</div>"};
    static final String FIELD = TARGETS[0], HOST = TARGETS[2];
    private static final String NEXT = "<!DOCTYPE html><body><input id=b value=DRAFT autofocus>";

    /** 変換する対象 {@code a}（中身は {@code abcdef}。キャレットは 2 文字目の後）と、別の対象 {@code b}（{@code DRAFT}）の頁 1 枚。 */
    static final class Page implements AutoCloseable {
        final List<String> errors = new ArrayList<>(), log = new ArrayList<>();
        final View view;
        final HTMLElement a;
        HTMLElement b;
        private double time;

        Page(String a, String b) {
            view = BulixEngine.html("<!DOCTYPE html><style>*{margin:0;font:16px sans-serif}</style><body>" + a.formatted("a", "abcdef") + b.formatted("b", "DRAFT"))
                    .size(400, 300).manualTime().onError(r -> errors.add(r.toString())).build();
            frame();
            this.a = byId("a");
            this.b = byId("b");
            watch();
            select(this.a, 2, 2);
        }

        Document document() { return view.window().getDocument(); }

        HTMLElement byId(String id) { return (HTMLElement) document().getElementById(id); }

        /** 今の文書の編集のイベントを {@link #log} へ（変換のイベントは中身も）。 */
        void watch() {
            for (String type : List.of("compositionstart", "compositionupdate", "compositionend", "beforeinput", "input")) {
                document().addEventListener(type, e -> log.add(type + "@" + ((HTMLElement) e.getTarget()).getId() + (e instanceof CompositionEvent c ? "(" + c.getData() + ")" : "")));
            }
        }

        void frame() { view.frame(time += 16, true); }

        void start() { view.input().dispatch(HostInput.compositionStart()); }

        void update(String s) { view.input().dispatch(HostInput.compositionUpdate(s, s.length())); }

        void end(String s) { view.input().dispatch(HostInput.compositionEnd(s)); }

        void type(String s) { view.input().dispatch(HostInput.text(s)); }

        void key(String key, int mods) {
            String code = "Key" + key.toUpperCase(Locale.ROOT);
            view.input().dispatch(HostInput.keyDown(key, code, mods));
            view.input().dispatch(HostInput.keyUp(key, code, mods));
        }

        void select(HTMLElement e, int from, int to) {
            e.focus();
            range(e, from, to);
        }

        void range(HTMLElement e, int from, int to) {
            switch (e) {
                case HTMLInputElement i -> i.setSelectionRange(from, to);
                case HTMLTextAreaElement t -> t.setSelectionRange(from, to);
                default -> document().getSelection().setBaseAndExtent(e.getFirstChild(), from, e.getFirstChild(), to);
            }
        }

        /** 頁が編集の根 {@code a} の中身を書き、{@code from}〜{@code to} を選ぶ。 */
        void write(String text, int from, int to) {
            a.setTextContent(text);
            range(a, from, to);
        }

        static String text(HTMLElement e) {
            return switch (e) {
                case HTMLInputElement i -> i.getValue();
                case HTMLTextAreaElement t -> t.getValue();
                default -> e.getTextContent().replace('\u00A0', ' ');
            };
        }

        /** {@code a} の中の選択（文字の数）。 */
        String selected() {
            Selection s = document().getSelection();
            Range r = document().createRange();
            r.setStart(a, 0);
            r.setEnd(s.getAnchorNode(), s.getAnchorOffset());
            int from = r.toString().length();
            r.setEnd(s.getFocusNode(), s.getFocusOffset());
            return from + "-" + r.toString().length();
        }

        CharacterData chars() { return (CharacterData) a.getFirstChild(); }

        /** {@code a} に届く次の {@code type} のイベントで、1 度だけ行う。 */
        void once(String type, Runnable act) {
            a.addEventListener(type, new EventListener() {
                @Override
                public void handleEvent(Event e) {
                    a.removeEventListener(type, this);
                    act.run();
                }
            });
        }

        long count(String event) { return log.stream().filter(s -> s.startsWith(event)).count(); }

        boolean composing() { return view.input().edit().map(EditState::composing).orElse(false); }

        @Override
        public void close() {
            view.close();
            assertEquals(List.of(), errors);
        }
    }

    private static Page host() { return new Page(HOST, FIELD); }

    /** 全ての組を見て、破れた約束をまとめて落とす。 */
    static final class Wrong {
        private final StringBuilder all = new StringBuilder();
        private int count, wrong;

        void same(String name, Object want, Object got) {
            count++;
            if (want.equals(got)) return;
            if (wrong++ < 40) all.append("\n").append(name).append(": ").append(want).append(" のはずが ").append(got);
        }

        void done() { assertEquals("", all.toString(), wrong + " / " + count); }
    }

    // ---- 不具合 21: 頁が書き替えた後の取り消し ----

    /** 頁の書き替え（変換を続けられなくする）。 */
    private static final Map<String, Consumer<Page>> REWRITES = new LinkedHashMap<>();

    static {
        REWRITES.put("全部を選ぶ", p -> p.write("DRAFT", 0, 5));
        REWRITES.put("一部を選ぶ", p -> p.write("NEW DRAFT", 4, 9));
        REWRITES.put("選ばない", p -> p.write("DRAFT", 5, 5));
        REWRITES.put("同じ位置に同じ文字", p -> p.write("XYkaDRAFT", 9, 9));
        REWRITES.put("同じ位置の同じ文字を選ぶ", p -> p.write("XYkaDRAFT", 2, 4));
        REWRITES.put("同じ節の文字を替えて選ぶ", p -> {
            p.chars().setData("XYkaDRAFT");
            p.range(p.a, 0, 9);
        });
        REWRITES.put("前の節が同じ文字で終わる", p -> {
            p.a.setInnerHTML("<b>XYka</b>DRAFT");
            p.document().getSelection().setBaseAndExtent(p.a.getLastChild(), 0, p.a.getLastChild(), 5);
        });
        REWRITES.put("前に同じ文字の節を足して、変換の節を替える", p -> {
            Node b = p.document().createElement("b");
            b.setTextContent("ka");
            p.a.insertBefore(b, p.a.getFirstChild());
            ((CharacterData) p.a.getLastChild()).setData("DRAFT");
            p.document().getSelection().setBaseAndExtent(p.a.getLastChild(), 0, p.a.getLastChild(), 5);
        });
        REWRITES.put("変換の中へ書く", p -> p.chars().insertData(3, "Q"));
        REWRITES.put("変換の文字を替える", p -> {
            p.chars().replaceData(2, 2, "QQ");
            p.range(p.a, 2, 4);
        });
        REWRITES.put("空にする", p -> p.a.setTextContent(""));
    }

    /** 取り消しは、頁が書いた文章にも選択にも触れない（空の更新が先に来ても、間にフレームを挟んでも、受け手が途中で替えても）。 */
    @Test
    void aCancelNeverTouchesWhatThePageWrote() {
        Wrong wrong = new Wrong();
        REWRITES.forEach((how, rewrite) -> {
            for (String when : new String[] {"間", "間とフレーム", "空の更新の前", "compositionupdate", "beforeinput"}) {
                String name = how + " / " + when;
                try (Page p = host()) {
                    p.start();
                    p.update("ka");
                    String[] want = new String[2];
                    Runnable act = () -> {
                        rewrite.accept(p);
                        want[0] = Page.text(p.a);
                        want[1] = want[0].isEmpty() ? "" : p.selected();
                    };
                    if (when.endsWith("update") || when.endsWith("input")) p.once(when, act);
                    else act.run();
                    if (when.equals("間とフレーム")) p.frame();
                    if (when.equals("空の更新の前")) p.update("");
                    p.end("");
                    p.frame();
                    wrong.same(name, want[0], Page.text(p.a));
                    if (!want[1].isEmpty() && want[0].equals(Page.text(p.a))) wrong.same(name + " の選択", want[1], p.selected());
                    wrong.same(name + " の終わり", 1L, p.count("compositionend@a()"));
                    wrong.same(name + " の変換中", false, p.composing());
                    p.key("z", KeyMods.CONTROL);
                    p.frame();
                    wrong.same(name + " の後の Ctrl+Z", want[0], Page.text(p.a));
                }
            }
        });
        wrong.done();
    }

    /** 変換の文字がそのまま残っていれば、頁がほかの所を替えても、取り消しと確定は変換の文字だけを替える。 */
    @Test
    void theCompositionFollowsItsOwnCharacters() {
        Map<String, Consumer<Page>> moves = new LinkedHashMap<>();
        moves.put("先頭へ足す", p -> p.chars().insertData(0, "Z"));
        moves.put("変換のすぐ前へ足す", p -> p.chars().insertData(2, "Z"));
        moves.put("変換のすぐ後ろへ足す", p -> p.chars().insertData(4, "Z"));
        moves.put("末尾へ足す", p -> p.chars().appendData("Z"));
        moves.put("前の文字を消す", p -> p.chars().deleteData(0, 1));
        moves.put("前へ段落を足す", p -> {
            Node div = p.document().createElement("div");
            div.setTextContent("Zka");
            p.a.insertBefore(div, p.a.getFirstChild());
        });
        moves.put("選び直す", p -> p.document().getSelection().setBaseAndExtent(p.a.getLastChild(), 4, p.a.getLastChild(), 8));
        moves.put("キャレットを移す", p -> p.document().getSelection().collapse(p.a.getLastChild(), 0));
        Wrong wrong = new Wrong();
        moves.forEach((how, move) -> {
            for (String when : new String[] {"間", "間とフレーム", "beforeinput"}) {
                for (String last : new String[] {"", "KA"}) {
                    String name = how + " / " + when + " / " + last;
                    try (Page p = host()) {
                        p.start();
                        p.update("ka");
                        String[] want = {null};
                        Runnable act = () -> {
                            move.accept(p);
                            String now = Page.text(p.a);
                            int at = now.lastIndexOf("ka");
                            want[0] = now.substring(0, at) + last + now.substring(at + 2);
                        };
                        if (when.equals("beforeinput")) p.once(when, act);
                        else act.run();
                        if (when.equals("間とフレーム")) p.frame();
                        p.end(last);
                        p.frame();
                        wrong.same(name, want[0], Page.text(p.a));
                        wrong.same(name + " の終わり", 1L, p.count("compositionend@a(" + last + ")"));
                    }
                }
            }
        });
        wrong.done();
    }

    /** 編集の根の始めで変換している間に、頁が始めへ足しても付いて動く。 */
    @Test
    void aCompositionAtTheVeryStartFollowsAPrefix() {
        for (String last : new String[] {"", "KA"}) {
            try (Page p = host()) {
                p.range(p.a, 0, 0);
                p.start();
                p.update("ka");
                p.chars().insertData(0, "Z");
                p.end(last);
                assertEquals("Z" + last + "abcdef", Page.text(p.a));
            }
        }
    }

    /** 頁が同じ中身を新しい節に組み直しただけなら、変換は続く（選択を置き直しても、置き直さなくても）。 */
    @Test
    void aRerenderOfTheSameContentKeepsTheComposition() {
        for (boolean reselect : new boolean[] {true, false}) {
            for (boolean inside : new boolean[] {true, false}) {
                for (String last : new String[] {"", "KA"}) {
                    try (Page p = host()) {
                        String name = reselect + " " + inside + " " + last;
                        Runnable rerender = () -> {
                            p.a.setInnerHTML(p.a.getInnerHTML());
                            if (reselect) p.document().getSelection().collapse(p.a.getFirstChild(), p.a.getTextContent().indexOf('c'));
                        };
                        p.start();
                        p.update("k");
                        rerender.run();
                        p.update("ka");
                        assertEquals("abkacdef", Page.text(p.a), name);
                        if (inside) p.once("beforeinput", rerender);
                        else rerender.run();
                        p.frame();
                        p.end(last);
                        p.frame();
                        assertEquals("ab" + last + "cdef", Page.text(p.a), name);
                        p.type("x");
                        assertEquals("ab" + last + "xcdef", Page.text(p.a), name + ": 次の文字は、変換の後ろへ");
                    }
                }
            }
        }
    }

    /** 頁が書き替えた後も打ち続けたら、今の選択から変換を始め直す（Chrome と同じ）。取り消せば、始め直した分だけが消える。 */
    @Test
    void typingOnAfterARewriteStartsAtTheNewCaret() {
        try (Page p = host()) {
            p.start();
            p.update("ka");
            p.write("DRAFT", 5, 5);
            p.update("kan");
            assertEquals("DRAFTkan", Page.text(p.a));
            assertTrue(p.composing());
            p.end("");
            assertEquals("DRAFT", Page.text(p.a));
        }
    }

    /** 割り込みの無い変換は 1 つの操作: 確定・取り消し・空にしてからの続き・選択の置き換えと、それぞれの取り消しとやり直し。 */
    @Test
    void anUndisturbedCompositionIsOneOperation() {
        for (String target : TARGETS) {
            for (int to : new int[] {2, 4}) {
                String kept = to == 2 ? "cdef" : "ef";
                try (Page p = new Page(target, FIELD)) {
                    p.range(p.a, 2, to);
                    p.start();
                    p.update("k");
                    p.update("ka");
                    p.end("KA");
                    p.frame();
                    assertEquals("abKA" + kept, Page.text(p.a), target);
                    assertEquals(1, p.count("compositionstart@a()"), target);
                    assertEquals(1, p.count("compositionend@a(KA)"), target);
                    p.key("z", KeyMods.CONTROL);
                    assertEquals("abcdef", Page.text(p.a), target);
                    p.key("y", KeyMods.CONTROL);
                    assertEquals("abKA" + kept, Page.text(p.a), target);
                }
            }
            try (Page p = new Page(target, FIELD)) {
                p.start();
                p.update("ka");
                p.update("");
                p.update("ni");
                p.end("");
                p.frame();
                assertEquals("abcdef", Page.text(p.a), target);
                p.key("z", KeyMods.CONTROL);
                assertEquals("abcdef", Page.text(p.a), target + ": 取り消した変換は履歴に残らない");
                p.type("x");
                assertEquals("abxcdef", Page.text(p.a), target);
            }
        }
    }

    /** 文字を 1 つも入れずに終えた変換は、選んでいた文字を消さない。 */
    @Test
    void aCompositionWithoutTextLeavesTheSelectionAlone() {
        for (String target : TARGETS) {
            try (Page p = new Page(target, FIELD)) {
                p.range(p.a, 1, 5);
                p.start();
                p.update("");
                p.end("");
                assertEquals("abcdef", Page.text(p.a), target);
                assertEquals(0, p.count("input@"), target + " " + p.log);
            }
        }
    }

    // ---- 不具合 22: 変換の行き先 ----

    /** 変換の途中の割り込み。どれも、この後 {@code b} へフォーカスを移して、その全部を選ぶ。 */
    private static final Map<String, Consumer<Page>> LEAVES = new LinkedHashMap<>();

    static {
        LEAVES.put("移す", p -> { });
        LEAVES.put("外す", p -> p.a.remove());
        LEAVES.put("外して戻す", p -> {
            p.a.remove();
            p.document().getBody().appendChild(p.a);
        });
        LEAVES.put("隠す", p -> p.a.setAttribute("style", "display:none"));
        LEAVES.put("書けなくする", p -> {
            p.a.setAttribute("readonly", "");
            p.a.setAttribute("contenteditable", "false");
        });
    }

    /** 変換の続き（更新・確定・取り消し）は、始めた対象でない所へ届かない: 対象の 3 種 × 3 種 × 割り込み × 割り込む時 × 続き。 */
    @Test
    void theRestOfACompositionNeverReachesAnotherTarget() {
        Wrong wrong = new Wrong();
        for (String from : TARGETS) {
            for (String to : TARGETS) {
                LEAVES.forEach((how, leave) -> {
                    for (String when : new String[] {"compositionstart", "compositionupdate", "beforeinput", "input", "間", "間とフレーム"}) {
                        if (!from.equals(HOST) && when.endsWith("input")) continue; // 欄の変換は、確定するまで値を変えない
                        for (List<String> rest : List.of(List.of("KA"), List.of(""), List.of("kan", "KA"), List.of("", ""))) {
                            rest(wrong, from + " → " + to + " / " + how + " / " + when + " / " + rest, from, to, leave, when, rest);
                        }
                    }
                });
            }
        }
        wrong.done();
    }

    private static void rest(Wrong wrong, String name, String from, String to, Consumer<Page> leave, String when, List<String> rest) {
        try (Page p = new Page(from, to)) {
            Runnable act = () -> {
                leave.accept(p);
                p.select(p.b, 0, 5);
            };
            if (!when.startsWith("間")) p.once(when, act);
            p.start();
            p.update("ka");
            if (when.startsWith("間")) act.run();
            if (when.equals("間とフレーム")) p.frame();
            String left = Page.text(p.a);
            for (String s : rest.subList(0, rest.size() - 1)) p.update(s);
            p.end(rest.getLast());
            p.frame();
            wrong.same(name, "DRAFT", Page.text(p.b));
            wrong.same(name + " の b のイベント", List.of(), p.log.stream().filter(s -> s.contains("@b")).toList());
            wrong.same(name + " の a", left, Page.text(p.a));
            wrong.same(name + " のフォーカス", "b", p.document().getActiveElement().getId());
            if (!Page.text(p.b).equals("DRAFT")) return;
            p.range(p.b, 5, 5);
            p.type("x");
            p.log.clear();
            p.start();
            p.update("ni");
            p.end("NI");
            wrong.same(name + " の次の文字と変換", "DRAFTxNI", Page.text(p.b));
            wrong.same(name + " の次の変換のイベント", 2L, p.count("compositionstart@b()") + p.count("compositionend@b(NI)"));
        }
    }

    /** フォーカスが離れるとき、変換は離れる側で終わる: 未確定の文字は残り、{@code compositionend} が {@code blur} の前に 1 度だけ届き、1 度の取り消しで戻る（Chrome と同じ）。 */
    @Test
    void leavingTheTargetConfirmsWhatWasComposed() {
        for (String from : TARGETS) {
            try (Page p = new Page(from, FIELD)) {
                for (String type : List.of("blur", "focus")) for (HTMLElement e : List.of(p.a, p.b)) e.addEventListener(type, ev -> p.log.add(type + "@" + e.getId()));
                p.start();
                p.update("ka");
                p.log.clear();
                p.b.focus();
                assertEquals("abkacdef", Page.text(p.a), from);
                assertEquals("compositionend@a(ka)", p.log.getFirst(), from);
                assertEquals(List.of("blur@a", "focus@b"), p.log.subList(p.log.size() - 2, p.log.size()), from);
                assertFalse(p.composing(), from);
                p.end("KA");
                assertEquals(1, p.count("compositionend"), from + " " + p.log);
                assertEquals("abkacdef", Page.text(p.a), from);
                p.a.focus();
                p.frame();
                assertFalse(p.composing(), from + ": 戻っても、前の変換は出ない");
                p.key("z", KeyMods.CONTROL);
                assertEquals("abcdef", Page.text(p.a), from);
            }
        }
    }

    /** 編集の根を隠してから離れても、残った文字を {@code compositionend} に載せる。 */
    @Test
    void leavingAHiddenHostTellsWhatIsLeft() {
        try (Page p = host()) {
            p.start();
            p.update("ka");
            p.a.setAttribute("style", "display:none");
            p.b.focus();
            assertEquals("abkacdef", Page.text(p.a));
            assertEquals(1, p.count("compositionend@a(ka)"), p.log.toString());
        }
    }

    /** 変換の始まりの受け手が対象を外しても、次の対象への始まりの無い確定は、その対象の種類の編集で入る。 */
    @Test
    void aRemovedTargetLeavesNoEditorBehind() {
        for (String from : TARGETS) {
            for (String to : TARGETS) {
                try (Page p = new Page(from, to)) {
                    p.once("compositionstart", p.a::remove);
                    p.start();
                    p.end("KA");
                    p.select(p.b, 5, 5);
                    p.end("NI");
                    assertEquals("DRAFTNI", Page.text(p.b), from + " → " + to);
                }
            }
        }
    }

    /** {@code compositionend} の受け手がフォーカスをよそへ移したら、そちらが勝つ。離れる要素を外しても、行き先へは移る。 */
    @Test
    void theHandlerOfTheEndMayMoveTheFocusAgain() {
        for (String from : TARGETS) {
            try (Page p = new Page(from, FIELD + "<input id=c value=OTHER>")) {
                p.once("compositionend", () -> p.byId("c").focus());
                p.start();
                p.update("ka");
                p.b.focus();
                assertEquals("c", p.document().getActiveElement().getId(), from);
                p.end("KA");
                assertEquals("DRAFT OTHER", Page.text(p.b) + " " + Page.text(p.byId("c")), from);
            }
            try (Page p = new Page(from, FIELD)) {
                p.once("compositionend", p.a::remove);
                p.start();
                p.update("ka");
                p.b.focus();
                assertEquals("b", p.document().getActiveElement().getId(), from);
                p.end("KA");
                assertEquals("DRAFT", Page.text(p.b), from);
            }
        }
    }

    /** 文書を替えたら、前の変換の続きはどちらの文書にも届かない。新しい文書で始めた変換と、ふつうの文字は入る。 */
    @Test
    void theRestOfACompositionNeverReachesTheNextDocument() {
        Wrong wrong = new Wrong();
        for (String from : TARGETS) {
            for (String when : new String[] {"compositionstart", "compositionupdate", "compositionend", "間"}) {
                for (List<String> rest : List.of(List.of("KA"), List.of(""), List.of("kan", "KA"), List.of("kan"))) {
                    for (boolean select : new boolean[] {true, false}) {
                        String name = from + " / " + when + " / " + rest + " / " + select;
                        try (Page p = new Page(from, FIELD)) {
                            if (!when.equals("間")) p.once(when, () -> p.view.load(NEXT));
                            p.start();
                            p.update("ka");
                            if (when.equals("間")) p.view.load(NEXT);
                            if (when.equals("compositionend")) p.end("KA");
                            p.frame();
                            p.b = p.byId("b");
                            wrong.same(name + " のフォーカス", "b", p.document().getActiveElement().getId());
                            p.log.clear();
                            p.watch();
                            if (select) p.range(p.b, 0, 5);
                            if (!when.equals("compositionend")) {
                                for (String s : rest) {
                                    if (s.equals("kan")) p.update(s);
                                    else p.end(s);
                                }
                            }
                            p.frame();
                            wrong.same(name, "DRAFT", Page.text(p.b));
                            wrong.same(name + " のイベント", List.of(), p.log);
                            if (!Page.text(p.b).equals("DRAFT")) continue;
                            p.range(p.b, 5, 5);
                            p.type("x");
                            p.start(); // 前の変換の終わりが来ないままでも、始まりからは新しい変換
                            p.update("ni");
                            p.end("NI");
                            wrong.same(name + " の次の文字と変換", "DRAFTxNI", Page.text(p.b));
                        }
                    }
                }
            }
        }
        wrong.done();
    }

    /** 始まりの無い確定は、未確定の文字を出さない IME が 1 度で入れる文字。割り込まれた変換の終わりの後なら、これまでどおり入る。 */
    @Test
    void aCommitWithoutAStartIsTyped() {
        for (String target : TARGETS) {
            try (Page p = new Page(target, FIELD)) {
                p.end("KA");
                assertEquals("abKAcdef", Page.text(p.a), target);
                p.start();
                p.update("ka");
                p.select(p.b, 5, 5);
                p.end("KA");
                assertEquals("DRAFT", Page.text(p.b), target);
                p.end("NI");
                assertEquals("DRAFTNI", Page.text(p.b), target);
            }
        }
    }

    /** 終わりの来ないまま次の変換が始まったら、前の変換はそこで終わる。 */
    @Test
    void aSecondStartEndsTheFirst() {
        for (String target : TARGETS) {
            try (Page p = new Page(target, FIELD)) {
                p.start();
                p.update("ka");
                p.start();
                p.update("ni");
                p.end("NI");
                assertEquals("abkaNIcdef", Page.text(p.a), target);
                assertEquals(List.of("compositionstart@a()", "compositionend@a(ka)", "compositionstart@a()", "compositionend@a(NI)"),
                        p.log.stream().filter(s -> s.startsWith("compositionstart") || s.startsWith("compositionend")).toList(), target);
            }
        }
    }

    /** 変換の間に欄の種類が変わっても、始めた時の編集で終える（途中の印を残さない）。 */
    @Test
    void aFieldThatChangesItsKindStillEnds() {
        try (Page p = new Page(FIELD, FIELD)) {
            p.start();
            p.update("ka");
            p.a.setAttribute("type", "checkbox");
            p.end("KA");
            p.a.setAttribute("type", "text");
            p.a.focus();
            p.frame();
            assertFalse(p.composing());
            assertEquals(1, p.count("compositionend@a"), p.log.toString());
        }
    }
}
