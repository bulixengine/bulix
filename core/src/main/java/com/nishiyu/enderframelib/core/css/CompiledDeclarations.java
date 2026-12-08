package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.ValueComputer.CssWideKeyword;
import com.nishiyu.enderframelib.core.css.model.CssKeywords;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 規則の宣言を、カスケードで使う形に <b>解析時に 1 回だけ</b> 前処理した表（M5-8b で値を型付きにした）。
 *
 * <p>値は {@link SpecifiedValue}（型付きの指定値）にし、展開するショートハンドはロングハンドへ展開しておく（{@link Shorthands}）。
 * 適用は添字で書き込むだけで、要素ごとに値の文字列を解かない。これらは宣言の（名前, 値）だけで決まり、要素や状態には依らない。</p>
 *
 * <p>規則と {@code style} 属性の宣言は {@link Builder} が解析のときに 1 つずつ確かめて、そのまま前処理する（M7-5）: ロングハンドは文法の
 * 照合 1 回、ショートハンドは展開 1 回（展開が文法の照合を兼ね、解けなければ捨てる）。不正な値は捨てるので、同じ規則の前の宣言が残る
 * （CSS Syntax 3 §5.4.4）。以前は解析のとき（{@code declare}）に確かめた宣言を、最初のカスケードで字句から読み直してもう 1 度
 * 照合し、ショートハンドは確かめるときと前処理のときの 2 度展開していた。ホストが直に書いた表（{@link #of}）は確かめていないので、
 * 前処理のときに 1 回確かめ、不正な値は {@link #invalid} で読み飛ばす。</p>
 */
final class CompiledDeclarations {
    static final CompiledDeclarations EMPTY = new CompiledDeclarations(List.of());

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

    /** 前処理した 1 つの宣言。 */
    private record Entry(String name, int id, SpecifiedValue value, Shorthands.Expansion expansion, boolean invalid) {}

    private CompiledDeclarations(Collection<Entry> entries) {
        int n = entries.size();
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
        for (Entry e : entries) {
            names[i] = e.name();
            ids[i] = e.id();
            values[i] = e.value();
            wide[i] = e.value().wide;
            isAll[i] = "all".equals(e.name());
            invalid[i] = e.invalid();
            expanded[i] = e.expansion();
            if (e.value().text.trim().regionMatches(true, 0, "revert", 0, 6)) revert = true;
            if (!isAll[i]) {
                subNames[i] = e.id() >= 0 ? SUB_NAMES[e.id()] : subNamesOf(e.name());
                subIds[i] = e.id() >= 0 ? SUB_IDS[e.id()] : idsOf(subNames[i]);
            }
            i++;
        }
        mentionsRevert = revert;
    }

    /** 確かめていない宣言の表（ホストが直に書いた表など）を前処理する。不正な値は {@link #invalid} の印を付けて残す。 */
    static CompiledDeclarations of(Map<String, String> decls) {
        return of(decls, null);
    }

    /** {@link #of(Map)} の、値と展開を文書の記憶 {@code memo}（null なら作るだけ）から引く版。 */
    static CompiledDeclarations of(Map<String, String> decls, DeclarationMemo memo) {
        if (decls == null || decls.isEmpty()) return EMPTY;
        Builder b = new Builder(memo);
        for (Map.Entry<String, String> e : decls.entrySet()) b.put(e.getKey(), e.getValue());
        return b.build();
    }

    /**
     * 確かめて前処理した {@code style} 属性の通常の宣言 {@code base}（null は無い）に、数値バインディングの直接書き込み値 {@code overlay}
     * （確かめていない）を重ねる。同じ名前は元の位置で置き換え、新しい名前は後ろへ足す。{@code base} は確かめ直さない。両方とも無ければ null。
     */
    static CompiledDeclarations overlaid(CompiledDeclarations base, Map<String, String> overlay, DeclarationMemo memo) {
        if (overlay.isEmpty()) return base;
        Builder b = new Builder(memo);
        if (base != null) {
            for (int i = 0; i < base.n; i++) {
                b.entries.put(base.names[i], new Entry(base.names[i], base.ids[i], base.values[i], base.expanded[i], base.invalid[i]));
            }
        }
        for (Map.Entry<String, String> e : overlay.entrySet()) b.put(e.getKey(), e.getValue());
        return b.build();
    }

    /**
     * 宣言を 1 つずつ確かめて前処理する組み立て（規則の宣言のブロックと {@code style} 属性の解析の共通の口。M7-5）。宣言の順を保ち、
     * 同じ名前の後の宣言は前の宣言を外して後ろへ置く（後に書いた宣言の位置で重なる）。
     */
    static final class Builder {
        private final DeclarationMemo memo;
        private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();

        /** {@code memo} は値と展開の文書の記憶（null なら作るだけ）。 */
        Builder(DeclarationMemo memo) {
            this.memo = memo;
        }

        /**
         * 解析した宣言を確かめて足す。不正な値は捨てる（同じ名前の前の宣言が残る。CSS Syntax 3 §5.4.4）。値は解析で読んだコンポーネント値
         * のまま受け取る（字句を読み直さない。M8-4 ①）。
         */
        void declare(CssSyntax.Declaration d) {
            Entry e = prepare(d.name(), ParsedValue.of(d.value()), memo, true);
            if (e == null) return;
            entries.remove(e.name());
            entries.put(e.name(), e);
        }

        /** 確かめていない宣言を足す（{@code Map#put} と同じ順: 同じ名前は元の位置）。不正な値は {@link #invalid} の印。 */
        private void put(String name, String value) {
            Entry e = prepare(name, ParsedValue.parse(value), memo, false);
            entries.put(e.name(), e);
        }

        boolean isEmpty() {
            return entries.isEmpty();
        }

        /** 宣言の順の（名前 → 値の字句）の変えられない表（規則の {@code properties}・CSSOM が読む）。 */
        Map<String, String> texts() {
            if (entries.isEmpty()) return Map.of();
            Map<String, String> out = new LinkedHashMap<>(entries.size() * 2);
            for (Entry e : entries.values()) out.put(e.name(), e.value().text);
            return Collections.unmodifiableMap(out);
        }

        CompiledDeclarations build() {
            return entries.isEmpty() ? EMPTY : new CompiledDeclarations(entries.values());
        }
    }

    /**
     * 宣言 {@code name: value} を 1 回だけ確かめて前処理する。{@code strict}（解析のとき）なら不正な値は null（捨てる）、そうでなければ
     * 無効の印を付ける。ショートハンドは展開が確かめるのを兼ねる（全域キーワード・{@code var()} を含む値は置き換えるまで分からないので
     * 受け取り、{@code revert} と {@code var()} は展開しない）。
     */
    private static Entry prepare(String name, ParsedValue value, DeclarationMemo memo, boolean strict) {
        String text = value.text();
        int id = ComputedStyle.idOf(name);
        // 登録済みの名前は登録表の文字列を共有する（宣言ごとに字句から作った文字列を持たない。M3f-3）
        String key = id >= 0 ? ComputedStyle.CssPropertyId.name(id) : name;
        boolean all = "all".equals(name);
        if (Shorthands.expands(id) && !all) {
            SpecifiedValue v = value(id, value, memo);
            if (v.wide == CssWideKeyword.REVERT || v.wide == CssWideKeyword.REVERT_LAYER || v.hasVar) {
                return new Entry(key, id, v, null, false);
            }
            Shorthands.Expansion e = memo != null ? memo.expansion(id, value) : Shorthands.expand(id, value);
            if (!e.isEmpty()) return new Entry(key, id, v, e, false);
            // 解けない: 置き換えを待つ値（attr() など）は解析のときには受け取り、適用で読み飛ばす
            if (strict && v.wide == null && !Substitutions.pending(text)) return null;
            return new Entry(key, id, v, null, true);
        }
        boolean ok = accepts(name, value);
        if (!ok && strict) return null;
        if (strict && id >= 0 && CssWideKeyword.of(text) == null && !Substitutions.pending(text)) {
            PropertyRegistry.Property p = PropertyRegistry.get(key);
            if (p.normalizer() != null) {
                String normalized = p.normalizer().apply(text);
                if (!normalized.equals(text)) value = ParsedValue.parse(normalized); // 整えた字句（整える値だけ読み直す）
            }
        }
        return new Entry(key, id, value(id, value, memo), null, !all && !ok);
    }

    private static SpecifiedValue value(int id, ParsedValue value, DeclarationMemo memo) {
        return memo != null ? memo.value(id, value) : SpecifiedValue.of(id, value);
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
     * 宣言 {@code name: value} を受け取るか（{@code @supports}・CSSOM・確かめていない表の前処理の判定）。CSS 全域キーワードと置き換える
     * 関数（{@code var()}・{@code env()}・{@code attr()}）を含む値は置き換えるまで分からないので受け取る。宣言の表の文法
     * （{@link ValueGrammar}。M7-2a）に合わない値・解けないショートハンド・色の型のプロパティの色でない値・キーワードだけを取る
     * プロパティの知らない語を捨てる。
     */
    static boolean accepts(String name, String value) {
        if (value == null) return false;
        if (CssWideKeyword.of(value) != null || Substitutions.pending(value)) return true;
        int id = ComputedStyle.idOf(name);
        if (id < 0) return true;
        PropertyRegistry.Property p = PropertyRegistry.get(name);
        // 文法を持たないロングハンドは字句を読まずに決まる
        if (!Shorthands.expands(id) && p.grammar() == null) return acceptsWithoutGrammar(p, name, value);
        return accepts(name, ParsedValue.parse(value)); // 字句しか無い入口（@supports・CSSOM・var() を置き換えた値）
    }

    /** {@link #accepts(String, String)} の、読んだ値の版（解析した宣言・展開した値。字句を読み直さない）。 */
    static boolean accepts(String name, ParsedValue value) {
        String text = value.text();
        if (CssWideKeyword.of(text) != null || Substitutions.pending(text)) return true;
        int id = ComputedStyle.idOf(name);
        if (id < 0) return true;
        if (Shorthands.expands(id)) return Shorthands.accepts(id, value);
        PropertyRegistry.Property p = PropertyRegistry.get(name);
        if (p.grammar() == null) return acceptsWithoutGrammar(p, name, text);
        if (!p.grammar().matches(value.values())) return false;
        if (p.validator() != null) return p.validator().test(text); // 宣言の表が受理の関数を持つプロパティ（will-change など）
        return p.keywords() == null || acceptsKeyword(p, text);
    }

    /** 文法を持たないロングハンドの受理: 受理の関数・色の型の値・キーワードの型の語（文法を持つ色のプロパティは文法が色を確かめる）。 */
    private static boolean acceptsWithoutGrammar(PropertyRegistry.Property p, String name, String text) {
        if (p.validator() != null) return p.validator().test(text); // 宣言の表が受理の関数を持つプロパティ（will-change など）
        if (!CascadeState.isValidColorValue(p, name, text)) return false;
        return p.keywords() == null || acceptsKeyword(p, text);
    }

    /** ショートハンドを展開したロングハンド {@code id}（未登録は -1）の値が受け取れるか。 */
    static boolean acceptsLonghand(int id, ParsedValue value) {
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
