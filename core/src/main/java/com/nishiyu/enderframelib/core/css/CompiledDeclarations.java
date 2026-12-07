package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.ValueComputer.CssWideKeyword;
import com.nishiyu.enderframelib.core.css.model.CssKeywords;

import java.util.Map;

/**
 * 規則の宣言を、カスケードで使う形に <b>解析時に 1 回だけ</b> 前処理した表（M5-8b で値を型付きにした）。
 *
 * <p>値は {@link SpecifiedValue}（型付きの指定値）にし、展開するショートハンドはロングハンドへ展開しておく（{@link Shorthands}）。
 * 適用は添字で書き込むだけで、要素ごとに値の文字列を解かない。これらは宣言の（名前, 値）だけで決まり、要素や状態には依らない。</p>
 *
 * <p>解析のときに不正な値は {@link #accepts} が捨てる（CSS Syntax 3 §5.4.4: 宣言は解析のときに捨てるので、同じ規則の前の宣言が
 * 残る）。ここに届いた不正な値（ホストが直に書いた表など）も {@link #invalid} で読み飛ばす。</p>
 */
final class CompiledDeclarations {
    static final CompiledDeclarations EMPTY = new CompiledDeclarations(Map.of(), null);

    final int n;
    final String[] names;
    /** 宣言の値（型付き）。展開したショートハンドでは宣言そのものの値（{@code revert} の判定と {@link #expanded} の元）。 */
    final SpecifiedValue[] values;
    /** 登録済みプロパティの添字。登録に無い名前は {@code ComputedStyle.CssPropertyId.NONE}。 */
    final int[] ids;
    /** 値が CSS 全域キーワードならその種別、でなければ null。 */
    final CssWideKeyword[] wide;
    /** 名前が {@code all} か。 */
    final boolean[] isAll;
    /** 通常の値として無効で、適用せず読み飛ばす宣言か。 */
    final boolean[] invalid;
    /** ショートハンドが先行するロングハンド（入れ子のショートハンドを含む）を消すために列挙するサブプロパティ（無ければ長さ 0）。 */
    final String[][] subNames;
    final int[][] subIds;
    /** 解析のときに展開したショートハンドのロングハンド（展開しない宣言は null）。 */
    final Shorthands.Expansion[] expanded;
    /** 値の先頭が {@code revert} の宣言を含むか（{@link StyleResolver} が巻き戻し先の追跡を要するかの保守的な判定）。 */
    final boolean mentionsRevert;

    private CompiledDeclarations(Map<String, String> decls, DeclarationMemo memo) {
        int n = decls.size();
        this.n = n;
        names = new String[n];
        values = new SpecifiedValue[n];
        ids = new int[n];
        wide = new CssWideKeyword[n];
        isAll = new boolean[n];
        invalid = new boolean[n];
        subNames = new String[n][];
        subIds = new int[n][];
        expanded = new Shorthands.Expansion[n];
        boolean revert = false;
        int i = 0;
        for (Map.Entry<String, String> e : decls.entrySet()) {
            String key = e.getKey();
            String text = e.getValue() != null ? e.getValue() : "";
            int id = ComputedStyle.idOf(key);
            // 登録済みの名前は登録表の文字列を共有する（宣言ごとに字句から作った文字列を持たない。M3f-3 でプロセスで共有する字句の表を消した）
            names[i] = id >= 0 ? ComputedStyle.CssPropertyId.name(id) : key;
            ids[i] = id;
            values[i] = memo != null ? memo.value(id, text) : SpecifiedValue.of(id, text);
            wide[i] = values[i].wide;
            isAll[i] = "all".equals(key);
            if (text.trim().regionMatches(true, 0, "revert", 0, 6)) revert = true;
            if (!isAll[i]) {
                subNames[i] = id >= 0 ? SUB_NAMES[id] : subNamesOf(key);
                subIds[i] = id >= 0 ? SUB_IDS[id] : idsOf(subNames[i]);
                if (Shorthands.expands(id) && wide[i] != CssWideKeyword.REVERT && wide[i] != CssWideKeyword.REVERT_LAYER
                        && !values[i].hasVar) {
                    // 展開できるかが受け取るかの答え（展開を 2 度解かない）
                    expanded[i] = memo != null ? memo.expansion(id, text) : Shorthands.expand(id, text);
                    invalid[i] = expanded[i].isEmpty();
                    if (invalid[i]) expanded[i] = null;
                } else {
                    invalid[i] = !accepts(key, text);
                }
            }
            i++;
        }
        mentionsRevert = revert;
    }

