package io.github.bulixengine.whole_page.user_input;

import static io.github.bulixengine.whole_page.user_input.EditPage.TARGETS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.dom.CharacterData;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.event.EventListener;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.form.HTMLTextAreaElement;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.transfer.DragEvent;
import io.github.bulixengine.api.transfer.InputEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * 引いた文字（{@code DragTextEdit}。BX-381）: 引いている間と落とす途中に、打つ・選び直す・スクリプトが中身を変える・組み直す・編集を禁じる・外すが割り込んでも、消えるのは
 * 運んだ文字だけ。Chrome との比較は {@link ContentEditableDragsTest}。
 */
class DraggedTextTest {
    /**
     * 引いている間に打った文字とキーは入らず、いつもの移動になる（外からの監査 3 の 1。前は、始めに覚えた範囲を消すので、打った文字の後ろの文字まで消えるか、
     * 例外になった）。
     */
    @Test
    void typingDuringADragChangesNothing() {
        for (String from : TARGETS) {
            for (String to : TARGETS) {
                for (boolean all : new boolean[] {false, true}) {
                    try (EditPage p = new EditPage()) {
                        String name = from + " → " + to + (all ? " Ctrl+A" : "");
                        p.select(from, 0, 2);
                        p.drag(from, to, 180, 0, () -> {
                            if (all) p.key("a", KeyMods.CONTROL);
                            p.type("Q");
                            p.key("Backspace", 0);
                        });
                        assertEquals(from.equals(to) ? "cdab" : "abcdab", p.text(to), name);
                        if (!from.equals(to)) assertEquals("cd", p.text(from), name);
                        p.key("z", KeyMods.CONTROL);
                        assertEquals("abcd abcd", p.text(from) + " " + p.text(to), name + ": 取り消し");
                    }
                }
            }
        }
    }

    /**
     * 途中で頁が選び直したら、消えるのは引いた物だけ（BX-390。前は文字が同じかだけを見て、同じ文字の別の所を消した）: 別の所の同じ文字は、選んでいても残って
     * 写しになる。同じ所を選び直しただけなら、いつもの移動。
     */
    @Test
    void sameTextElsewhereIsNotTheCarriedText() {
        for (String from : TARGETS) {
            for (String to : TARGETS) {
                if (from.equals(to)) continue;
                for (String moment : new String[] {"during", "dragenter", "dragover", "drop", "beforeinput:deleteByDrag", "beforeinput:insertFromDrop"}) {
                    for (boolean elsewhere : new boolean[] {true, false}) {
                        String name = from + " → " + to + " " + moment + (elsewhere ? " 別の所" : " 同じ所");
                        try (EditPage p = new EditPage(Arrays.stream(TARGETS).map(t -> t.equals(from) ? "abcdab" : "wxyz").toArray(String[]::new))) {
                            Runnable again = () -> p.select(from, elsewhere ? 4 : 0, elsewhere ? 6 : 2);
                            List<String> ended = new ArrayList<>();
                            p.document.addEventListener("dragend", e -> ended.add(((DragEvent) e).getDataTransfer().getDropEffect()));
                            if (moment.contains(":")) p.when(moment, again);
                            else p.document.addEventListener(moment, e -> again.run());
                            p.select(from, 0, 2);
                            p.drag(from, to, 180, 0, moment.equals("during") ? again : () -> { });
                            // 欄の中の選択はフォーカスを移さないが、編集の根の選択は移す。どちらでも、消えるのは引いた物だけ
                            assertEquals(elsewhere ? "abcdab" : "cdab", p.text(from), name);
                            assertEquals("wxyzab", p.text(to), name);
                            assertEquals(List.of(elsewhere ? "copy" : "move"), ended, name);
                        }
                    }
                }
            }
        }
    }

