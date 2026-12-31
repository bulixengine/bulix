package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssWideKeyword;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.Substitutions;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ショートハンドの宣言をロングハンドの字句へ展開する純粋関数（入れ子をたどる・文法で確かめる・足りないロングハンドに初期値を配る）。値の型は
 * 持たない: 型付きの値の表へ書くのは {@code Shorthands}。
 */
public final class ShorthandExpansion {
    /** 展開の順のショートハンドの添字（どれも登録表にある。{@code IdInitOrderTest} が確かめる）。 */
    public static final int[] ORDER_IDS;

    /** 添字ごとの、展開の順の位置（展開しないプロパティは -1）。 */
    private static final int[] POSITION = new int[PropertyIds.count()];

    static {
        List<String> order = PropertyRegistry.expansionOrder();
        ORDER_IDS = new int[order.size()];
        java.util.Arrays.fill(POSITION, -1);
        for (int i = 0; i < ORDER_IDS.length; i++) {
            ORDER_IDS[i] = PropertyIds.of(order.get(i));
            if (ORDER_IDS[i] >= 0) POSITION[ORDER_IDS[i]] = i;
        }
    }

    private ShorthandExpansion() {}

    /** 展開するショートハンドの数。 */
    public static int count() {
        return ORDER_IDS.length;
    }

    /** 展開するショートハンド {@code id} の、展開の順の位置。 */
    public static int position(int id) {
        return POSITION[id];
    }

    /** 展開するショートハンド（{@link PropertyRegistry#expansionOrder} にある）か。 */
    public static boolean expands(int id) {
        return id >= 0 && POSITION[id] >= 0;
    }

    /** 値が解けるショートハンドの宣言か（解析のときの棄却。全域キーワードと {@code var()} は置き換えるまで分からないので真）。 */
    static boolean accepts(int id, ParsedValue value) {
        if (CssWideKeyword.of(value.text()) != null || Substitutions.pending(value.text())) return true;
        // 文法を宣言したショートハンドは、文法と自身の展開器（flex の単位の無い 0 の読み方など、文法だけでは決まらない規則）の 1 段だけで
        // 決める。検証のために入れ子を展開しない（border 1 件で約 13 KB の確保だった）
        PropertyRegistry.Property p = PropertyRegistry.get(PropertyIds.name(id));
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
            int sub = PropertyIds.of(e.getKey());
            if (expands(sub)) {
                PropertyRegistry.Property inner = PropertyRegistry.get(e.getKey());
                // border は 4 辺へ同じ値を配る: 同じ文法の同じ値は 1 度だけ照合する
                if (v == lastValue && inner.grammar() != null && inner.grammar().toString().equals(PropertyRegistry.get(lastName).grammar().toString())) continue;
                if (CssWideKeyword.of(v.text()) == null && inner.grammar() != null && !inner.grammar().matches(v.values())) return false;
                lastName = e.getKey();
                lastValue = v;
            } else if (!DeclarationCheck.acceptsLonghand(sub, v)) {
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
    public static Map<String, ParsedValue> validated(int id, ParsedValue value) {
        String name = PropertyIds.name(id);
        PropertyRegistry.Property shorthand = PropertyRegistry.get(name);
        boolean wide = CssWideKeyword.of(value.text()) != null;
        if (shorthand.grammar() != null && !wide && !shorthand.grammar().matches(value.values())) return null;
        Map<String, ParsedValue> scratch = new LinkedHashMap<>();
        scratch.put(name, value);
        if (!expandInto(scratch, POSITION[id], true)) return null;
        if (!wide) {
            for (Map.Entry<String, ParsedValue> e : scratch.entrySet()) {
                int sub = PropertyIds.of(e.getKey());
                // 初期値（登録表の値）は確かめない
                if (!expands(sub) && e.getValue() != initialOf(sub) && !DeclarationCheck.acceptsLonghand(sub, e.getValue())) return null;
            }
        }
        return scratch;
    }

    /** ロングハンド {@code id}（未登録は -1）の初期値の読んだ値（静的初期化で 1 回だけ読む。無ければ null）。 */
    private static ParsedValue initialOf(int id) {
        return id >= 0 ? INITIAL_VALUES[id] : null;
    }

    private static final ParsedValue[] INITIAL_VALUES = new ParsedValue[PropertyIds.count()];

    /** 解けない値の代わりにロングハンドへ配る {@code unset}。 */
    private static final ParsedValue UNSET = ParsedValue.constant("unset");

    static {
        for (int id = 0; id < INITIAL_VALUES.length; id++) {
            PropertyRegistry.Property p = PropertyRegistry.get(PropertyIds.name(id));
            if (p != null && !p.isShorthand() && p.initial() != null) INITIAL_VALUES[id] = ParsedValue.constant(p.initial());
        }
    }

    /**
     * 表 {@code scratch} の、展開の順で位置 {@code from} 以降のショートハンドを順に展開する。{@code strict} なら最初の
     * ショートハンドが解けないときに偽を返す（解析のときの棄却）。そうでなければ解けない値は全ロングハンドを {@code unset} にする。
     */
    public static boolean expandInto(Map<String, ParsedValue> scratch, int from, boolean strict) {
        for (int i = from; i < ORDER_IDS.length; i++) {
            String name = PropertyIds.name(ORDER_IDS[i]);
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
                ParsedValue initial = initialOf(PropertyIds.of(l));
                if (initial != null) scratch.putIfAbsent(l, initial);
            }
        }
        return true;
    }
}