    static CompiledDeclarations of(Map<String, String> decls) {
        return of(decls, null);
    }

    /** 値と展開を文書の記憶 {@code memo}（null なら作るだけ）から引いて前処理する（要素ごとの {@code style} 属性）。 */
    static CompiledDeclarations of(Map<String, String> decls, DeclarationMemo memo) {
        return decls == null || decls.isEmpty() ? EMPTY : new CompiledDeclarations(decls, memo);
    }

    /** 添字ごとのサブプロパティ（宣言ごとに写さない。静的初期化で作った後は読むだけ）。 */
    private static final String[][] SUB_NAMES = new String[ComputedStyle.CssPropertyId.count()][];
    private static final int[][] SUB_IDS = new int[SUB_NAMES.length][];

    static {
        for (int id = 0; id < SUB_NAMES.length; id++) {
            SUB_NAMES[id] = subNamesOf(ComputedStyle.CssPropertyId.name(id));
            SUB_IDS[id] = idsOf(SUB_NAMES[id]);
        }
    }

    private static String[] subNamesOf(String key) {
        return PropertyRegistry.subproperties(key).toArray(new String[0]);
    }

    private static int[] idsOf(String[] names) {
        int[] ids = new int[names.length];
        for (int j = 0; j < names.length; j++) ids[j] = ComputedStyle.idOf(names[j]);
        return ids;
    }

    /**
     * 宣言 {@code name: value} を受け取るか（解析のときの棄却）。CSS 全域キーワードと置き換える関数（{@code var()}・{@code env()}・
     * {@code attr()}）を含む値は置き換えるまで分からないので受け取る。宣言の表の文法（{@link ValueGrammar}。M7-2a）に合わない値・
     * 解けないショートハンド・色の型のプロパティの色でない値・キーワードだけを取るプロパティの知らない語を捨てる。
     */
    static boolean accepts(String name, String value) {
        if (value == null) return false;
        if (CssWideKeyword.of(value) != null || Substitutions.pending(value)) return true;
        int id = ComputedStyle.idOf(name);
        if (id < 0) return true;
        if (Shorthands.expands(id)) return Shorthands.accepts(id, value);
        PropertyRegistry.Property p = PropertyRegistry.get(name);
        if (p.grammar() != null && !p.grammar().matches(value)) return false;
        if (p.validator() != null) return p.validator().test(value); // 宣言の表が受理の関数を持つプロパティ（will-change など）
        // 文法を持つ色のプロパティは文法が色を確かめる（auto などの語を持てる）
        if (p.grammar() == null && !CascadeState.isValidColorValue(p, name, value)) return false;
        return p.keywords() == null || acceptsKeyword(p, value);
    }

    /**
     * 解析した宣言を、宣言の順の表 {@code target} へ入れる（規則・style 属性の解析の共通の口）。不正な値は捨てるので、同じ名前の前の宣言が
     * 残る（CSS Syntax 3 §5.4.4）。受け取った宣言は、同じ名前の前の宣言を外して後ろへ置く（後に書いた宣言の位置で重なる）。
     */
    static void declare(Map<String, String> target, String name, String value) {
        if (!accepts(name, value)) return;
        // 登録済みの名前は登録表の文字列を共有する（規則・style 属性ごとに字句から作った文字列を持たない。M3f-3）
        int id = ComputedStyle.idOf(name);
        String key = id >= 0 ? ComputedStyle.CssPropertyId.name(id) : name;
        if (id >= 0 && CssWideKeyword.of(value) == null && !Substitutions.pending(value)) {
            PropertyRegistry.Property p = PropertyRegistry.get(key);
            if (p.normalizer() != null) value = p.normalizer().apply(value);
        }
        target.remove(key);
        target.put(key, value);
    }

    /** ショートハンドを展開したロングハンド {@code id}（未登録は -1）の値が受け取れるか。 */
    static boolean acceptsLonghand(int id, String value) {
        return id < 0 || accepts(ComputedStyle.CssPropertyId.name(id), value);
    }

    /** {@code var()} を置き換えた値が受け取れるか（算出のときに無効なら {@code unset}。CSS Variables 1 §3.1）。 */
    static boolean acceptsSubstituted(int id, String value) {
        return id < 0 || accepts(ComputedStyle.CssPropertyId.name(id), value);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static boolean acceptsKeyword(PropertyRegistry.Property p, String value) {
        return CssKeywords.parse((Class) p.keywords(), value) != null;
    }
}
