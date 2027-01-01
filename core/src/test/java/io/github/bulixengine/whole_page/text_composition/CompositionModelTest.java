package io.github.bulixengine.whole_page.text_composition;

import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.HOST;
import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.TARGETS;

import io.github.bulixengine.whole_page.text_composition.CompositionRig.Report;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * 変換の途中の頁の割り込みの組を全て、由来を実体で追う写し（{@link CompositionModel}）と 1 手ずつ照らす（BX-393）: 文字・選択・変換中か・イベントの順と中身。乱数の並びは
 * {@link CompositionWalkTest}。
 */
class CompositionModelTest {
    // ---- 組を全て ----

    /** 頁の変更（{@code s} は未確定の文字、{@code at} は変換を始めた位置）。 */
    @FunctionalInterface
    private interface Change {
        void run(CompositionRig r, String s, int at);
    }

    private static final Map<String, Change> CHANGES = new LinkedHashMap<>();

    static {
        CHANGES.put("何もしない", (r, s, at) -> { });
        CHANGES.put("全部を替えて選ぶ", (r, s, at) -> {
            r.set("DRAFT");
            r.select(0, 5);
        });
        CHANGES.put("全部を替える", (r, s, at) -> r.set("XY" + s + "DRAFT"));
        CHANGES.put("全部を替えて、同じ位置の同じ文字を選ぶ", (r, s, at) -> {
            r.set("XY" + s + "DRAFT");
            r.select(2, 2 + s.length());
        });
        CHANGES.put("空にする", (r, s, at) -> r.set(""));
        CHANGES.put("同じ中身を書く", (r, s, at) -> r.set(r.value()));
        CHANGES.put("同じ中身を書いて選び直す", (r, s, at) -> {
            int a = r.model.anchor, f = r.model.focus;
            r.set(r.value());
            r.select(a, f);
        });
        CHANGES.put("全部を選ぶ", (r, s, at) -> r.select(0, r.value().length()));
        CHANGES.put("後ろから全部を選ぶ", (r, s, at) -> r.select(r.value().length(), 0));
        CHANGES.put("前を選ぶ", (r, s, at) -> r.select(0, 1));
        CHANGES.put("後ろを選ぶ", (r, s, at) -> r.select(r.value().length() - 1, r.value().length()));
        CHANGES.put("キャレットを始めへ", (r, s, at) -> r.select(0, 0));
        CHANGES.put("キャレットを終わりへ", (r, s, at) -> r.select(r.value().length(), r.value().length()));
        CHANGES.put("始めに足す", (r, s, at) -> r.replace(0, 0, s));
        CHANGES.put("すぐ前に足す", (r, s, at) -> r.replace(at, at, s));
        CHANGES.put("中に足す", (r, s, at) -> r.replace(at + first(s), at + first(s), s));
        CHANGES.put("中に始めの字で終わる文字を足す", (r, s, at) -> r.replace(at + first(s), at + first(s), "DRAFT" + s.substring(0, first(s))));
        CHANGES.put("すぐ後ろに足す", (r, s, at) -> r.replace(at + s.length(), at + s.length(), s));
        CHANGES.put("終わりに足す", (r, s, at) -> r.replace(r.value().length(), r.value().length(), s));
        CHANGES.put("前の文字を消す", (r, s, at) -> r.replace(0, at, ""));
        CHANGES.put("後ろの文字を消す", (r, s, at) -> r.replace(r.value().length() - 1, r.value().length(), ""));
        CHANGES.put("変換の所を消す", (r, s, at) -> r.replace(at, at + s.length(), ""));
        CHANGES.put("変換の所を同じ文字に替える", (r, s, at) -> r.replace(at, at + s.length(), s));
        CHANGES.put("変換の所の始めだけ替える", (r, s, at) -> r.replace(at, at + first(s), "Q"));
        CHANGES.put("変換の所をまたいで替える", (r, s, at) -> r.replace(at - 1, at + s.length(), s));
        CHANGES.put("始めの字だけを同じ字に替える", (r, s, at) -> r.replace(at, at + first(s), r.value().substring(at, at + first(s))));
        CHANGES.put("節を割る", (r, s, at) -> {
            r.split(at + first(s));
            r.split(at);
            r.frame();
        });
        CHANGES.put("節を割って包む", (r, s, at) -> {
            r.split(at + s.length());
            r.split(at);
            r.wrap(at);
        });
        CHANGES.put("節を割って間に足す", (r, s, at) -> {
            r.split(at + first(s));
            r.replace(at + first(s), at + first(s), "Q");
        });
        CHANGES.put("組み直す", (r, s, at) -> r.redraw());
        CHANGES.put("外して戻す", (r, s, at) -> r.reinsert());
        CHANGES.put("離れて戻る", (r, s, at) -> {
            r.leave();
            r.sync();
        });
    }