    /** 選んだ範囲の中の欄へ、引いている間に書いた値は消えない（BX-390）: 文字は同じでも、取った物のままではない。 */
    @Test
    void aDraftWrittenInsideTheSelectionSurvives() {
        for (String write : new String[] {"なし", "値", "欄を替える"}) {
            for (boolean cut : new boolean[] {false, true}) {
                try (EditPage p = new EditPage("abcd", "wxyz", "wxyz", "wxyz", "wxyz")) {
                    HTMLElement host = p.element("host");
                    host.setInnerHTML("ab<input id=draft style='width:20px'>cd");
                    p.view.frame(16, true);
                    HTMLInputElement draft = (HTMLInputElement) p.document.getElementById("draft");
                    Runnable all = () -> p.document.getSelection().setBaseAndExtent(host.getFirstChild(), 0, host.getLastChild(), 2);
                    p.when("beforeinput:" + (cut ? "deleteByCut" : "deleteByDrag"), () -> {
                        if (write.equals("値")) draft.setValue("draft");
                        if (write.equals("欄を替える")) {
                            Element other = draft.cloneNode(true) instanceof Element e ? e : null;
                            draft.replaceWith(other);
                            ((HTMLInputElement) other).setValue("draft");
                        }
                        all.run();
                    });
                    host.focus();
                    all.run();
                    if (cut) p.key("x", KeyMods.CONTROL);
                    else p.drag("host", "line", 180, 0, () -> { });
                    HTMLInputElement left = (HTMLInputElement) host.querySelector("input");
                    if (write.equals("なし")) assertEquals("", p.text("host"), "取った物のままなら消える");
                    else assertEquals("draft abcd", (left == null ? "(消えた)" : left.getValue()) + " " + p.text("host"), write + (cut ? " 切り取り" : " ドラッグ"));
                }
            }
        }
    }

    /** 切り取りも同じ: {@code beforeinput} で別の所の同じ文字を選び直したら、写すだけで何も消さない（BX-390）。 */
    @Test
    void cutRemovesOnlyWhatItCopied() {
        for (String at : TARGETS) {
            for (boolean elsewhere : new boolean[] {true, false}) {
                try (EditPage p = new EditPage("abcdab", "abcdab", "abcdab", "abcdab", "abcdab")) {
                    p.select(at, 0, 2);
                    p.when("beforeinput:deleteByCut", () -> p.select(at, elsewhere ? 4 : 0, elsewhere ? 6 : 2));
                    p.key("x", KeyMods.CONTROL);
                    assertEquals(elsewhere ? "abcdab" : "cdab", p.text(at), at + (elsewhere ? " 別の所" : " 同じ所"));
                }
            }
        }
    }

    /** 割り込む所。{@code during} は、引いている間（イベントの外）。 */
    private static final String[] MOMENTS = {"during", "dragover", "dragleave", "drop", "beforeinput:deleteByDrag", "input:deleteByDrag", "blur", "change", "focus",
            "beforeinput:insertFromDrop", "input:insertFromDrop"};
    /** 割り込むこと。どれも、自分では文字を消さない。 */
    private static final String[] ACTIONS = {"select", "select", "collapse", "put", "put", "readonly", "disabled", "remove", "free", "focus", "blur", "wrap", "rerender", "rerender",
            "prefix", "keys", "prevent", "Escape"};
    /** 中身（どの文字も 1 つの対象にしか無い）。 */
    private static final String[] TEXTS = {"abcd", "eghk", "mnop", "qsuv", "wxyz"};

    /**
     * 乱数の 1〜3 個の割り込みの下で落としても、文字は消えない: 全ての対象の文字を合わせると、前と同じ（移動か、何もしない）か、運んだ文字が 1 度増える（写し）。
     * {@code dragend} は、そのどれだったかを伝える。取り消しは全部を戻すか、何もしない。
     */
    @Test
    void nothingButTheCarriedTextEverDisappears() {
        int[] seen = new int[3];
        for (int seed = 0; seed < 1200; seed++) {
            List<String> story = new ArrayList<>(List.of("seed " + seed));
            try {
                seen[interfere(new Random(seed), story)]++;
            } catch (RuntimeException | AssertionError e) {
                throw new AssertionError(String.join("\n  ", story) + "\n" + e, e);
            }
        }
        assertTrue(Arrays.stream(seen).min().orElseThrow() > 100, "何もしない・移動・写しのどれかが少ない: " + Arrays.toString(seen));
    }

