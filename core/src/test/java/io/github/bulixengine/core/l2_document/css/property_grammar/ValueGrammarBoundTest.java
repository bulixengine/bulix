package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.stylesheet.AtRuleProcessor;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 値の文法の照合の手数に上限がある（BX-327。値の大きさに比例する上限 {@link ValueGrammar.Run#limitFor}）。{@code ||} と {@code #} を重ねた文法
 * （{@code <bg-layer>}・{@code <final-bg-layer>}・{@code <mask-layer>}）は、層ごとに 2 通りに読める値の末尾を壊すと、読み方の組み合わせが
 * 層の数の指数で増える。以前は上限が無く、40 層の不正な値 1 つで照合が終わらなかった（解析のときに宣言ごとに照合するので、悪意のある
 * シートで止まる）。
 */
class ValueGrammarBoundTest {

    /** {@code layer} を {@code n} 回カンマで並べ、末尾に {@code tail} を足した値。 */
    private static String layers(String layer, int n, String tail) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n; i++) s.append(layer).append(", ");
        return s.append(tail).toString();
    }

    private static boolean exhausted(ValueGrammar.Run run) {
        return run.used() > run.limit();
    }

    private static ValueGrammar.Run run(String property, String value) {
        ValueGrammar g = PropertyRegistry.get(property).grammar();
        CssSyntax.ComponentValue[] in = ValueGrammar.withoutWhitespace(CssSyntax.parseComponentValues(value));
        ValueGrammar.Run run = ValueGrammar.Run.of(in);
        assertFalse(run.matchAll(g.root(), in),
                property + " は末尾の壊れた値を受け取らない");
        return run;
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD) // 上限が外れれば指数時間で終わらない。決定的な判定は手数で見る
    void ambiguousLayersWithABrokenTailStopAtTheStepLimit() {
        // border-box は <visual-box> にも 2 つ目の箱にも読めるので、層ごとに 2 通り。末尾の 3 つ目の箱で全体が合わない
        String background = layers("border-box", 40, "border-box border-box border-box");
        assertTrue(exhausted(run("background", background)), "手数を使い切って合わないと答える");
        assertFalse(DeclarationCheck.accepts("background", background));
        String mask = layers("border-box", 40, "border-box border-box border-box");
        assertTrue(exhausted(run("mask", mask)));
        assertFalse(DeclarationCheck.accepts("mask", mask));
        assertFalse(DeclarationCheck.accepts("-webkit-mask", mask));
        assertFalse(AtRuleProcessor.evaluateSupports("(background: " + background + ")"), "@supports も同じ照合");
        // 同じ値の照合は同じ手数で同じ答え（決定的）
        assertFalse(DeclarationCheck.accepts("background", background));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void longValidValuesStayFarBelowTheLimit() {
        String[][] valid = {
            {"background", layers("border-box", 40, "red")},
            {"background", layers("url(a.png) no-repeat 10px 20px / cover padding-box", 30, "blue")},
            {"mask", layers("border-box content-box", 40, "none")},
            {"box-shadow", layers("1px 2px 3px 4px red inset", 50, "0 0 1px blue")},
            {"transition", layers("opacity 1s ease-in 2s", 50, "color 1s")},
            {"grid-template-columns", "[a] repeat(4, minmax(0, 1fr) [b c] 10px) [d] 1fr"},
            {"font-family", layers("\"Noto Sans\"", 60, "serif")},
        };
        for (String[] d : valid) {
            ValueGrammar g = PropertyRegistry.get(d[0]).grammar();
            CssSyntax.ComponentValue[] in = ValueGrammar.withoutWhitespace(CssSyntax.parseComponentValues(d[1]));
            ValueGrammar.Run run = ValueGrammar.Run.of(in);
            assertTrue(run.matchAll(g.root(), in), d[0]);
            assertTrue(run.used() * 8 < run.limit(), d[0] + " は上限の 8 分の 1 未満の手数で決まる: " + run.used() + " / " + run.limit());
            assertTrue(DeclarationCheck.accepts(d[0], d[1]), d[0]);
        }
    }

    /**
     * 正しい値の照合は、値の長さだけ呼び出しを重ねない: 小さいスタック（256 KiB）でも長い並びを受け取る。以前は {@code background} の 40 層・
     * {@code polygon()} の 640 点で、既定のスタックでもあふれた（実行時の最適化の進み方で深さが変わるので、CI で時々落ちた）。
     */
    @Test
    void longValidListsDoNotNeedADeepStack() throws InterruptedException {
        String[][] valid = {
            {"background", layers("url(a.png) no-repeat 10px 20px / cover padding-box", 2_000, "blue")},
            {"mask", layers("border-box content-box", 2_000, "none")},
            {"box-shadow", layers("1px 2px 3px 4px red inset", 2_000, "0 0 1px blue")},
            {"transition", layers("opacity 1s ease-in 2s", 2_000, "color 1s")},
            {"font-family", layers("\"Noto Sans\"", 2_000, "serif")},
            {"clip-path", "polygon(" + layers("1px 2px", 5_000, "3px 4px") + ")"},
        };
        for (String[] d : valid) {
            Object[] result = new Object[1];
            Thread t = new Thread(null, () -> {
                try {
                    result[0] = DeclarationCheck.accepts(d[0], d[1]);
                } catch (StackOverflowError e) {
                    result[0] = "StackOverflowError";
                }
            }, "small-stack", 256 * 1024);
            t.start();
            t.join();
            assertEquals(true, result[0], d[0]);
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void stepLimitIsPerMatchAndSharedByNestedFunctionArguments() {
        // 入れ子の関数の引数の照合も同じ残りを数える（関数の中に包んで上限を逃れられない。上限は引数まで数えた値の大きさに比例）
        ValueGrammar g = ValueGrammar.of("f( [ a || a ]# )");
        StringBuilder v = new StringBuilder("f(");
        for (int i = 0; i < 40; i++) v.append("a, ");
        v.append("a a a)");
        CssSyntax.ComponentValue[] in = ValueGrammar.withoutWhitespace(CssSyntax.parseComponentValues(v.toString()));
        ValueGrammar.Run run = ValueGrammar.Run.of(in);
        assertFalse(run.matchAll(g.root(), in));
        assertTrue(exhausted(run));
        // 次の照合は新しい残りで始まる
        assertTrue(g.matches("f(a, a a)"));
    }
}
