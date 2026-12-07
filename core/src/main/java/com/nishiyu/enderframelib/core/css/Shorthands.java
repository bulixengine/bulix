package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.ValueComputer.CssWideKeyword;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ショートハンドの展開（M5-8b で要素ごとの展開 {@code ShorthandPlan} を置き換えた）。宣言は解析のときにロングハンドへ展開し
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
    static Expansion expand(int id, String value) {
        return expand(id, value, null);
    }

    /** {@link #expand(int, String)} の、ロングハンドの値を文書の記憶 {@code memo}（null なら作るだけ）から引く版。 */
    static Expansion expand(int id, String value, DeclarationMemo memo) {
        Map<String, String> scratch = validated(id, value);
        if (scratch == null) return NONE;
        List<String> names = new ArrayList<>(scratch.size());
        for (String name : scratch.keySet()) {
            if (!expands(ComputedStyle.idOf(name))) names.add(name);
        }
        int n = names.size();
        int[] ids = new int[n];
        String[] nameArray = names.toArray(new String[0]);
        SpecifiedValue[] values = new SpecifiedValue[n];
        for (int k = 0; k < n; k++) {
            ids[k] = ComputedStyle.idOf(nameArray[k]);
            String text = scratch.get(nameArray[k]);
            SpecifiedValue initial = ids[k] >= 0 ? SpecifiedValue.initial(ids[k]) : null;
            values[k] = initial != null && initial.text.equals(text) ? initial
                    : memo != null ? memo.value(ids[k], text) : SpecifiedValue.of(ids[k], text);
        }
        return new Expansion(ids, nameArray, values);
    }

    /** 値が解けるショートハンドの宣言か（解析のときの棄却。全域キーワードと {@code var()} は置き換えるまで分からないので真）。 */
    static boolean accepts(int id, String value) {
        if (value == null || CssWideKeyword.of(value) != null || Substitutions.pending(value)) return true;
        // 文法を宣言したショートハンドは、文法と自身の展開器（flex の単位の無い 0 の読み方など、文法だけでは決まらない規則）の 1 段だけで
        // 決める。検証のために入れ子を展開しない（border 1 件で約 13 KB の確保だった）
        PropertyRegistry.Property p = PropertyRegistry.get(ComputedStyle.CssPropertyId.name(id));
        if (p.grammar() != null) return p.grammar().matches(value) && (p.expander() == null || !p.expander().apply(value.trim()).isEmpty());
        return validated(id, value) != null; // 確かめるだけで、ロングハンドの値は組まない
    }

    /**
     * ショートハンドの宣言を確かめて、入れ子をたどって展開した表（名前 → 字句）を返す。解けなければ null。文法を宣言したショートハンドは
     * その文法で、文法の無いショートハンドは展開したロングハンドの値をロングハンドの文法で確かめる（M7-2a。文法の代わり）。
     */
    private static Map<String, String> validated(int id, String value) {
        String name = ComputedStyle.CssPropertyId.name(id);
        PropertyRegistry.Property shorthand = PropertyRegistry.get(name);
        boolean wide = CssWideKeyword.of(value) != null;
        if (shorthand.grammar() != null && !wide && !shorthand.grammar().matches(value)) return null;
        Map<String, String> scratch = new LinkedHashMap<>();
        scratch.put(name, value);
        if (!expandInto(scratch, POSITION[id], true)) return null;
        if (shorthand.grammar() == null && !wide) {
            for (Map.Entry<String, String> e : scratch.entrySet()) {
                int sub = ComputedStyle.idOf(e.getKey());
                if (!expands(sub) && !CompiledDeclarations.acceptsLonghand(sub, e.getValue())) return null;
            }
        }
        return scratch;
    }

    /**
     * 表 {@code scratch} の、展開の順で位置 {@code from} 以降のショートハンドを順に展開する。{@code strict} なら最初の
     * ショートハンドが解けないときに偽を返す（解析のときの棄却）。そうでなければ解けない値は全ロングハンドを {@code unset} にする。
     */
    private static boolean expandInto(Map<String, String> scratch, int from, boolean strict) {
        for (int i = from; i < ORDER_IDS.length; i++) {
            String name = ComputedStyle.CssPropertyId.name(ORDER_IDS[i]);
            String value = scratch.get(name);
            if (value == null || value.isBlank()) continue;
            PropertyRegistry.Property p = PropertyRegistry.get(name);
            List<String> longhands = p.longhands();
            if (CssWideKeyword.of(value) != null) {
                String keyword = value.trim();
                for (String l : longhands) scratch.putIfAbsent(l, keyword);
                continue;
            }
            Map<String, String> parts = p.expander().apply(value.trim());
            if (parts.isEmpty()) {
                if (strict && i == from) return false;
                for (String l : longhands) scratch.putIfAbsent(l, "unset");
                continue;
            }
            for (Map.Entry<String, String> e : parts.entrySet()) {
                if (e.getValue() != null) scratch.putIfAbsent(e.getKey(), e.getValue());
            }
            for (String l : longhands) {
                PropertyRegistry.Property longhand = PropertyRegistry.get(l);
                if (parts.get(l) == null && !longhand.isShorthand() && longhand.initial() != null) {
                    scratch.putIfAbsent(l, longhand.initial());
                }
            }
        }
        return true;
    }

    /** 保留したショートハンドのうち {@code longhand} を含む最後に書いたものの順（{@link #expandPending}）。 */
    private static int orderOf(String longhand, int[] orders) {
        int at = 0;
        for (int i = 0; i < orders.length; i++) {
            if (orders[i] > at && PropertyRegistry.subproperties(ComputedStyle.CssPropertyId.name(ORDER_IDS[i])).contains(longhand)) at = orders[i];
        }
        return at;
    }

    /**
     * 要素の表に残った、{@code var()} を置き換えた後のショートハンドを展開する（後に書いたロングハンドは表に先に入っているので残る）。
     * 展開したショートハンドは表から外す。
     */
    static void expandPending(StyleTable t) {
        if (!t.pendingShorthand) return;
        t.pendingShorthand = false;
        Map<String, String> scratch = null;
        // 論理の宣言があれば、展開したロングハンドはショートハンドを書いた順のまま（論理と物理の後勝ちを保つ。M7-3a）
        int[] orders = null;
        for (int i = 0; i < ORDER_IDS.length; i++) {
            int id = ORDER_IDS[i];
            SpecifiedValue v = t.value(id);
            if (v == null) continue;
            if (scratch == null) scratch = new LinkedHashMap<>();
            scratch.put(ComputedStyle.CssPropertyId.name(id), v.text);
            if (t.logical != null) {
                if (orders == null) orders = new int[ORDER_IDS.length];
                orders[i] = t.orderOf(id);
            }
            t.remove(id);
        }
        if (scratch == null) return;
        expandInto(scratch, 0, false);
        for (Map.Entry<String, String> e : scratch.entrySet()) {
            int id = ComputedStyle.idOf(e.getKey());
            if (expands(id)) continue;
            if (id >= 0) {
                if (t.value(id) != null) continue;
                SpecifiedValue v = SpecifiedValue.of(id, e.getValue());
                if (orders != null) t.replace(id, v, orderOf(e.getKey(), orders));
                else t.put(id, v);
            } else if (t.custom(e.getKey()) == null) {
                t.putExtra(e.getKey(), e.getValue());
            }
        }
    }
}