    /** 場面 1 つ。何も変わらなければ 0、移動なら 1、写しなら 2。 */
    private static int interfere(Random random, List<String> story) {
        try (EditPage p = new EditPage(TEXTS)) {
            Scene s = new Scene(p, random, story);
            String from = TARGETS[random.nextInt(5)], to = TARGETS[random.nextInt(5)];
            int start = random.nextInt(4), end = start + 1 + random.nextInt(4 - start), mods = random.nextInt(5) == 0 ? KeyMods.CONTROL : 0;
            double x = new double[] {2, 12, 24, 34, 180}[random.nextInt(5)];
            String carried = p.text(from).substring(start, end), before = letters(p);
            List<String> texts = texts(p);
            String[] told = {null};
            p.document.addEventListener("dragend", e -> told[0] = ((DragEvent) e).getDataTransfer().getDropEffect());
            story.add(from + " " + start + "-" + end + " → " + to + " x=" + x + " mods=" + mods);
            p.select(from, start, end);
            for (int i = 0, n = 1 + random.nextInt(3); i < n; i++) s.plan();
            p.drag(from, to, x, mods, s::during);
            p.view.frame(32, true);

            String after = letters(p);
            List<String> now = texts(p);
            story.add("後: " + now + " dragend=" + told[0]);
            boolean copied = after.length() > before.length(), same = now.equals(texts);
            assertEquals(copied ? sorted(before + carried) : before, after, "消えたか、余分に増えた文字がある");
            boolean back = same && from.equals(to) && "move".equals(told[0]); // 受け手が、元の所へ入れさせた
            if (told[0] != null && !s.prevented && !back) assertEquals(copied ? "copy" : same ? "none" : "move", told[0]);
            undo(p, texts, now);
            return copied ? 2 : same ? 0 : 1;
        }
    }

    /**
     * 取り消しは、全部の対象を落とす前へ戻すか、何もしない。戻ったなら、やり直しで落とした後になる。途中でスクリプトが中身を書き替えていても同じで、足した文字
     * （{@code 7}）も減らない（BX-387）。
     */
    private static void undo(EditPage p, List<String> before, List<String> after) {
        for (String t : TARGETS) {
            HTMLElement e = p.element(t);
            if (!e.isConnected() || (Scene.field(e) ? e.hasAttribute("readonly") || e.hasAttribute("disabled") : !e.isContentEditable())) continue;
            e.focus();
            long added = added(p);
            p.key("z", KeyMods.CONTROL);
            List<String> now = texts(p);
            assertTrue(now.equals(before) || now.equals(after), "半分だけ戻った: " + now);
            assertEquals(added, added(p), "取り消しで、スクリプトの足した文字が変わった");
            p.key("y", KeyMods.CONTROL);
            assertEquals(after, texts(p), "やり直し");
            assertEquals(added, added(p), "やり直しで、スクリプトの足した文字が変わった");
            return;
        }
    }

    /** 1 つの場面の割り込みと、その記録。 */
    private static final class Scene {
        private final EditPage p;
        private final Random random;
        private final List<String> story;
        private final List<String> during = new ArrayList<>();
        /** ドラッグの既定の動作を止めたか（伝える効果は頁の選んだもの）。 */
        boolean prevented;

        Scene(EditPage p, Random random, List<String> story) {
            this.p = p;
            this.random = random;
            this.story = story;
        }