    /** 1 文字目の長さ。 */
    private static int first(String s) {
        return s.offsetByCodePoints(0, 1);
    }

    private static final List<String> WHEN = List.of("始まりの受け手", "最初の更新の前", "最初の更新の受け手", "最初の beforeinput", "最初の input", "更新の間", "フレームの間",
            "次の更新の受け手", "終わりの前", "終わりの compositionupdate", "終わりの beforeinput", "終わりの input", "終わりの受け手");
    private static final List<String> LAST = List.of("確定", "取り消し", "空の更新と取り消し", "離れる", "次の変換", "文字");

    /** 対象 × 始めの選択 × 頁の変更 × 時点 × 終え方。 */
    private static void matrix(String target, List<String> composed) {
        Report report = new Report();
        try (CompositionRig r = new CompositionRig(target)) {
            for (String s : composed) {
                for (int to : new int[] {2, 4}) {
                    CHANGES.forEach((how, change) -> {
                        for (String when : WHEN) {
                            for (String last : LAST) {
                                report.run(s + " / " + how + " / " + when + " / " + last, r, () -> script(r, s, to, change, when, last));
                            }
                        }
                    });
                }
            }
        }
        report.done(composed.size() * 2 * CHANGES.size() * WHEN.size() * LAST.size());
    }

    private static void script(CompositionRig r, String s, int to, Change change, String when, String last) {
        r.reset("abcdef", 2, to);
        Consumer<CompositionRig> act = x -> {
            if (r.value().length() >= 2 + s.length()) change.run(r, s, 2);
        };
        if (when.equals("始まりの受け手")) r.at("compositionstart", act);
        r.start();
        if (when.equals("最初の更新の前")) act.accept(r);
        if (when.equals("最初の更新の受け手")) r.at("compositionupdate", act);
        if (when.equals("最初の beforeinput")) r.at("beforeinput", act);
        if (when.equals("最初の input")) r.at("input", act);
        r.update(s, s.length());
        r.type = null;
        if (when.equals("更新の間")) act.accept(r);
        if (when.equals("フレームの間")) {
            r.p.frame();
            act.accept(r);
            r.p.frame();
        }
        r.check();
        if (when.equals("次の更新の受け手")) r.at("compositionupdate", act);
        r.update(s, first(s));
        r.type = null;
        if (when.equals("終わりの前")) act.accept(r);
        if (when.startsWith("終わりの") && !when.equals("終わりの前")) r.at(when.equals("終わりの受け手") ? "compositionend" : when.substring(4).strip(), act);
        switch (last) {
            case "確定" -> r.end("KA");
            case "取り消し" -> r.end("");
            case "空の更新と取り消し" -> {
                r.update("", 0);
                r.end("");
            }
            case "離れる" -> {
                r.leave();
                r.check();
                r.end("KA");
            }
            case "次の変換" -> {
                r.start();
                r.update("ni", 2);
                r.end("NI");
            }
            default -> r.type("x");
        }
        r.type = null;
        r.p.frame();
        r.check();
        r.type("y"); // その後の打鍵と変換は、今の選択から
        r.end("");
        r.start();
        r.update("ni", 2);
        r.end("NI");
    }

    @Test
    void everyInterruptionOfAnInput() {
        matrix(TARGETS[0], List.of("ka", "\u304b\u306a", "\uD83C\uDF63\uD83C\uDF63"));
    }

    @Test
    void everyInterruptionOfATextArea() {
        matrix(TARGETS[1], List.of("ka", "\u304b\u3099"));
    }

    @Test
    void everyInterruptionOfAHost() {
        matrix(HOST, List.of("ka", "\uD83C\uDF63\uD83C\uDF63"));
    }

    @Test
    void everyInterruptionOfAHostWithRepeatedCharacters() {
        matrix(HOST, List.of("kk", "\u304b\u3099"));
    }
}
