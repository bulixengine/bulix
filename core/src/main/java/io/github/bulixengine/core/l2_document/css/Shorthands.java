package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l2_document.css.ValueComputer.CssWideKeyword;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ショートハンドの展開（BX-240B で要素ごとの展開 {@code ShorthandPlan} を置き換えた）。宣言は解析のときにロングハンドへ展開し
 * （{@link CompiledDeclarations}）、カスケードはロングハンドを宣言の順に重ねるので、後に書いた宣言が勝つ（CSS Cascade 5 §6.4）。
 * 要素ごとに展開するのは、{@code var()} を含み置き換えるまで解けないショートハンド（CSS Variables 1 §3.1 の
 * pending-substitution value）だけ。展開の結果は覚えない（プロセスで共有する表を持たない）。
 *
 * <p>1 つの宣言の展開は、入れ子のショートハンド（{@code border} → {@code border-top} → {@code border-top-width}）を
 * {@link PropertyRegistry#expansionOrder} の順に、先に入った値を残して（{@code putIfAbsent}）たどる。値に書かれなかった
 * ロングハンドは初期値、CSS 全域キーワードは全ロングハンドへ同じキーワード、解けない値は全ロングハンドを {@code unset} にする。</p>
 */
final class Shorthands {
    /** 展開の順のショートハンドの添字（どれも登録表にある。{@code IdInitOrderTest} が確かめる）。 */
    private static final int[] ORDER_IDS;
    /** 添字ごとの、展開の順の位置（展開しないプロパティは -1）。 */
    private static final int[] POSITION = new int[ComputedStyle.CssPropertyId.count()];

    static {
        List<String> order = PropertyRegistry.expansionOrder();
        ORDER_IDS = new int[order.size()];
        java.util.Arrays.fill(POSITION, -1);
        for (int i = 0; i < ORDER_IDS.length; i++) {
            ORDER_IDS[i] = ComputedStyle.idOf(order.get(i));
            if (ORDER_IDS[i] >= 0) POSITION[ORDER_IDS[i]] = i;
        }
    }

    private Shorthands() {}

    /** 展開するショートハンドの数。 */
    static int count() {
        return ORDER_IDS.length;
    }

    /** 展開するショートハンド {@code id} の、展開の順の位置。 */
    static int position(int id) {
        return POSITION[id];
    }

    /** 展開するショートハンド（{@link PropertyRegistry#expansionOrder} にある）か。 */
    static boolean expands(int id) {
        return id >= 0 && POSITION[id] >= 0;
    }

    /** 1 つの宣言を展開した結果: 書く先のロングハンド（添字。未登録の名前は -1 で名前）と値。 */
    record Expansion(int[] ids, String[] names, SpecifiedValue[] values) {
        /** 値ごと無効（解けない）か。 */
        boolean isEmpty() {
            return ids.length == 0;
        }
    }

    private static final Expansion NONE = new Expansion(new int[0], new String[0], new SpecifiedValue[0]);

    /**
     * ショートハンド {@code id} の宣言 {@code value} を、単独で書いたときのロングハンドへ展開する（解析のときに 1 回）。
     * {@code value} は {@code var()} を含まない。解けない値なら空（宣言ごと無効）。
     */
    static Expansion expand(int id, ParsedValue value) {
        return expand(id, value, null);
    }

    /** {@link #expand(int, ParsedValue)} の、ロングハンドの値を文書の記憶 {@code memo}（null なら作るだけ）から引く版。 */
    static Expansion expand(int id, ParsedValue value, DeclarationMemo memo) {
        Map<String, ParsedValue> scratch = validated(id, value);
        if (scratch == null) return NONE;
        return expansion(scratch, memo);
    }

    /** 展開した表 {@code scratch} のロングハンドの段（ショートハンドの段は除く）を型付きの値にする。 */
    private static Expansion expansion(Map<String, ParsedValue> scratch, DeclarationMemo memo) {
        int n = 0;
        for (String name : scratch.keySet()) if (!expands(ComputedStyle.idOf(name))) n++;
        int[] ids = new int[n];
        String[] names = new String[n];
        SpecifiedValue[] values = new SpecifiedValue[n];
        int k = 0;
        for (Map.Entry<String, ParsedValue> en : scratch.entrySet()) {
            int sub = ComputedStyle.idOf(en.getKey());
            if (expands(sub)) continue;
            ids[k] = sub;
            names[k] = en.getKey();
            ParsedValue v = en.getValue();
            SpecifiedValue initial = sub >= 0 ? SpecifiedValue.initial(sub) : null;
            values[k++] = initial != null && initial.text.equals(v.text()) ? initial
                    : memo != null ? memo.value(sub, v) : SpecifiedValue.of(sub, v);
        }
        return new Expansion(ids, names, values);
    }

    /** 値が解けるショートハンドの宣言か（解析のときの棄却。全域キーワードと {@code var()} は置き換えるまで分からないので真）。 */
    static boolean accepts(int id, ParsedValue value) {
        if (CssWideKeyword.of(value.text()) != null || Substitutions.pending(value.text())) return true;
        // 文法を宣言したショートハンドは、文法と自身の展開器（flex の単位の無い 0 の読み方など、文法だけでは決まらない規則）の 1 段だけで
        // 決める。検証のために入れ子を展開しない（border 1 件で約 13 KB の確保だった）
        PropertyRegistry.Property p = PropertyRegistry.get(ComputedStyle.CssPropertyId.name(id));
        if (p.grammar() != null) return p.grammar().matches(value.values()) && (p.expander() == null || partsAccepted(p.expander().apply(value)));
        return validated(id, value) != null; // 確かめるだけで、ロングハンドの値は組まない
    }

    /**
     * 展開器が分けた直下の値 {@code parts} が、どれもそのプロパティ（ロングハンドは文法と受理の関数、入れ子のショートハンドは文法）の値か
     * （BX-325 ②: 展開した後の確かめ。展開器が文法と食い違って、語を別のロングハンドへ入れた値を通さない）。空なら偽。
     */
    static boolean partsAccepted(Map<String, ParsedValue> parts) {
        if (parts.isEmpty()) return false;
        String lastName = null;
        ParsedValue lastValue = null;
        for (Map.Entry<String, ParsedValue> e : parts.entrySet()) {
            ParsedValue v = e.getValue();
            if (v == null) continue;
            int sub = ComputedStyle.idOf(e.getKey());
            if (expands(sub)) {
                PropertyRegistry.Property inner = PropertyRegistry.get(e.getKey());
                // border は 4 辺へ同じ値を配る: 同じ文法の同じ値は 1 度だけ照合する
                if (v == lastValue && inner.grammar() != null && inner.grammar().toString().equals(PropertyRegistry.get(lastName).grammar().toString())) continue;
                if (CssWideKeyword.of(v.text()) == null && inner.grammar() != null && !inner.grammar().matches(v.values())) return false;
                lastName = e.getKey();
                lastValue = v;
            } else if (!CompiledDeclarations.acceptsLonghand(sub, v)) {
                return false;
            }
        }
        return true;
    }

    /**
     * ショートハンドの宣言を確かめて、入れ子をたどって展開した表（名前 → 字句）を返す。解けなければ null。文法を宣言したショートハンドは
     * その文法で確かめ、展開した直下の値もロングハンドの文法で確かめる（BX-325 ②）。文法の無いショートハンドは展開したロングハンドの値を
     * 全てロングハンドの文法で確かめる（BX-317A。文法の代わり）。
     */
    private static Map<String, ParsedValue> validated(int id, ParsedValue value) {
        String name = ComputedStyle.CssPropertyId.name(id);
        PropertyRegistry.Property shorthand = PropertyRegistry.get(name);
        boolean wide = CssWideKeyword.of(value.text()) != null;
        if (shorthand.grammar() != null && !wide && !shorthand.grammar().matches(value.values())) return null;
        Map<String, ParsedValue> scratch = new LinkedHashMap<>();
        scratch.put(name, value);
        if (!expandInto(scratch, POSITION[id], true)) return null;
        if (!wide) {
            for (Map.Entry<String, ParsedValue> e : scratch.entrySet()) {
                int sub = ComputedStyle.idOf(e.getKey());
                // 初期値（登録表の値）は確かめない
                if (!expands(sub) && e.getValue() != initialOf(sub) && !CompiledDeclarations.acceptsLonghand(sub, e.getValue())) return null;
            }
        }
        return scratch;
    }

    /** ロングハンド {@code id}（未登録は -1）の初期値の読んだ値（静的初期化で 1 回だけ読む。無ければ null）。 */
    private static ParsedValue initialOf(int id) {
        return id >= 0 ? INITIAL_VALUES[id] : null;
    }

    private static final ParsedValue[] INITIAL_VALUES = new ParsedValue[ComputedStyle.CssPropertyId.count()];
    /** 解けない値の代わりにロングハンドへ配る {@code unset}。 */
    private static final ParsedValue UNSET = ParsedValue.constant("unset");

    static {
        for (int id = 0; id < INITIAL_VALUES.length; id++) {
            PropertyRegistry.Property p = PropertyRegistry.get(ComputedStyle.CssPropertyId.name(id));
            if (p != null && !p.isShorthand() && p.initial() != null) INITIAL_VALUES[id] = ParsedValue.constant(p.initial());
        }
    }

    /**
     * 表 {@code scratch} の、展開の順で位置 {@code from} 以降のショートハンドを順に展開する。{@code strict} なら最初の
     * ショートハンドが解けないときに偽を返す（解析のときの棄却）。そうでなければ解けない値は全ロングハンドを {@code unset} にする。
     */
    private static boolean expandInto(Map<String, ParsedValue> scratch, int from, boolean strict) {
        for (int i = from; i < ORDER_IDS.length; i++) {
            String name = ComputedStyle.CssPropertyId.name(ORDER_IDS[i]);
            ParsedValue value = scratch.get(name);
            if (value == null || value.isEmpty()) continue;
            PropertyRegistry.Property p = PropertyRegistry.get(name);
            List<String> longhands = p.longhands();
            if (CssWideKeyword.of(value.text()) != null) {
                // 全域キーワードは全ロングハンドへ同じ語（字句は前後の空白を除いた形）
                ParsedValue keyword = value.text().equals(value.text().trim()) ? value : ParsedValue.of(value.values());
                for (String l : longhands) scratch.putIfAbsent(l, keyword);
                continue;
            }
            // 置き換えた後の値（保留の展開）も、文法と展開した直下の値で確かめる（BX-325 ②。以前は展開器だけで、文法に合わない値を通した）
            Map<String, ParsedValue> parts = !strict && p.grammar() != null && !p.grammar().matches(value.values()) ? Map.of() : p.expander().apply(value);
            if (!strict && !parts.isEmpty() && !partsAccepted(parts)) parts = Map.of();
            if (parts.isEmpty()) {
                if (strict && i == from) return false;
                for (String l : longhands) scratch.putIfAbsent(l, UNSET);
                continue;
            }
            for (Map.Entry<String, ParsedValue> e : parts.entrySet()) {
                if (e.getValue() != null) scratch.putIfAbsent(e.getKey(), e.getValue());
            }
            for (String l : longhands) {
                if (parts.get(l) != null) continue;
                ParsedValue initial = initialOf(ComputedStyle.idOf(l));
                if (initial != null) scratch.putIfAbsent(l, initial);
            }
        }
        return true;
    }

    /**
     * 要素の表に残った、{@code var()} を置き換えた後のショートハンドを展開する。後に書いたショートハンドから順に展開し、まだ値の無い
     * ロングハンドだけを書く（後に書いたロングハンドは表に先に入っているので残る。重なるショートハンドは後に書いた方が勝つ。BX-325 ②。
     * 以前は展開の表の固定の順で、先に書いた {@code border-top} が後に書いた {@code border-width} に勝った）。展開したショートハンドは
     * 表から外す。
     */
    static void expandPending(StyleTable t, DeclarationMemo memo) {
        if (!t.pendingShorthand) return;
        t.pendingShorthand = false;
        int[] seq = t.pendingOrder;
        if (seq == null) return;
        // 書いた順の新しい方から（順の値は表ごとに異なる。並べ替えの入れ物は作らず、前より小さい最大を探す）
        for (int last = Integer.MAX_VALUE; ; ) {
            int pos = -1;
            for (int i = 0; i < ORDER_IDS.length; i++) {
                if (seq[i] > 0 && seq[i] < last && (pos < 0 || seq[i] > seq[pos]) && t.value(ORDER_IDS[i]) != null) pos = i;
            }
            if (pos < 0) break;
            last = seq[pos];
            int id = ORDER_IDS[pos];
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
    static Expansion expandSubstituted(int id, ParsedValue value, DeclarationMemo memo) {
        Map<String, ParsedValue> scratch = new LinkedHashMap<>();
        scratch.put(ComputedStyle.CssPropertyId.name(id), value);
        expandInto(scratch, POSITION[id], false);
        return expansion(scratch, memo);
    }
}
