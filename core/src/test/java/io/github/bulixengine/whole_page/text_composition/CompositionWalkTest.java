package io.github.bulixengine.whole_page.text_composition;

import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.HOST;
import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.TARGETS;

import io.github.bulixengine.whole_page.text_composition.CompositionRig.Report;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** 変換と頁の変更の、種の決まった乱数の並びを、{@link CompositionModel} と 1 手ずつ照らす（BX-393）。組を全て並べたものは {@link CompositionModelTest}。 */
class CompositionWalkTest {
    // ---- 乱数の並び ----

    private static final String[] WORDS = {"k", "a", "ka", "kk", "aka", "kka", "\u304b", "\u304b\u306a", "\uD83C\uDF63", "\uD83C\uDF63k", "\u304b\u3099", "b", "cd"};

    /** {@code -Dmatrix.seeds=n} なら、{@code n} 倍の並びを試す。 */
    private static void random(String target, int seed, int least) {
        int runs = least * Integer.getInteger("matrix.seeds", 1);
        Report report = new Report();
        try (CompositionRig r = new CompositionRig(target)) {
            for (int n = 0; n < runs; n++) {
                Random random = new Random(seed * 100_000L + n);
                report.run("種 " + seed + " の " + n, r, () -> walk(r, random));
            }
        }
        report.done(runs);
    }

    private static void walk(CompositionRig r, Random random) {
        String value = word(random) + word(random) + word(random) + word(random);
        r.reset(value, 0, 0);
        r.select(place(r, random), place(r, random));
        for (int i = 0, n = 4 + random.nextInt(16); i < n; i++) {
            if (random.nextInt(3) == 0) {
                change(r, random, false);
                continue;
            }
            if (random.nextInt(3) == 0) {
                r.at(List.of("compositionstart", "compositionupdate", "beforeinput", "input", "compositionend").get(random.nextInt(5)), x -> change(r, random, true));
            }
            String s = word(random);
            switch (random.nextInt(12)) {
                case 0, 1 -> r.start();
                case 2, 3, 4, 5 -> r.update(s, random.nextBoolean() ? s.length() : 0);
                case 6 -> r.update("", 0);
                case 7 -> r.end(s);
                case 8 -> r.end("");
                case 9 -> r.type(s);
                case 10 -> r.erase();
                default -> {
                    r.leave();
                    r.check();
                }
            }
            r.type = null;
        }
        r.end("");
        r.type("z");
    }

    private static String word(Random random) {
        return WORDS[random.nextInt(WORDS.length)];
    }

    /** 文字の境目の位置。 */
    private static int place(CompositionRig r, Random random) {
        String s = r.value();
        return s.offsetByCodePoints(0, random.nextInt(s.codePointCount(0, s.length()) + 1));
    }

    private static void change(CompositionRig r, Random random, boolean inside) {
        int a = place(r, random), b = place(r, random), from = Math.min(a, b), to = Math.max(a, b);
        switch (random.nextInt(14)) {
            case 0, 1, 2 -> r.replace(from, from, word(random));
            case 3, 4 -> r.replace(from, to, random.nextBoolean() ? "" : word(random));
            case 5 -> r.replace(from, to, r.value().substring(from, r.field ? to : Math.max(from, Math.min(to, end(r, from)))));
            case 6, 7 -> r.select(a, b);
            case 8 -> r.set(random.nextBoolean() ? r.value() : word(random) + word(random));
            case 9 -> {
                if (r.model.composing()) r.split(a);
            }
            case 10 -> {
                if (r.model.composing()) r.wrap(a);
            }
            case 11 -> {
                if (r.model.composing()) r.merge(a);
            }
            case 12 -> r.redraw();
            default -> {
                if (random.nextInt(4) == 0) r.reinsert();
                else if (inside) {
                    r.leave();
                    r.sync();
                }
            }
        }
        if (!inside && !r.field) r.p.frame(); // 組み直した節へ、印を付け直す
    }

    private static int end(CompositionRig r, int from) {
        CompositionRig.Spot s = r.spot(from);
        return s == null ? from : s.start() + s.node().getLength();
    }

    @Test
    void randomInterruptionsOfAnInput() {
        random(TARGETS[0], 1, 1500);
    }

    @Test
    void randomInterruptionsOfATextArea() {
        random(TARGETS[1], 2, 1000);
    }

    @Test
    void randomInterruptionsOfAHost() {
        random(HOST, 3, 1500);
    }

    @Test
    void moreRandomInterruptionsOfAHost() {
        random(HOST, 4, 1500);
    }
}