        void plan() {
            String at = MOMENTS[random.nextInt(MOMENTS.length)], action = ACTIONS[random.nextInt(ACTIONS.length)];
            if (at.equals("during")) {
                during.add(action);
                return;
            }
            String type = at.split(":")[0], input = at.contains(":") ? at.substring(at.indexOf(':') + 1) : null;
            p.document.addEventListener(type, new EventListener() {
                @Override
                public void handleEvent(Event e) {
                    if (input != null && !input.equals(((InputEvent) e).getInputType())) return;
                    p.document.removeEventListener(type, this, true);
                    act(at, action, e);
                }
            }, true);
        }

        void during() {
            for (String action : during) act("during", action, null);
        }

        private void act(String at, String action, @Nullable Event event) {
            String id = TARGETS[random.nextInt(5)];
            HTMLElement e = p.element(id);
            int a = random.nextInt(3), b = random.nextInt(3);
            story.add(at + ": " + action + " " + id + " " + a + " " + b);
            switch (action) {
                case "select" -> select(id, a, b);
                case "collapse" -> select(id, a, a);
                case "put" -> put(e, a);
                case "readonly", "disabled", "remove" -> p.lock(id, action);
                case "free" -> p.free(id);
                case "focus" -> e.focus();
                case "blur" -> {
                    if (p.document.getActiveElement() instanceof HTMLElement active) active.blur();
                }
                case "wrap" -> wrap(e);
                case "rerender" -> p.rerender(id);
                case "prefix" -> put(e, 0);
                case "keys" -> {
                    if (event != null) return; // キーはイベントの外から来る
                    p.key("a", KeyMods.CONTROL);
                    p.type("Q");
                    p.key("Delete", 0);
                }
                case "prevent" -> {
                    if (event == null) return;
                    event.preventDefault();
                    prevented |= event instanceof DragEvent;
                }
                case "Escape" -> {
                    if (event == null) p.key("Escape", 0);
                }
                default -> throw new IllegalStateException(action);
            }
        }

        private void select(String id, int from, int to) {
            HTMLElement e = p.element(id);
            int length = p.text(id).length(), a = Math.min(from, length), b = Math.min(to, length);
            if (field(e)) p.range(id, Math.min(a, b), Math.max(a, b));
            else if (e.isConnected() && first(e) instanceof CharacterData t) p.document.getSelection().setBaseAndExtent(t, Math.min(a, t.getLength()), t, Math.min(b, t.getLength()));
        }

        private void put(HTMLElement e, int at) {
            switch (e) {
                case HTMLInputElement i -> i.setRangeText("7", Math.min(at, i.getValue().length()), Math.min(at, i.getValue().length()));
                case HTMLTextAreaElement t -> t.setRangeText("7", Math.min(at, t.getValue().length()), Math.min(at, t.getValue().length()));
                default -> {
                    if (first(e) instanceof CharacterData t) t.insertData(Math.min(at, t.getLength()), "7");
                }
            }
        }

        private void wrap(HTMLElement e) {
            if (field(e) || e.getFirstChild() == null) return;
            Element b = p.document.createElement("b");
            Node child = e.getFirstChild();
            e.insertBefore(b, child);
            b.appendChild(child);
        }

        private static boolean field(HTMLElement e) {
            return e instanceof HTMLInputElement || e instanceof HTMLTextAreaElement;
        }

        /** 最初の文字の節（無ければ null）。 */
        @Nullable
        private static Node first(Node n) {
            if (n instanceof CharacterData) return n;
            for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) if (first(c) != null) return first(c);
            return null;
        }
    }

    /** 対象ごとの中身（スクリプトの足した数字を除く）。 */
    private static List<String> texts(EditPage p) {
        return Arrays.stream(TARGETS).map(t -> p.text(t).replace("7", "")).toList();
    }

    /** スクリプトの足した数字の数。 */
    private static long added(EditPage p) {
        return Arrays.stream(TARGETS).flatMapToInt(t -> p.text(t).chars()).filter(c -> c == '7').count();
    }

    private static String letters(EditPage p) {
        return sorted(String.join("", texts(p)));
    }

    private static String sorted(String s) {
        char[] c = s.toCharArray();
        Arrays.sort(c);
        return new String(c);
    }
}
