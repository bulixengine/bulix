package io.github.bulixengine.core.l2_document.css.computed_style;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyIds;
import io.github.bulixengine.core.l2_document.css.property_grammar.ShorthandExpansion;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * ショートハンドの展開（BX-240B で要素ごとの展開 {@code ShorthandPlan} を置き換えた）。宣言は解析のときにロングハンドへ展開し
 * （{@code CompiledDeclarations}）、カスケードはロングハンドを宣言の順に重ねるので、後に書いた宣言が勝つ（CSS Cascade 5 §6.4）。
 * 要素ごとに展開するのは、{@code var()} を含み置き換えるまで解けないショートハンド（CSS Variables 1 §3.1 の
 * pending-substitution value）だけ。展開の結果は覚えない（プロセスで共有する表を持たない）。
 *
 * <p>1 つの宣言の展開は、入れ子のショートハンド（{@code border} → {@code border-top} → {@code border-top-width}）を
 * {@code PropertyRegistry#expansionOrder} の順に、先に入った値を残して（{@code putIfAbsent}）たどる。値に書かれなかった
 * ロングハンドは初期値、CSS 全域キーワードは全ロングハンドへ同じキーワード、解けない値は全ロングハンドを {@code unset} にする。</p>
 */
public final class Shorthands {
    private Shorthands() {}

    /** 展開の値の記憶（文書の {@code DeclarationMemo}）。 */
    public interface Memo {
        SpecifiedValue value(int id, ParsedValue value);

        Expansion substitutedExpansion(int id, String text);
    }

    /** 1 つの宣言を展開した結果: 書く先のロングハンド（添字。未登録の名前は -1 で名前）と値。 */
    public record Expansion(int[] ids, String[] names, SpecifiedValue[] values) {
        /** 値ごと無効（解けない）か。 */
        public boolean isEmpty() {
            return ids.length == 0;
        }
    }

    private static final Expansion NONE = new Expansion(new int[0], new String[0], new SpecifiedValue[0]);

    /**
     * ショートハンド {@code id} の宣言 {@code value} を、単独で書いたときのロングハンドへ展開する（解析のときに 1 回）。
     * {@code value} は {@code var()} を含まない。解けない値なら空（宣言ごと無効）。
     */
    public static Expansion expand(int id, ParsedValue value) {
        return expand(id, value, null);
    }

    /** {@link #expand(int, ParsedValue)} の、ロングハンドの値を文書の記憶 {@code memo}（null なら作るだけ）から引く版。 */
    public static Expansion expand(int id, ParsedValue value, Memo memo) {
        Map<String, ParsedValue> scratch = ShorthandExpansion.validated(id, value);
        if (scratch == null) return NONE;
        return expansion(scratch, memo);
    }

    /** 展開した表 {@code scratch} のロングハンドの段（ショートハンドの段は除く）を型付きの値にする。 */
    private static Expansion expansion(Map<String, ParsedValue> scratch, Memo memo) {
        int n = 0;
        for (String name : scratch.keySet()) if (!ShorthandExpansion.expands(PropertyIds.of(name))) n++;
        int[] ids = new int[n];
        String[] names = new String[n];
        SpecifiedValue[] values = new SpecifiedValue[n];
        int k = 0;
        for (Map.Entry<String, ParsedValue> en : scratch.entrySet()) {
            int sub = PropertyIds.of(en.getKey());
            if (ShorthandExpansion.expands(sub)) continue;
            ids[k] = sub;
            names[k] = en.getKey();
            ParsedValue v = en.getValue();
            SpecifiedValue initial = sub >= 0 ? SpecifiedValue.initial(sub) : null;
            values[k++] = initial != null && initial.text.equals(v.text()) ? initial
                    : memo != null ? memo.value(sub, v) : SpecifiedValue.of(sub, v);
        }
        return new Expansion(ids, names, values);
    }

    /**
     * 要素の表に残った、{@code var()} を置き換えた後のショートハンドを展開する。後に書いたショートハンドから順に展開し、まだ値の無い
     * ロングハンドだけを書く（後に書いたロングハンドは表に先に入っているので残る。重なるショートハンドは後に書いた方が勝つ。BX-325 ②。
     * 以前は展開の表の固定の順で、先に書いた {@code border-top} が後に書いた {@code border-width} に勝った）。展開したショートハンドは
     * 表から外す。
     */
    public static void expandPending(StyleTable t, Memo memo) {
        if (!t.pendingShorthand) return;
        t.pendingShorthand = false;
        int[] seq = t.pendingOrder;
        if (seq == null) return;
        // 書いた順の新しい方から（順の値は表ごとに異なる。並べ替えの入れ物は作らず、前より小さい最大を探す）
        for (int last = Integer.MAX_VALUE; ; ) {
            int pos = -1;
            for (int i = 0; i < ShorthandExpansion.ORDER_IDS.length; i++) {
                if (seq[i] > 0 && seq[i] < last && (pos < 0 || seq[i] > seq[pos]) && t.value(ShorthandExpansion.ORDER_IDS[i]) != null) pos = i;
            }
            if (pos < 0) break;
            last = seq[pos];
            int id = ShorthandExpansion.ORDER_IDS[pos];
            SpecifiedValue v = t.value(id);
            int order = t.logical != null ? t.orderOf(id) : 0;
            t.remove(id);
            // 置き換えた後の字句ごとの展開は文書の記憶から引く（文法の照合と展開した値の確かめを要素ごとに繰り返さない）
            Expansion e = memo != null ? memo.substitutedExpansion(id, v.text) : expandSubstituted(id, ParsedValue.parse(v.text), null);
            for (int k = 0; k < e.ids().length; k++) {
                int sub = e.ids()[k];
                if (sub >= 0) {
                    if (t.value(sub) != null) continue;
                    if (t.logical != null) t.replace(sub, e.values()[k], order);
                    else t.put(sub, e.values()[k]);
                } else if (t.custom(e.names()[k]) == null) {
                    t.putExtra(e.names()[k], e.values()[k].text);
                }
            }
        }
        t.pendingOrder = null;
    }

    /**
     * {@code var()} を置き換えた後のショートハンド {@code id} の値 {@code text} の展開（{@link #expandPending}）。解けない値は
     * ロングハンドを全て {@code unset} にする（宣言の棄却ではなく、算出の時に無効な値）。ショートハンドの段は含まない。
     */
    public static Expansion expandSubstituted(int id, ParsedValue value, Memo memo) {
        Map<String, ParsedValue> scratch = new LinkedHashMap<>();
        scratch.put(PropertyIds.name(id), value);
        ShorthandExpansion.expandInto(scratch, ShorthandExpansion.position(id), false);
        return expansion(scratch, memo);
    }
}
