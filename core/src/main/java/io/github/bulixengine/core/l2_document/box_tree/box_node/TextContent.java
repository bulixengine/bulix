package io.github.bulixengine.core.l2_document.box_tree.box_node;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;

import java.util.List;

import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l1_base.text.WhiteSpaceProcessing;

import java.util.Locale;

/**
 * 文字の節の中身（Engine v3 BX-181）。DOM の文字列から、レイアウトと描画が読む {@link BoxNode#text} を作る純粋な関数。
 *
 * <ol>
 *   <li>{@code white-space} による空白の正規化（{@link WhiteSpaceProcessing#normalize}）。</li>
 *   <li>{@code text-transform}（{@code uppercase} / {@code lowercase} / {@code capitalize}）。大文字・小文字の写像は言語に依らない
 *       {@code Locale#ROOT}。</li>
 *   <li>描かれず幅も持たない書式文字（ゼロ幅の空白・BOM。CSS Text 3 §4.1.1）の除去。双方向の書式文字は残して並べ替えへ渡す（BX-308）。</li>
 * </ol>
 *
 * <p>入力は節自身の文字列と、親の継承群を共有した文字の節のスタイル。要素の境目をまたぐ語の続き（{@code p<span>ass</span>} の
 * {@code capitalize} は {@code ass} の頭を大文字にしない）だけは前の節の文字に依る非局所の依存で、{@link #continuesWord} が DOM の
 * 前の兄弟（と語の中で開く書式の要素の外）を見る（旧 {@code IntrinsicSizing.endsWithWordChar} と同じ規則）。{@code capitalize} を使う
 * 文書は、文字・子の並びの変化が届く文字の節（{@code NonLocalReach}）を {@code BoxTreeCompiler} が解き直すので、増分の結果は全体と同じ（BX-262 ⑩）。</p>
 */
public final class TextContent {
    private TextContent() { }

    /** 文字の節 {@code raw} の、スタイル {@code st}（文字の節のスタイル）での中身。 */
    public static String of(String raw, Style st) {
        return of(raw, st, false);
    }

    /**
     * 文字の節 {@code n} の箱の中身。{@code prev} は同じ節の前回の箱（無ければ null）、{@code textChanged} は節の文字列が台帳に載ったか。
     * 中身は節の文字列・{@code white-space}・{@code text-transform} だけで決まる（BX-278）ので、文字列が台帳に載らず 2 つの値が前回と
     * 同じなら前回の中身を返す（{@code capitalize} は前の節の文字に依るので除く）。作り直した値も前回と同じなら前回の参照。
     */
    public static String of(HtmlNode n, Style style, BoxNode prev, boolean textChanged) {
        CssKeywords.TextTransform tt = style.inherited.textTransform;
        boolean capitalize = tt == CssKeywords.TextTransform.CAPITALIZE;
        String before = prev != null && prev.kind == BoxKind.TEXT ? prev.text : null;
        if (before != null && !textChanged && !capitalize && style.facts.whiteSpace == prev.style.facts.whiteSpace
                && tt == prev.style.inherited.textTransform) {
            return before;
        }
        String text = of(n.text(), style, capitalize && continuesWord(n));
        return before != null && before.equals(text) ? before : text;
    }

    /** {@code continues} は前の節の文字が語の途中で終わっているか（{@code capitalize} で最初の語の頭を大文字にしない）。 */
    static String of(String raw, Style st, boolean continues) {
        String text = WhiteSpaceProcessing.normalize(raw, st.facts.whiteSpace);
        if (text.isEmpty()) return text;
        CssKeywords.TextTransform tt = st.inherited.textTransform;
        if (tt != null) {
            text = switch (tt) {
                case UPPERCASE -> text.toUpperCase(Locale.ROOT);
                case LOWERCASE -> text.toLowerCase(Locale.ROOT);
                case CAPITALIZE -> capitalize(text, continues);
                case NONE -> text;
            };
        }
        return text;
    }

    /**
     * 大文字・小文字の写像が長さを変えた（{@code ß} → {@code SS} など）中身 {@code shown} での、整えた文字列 {@code normal}（{@link
     * WhiteSpaceProcessing#normalize}）の各文字の始まり: {@code i} 番目の文字は中身の {@code [at[i], at[i + 1])}。長さが同じなら null（同じ位置。
     * BX-381）。写像は言語に依らず 1 字ごとに決まるので、字ごとの長さを足せばよい。
     */
    public static int[] transformed(String normal, String shown, Style st) {
        int n = normal.length();
        if (n == shown.length()) return null;
        boolean upper = st.inherited.textTransform == CssKeywords.TextTransform.UPPERCASE;
        int[] at = new int[n + 1];
        int pos = 0;
        for (int i = 0; i < n; ) {
            int size = Character.charCount(normal.codePointAt(i));
            String c = normal.substring(i, i + size);
            int length = (upper ? c.toUpperCase(Locale.ROOT) : c.toLowerCase(Locale.ROOT)).length();
            at[i] = pos;
            if (size == 2) at[i + 1] = pos + Math.min(1, length); // 代用対の後ろ半分
            pos += length;
            i += size;
        }
        at[n] = shown.length();
        return at;
    }

    /** 語（空白で区切った並び）の頭の文字を大文字にする（{@code continues} なら最初の語は前の節の語の続き）。 */
    static String capitalize(String text, boolean continues) {
        StringBuilder sb = null;
        boolean start = !(continues && Character.isLetterOrDigit(text.charAt(0)));
        for (int i = 0, n = text.length(); i < n; i++) {
            char c = text.charAt(i);
            if (start && !Character.isWhitespace(c)) {
                char u = Character.toUpperCase(c);
                if (u != c) {
                    if (sb == null) sb = new StringBuilder(text);
                    sb.setCharAt(i, u);
                }
            }
            start = Character.isWhitespace(c);
        }
        return sb == null ? text : sb.toString();
    }

    /**
     * 文字の節 {@code n} の前の文字が語の途中（英数字）で終わっているか。前の兄弟を後ろから辿り、無ければ語の中で開く書式の要素
     * （{@code span}・{@code b}・{@code i}・{@code a}・{@code em}）の外へ出て続ける。それ以外の要素の境目は語を区切る。
     */
    static boolean continuesWord(HtmlNode n) {
        for (HtmlNode cur = n; cur != null && cur.parent() != null; cur = cur.parent()) {
            List<HtmlNode> sib = cur.parent().children();
            for (int i = sib.indexOf(cur) - 1; i >= 0; i--) {
                int c = lastChar(sib.get(i));
                if (c >= 0) return Character.isLetterOrDigit(c);
            }
            if (cur.parent().nodeType == NodeType.ELEMENT && !cur.parent().definition().inlineFormatting()) return false;
        }
        return false;
    }

    public static int lastChar(HtmlNode n) {
        if (n.nodeType == NodeType.TEXT) return n.text() == null || n.text().isEmpty() ? -1 : n.text().charAt(n.text().length() - 1);
        for (int i = n.children().size() - 1; i >= 0; i--) {
            int c = lastChar(n.children().get(i));
            if (c >= 0) return c;
        }
        return -1;
    }
}
