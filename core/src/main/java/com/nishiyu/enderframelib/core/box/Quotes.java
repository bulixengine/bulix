package com.nishiyu.enderframelib.core.box;

import com.nishiyu.enderframelib.core.css.CssSyntax;
import com.nishiyu.enderframelib.core.css.Style;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 引用符（{@code quotes}・{@code open-quote} / {@code close-quote} / {@code no-open-quote} / {@code no-close-quote}。CSS Generated
 * Content 3 §2.1。Engine v3 M2b-1。旧経路は引用符を出さない）。
 *
 * <p>入れ子の深さは文書順に積み上がる非局所の状態（{@link Counters#quoteDepth}）。{@code content} に引用符の語を持つ規則がある文書は
 * カウンタを使う文書と同じく全体を文書順に作り直す（{@code RuleSet#usesCounters}）ので、深さは要素ごとに {@code ::marker}・
 * {@code ::before}・子・{@code ::after} の順に読み書きする。語を持つ規則が無い文書は深さを読まない。M8-16 ⑪（以前はカウンタを使わない
 * 文書で「祖先の {@code q} の数」で近似し、要素をまたいで開いた引用符〔{@code span::before} の中の {@code span}〕の深さと、
 * {@code no-open-quote} の後の {@code close-quote} を数え違えた）。</p>
 */
final class Quotes {
    /** {@code quotes: auto} の引用符（英語の既定）。 */
    private static final String[] AUTO = {"“", "”", "‘", "’"};

    private Quotes() { }

    /** 生成内容を評価するときの深さの入れ物（評価で増減し、呼び手が {@link #store} で文書順の次へ渡す）。 */
    static int[] depth(Counters counters) {
        return new int[]{counters != null ? counters.quoteDepth : 0};
    }

    /** 評価し終えた深さを文書順の次の生成内容へ渡す（引用符の語を持つ規則の無い文書では深さを読まないので捨てる）。 */
    static void store(int[] depth, Counters counters) {
        if (counters != null) counters.quoteDepth = depth[0];
    }

    /** 引用符の語の出力（語でなければ空）。{@code depth[0]} を増減する。{@code st} は生成内容の箱のスタイル（{@code quotes}）。 */
    static String keyword(String word, Style st, int[] depth) {
        String w = word.trim().toLowerCase(Locale.ROOT);
        String out;
        switch (w) {
            case "open-quote" -> {
                out = quote(st, depth[0], true);
                depth[0]++;
            }
            case "close-quote" -> {
                if (depth[0] == 0) return "";
                depth[0]--;
                out = quote(st, depth[0], false);
            }
            case "no-open-quote" -> {
                depth[0]++;
                out = "";
            }
            case "no-close-quote" -> {
                if (depth[0] > 0) depth[0]--;
                out = "";
            }
            default -> {
                return "";
            }
        }
        return out;
    }

    /** 深さ {@code d} の開き（{@code open}）・閉じの引用符（組が足りなければ最後の組）。 */
    private static String quote(Style st, int d, boolean open) {
        String[] q = pairs(st == null ? null : st.inherited.quotes);
        if (q.length == 0) return "";
        int k = Math.min(d, q.length / 2 - 1) * 2;
        return open ? q[k] : q[k + 1];
    }

    /** {@code quotes} の値を開き・閉じの並びにする（{@code none} は空、{@code auto} と解けない値は既定）。 */
    static String[] pairs(String v) {
        if (v == null) return AUTO;
        String t = v.trim();
        if (t.isEmpty() || t.equalsIgnoreCase("auto")) return AUTO;
        if (t.equalsIgnoreCase("none")) return new String[0];
        List<String> out = new ArrayList<>(); // 文字列のエスケープ（\201C ほか）は字句の読み手が解く
        for (CssSyntax.Token tok : CssSyntax.tokenize(t)) if (tok.type() == CssSyntax.Type.STRING) out.add(tok.value());
        if (out.size() < 2) return AUTO;
        if (out.size() % 2 == 1) out.remove(out.size() - 1);
        return out.toArray(new String[0]);
    }
}
