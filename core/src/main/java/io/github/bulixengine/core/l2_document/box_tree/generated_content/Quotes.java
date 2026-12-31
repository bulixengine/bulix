package io.github.bulixengine.core.l2_document.box_tree.generated_content;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.ContainerScope;
import io.github.bulixengine.core.l2_document.box_tree.box_types.CounterReads;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 引用符（{@code quotes}・{@code open-quote} / {@code close-quote} / {@code no-open-quote} / {@code no-close-quote}。CSS Generated
 * Content 3 §2.1）。1 つの生成内容を評価する間の、入れ子の深さと言語。
 *
 * <p>入れ子の深さは文書順に積み上がる非局所の状態（{@link Counters#quoteDepth}）。{@code content} に引用符の語を持つ規則がある文書は
 * カウンタを使う文書と同じく文書順に数える（規則の字句で分かれば始めから、{@code var()} の中なら読まれてから。{@link Counters#asked}）ので、深さは要素ごとに {@code ::marker}・
 * {@code ::before}・子・{@code ::after} の順に読み書きする。語を持つ規則が無い文書の引用符は {@code <q>} の UA のもの（{@code StyleResolver} が
 * {@code content} を補う。BX-345 ㉓）だけで、必ず対になるので、深さは囲む {@code q} の数で決まり、全体を作り直さない。
 * LIMITATION(制約): 一部の {@code q} だけ引用符を消す規則（{@code q.plain::before, q.plain::after { content: none }}）では、その中の {@code q} も 1 段
 * 深く数える（規則が引用符の語を書けば文書順に数える）。</p>
 *
 * <p>{@code quotes: auto} の引用符は言語で決まる（{@link #BY_LANGUAGE}）。言語は生成内容の要素のもので、{@code q} だけはその親のもの
 * （別の言語の引用を、地の文の引用符で囲む。Chrome と同じ）。</p>
 */
final class Quotes {
    /** {@code quotes: auto} の引用符（{@link #BY_LANGUAGE} に無い言語。英語と同じ）。 */
    private static final String[] AUTO = {"“", "”", "‘", "’"};
    /** 言語ごとの {@code quotes: auto} の引用符（外側の開き・閉じ・内側の開き・閉じ。Chrome 159 の実測。言語の札は小文字）。 */
    private static final Map<String, String[]> BY_LANGUAGE = byLanguage(
            "cs de et hr sk sl bs-cyrl", "„“‚‘",
            "ca el it pt-pt", "«»“”",
            "am fa fr-ch az-cyrl", "«»‹›",
            "ar ur", "”“’‘",
            "ja zh-hant", "「」『』",
            "nb nn no", "«»‘’",
            "fi he sv", "””’’",
            "nl ti-er", "‘’‘’",
            "sr", "„”’’",
            "bg lt", "„“„“",
            "fr", "«»«»",
            "pl ro", "„”«»",
            "ru uk", "«»„“",
            "hu", "„”»«",
            "fr-ca", "«»”“");

    private final Counters counters;
    private final String language;
    /** {@code <q>} の UA の引用符（必ず対になるので、文書順に数えなくても深さが決まる）。 */
    private final boolean paired;
    /** 今の深さ（文書順に数える文書では、引用符の語を読むまで {@link CounterReads#NO_DEPTH}）。 */
    private int depth;

    /**
     * 生成内容 {@code which}（持ち主 {@code owner}、箱のスタイル {@code st}）を評価するときの引用符。{@code counters} は文書順の深さを
     * 持つ（数えていない組み立てでは、囲む {@code q} の数を使う）。
     */
    Quotes(HtmlNode owner, BoxNode.Pseudo which, Style st, Counters counters, ContainerScope scope) {
        this.counters = counters;
        boolean q = owner.is(ElementRole.QUOTE);
        this.paired = q && (which == BoxNode.Pseudo.BEFORE ? "open-quote" : which == BoxNode.Pseudo.AFTER ? "close-quote" : "").equals(st.rare.content);
        this.depth = counters.counted() ? CounterReads.NO_DEPTH : q ? scope.quotes() + (which == BoxNode.Pseudo.AFTER ? 1 : 0) : 0;
        this.language = q ? scope.parentLanguage() : st.inherited.language;
    }

    /** 評価し終えた深さを、文書順の次の生成内容へ渡す。 */
    void store() {
        if (counters.counted() && depth != CounterReads.NO_DEPTH) counters.leaveQuotes(depth);
    }

    /** 引用符の語の出力（語でなければ空）。深さを増減する。{@code st} は生成内容の箱のスタイル（{@code quotes}）。 */
    String keyword(String word, Style st) {
        if (!paired) counters.ask();
        if (depth == CounterReads.NO_DEPTH) depth = counters.enterQuotes();
        switch (word.trim().toLowerCase(Locale.ROOT)) {
            case "open-quote" -> {
                return quote(st, depth++, true);
            }
            case "close-quote" -> {
                return depth == 0 ? "" : quote(st, --depth, false);
            }
            case "no-open-quote" -> depth++;
            case "no-close-quote" -> depth = Math.max(0, depth - 1);
            default -> { }
        }
        return "";
    }

    /** 深さ {@code d} の開き（{@code open}）・閉じの引用符（組が足りなければ最後の組）。 */
    private String quote(Style st, int d, boolean open) {
        String[] q = pairs(st.inherited.quotes, language);
        if (q.length == 0) return "";
        int k = Math.min(d, q.length / 2 - 1) * 2;
        return open ? q[k] : q[k + 1];
    }

    /** {@code quotes} の値を開き・閉じの並びにする（{@code none} は空、{@code auto} と解けない値は言語の既定）。 */
    static String[] pairs(String v, String language) {
        if (v == null) return auto(language);
        String t = v.trim();
        if (t.isEmpty() || t.equalsIgnoreCase("auto")) return auto(language);
        if (t.equalsIgnoreCase("none")) return new String[0];
        List<String> out = new ArrayList<>(); // 文字列のエスケープ（\201C ほか）は字句の読み手が解く
        for (CssSyntax.Token tok : CssSyntax.tokenize(t)) if (tok.type() == CssSyntax.Type.STRING) out.add(tok.value());
        if (out.size() < 2) return auto(language);
        if (out.size() % 2 == 1) out.remove(out.size() - 1);
        return out.toArray(new String[0]);
    }

    /** 言語の札 {@code language}（{@code fr-CH} など。無ければ null）の引用符。札が表に無ければ、後ろの部分を落とした札で引く。 */
    private static String[] auto(String language) {
        for (String l = language == null ? "" : language.toLowerCase(Locale.ROOT); !l.isEmpty(); l = l.substring(0, Math.max(0, l.lastIndexOf('-')))) {
            String[] q = BY_LANGUAGE.get(l);
            if (q != null) return q;
        }
        return AUTO;
    }

    private static Map<String, String[]> byLanguage(String... rows) {
        Map<String, String[]> m = new HashMap<>();
        for (int i = 0; i < rows.length; i += 2) {
            String[] q = rows[i + 1].split("");
            for (String l : rows[i].split(" ")) m.put(l, q);
        }
        return Map.copyOf(m);
    }
}
